package org.petero.droidfish;

import android.app.Instrumentation;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.petero.droidfish.activities.EditBoard;
import org.petero.droidfish.activities.util.ChessBoardEdit;
import org.petero.droidfish.gamelogic.Piece;
import org.petero.droidfish.gamelogic.TextIO;

import static androidx.test.espresso.Espresso.onData;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.hasToString;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class EditorAccessibilityTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private EditBoard activity;
    private ChessBoardEdit board;

    @Before public void openEditor() {
        activity = (EditBoard)instrumentation.startActivitySync(
                new Intent(instrumentation.getTargetContext(), EditBoard.class)
                        .setAction(TextIO.startPosFEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        TestWindows.awaitFocus(instrumentation, activity);
        board = activity.findViewById(R.id.eb_chessboard);
    }

    @After public void closeEditor() {
        TestWindows.finishAndWait(instrumentation, activity);
    }

    private void click(int id) {
        assertTrue(board.getAccessibilityNodeProvider().performAction(id, AccessibilityNodeInfo.ACTION_CLICK, null));
    }

    private int at(int x, int y) {
        MotionEvent event = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, x, y, 0);
        try { return board.eventToSquare(event); }
        finally { event.recycle(); }
    }

    @Test public void counterLabelsIdentifyFieldsAndCancelLeavesPositionIntact() {
        TestWindows.awaitFocus(instrumentation, activity);
        int half = board.pos.halfMoveClock;
        int full = board.pos.fullMoveCounter;
        instrumentation.runOnMainSync(() -> {
            View titleRow = (View)activity.findViewById(R.id.title_text_summary).getParent();
            assertTrue(titleRow.performClick());
        });
        // The drawer is there but hidden until it starts to slide in
        TestWindows.retry(() -> onData(hasToString(activity.getString(R.string.move_counters)))
                .inAdapterView(withId(R.id.left_drawer)).perform(androidx.test.espresso.action.ViewActions.click()));
        onView(withText(R.string.halfmove)).check((v, e) -> assertEquals(R.id.ed_cnt_halfmove, v.getLabelFor()));
        onView(withText(R.string.fullmove)).check((v, e) -> assertEquals(R.id.ed_cnt_fullmove, v.getLabelFor()));
        onView(withId(R.id.ed_cnt_halfmove)).perform(replaceText("12"));
        onView(withId(R.id.ed_cnt_fullmove)).perform(replaceText("28"));
        onView(withId(android.R.id.button2)).perform(androidx.test.espresso.action.ViewActions.click());
        TestWindows.awaitFocus(instrumentation, activity);
        instrumentation.runOnMainSync(() -> {
            assertEquals(half, board.pos.halfMoveClock);
            assertEquals(full, board.pos.fullMoveCounter);
        });
    }

    @Test public void editorActionsHaveRoomForTheirLabels() {
        instrumentation.runOnMainSync(() -> {
            Rect visible = new Rect();
            for (int id : new int[]{R.id.eb_cancel, R.id.eb_ok}) {
                TextView button = activity.findViewById(id);
                assertTrue(button.getGlobalVisibleRect(visible));
                assertEquals(button.getHeight(), visible.height());
                int space = visible.height() - button.getCompoundPaddingTop() - button.getCompoundPaddingBottom();
                assertTrue(button.getText().toString(), space >= button.getLayout().getHeight());
            }
            assertTrue(board.getHeight() > 0);
        });
    }

    @Test public void allCellsMatchTouchTargetsAfterResizeAndFlip() {
        instrumentation.runOnMainSync(() -> {
            AccessibilityNodeProvider provider = board.getAccessibilityNodeProvider();
            for (boolean flipped : new boolean[]{false, true}) {
                board.setFlipped(flipped);
                board.layout(0, 0, flipped ? 640 : 480, 800);
                AccessibilityNodeInfo host = provider.createAccessibilityNodeInfo(-1);
                assertEquals(64 + Piece.nPieceTypes, host.getChildCount());
                host.recycle();
                Rect bounds = new Rect();
                for (int id = 0; id < 64 + Piece.nPieceTypes; id++) {
                    AccessibilityNodeInfo node = provider.createAccessibilityNodeInfo(id);
                    assertTrue(node.isClickable() && node.isEnabled());
                    assertFalse(node.getContentDescription().toString().isEmpty());
                    node.getBoundsInParent(bounds);
                    assertTrue(!bounds.isEmpty() && new Rect(0, 0, board.getWidth(), board.getHeight()).contains(bounds));
                    int expected = id < 64 ? id : -2 - (id - 64);
                    assertEquals(expected, at(bounds.left, bounds.top));
                    assertEquals(expected, at(bounds.right - 1, bounds.bottom - 1));
                    node.recycle();
                }
                assertEquals(-1, at(-1, -1));
            }
        });
    }

    @Test public void paletteEditsUseExistingRulesAndRefreshErrors() {
        instrumentation.runOnMainSync(() -> {
            int e4 = TextIO.getSquare("e4"), e1 = TextIO.getSquare("e1");
            click(64 + Piece.WKNIGHT);
            AccessibilityNodeInfo knight = board.getAccessibilityNodeProvider().createAccessibilityNodeInfo(64 + Piece.WKNIGHT);
            assertTrue(knight.isSelected());
            knight.recycle();
            click(e4);
            assertEquals(Piece.WKNIGHT, board.pos.getPiece(e4));
            click(e4);
            assertEquals(Piece.BKNIGHT, board.pos.getPiece(e4));
            click(e4);
            assertEquals(Piece.EMPTY, board.pos.getPiece(e4));
            click(64);
            click(e1);
            assertEquals(Piece.EMPTY, board.pos.getPiece(e1));
            TextView status = activity.findViewById(R.id.eb_status);
            assertFalse(status.getText().toString().isEmpty());
            click(64 + Piece.WKING);
            click(e1);
            assertEquals("", status.getText().toString());
            assertFalse(board.getAccessibilityNodeProvider().performAction(77, AccessibilityNodeInfo.ACTION_CLICK, null));
        });
    }

    @Test public void keyboardMovesFollowScreenAndRetainSelectionOnRebuild() {
        instrumentation.setInTouchMode(false);
        int e2 = TextIO.getSquare("e2"), e4 = TextIO.getSquare("e4");
        for (boolean flipped : new boolean[]{false, true}) {
            instrumentation.runOnMainSync(() -> {
                try { board.setPosition(TextIO.readFEN(TextIO.startPosFEN)); }
                catch (Exception e) { throw new AssertionError(e); }
                board.setFlipped(flipped);
                assertTrue(board.requestFocus());
                board.getAccessibilityNodeProvider().performAction(e2, AccessibilityNodeInfo.ACTION_FOCUS, null);
            });
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_SPACE);
            instrumentation.runOnMainSync(() -> assertEquals(e2, board.selectedSquare));
            int key = flipped ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP;
            instrumentation.sendKeyDownUpSync(key);
            instrumentation.sendKeyDownUpSync(key);
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER);
            instrumentation.runOnMainSync(() -> assertEquals(Piece.WPAWN, board.pos.getPiece(e4)));
        }
        int tool = 64 + Piece.BROOK;
        instrumentation.runOnMainSync(() ->
                board.getAccessibilityNodeProvider().performAction(tool, AccessibilityNodeInfo.ACTION_FOCUS, null));
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        instrumentation.runOnMainSync(() -> {
            activity.onConfigurationChanged(new Configuration(activity.getResources().getConfiguration()));
            board = activity.findViewById(R.id.eb_chessboard);
        });
        instrumentation.waitForIdleSync();
        instrumentation.runOnMainSync(() -> {
            assertEquals(tool, board.keyboardFocus());
            assertEquals(-2 - Piece.BROOK, board.selectedSquare);
            assertEquals(Piece.WPAWN, board.pos.getPiece(e4));
        });
    }
}
