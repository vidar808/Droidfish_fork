package org.petero.droidfish;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.graphics.Rect;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;

import org.junit.Assume;
import org.junit.Test;
import org.petero.droidfish.gamelogic.Piece;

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
            for (boolean flipped : new boolean[]{false, true}) {
                main(() -> reset(flipped));
                instrumentation.waitForIdleSync();
                exploreAndDoubleTap("e2");
                main(() -> assertEquals(sq("e2"), board.selectedSquare));
                exploreAndDoubleTap("e4");
                main(() -> {
                    assertEquals(Piece.EMPTY, board.pos.getPiece(sq("e2")));
                    assertEquals(Piece.WPAWN, board.pos.getPiece(sq("e4")));
                });
            }
            android.util.Log.i("TalkBackBoardTest", "Actual TalkBack exploration/double-tap moves passed in both orientations");
        } finally {
            Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, services);
            Settings.Secure.putString(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, enabled);
            Settings.Secure.putString(resolver, Settings.Secure.TOUCH_EXPLORATION_ENABLED, exploration);
            automation.dropShellPermissionIdentity();
        }
    }

    private void exploreAndDoubleTap(String square) {
        Rect bounds = new Rect();
        main(() -> {
            AccessibilityNodeInfo node = board.getAccessibilityNodeProvider().createAccessibilityNodeInfo(sq(square));
            node.getBoundsInScreen(bounds);
            node.recycle();
        });
        float x = bounds.exactCenterX(), y = bounds.exactCenterY();
        long down = SystemClock.uptimeMillis();
        touch(down, MotionEvent.ACTION_DOWN, x, y);
        SystemClock.sleep(150);
        touch(down, MotionEvent.ACTION_MOVE, x + 2, y + 2);
        SystemClock.sleep(450);
        touch(down, MotionEvent.ACTION_UP, x + 2, y + 2);
        SystemClock.sleep(350);
        AccessibilityNodeInfo focused = automation.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
        assertNotNull("TalkBack did not focus " + square, focused);
        assertTrue("TalkBack focused " + focused.getContentDescription(),
                focused.getContentDescription() != null && focused.getContentDescription().toString().startsWith(square + ","));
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
        assertTrue(automation.injectInputEvent(event, true));
        event.recycle();
    }
}
