package org.petero.droidfish;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.drawerlayout.widget.DrawerLayout;

import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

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
        withTalkBack(() -> {
            for (boolean flipped : new boolean[]{false, true}) {
                main(() -> reset(flipped));
                instrumentation.waitForIdleSync();
                exploreAndDoubleTap(board, sq("e2"), "e2,");
                main(() -> assertEquals(sq("e2"), board.selectedSquare));
                if (!flipped) rotatePlayBoard();
                exploreAndDoubleTap(board, sq("e4"), "e4,");
                main(() -> {
                    assertEquals(Piece.EMPTY, board.pos.getPiece(sq("e2")));
                    assertEquals(Piece.WPAWN, board.pos.getPiece(sq("e4")));
                });
            }
            checkGameActions();
            editWithTalkBack();
            navigateHistory();
            openSelectedMoveEditor();
            android.util.Log.i("TalkBackBoardTest", "Actual TalkBack exploration/double-tap moves passed in both orientations");
        });
    }

    @Test public void talkBackCanChooseOpeningBook() throws Exception {
        withTalkBack(() -> {
            openMenu(R.id.white_clock, Gravity.LEFT, R.string.board_main_menu, R.string.white);
            activateText(R.string.option_select_book, R.id.left_drawer);
            activateText(R.string.eco_book, 0);
            TestWindows.awaitFocus(instrumentation, activity);
            awaitWindow(board);
            awaitInitialFocus(windowId(board));
            assertEquals("eco:", preferences.getString("bookFile", ""));
            trace("TalkBack selected ECO openings and returned to the board");
        });
    }

    @Test public void talkBackCanExploreTheFixedHeaderResult() throws Exception {
        withTalkBack(() -> {
            main(() -> {
                try {
                    activity.ctrl.setFENOrPGN("1. f3 e5 2. g4 Qh4# 0-1", true);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            });
            awaitWindow(board);
            openGameActions();
            awaitWindow(board);
            activateText(R.string.edit_game, R.id.right_drawer);
            activateText(R.string.edit_headers, 0);
            String label = activity.getString(R.string.header_black_wins) + ". " +
                    activity.getString(R.string.header_checkmate);
            exploreHeaderResult(label);
            trace("TalkBack focused the fixed result and checkmate explanation");
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            awaitWindow(board);
        });
    }

    private void exploreHeaderResult(String label) {
        int boardWindow = windowId(board);
        long deadline = SystemClock.uptimeMillis() + 6000;
        do {
            AccessibilityNodeInfo root = automation.getRootInActiveWindow();
            int window = root == null ? -1 : root.getWindowId();
            Rect bounds = new Rect();
            if (root != null) {
                if (window != boardWindow && activity.getPackageName().equals(root.getPackageName())) {
                    for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(label)) {
                        if (node.isVisibleToUser() && label.equals(node.getContentDescription())) {
                            assertFalse(node.isClickable());
                            node.getBoundsInScreen(bounds);
                        }
                        node.recycle();
                    }
                }
                root.recycle();
            }
            if (!bounds.isEmpty()) {
                awaitInitialFocus(window);
                explore(window, bounds, label);
                return;
            }
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("The fixed score and reason were missing from Edit Headers");
    }

    // Keep the transition evidence in am instrument output even when logcat wraps.
    private void trace(String message) {
        android.util.Log.i("BoardGesture", message);
        Bundle evidence = new Bundle();
        evidence.putString("boardGesture", SystemClock.uptimeMillis() + " " + message);
        instrumentation.sendStatus(2, evidence);
    }

    private void withTalkBack(Runnable check) throws Exception {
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
            awaitWindow(board);
            awaitInitialFocus(windowId(board));
            check.run();
        } finally {
            Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, services);
            Settings.Secure.putString(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, enabled);
            Settings.Secure.putString(resolver, Settings.Secure.TOUCH_EXPLORATION_ENABLED, exploration);
            automation.dropShellPermissionIdentity();
        }
    }

    private void rotateActivity() {
        ChessBoardPlay old = board;
        boolean portrait = activity.getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
        main(() -> activity.setRequestedOrientation(portrait ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
        long deadline = SystemClock.uptimeMillis() + 10000;
        while (old.isAttachedToWindow() && SystemClock.uptimeMillis() < deadline)
            SystemClock.sleep(50);
        instrumentation.waitForIdleSync();
        TestWindows.awaitFocus(instrumentation, activity);
        board = activity.findViewById(R.id.chessboard);
        assertNotSame(old, board);
        awaitRotatedWindow(board, portrait);
    }

    private void rotatePlayBoard() {
        rotateActivity();
        main(() -> {
            assertEquals(sq("e2"), board.accessibilityFocus());
            assertEquals(sq("e2"), board.selectedSquare);
        });
        awaitExploration(windowId(board), cellBounds(board, sq("e2")), "e2,");
        trace("Rotation kept e2 selection and TalkBack focus");
    }

    private void navigateHistory() {
        main(() -> {
            try {
                activity.ctrl.setFENOrPGN("1. e4 e5 (1... c6 {Caro-Kann draft} 2. Nf3) 2. Nf3 *", true);
                activity.ctrl.gotoMove(2);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        awaitWindow(board);
        String label = "Start of variation, level 1, Move 1, Black, c6, Caro-Kann draft";
        explore(windowId(board), moveBounds(label), label);
        main(() -> assertEquals(Piece.BPAWN, board.pos.getPiece(sq("e5"))));
        rotateActivity();
        Rect bounds = moveBounds(label);
        awaitExploration(windowId(board), bounds, label);
        doubleTapAndWait(windowId(board), bounds, label);
        main(() -> {
            assertEquals(Piece.BPAWN, board.pos.getPiece(sq("c6")));
            assertEquals(Piece.EMPTY, board.pos.getPiece(sq("e5")));
        });
        trace("TalkBack followed annotated c6 through rotation and activated it");
    }

    private Rect moveBounds(String label) {
        AccessibilityNodeInfo root = automation.getRootInActiveWindow();
        assertNotNull(root);
        Rect bounds = findMove(root, label);
        root.recycle();
        assertNotNull("Missing visible move " + label, bounds);
        return bounds;
    }

    private Rect findMove(AccessibilityNodeInfo node, String label) {
        if (label.equals(String.valueOf(node.getContentDescription())) &&
                node.isVisibleToUser() && node.isClickable()) {
            Rect bounds = new Rect();
            node.getBoundsInScreen(bounds);
            return bounds;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            Rect bounds = findMove(child, label);
            child.recycle();
            if (bounds != null) return bounds;
        }
        return null;
    }

    private void checkGameActions() {
        openGameActions();
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        awaitWindow(board);
        DrawerLayout drawers = activity.findViewById(R.id.drawer_layout);
        main(() -> assertFalse(drawers.isDrawerVisible(android.view.Gravity.RIGHT)));
    }

    private void openGameActions() {
        openMenu(R.id.black_clock, Gravity.RIGHT, R.string.board_game_menu, R.string.black);
    }

    private void openMenu(int trigger, int side, int menu, int color) {
        View clock = activity.findViewById(trigger);
        Rect bounds = new Rect();
        main(() -> {
            AccessibilityNodeInfo node = clock.createAccessibilityNodeInfo();
            assertTrue(node.getContentDescription().toString().contains(activity.getString(menu)));
            node.getBoundsInScreen(bounds);
            node.recycle();
        });
        explore(windowId(board), bounds, activity.getString(color));
        activate(bounds, activity.getString(menu));
        DrawerLayout drawers = activity.findViewById(R.id.drawer_layout);
        long deadline = SystemClock.uptimeMillis() + 4000;
        boolean[] open = new boolean[1];
        do {
            main(() -> open[0] = drawers.isDrawerOpen(side));
            if (open[0]) break;
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        assertTrue("Double tap must open " + activity.getString(menu), open[0]);
        trace("Opened " + activity.getString(menu) + " by double tap");
    }

    // The board and both drawers share a window. The drawer can be fully open
    // before TalkBack moves focus away from the clock that opened it.
    private boolean inDrawer(AccessibilityNodeInfo node, AccessibilityNodeInfo drawer) {
        if (drawer == null) return true;  // A separate dialog has its own window.
        AccessibilityNodeInfo parent = node.getParent();
        while (parent != null) {
            boolean match = drawer.equals(parent);
            AccessibilityNodeInfo next = match ? null : parent.getParent();
            parent.recycle();
            if (match) return true;
            parent = next;
        }
        return false;
    }

    private Rect actionBounds(AccessibilityNodeInfo root, AccessibilityNodeInfo drawer,
                              String label, boolean uncheckedChoice, StringBuilder state) {
        AccessibilityNodeInfo focus = automation.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
        try {
            state.append(", focus ").append(focus == null ? "absent" : "in " + focus.getWindowId());
            if (focus == null || focus.getWindowId() != root.getWindowId() || !focus.isVisibleToUser()
                    || !inDrawer(focus, drawer)) {
                state.append(drawer == null ? ", waiting for dialog focus" : ", waiting for drawer focus");
                return null;
            }
        } finally {
            if (focus != null) focus.recycle();
        }

        Rect bounds = null;
        for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(label)) {
            try {
                if (!node.isVisibleToUser() || !node.isEnabled() || !label.contentEquals(node.getText())
                        || !inDrawer(node, drawer)) continue;
                assertNull("Ambiguous visible action " + label, bounds);
                if (uncheckedChoice) {
                    assertTrue(node.isCheckable());
                    assertFalse(node.isChecked());
                }
                bounds = new Rect();
                node.getBoundsInScreen(bounds);
            } finally {
                node.recycle();
            }
        }
        state.append(", target ").append(bounds);
        return bounds;
    }

    private void activateText(int text, int drawerId) {
        String label = activity.getString(text);
        int boardWindow = windowId(board);
        boolean dialog = drawerId == 0;
        AccessibilityNodeInfo[] drawer = new AccessibilityNodeInfo[1];
        if (!dialog)
            main(() -> drawer[0] = activity.findViewById(drawerId).createAccessibilityNodeInfo());
        long start = SystemClock.uptimeMillis();
        int previousWindow = -1;
        Rect previousBounds = null;
        StringBuilder last = new StringBuilder();
        try {
            do {
                AccessibilityNodeInfo root = automation.getRootInActiveWindow();
                int window = root == null ? -1 : root.getWindowId();
                Rect bounds = null;
                last.setLength(0);
                last.append("active window ").append(window).append(", board ").append(boardWindow);
                if (root != null) {
                    try {
                        if (dialog == (window != boardWindow) && activity.getPackageName().equals(root.getPackageName()))
                            bounds = actionBounds(root, drawer[0], label, text == R.string.eco_book, last);
                    } finally {
                        root.recycle();
                    }
                }
                // A transient window or a moving row must start a new pair of observations.
                if (bounds != null && !bounds.isEmpty() && window == previousWindow
                        && bounds.equals(previousBounds)) {
                    trace("Ready " + label + " after " +
                            (SystemClock.uptimeMillis() - start) + " ms, " + last);
                    explore(window, bounds, label);
                    activate(bounds, label);
                    return;
                }
                previousWindow = window;
                previousBounds = bounds;
                SystemClock.sleep(50);
            } while (SystemClock.uptimeMillis() - start < 6000);
            fail("No stable action " + label + ", " + last);
        } finally {
            if (drawer[0] != null) drawer[0].recycle();
        }
    }

    private void activate(Rect bounds, String label) {
        try {
            // Ignore a delayed end from the preceding exploration.
            boolean[] started = {false};
            AccessibilityEvent end = automation.executeAndWaitForEvent(() -> doubleTap(bounds), event -> {
                int type = event.getEventType();
                if (type == AccessibilityEvent.TYPE_TOUCH_INTERACTION_START) started[0] = true;
                return started[0] && type == AccessibilityEvent.TYPE_TOUCH_INTERACTION_END;
            }, 4000);
            end.recycle();
            trace("Touch interaction ended for " + label);
        } catch (TimeoutException e) {
            throw new AssertionError("No complete touch interaction after double tap on " + label, e);
        }
    }

    private void openSelectedMoveEditor() {
        openGameActions();
        awaitWindow(board);
        activateText(R.string.edit_game, R.id.right_drawer);
        AccessibilityNodeInfo root;
        String target = activity.getString(R.string.edit_selected_move, "1... c6");
        long deadline = SystemClock.uptimeMillis() + 6000;
        do {
            root = automation.getRootInActiveWindow();
            if (root != null) {
                boolean opened = root.getWindowId() != windowId(board) &&
                        !root.findAccessibilityNodeInfosByText(target).isEmpty();
                root.recycle();
                if (opened) {
                    trace("TalkBack opened Edit Game for selected 1... c6");
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
                    awaitWindow(board);
                    return;
                }
            }
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("Edit Game did not expose " + target);
    }

    private void editWithTalkBack() {
        EditBoard editor = (EditBoard)instrumentation.startActivitySync(new Intent(activity, EditBoard.class)
                .setAction(TextIO.startPosFEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            TestWindows.awaitFocus(instrumentation, editor);
            ChessBoardEdit start = editor.findViewById(R.id.eb_chessboard);
            awaitWindow(start);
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
            awaitRotatedWindow(view, portrait);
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

    private int windowId(ChessBoard target) {
        int[] id = new int[1];
        main(() -> {
            AccessibilityNodeInfo node = target.createAccessibilityNodeInfo();
            id[0] = node.getWindowId();
            node.recycle();
        });
        return id[0];
    }

    // A newly attached activity may have input focus while TalkBack is still
    // processing a window change. Never send the gesture into the old window.
    private void awaitWindow(ChessBoard target) {
        instrumentation.waitForIdleSync();
        int window = windowId(target);
        long deadline = SystemClock.uptimeMillis() + 10000;
        do {
            AccessibilityNodeInfo root = automation.getRootInActiveWindow();
            if (root != null) {
                boolean active = root.getWindowId() == window
                        && activity.getPackageName().equals(root.getPackageName());
                root.recycle();
                if (active) {
                    try {
                        automation.waitForIdle(400, 5000);
                    } catch (TimeoutException e) {
                        throw new AssertionError("Accessibility window did not settle", e);
                    }
                    return;
                }
            }
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("TalkBack did not reach " + target.getClass().getSimpleName());
    }

    // Focus may survive a rotation in the same window ID even before Android
    // starts the display transition. Observe the new geometry through a quiet
    // interval, restarting it when the window manager reports another change.
    private void awaitRotatedWindow(ChessBoard target, boolean wasPortrait) {
        awaitWindow(target);
        int window = windowId(target);
        long start = SystemClock.uptimeMillis();
        AtomicLong changed = new AtomicLong(start);
        Rect previous = new Rect();
        automation.setOnAccessibilityEventListener(event -> {
            int type = event.getEventType();
            if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
                    type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
                changed.set(SystemClock.uptimeMillis());
        });
        try {
            do {
                AccessibilityNodeInfo root = automation.getRootInActiveWindow();
                Rect bounds = new Rect();
                if (root != null) {
                    if (root.getWindowId() == window && activity.getPackageName().equals(root.getPackageName()))
                        root.getBoundsInScreen(bounds);
                    root.recycle();
                }
                boolean rotated = wasPortrait ? bounds.width() > bounds.height() : bounds.height() > bounds.width();
                if (bounds.isEmpty() || !rotated || !bounds.equals(previous)) {
                    previous.set(bounds);
                    changed.set(SystemClock.uptimeMillis());
                } else if (SystemClock.uptimeMillis() - changed.get() >= 500) {
                    trace("Rotated window " + window + " stable at " + bounds + " after " +
                            (SystemClock.uptimeMillis() - start) + " ms");
                    return;
                }
                SystemClock.sleep(50);
            } while (SystemClock.uptimeMillis() - start < 8000);
            fail("Rotated window " + window + " did not settle, last bounds " + previous);
        } finally {
            automation.setOnAccessibilityEventListener(null);
        }
    }

    // The service can already be enabled and the application window active
    // while TalkBack is still assigning its first focus (often a clock).
    private void awaitInitialFocus(int window) {
        long deadline = SystemClock.uptimeMillis() + 8000;
        do {
            AccessibilityNodeInfo current = automation.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
            if (current != null) {
                boolean ready = current.getWindowId() == window && current.isVisibleToUser()
                        && activity.getPackageName().equals(current.getPackageName());
                current.recycle();
                if (ready) {
                    trace("Initial TalkBack focus in " + window);
                    return;
                }
            }
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("TalkBack did not assign initial focus in window " + window);
    }

    private void awaitExploration(int window, Rect bounds, String label) {
        long deadline = SystemClock.uptimeMillis() + 4000;
        String last = "none";
        do {
            AccessibilityNodeInfo node = automation.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
            if (node != null) {
                Rect actual = new Rect();
                node.getBoundsInScreen(actual);
                String desc = String.valueOf(node.getContentDescription() != null
                        ? node.getContentDescription() : node.getText());
                last = desc + " at " + actual + " in window " + node.getWindowId();
                boolean match = node.getWindowId() == window && bounds.equals(actual) && desc.startsWith(label);
                node.recycle();
                if (match) {
                    android.util.Log.i("BoardGesture", "Focused " + label + " in " + window + " " + bounds);
                    return;
                }
            }
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("Expected TalkBack focus on " + label + " at " + bounds + " in window " + window +
                ", last focus was " + last);
    }

    private Rect cellBounds(ChessBoard target, int id) {
        Rect bounds = new Rect();
        main(() -> {
            AccessibilityNodeInfo node = target.getAccessibilityNodeProvider().createAccessibilityNodeInfo(id);
            node.getBoundsInScreen(bounds);
            assertTrue(node.isVisibleToUser());
            assertTrue(node.isClickable());
            node.recycle();
        });
        return bounds;
    }

    private void explore(int window, Rect bounds, String label) {
        float x = bounds.exactCenterX(), y = bounds.exactCenterY();
        float offset = Math.min(bounds.width(), bounds.height()) / 4f;
        trace("Explore " + label + " in " + window + " " + bounds);
        long down = SystemClock.uptimeMillis();
        // Wait for Android to interpret the held finger as exploration before
        // moving it. A slow service must not see the move as a swipe or tap.
        try {
            AccessibilityEvent gesture = automation.executeAndWaitForEvent(
                    () -> touch(down, MotionEvent.ACTION_DOWN, x - offset, y),
                    event -> event.getEventType() == AccessibilityEvent.TYPE_TOUCH_EXPLORATION_GESTURE_START,
                    4000);
            gesture.recycle();
            android.util.Log.i("BoardGesture", "Exploration started for " + label + " after " +
                    (SystemClock.uptimeMillis() - down) + " ms");
            touch(down, MotionEvent.ACTION_MOVE, x + offset, y);
            SystemClock.sleep(100);
            touch(down, MotionEvent.ACTION_MOVE, x, y);
            awaitExploration(window, bounds, label);
        } catch (TimeoutException e) {
            throw new AssertionError("Touch exploration never started for " + label
                    + " at " + bounds + " in window " + window, e);
        } finally {
            touch(down, MotionEvent.ACTION_UP, x, y);
        }
        SystemClock.sleep(ViewConfiguration.getDoubleTapTimeout() + 50);
        awaitExploration(window, bounds, label);
        trace("Verified focus on " + label + " in " + window + " after exploration");
    }

    private void doubleTap(Rect bounds) {
        float x = bounds.exactCenterX(), y = bounds.exactCenterY();
        // Budget from the first down so binder latency does not get added
        // to every delay. Each event uses its actual dispatch timestamp.
        long first = SystemClock.uptimeMillis();
        touch(first, MotionEvent.ACTION_DOWN, x, y);
        sleepUntil(first + 50);
        long up = SystemClock.uptimeMillis();
        touch(first, MotionEvent.ACTION_UP, x, y);
        sleepUntil(Math.max(up + 50, first + 120));
        long second = SystemClock.uptimeMillis();
        touch(second, MotionEvent.ACTION_DOWN, x, y);
        sleepUntil(second + 50);
        touch(second, MotionEvent.ACTION_UP, x, y);
        android.util.Log.i("BoardGesture", "Tap timing in ms " + (up - first) + " / " +
                (second - up) + " / " + (SystemClock.uptimeMillis() - second));
    }

    private void sleepUntil(long target) {
        long delay = target - SystemClock.uptimeMillis();
        if (delay > 0) SystemClock.sleep(delay);
    }

    private void exploreAndDoubleTap(ChessBoard target, int id, String label) {
        Rect bounds = cellBounds(target, id);
        int window = windowId(target);
        explore(window, bounds, label);
        doubleTapAndWait(window, bounds, label);
    }

    private void doubleTapAndWait(int window, Rect bounds, String label) {
        // Send exactly one double tap. Wait for the virtual target's click event
        // rather than sampling game state at a fixed time after injecting it.
        long start = SystemClock.uptimeMillis();
        try {
            AccessibilityEvent click = automation.executeAndWaitForEvent(() -> doubleTap(bounds),
                    event -> event.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED
                    && event.getWindowId() == window && event.getContentDescription() != null
                    && event.getContentDescription().toString().startsWith(label), 4000);
            click.recycle();
            trace("Clicked " + label + " after " +
                    (SystemClock.uptimeMillis() - start) + " ms from first tap");
        } catch (TimeoutException e) {
            throw new AssertionError("Double tap produced no matching click on " + label +
                    " at " + bounds + " in window " + window, e);
        }
        instrumentation.waitForIdleSync();
        SystemClock.sleep(ViewConfiguration.getDoubleTapTimeout() + 50);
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
