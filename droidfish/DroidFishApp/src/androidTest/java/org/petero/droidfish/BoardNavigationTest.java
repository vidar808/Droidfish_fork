package org.petero.droidfish;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.drawerlayout.widget.DrawerLayout;

import org.junit.Test;
import org.petero.droidfish.activities.EditBoard;
import org.petero.droidfish.activities.util.ChessBoardEdit;
import org.petero.droidfish.gamelogic.Piece;
import org.petero.droidfish.gamelogic.TextIO;
import org.petero.droidfish.view.AccessibleChessBoard;

import static org.junit.Assert.*;

/** Exercise real window navigation, including leaving a grid and coming back. */
public class BoardNavigationTest extends BoardTestFixture {
    private interface Condition { boolean ready(); }

    private void await(String reason, Condition condition) {
        long deadline = SystemClock.uptimeMillis() + 6000;
        boolean[] ready = new boolean[1];
        do {
            main(() -> ready[0] = condition.ready());
            if (ready[0]) return;
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        fail(reason);
    }

    private void key(int code) {
        instrumentation.sendKeyDownUpSync(code);
        instrumentation.waitForIdleSync();
    }

    private void reverseTab() {
        long t = SystemClock.uptimeMillis();
        for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP})
            instrumentation.sendKeySync(new KeyEvent(t, SystemClock.uptimeMillis(),
                    action, KeyEvent.KEYCODE_TAB, 0, KeyEvent.META_SHIFT_ON));
        instrumentation.waitForIdleSync();
    }

    private void focus(AccessibleChessBoard grid, int cell) {
        instrumentation.setInTouchMode(false);
        main(() -> {
            assertTrue(grid.requestFocus());
            grid.getAccessibilityNodeProvider().performAction(cell, AccessibilityNodeInfo.ACTION_FOCUS, null);
            assertEquals(cell, grid.keyboardFocus());
        });
    }

    @Test public void tabExitsAndReturnsToTheSameSquare() {
        focus(board, sq("e2"));
        key(KeyEvent.KEYCODE_SPACE);
        key(KeyEvent.KEYCODE_TAB);
        main(() -> assertFalse(board.hasFocus()));
        reverseTab();
        await("Back to the board", () -> board.hasFocus());
        main(() -> {
            assertFalse(((DrawerLayout)activity.findViewById(R.id.drawer_layout)).isDrawerVisible(Gravity.LEFT));
            assertEquals(sq("e2"), board.keyboardFocus());
            assertEquals(sq("e2"), board.selectedSquare);
        });
    }

    @Test public void selectionAndKeyboardMoveSurviveRebuildOnBothFlips() {
        for (boolean flipped : new boolean[]{false, true}) {
            main(() -> reset(flipped));
            focus(board, sq("e2"));
            key(KeyEvent.KEYCODE_SPACE);
            main(() -> {
                ChessBoardPlay old = board;
                activity.onConfigurationChanged(new Configuration(activity.getResources().getConfiguration()));
                board = activity.findViewById(R.id.chessboard);
                assertNotSame(old, board);
            });
            await("Restore selected pawn focus", () -> board.keyboardFocus() == sq("e2"));
            main(() -> assertEquals(sq("e2"), board.selectedSquare));
            int up = flipped ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP;
            key(up);
            key(up);
            key(KeyEvent.KEYCODE_ENTER);
            main(() -> assertEquals(Piece.WPAWN, board.pos.getPiece(sq("e4"))));
        }
    }

    @Test public void hardwareMenuStillOpensAndClosesWithoutMoving() {
        focus(board, sq("e2"));
        DrawerLayout drawers = activity.findViewById(R.id.drawer_layout);
        key(KeyEvent.KEYCODE_MENU);
        await("Open menu", () -> drawers.isDrawerOpen(Gravity.LEFT));
        key(KeyEvent.KEYCODE_BACK);
        await("Close menu", () -> !drawers.isDrawerVisible(Gravity.LEFT) && board.hasFocus());
        main(() -> {
            assertEquals(sq("e2"), board.keyboardFocus());
            assertEquals(Piece.WPAWN, board.pos.getPiece(sq("e2")));
        });
    }

    private void checkDrawer(Activity screen, int triggerId, int side, int title) {
        instrumentation.setInTouchMode(false);
        DrawerLayout drawer = screen.findViewById(R.id.drawer_layout);
        View trigger = screen.findViewById(triggerId);
        View list = screen.findViewById(side == Gravity.LEFT ? R.id.left_drawer : R.id.right_drawer);
        main(() -> {
            AccessibilityNodeInfo node = trigger.createAccessibilityNodeInfo();
            assertTrue(node.isClickable());
            assertTrue(node.getContentDescription().toString().contains(screen.getString(title)));
            assertFalse(node.isSelected());
            node.recycle();
            assertTrue(trigger.requestFocus());
        });
        key(KeyEvent.KEYCODE_ENTER);
        await("Drawer should own keyboard focus", () -> drawer.isDrawerOpen(side) && list.hasFocus());
        key(KeyEvent.KEYCODE_BACK);
        await("Back should return to menu trigger", () ->
                !drawer.isDrawerVisible(side) && trigger.hasFocus() && screen.hasWindowFocus());
    }

    @Test public void bothClockMenusAcceptKeyboardAndReturnFocus() {
        checkDrawer(activity, R.id.white_clock, Gravity.LEFT, R.string.board_main_menu);
        checkDrawer(activity, R.id.black_clock, Gravity.RIGHT, R.string.board_game_menu);
    }

    @Test public void editorPaletteAndMenuReturnToTheirStartingControls() {
        EditBoard editor = (EditBoard)instrumentation.startActivitySync(new Intent(activity, EditBoard.class)
                .setAction(TextIO.startPosFEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            TestWindows.awaitFocus(instrumentation, editor);
            ChessBoardEdit edit = editor.findViewById(R.id.eb_chessboard);
            int tool = 64 + Piece.WKNIGHT;
            focus(edit, tool);
            key(KeyEvent.KEYCODE_SPACE);
            key(KeyEvent.KEYCODE_TAB);
            main(() -> assertFalse(edit.hasFocus()));
            reverseTab();
            await("Back to the palette", () -> edit.hasFocus());
            main(() -> {
                assertEquals(tool, edit.keyboardFocus());
                assertEquals(-2 - Piece.WKNIGHT, edit.selectedSquare);
            });
            View row = (View)editor.findViewById(R.id.title_text_summary).getParent();
            checkDrawer(editor, row.getId(), Gravity.LEFT, R.string.board_editor_menu);
            main(() -> assertFalse(editor.isFinishing()));
        } finally {
            TestWindows.finishAndWait(instrumentation, editor);
        }
    }

    @Test public void quickPlayAndModeCancelReturnToKeyboardTrigger() {
        instrumentation.setInTouchMode(false);
        for (int id : new int[]{R.id.quickPlayButton, R.id.modeButton}) {
            View trigger = activity.findViewById(id);
            main(() -> assertTrue(trigger.requestFocus()));
            key(KeyEvent.KEYCODE_ENTER);
            await("Dialog should open", () -> !activity.hasWindowFocus());
            key(KeyEvent.KEYCODE_BACK);
            TestWindows.awaitFocus(instrumentation, activity);
            main(() -> {
                assertTrue(trigger.hasFocus());
                assertEquals(Piece.WPAWN, board.pos.getPiece(sq("e2")));
                assertEquals(Piece.EMPTY, board.pos.getPiece(sq("e4")));
            });
        }
    }

    @Test public void rebuildDoesNotMoveControlFocusBackToBoard() {
        instrumentation.setInTouchMode(false);
        main(() -> {
            assertTrue(activity.findViewById(R.id.quickPlayButton).requestFocus());
            activity.onConfigurationChanged(new Configuration(activity.getResources().getConfiguration()));
        });
        await("Restore Quick Play focus", () -> activity.findViewById(R.id.quickPlayButton).hasFocus());
    }
}
