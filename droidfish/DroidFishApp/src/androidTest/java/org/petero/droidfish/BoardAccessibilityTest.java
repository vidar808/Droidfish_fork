package org.petero.droidfish;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.ParcelFileDescriptor;
import android.preference.PreferenceManager;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.petero.droidfish.gamelogic.Piece;
import org.petero.droidfish.gamelogic.TextIO;

import java.io.InputStream;
import java.util.HashSet;
import java.util.Map;

import static org.junit.Assert.*;

/** Service-visible square semantics and the real controller's keyboard move path. */
public class BoardAccessibilityTest extends BoardTestFixture {
    @Test public void firstLayoutAndResizeExposeBoundsBeforeDraw() {
        main(() -> {
            // Attached, as accessibility services only see attached views (an unattached
            // view throws inside Android 5's View code). Layout and the queries below run
            // in one main-thread task, so there is still no draw in between.
            ChessBoardPlay view = new ChessBoardPlay(activity, null);
            android.view.ViewGroup host = (android.view.ViewGroup)activity.getWindow().getDecorView();
            host.addView(view, new android.view.ViewGroup.LayoutParams(640, 640));
            try {
            for (int size : new int[]{640, 400}) {
                view.layout(0, 0, size, size);
                AccessibilityNodeProvider p = view.getAccessibilityNodeProvider();
                AccessibilityNodeInfo root = p.createAccessibilityNodeInfo(-1);
                assertEquals(64, root.getChildCount());
                root.recycle();
                AccessibilityNodeInfo node = p.createAccessibilityNodeInfo(sq("e2"));
                Rect bounds = new Rect();
                node.getBoundsInParent(bounds);
                assertEquals(size / 8, bounds.width());
                assertEquals(size / 8, bounds.height());
                node.recycle();
            }
            } finally {
                host.removeView(view);
            }
        });
    }

    @Test public void squaresSelectionLegalMovesAndFlip() throws Exception {
        main(() -> {
            AccessibilityNodeProvider provider = board.getAccessibilityNodeProvider();
            assertNotNull(provider);
            AccessibilityNodeInfo root = provider.createAccessibilityNodeInfo(-1);
            assertEquals(64, root.getChildCount());
            root.recycle();
            for (boolean flipped : new boolean[]{false, true}) {
                reset(flipped);
                AccessibilityNodeInfo pawn = provider.createAccessibilityNodeInfo(sq("e2"));
                assertTrue(pawn.getContentDescription().toString().toLowerCase().contains("white pawn"));
                assertTrue(pawn.isClickable());
                Rect source = new Rect();
                pawn.getBoundsInParent(source);
                pawn.recycle();
                assertTrue(provider.performAction(sq("e2"), AccessibilityNodeInfo.ACTION_CLICK, null));
                pawn = provider.createAccessibilityNodeInfo(sq("e2"));
                assertTrue(pawn.isSelected());
                pawn.recycle();
                AccessibilityNodeInfo destination = provider.createAccessibilityNodeInfo(sq("e4"));
                assertTrue(destination.getContentDescription().toString().contains("legal destination"));
                Rect target = new Rect();
                destination.getBoundsInParent(target);
                destination.recycle();
                assertEquals(source.centerX(), target.centerX());
                assertEquals(flipped ? 2 * board.sqSize : -2 * board.sqSize,
                        target.centerY() - source.centerY());
                assertTrue(provider.performAction(sq("e4"), AccessibilityNodeInfo.ACTION_CLICK, null));
                assertEquals(Piece.EMPTY, board.pos.getPiece(sq("e2")));
                assertEquals(Piece.WPAWN, board.pos.getPiece(sq("e4")));
                destination = provider.createAccessibilityNodeInfo(sq("e4"));
                assertFalse("last-move highlight is not user selection", destination.isSelected());
                assertFalse(destination.getContentDescription().toString().contains("legal destination"));
                destination.recycle();
            }
        });
    }

    @Test public void keyboardMovesFollowBothOrientations() throws Exception {
        instrumentation.setInTouchMode(false);
        for (boolean flipped : new boolean[]{false, true}) {
            main(() -> {
                AccessibilityNodeProvider provider = board.getAccessibilityNodeProvider();
                reset(flipped);
                assertTrue("board focus: touch=" + board.isInTouchMode() + " focusable=" + board.isFocusable() +
                        " shown=" + board.isShown() + " window=" + board.hasWindowFocus(), board.requestFocus());
                provider.performAction(sq("e2"), AccessibilityNodeInfo.ACTION_FOCUS, null);
                AccessibilityNodeInfo focused = provider.createAccessibilityNodeInfo(sq("e2"));
                assertTrue(focused.isFocused());
                focused.recycle();
            });
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_SPACE);
            main(() -> assertEquals(sq("e2"), board.selectedSquare));
            int direction = flipped ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP;
            instrumentation.sendKeyDownUpSync(direction);
            instrumentation.sendKeyDownUpSync(direction);
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER);
            main(() -> {
                assertEquals(Piece.EMPTY, board.pos.getPiece(sq("e2")));
                assertEquals(Piece.WPAWN, board.pos.getPiece(sq("e4")));
            });
        }
    }

    @Test public void illegalMoveIsRejectedByController() throws Exception {
        main(() -> {
            reset(false);
            AccessibilityNodeProvider p = board.getAccessibilityNodeProvider();
            p.performAction(sq("e2"), AccessibilityNodeInfo.ACTION_CLICK, null);
            p.performAction(sq("e5"), AccessibilityNodeInfo.ACTION_CLICK, null);
            assertEquals(Piece.WPAWN, board.pos.getPiece(sq("e2")));
            assertEquals(Piece.EMPTY, board.pos.getPiece(sq("e5")));
            assertTrue(board.pos.whiteMove);
        });
    }

    @Test public void engineTurnHasNoMoveActions() {
        main(() -> {
            reset(false);
            activity.ctrl.setGameMode(new GameMode(GameMode.PLAYER_BLACK));
            AccessibilityNodeProvider p = board.getAccessibilityNodeProvider();
            AccessibilityNodeInfo pawn = p.createAccessibilityNodeInfo(sq("e2"));
            assertFalse(pawn.isClickable());
            assertFalse(pawn.isEnabled());
            assertEquals(0, pawn.getActions() & AccessibilityNodeInfo.ACTION_CLICK);
            pawn.recycle();
            assertFalse(p.performAction(sq("e2"), AccessibilityNodeInfo.ACTION_CLICK, null));
            activity.ctrl.setGameMode(new GameMode(GameMode.TWO_PLAYERS));
        });
    }

    @Test public void oneTouchAndPromotionUseExistingMoveFlow() {
        main(() -> {
            reset(false);
            board.oneTouchMoves = true;
            AccessibilityNodeProvider p = board.getAccessibilityNodeProvider();
            assertTrue(p.performAction(sq("e4"), AccessibilityNodeInfo.ACTION_CLICK, null));
            assertEquals(Piece.WPAWN, board.pos.getPiece(sq("e4")));
            assertEquals(Piece.EMPTY, board.pos.getPiece(sq("e2")));
            board.oneTouchMoves = false;
            try { activity.ctrl.setFENOrPGN("7k/P7/8/8/8/8/8/7K w - - 0 1", false); }
            catch (Exception e) { throw new AssertionError(e); }
            p.performAction(sq("a7"), AccessibilityNodeInfo.ACTION_CLICK, null);
            p.performAction(sq("a8"), AccessibilityNodeInfo.ACTION_CLICK, null);
            assertEquals("promotion waits for the normal chooser", Piece.WPAWN, board.pos.getPiece(sq("a7")));
        });
        instrumentation.waitForIdleSync();
        // The chooser dialog may take a moment to become the active window. Click the
        // nearest clickable node, as TalkBack does: before Android 6 that is the list
        // row containing the "Queen" text, not the text itself.
        boolean clicked = false;
        long deadline = android.os.SystemClock.uptimeMillis() + 5000;
        while (!clicked && android.os.SystemClock.uptimeMillis() < deadline) {
            AccessibilityNodeInfo root = automation.getRootInActiveWindow();
            if (root != null) {
                for (AccessibilityNodeInfo choice : root.findAccessibilityNodeInfosByText(activity.getString(R.string.queen))) {
                    AccessibilityNodeInfo target = choice;
                    while (target != null && !target.isClickable())
                        target = target.getParent();
                    if (target != null)
                        clicked |= target.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    if (!clicked && android.os.Build.VERSION.SDK_INT < 23) {
                        // Android 5's dialog list rows ignore a node click from UiAutomation
                        // (a framework limit; the chooser is a standard AlertDialog). Tap it.
                        Rect r = new Rect();
                        choice.getBoundsInScreen(r);
                        if (!r.isEmpty()) {
                            try (ParcelFileDescriptor pfd = automation.executeShellCommand(
                                    "input tap " + r.centerX() + " " + r.centerY());
                                 InputStream done = new ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
                                while (done.read() != -1) { }
                            } catch (java.io.IOException e) { throw new AssertionError(e); }
                            clicked = true;
                        }
                    }
                }
            }
            if (!clicked) android.os.SystemClock.sleep(100);
        }
        if (!clicked) {
            StringBuilder seen = new StringBuilder();
            AccessibilityNodeInfo root = automation.getRootInActiveWindow();
            describe(root, seen, 0);
            fail("promotion chooser has an accessible queen action; active window: " + seen);
        }
        instrumentation.waitForIdleSync();
        main(() -> {
            assertEquals(Piece.WQUEEN, board.pos.getPiece(sq("a8")));
            assertEquals(Piece.EMPTY, board.pos.getPiece(sq("a7")));
        });
    }

    private static void describe(AccessibilityNodeInfo node, StringBuilder out, int depth) {
        if (node == null || depth > 12 || out.length() > 3000) return;
        out.append(" [").append(node.getClassName()).append(" '").append(node.getText())
           .append("' click=").append(node.isClickable()).append(']');
        for (int i = 0; i < node.getChildCount(); i++)
            describe(node.getChild(i), out, depth + 1);
    }

    @Test public void captureAndMateAreAnnounced() throws Exception {
        android.view.accessibility.AccessibilityEvent event = automation.executeAndWaitForEvent(() -> main(() -> {
            try { activity.ctrl.setFENOrPGN("4r2k/5Kpp/8/8/8/8/8/4R3 w - - 0 1", false); }
            catch (Exception e) { throw new AssertionError(e); }
            AccessibilityNodeProvider p = board.getAccessibilityNodeProvider();
            p.performAction(sq("e1"), AccessibilityNodeInfo.ACTION_CLICK, null);
            p.performAction(sq("e8"), AccessibilityNodeInfo.ACTION_CLICK, null);
        }), e -> e.getEventType() == android.view.accessibility.AccessibilityEvent.TYPE_ANNOUNCEMENT &&
                e.getText().toString().contains(activity.getString(R.string.board_checkmate)), 5000);
        assertTrue(event.getText().toString().contains(activity.getString(R.string.board_capture)));
        event.recycle();
    }

}

/** A disposable game; preferences are restored even after a failing assertion. */
class BoardTestFixture {
    Instrumentation instrumentation;
    UiAutomation automation;
    DroidFish activity;
    ChessBoardPlay board;
    SharedPreferences preferences;
    Map<String, ?> previous;

    @Before public void launch() throws Exception {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        // Keep actual services alive for TalkBackBoardTest.
        automation = android.os.Build.VERSION.SDK_INT >= 24
                ? instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
                : instrumentation.getUiAutomation();
        Context context = instrumentation.getTargetContext();
        try (ParcelFileDescriptor pfd = automation.executeShellCommand(
                "appops set " + context.getPackageName() + " MANAGE_EXTERNAL_STORAGE allow");
             InputStream done = new ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
            while (done.read() != -1) { }
        }
        preferences = PreferenceManager.getDefaultSharedPreferences(context);
        previous = preferences.getAll();
        preferences.edit().putString("gameMode", Integer.toString(GameMode.TWO_PLAYERS))
                .putBoolean("guideShowOnStart", false).putString("bookFile", "nobook:")
                .putBoolean("oneTouchMoves", false).putBoolean("autoSwapSides", false)
                .putBoolean("boardFlipped", false).remove("gameState").commit();
        activity = (DroidFish)instrumentation.startActivitySync(
                new Intent(context, DroidFish.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        instrumentation.waitForIdleSync();
        // Resumed is not focused: on a busy device the previous window (or the
        // launcher) can keep focus for a moment, and key and accessibility events
        // would go there.
        long deadline = System.currentTimeMillis() + 15000;
        boolean[] focused = new boolean[1];
        while (true) {
            main(() -> focused[0] = activity.hasWindowFocus());
            if (focused[0]) break;
            if (System.currentTimeMillis() > deadline) throw new AssertionError("DroidFish window never got focus");
            Thread.sleep(50);
        }
        main(() -> {
            board = activity.findViewById(R.id.chessboard);
            reset(false);
        });
        instrumentation.waitForIdleSync();
    }

    static int sq(String square) { return TextIO.getSquare(square); }

    void reset(boolean flipped) {
        try { activity.ctrl.setFENOrPGN(TextIO.startPosFEN, false); }
        catch (Exception e) { throw new AssertionError(e); }
        board.setFlipped(flipped);
        board.setSelection(-1);
        board.oneTouchMoves = false;
    }

    void main(Runnable action) { instrumentation.runOnMainSync(action); }

    @After public void cleanup() {
        if (instrumentation == null) return;
        main(() -> { if (activity != null) activity.finish(); });
        instrumentation.waitForIdleSync();
        // Let the window go away before the next test starts its own.
        long deadline = System.currentTimeMillis() + 10000;
        while (activity != null && !activity.isDestroyed() && System.currentTimeMillis() < deadline) {
            try { Thread.sleep(50); } catch (InterruptedException e) { break; }
        }
        if (previous != null) {
            SharedPreferences.Editor e = preferences.edit().clear();
            for (Map.Entry<String, ?> item : previous.entrySet()) {
                Object v = item.getValue();
                if (v instanceof String) e.putString(item.getKey(), (String)v);
                else if (v instanceof Boolean) e.putBoolean(item.getKey(), (Boolean)v);
                else if (v instanceof Integer) e.putInt(item.getKey(), (Integer)v);
                else if (v instanceof Long) e.putLong(item.getKey(), (Long)v);
                else if (v instanceof Float) e.putFloat(item.getKey(), (Float)v);
                else if (v instanceof java.util.Set)
                    e.putStringSet(item.getKey(), new HashSet<>((java.util.Set<String>)v));
            }
            e.commit();
        }
    }
}
