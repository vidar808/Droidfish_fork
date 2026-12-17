package org.petero.droidfish;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;

import org.junit.Assume;
import org.junit.Test;
import org.petero.droidfish.activities.EditBoard;
import org.petero.droidfish.activities.util.ChessBoardEdit;
import org.petero.droidfish.gamelogic.Piece;
import org.petero.droidfish.gamelogic.TextIO;
import org.petero.droidfish.view.ChessBoard;

import static org.junit.Assert.*;

/** Opt-in actual-service acceptance: touch exploration + double tap, not provider clicks. */
public class TalkBackBoardTest extends BoardTestFixture {
    private static final String SERVICE =
            "com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService";

    @Test public void talkBackCanPlayInBothOrientations() throws Exception {
        Assume.assumeTrue("Run with -e talkback true on a disposable emulator with TalkBack installed",
                "true".equals(androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("talkback")));
        android.content.ContentResolver resolver = activity.getContentResolver();
        automation.adoptShellPermissionIdentity("android.permission.WRITE_SECURE_SETTINGS");
        // On a fresh device TalkBack's first start asks for notification permission;
        // that system dialog takes accessibility focus away from the board.
        try (android.os.ParcelFileDescriptor pfd = automation.executeShellCommand(
                "pm grant com.google.android.marvin.talkback android.permission.POST_NOTIFICATIONS");
             java.io.InputStream done = new android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
            while (done.read() != -1) { }
        }
        String services = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        String enabled = Settings.Secure.getString(resolver, Settings.Secure.ACCESSIBILITY_ENABLED);
        String exploration = Settings.Secure.getString(resolver, Settings.Secure.TOUCH_EXPLORATION_ENABLED);
        try {
            Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    services == null || services.isEmpty() ? SERVICE : services + ":" + SERVICE);
            Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            AccessibilityManager manager = (AccessibilityManager)activity.getSystemService(Context.ACCESSIBILITY_SERVICE);
            long deadline = SystemClock.uptimeMillis() + 15000;
            boolean bound = false;
            while (SystemClock.uptimeMillis() < deadline) {
                for (AccessibilityServiceInfo info : manager.getEnabledAccessibilityServiceList(
                        AccessibilityServiceInfo.FEEDBACK_ALL_MASK))
                    bound |= info.getId().contains("com.google.android.marvin.talkback");
                if (bound && manager.isTouchExplorationEnabled()) break;
                SystemClock.sleep(100);
            }
            assertTrue("TalkBack service did not bind", bound);
            assertTrue("TalkBack did not enable touch exploration", manager.isTouchExplorationEnabled());
            SystemClock.sleep(2000);
            AccessibilityNodeInfo active = automation.getRootInActiveWindow();
            android.util.Log.i("TalkBackBoardTest", "Active window: " + active);
            if (active != null) active.recycle();
            for (boolean flipped : new boolean[]{false, true}) {
                main(() -> reset(flipped));
                instrumentation.waitForIdleSync();
                exploreAndDoubleTap(board, sq("e2"), "e2,");
                main(() -> assertEquals(sq("e2"), board.selectedSquare));
                exploreAndDoubleTap(board, sq("e4"), "e4,");
                main(() -> {
                    assertEquals(Piece.EMPTY, board.pos.getPiece(sq("e2")));
                    assertEquals(Piece.WPAWN, board.pos.getPiece(sq("e4")));
                });
            }
            editWithTalkBack();
            android.util.Log.i("TalkBackBoardTest", "Actual TalkBack exploration/double-tap moves passed in both orientations");
        } finally {
            Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, services);
            Settings.Secure.putString(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, enabled);
            Settings.Secure.putString(resolver, Settings.Secure.TOUCH_EXPLORATION_ENABLED, exploration);
            automation.dropShellPermissionIdentity();
        }
    }

    private void editWithTalkBack() {
        EditBoard editor = (EditBoard)instrumentation.startActivitySync(new Intent(activity, EditBoard.class)
                .setAction(TextIO.startPosFEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            TestWindows.awaitFocus(instrumentation, editor);
            ChessBoardEdit start = editor.findViewById(R.id.eb_chessboard);
            String knight = editor.getString(R.string.board_piece, editor.getString(R.string.white),
                    editor.getString(R.string.board_knight));
            exploreAndDoubleTap(start, 64 + Piece.WKNIGHT, editor.getString(R.string.editor_palette_piece, knight));
            exploreAndDoubleTap(start, sq("e4"), "e4,");
            main(() -> assertEquals(Piece.WKNIGHT, start.pos.getPiece(sq("e4"))));
            boolean portrait = editor.getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
            main(() -> editor.setRequestedOrientation(portrait ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
            long deadline = SystemClock.uptimeMillis() + 10000;
            while (start.isAttachedToWindow() && SystemClock.uptimeMillis() < deadline)
                SystemClock.sleep(100);
            instrumentation.waitForIdleSync();
            TestWindows.awaitFocus(instrumentation, editor);
            ChessBoardEdit view = editor.findViewById(R.id.eb_chessboard);
            assertNotSame("Expected a rotated editor", start, view);
            main(() -> {
                assertEquals(sq("e4"), view.accessibilityFocus());
                assertEquals(Piece.WKNIGHT, view.pos.getPiece(sq("e4")));
            });
            exploreAndDoubleTap(view, 64, editor.getString(R.string.editor_palette_piece,
                    editor.getString(R.string.editor_remove_piece)));
            exploreAndDoubleTap(view, sq("e4"), "e4,");
            main(() -> assertEquals(Piece.EMPTY, view.pos.getPiece(sq("e4"))));
        } finally {
            TestWindows.finishAndWait(instrumentation, editor);
        }
    }

    private void exploreAndDoubleTap(ChessBoard target, int id, String label) {
        Rect bounds = new Rect();
        main(() -> {
            AccessibilityNodeInfo node = target.getAccessibilityNodeProvider().createAccessibilityNodeInfo(id);
            node.getBoundsInScreen(bounds);
            node.recycle();
        });
        float x = bounds.exactCenterX(), y = bounds.exactCenterY();
        // Keep exploration within a single square, including the wider removal target.
        long down = SystemClock.uptimeMillis();
        touch(down, MotionEvent.ACTION_DOWN, x - target.sqSize / 3f, y);
        SystemClock.sleep(150);
        touch(down, MotionEvent.ACTION_MOVE, x + target.sqSize / 3f, y);
        SystemClock.sleep(150);
        touch(down, MotionEvent.ACTION_MOVE, x, y);
        SystemClock.sleep(450);
        touch(down, MotionEvent.ACTION_UP, x, y);
        SystemClock.sleep(350);
        AccessibilityNodeInfo focused = automation.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
        if (focused == null || focused.getContentDescription() == null) {
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                    new java.io.File(activity.getExternalFilesDir(null), "talkback-focus.png"))) {
                automation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
            } catch (java.io.IOException e) { throw new AssertionError(e); }
        }
        assertNotNull("TalkBack did not focus " + label + " at " + bounds, focused);
        assertTrue("TalkBack focused " + focused,
                focused.getContentDescription() != null && focused.getContentDescription().toString().startsWith(label));
        focused.recycle();
        for (int i = 0; i < 2; i++) {
            down = SystemClock.uptimeMillis();
            touch(down, MotionEvent.ACTION_DOWN, x, y);
            SystemClock.sleep(60);
            touch(down, MotionEvent.ACTION_UP, x, y);
            SystemClock.sleep(80);
        }
        SystemClock.sleep(500);
    }

    private void touch(long downTime, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            // Normal injectInputEvent deliberately skips the accessibility input filter.
            // This Android test API sends real gestures through TalkBack instead.
            automation.getClass().getMethod("injectInputEventToInputFilter", android.view.InputEvent.class)
                    .invoke(automation, event);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Requires Android input-filter test API and --no-hidden-api-checks", e);
        } finally {
            event.recycle();
        }
    }
}
