package org.petero.droidfish;

import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;

import org.junit.Test;
import org.petero.droidfish.gamelogic.GameTree;
import org.petero.droidfish.gamelogic.Piece;
import org.petero.droidfish.gamelogic.TextIO;
import org.petero.droidfish.view.MoveListView;

import static org.junit.Assert.*;

/** Exercise navigation in the board's actual, scrollable notation view. */
public class MoveHistoryTest extends BoardTestFixture {
    static final String GAME = "1. e4 e5 $1 {Open game} (1... c6 {Caro-Kann draft} 2. Nf3) 2. Nf3 Nc6 *";

    private MoveListView history() {
        return activity.findViewById(R.id.moveList);
    }

    private void load(String game) {
        main(() -> {
            try {
                activity.ctrl.setFENOrPGN(game, true);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        instrumentation.waitForIdleSync();
    }

    private void enter() {
        // Enter through the window so the first Tab also leaves touch mode.
        boolean[] focused = new boolean[1];
        for (int i = 0; i < 18; i++) {
            main(() -> focused[0] = history().hasFocus());
            if (focused[0]) return;
            key(KeyEvent.KEYCODE_TAB);
        }
        fail("Tab did not reach the move list");
    }

    private void key(int code) {
        instrumentation.sendKeyDownUpSync(code);
        instrumentation.waitForIdleSync();
    }

    private void checkFocus(String label, boolean selected) {
        main(() -> {
            AccessibilityNodeInfo info = history().getAccessibilityNodeProvider()
                    .findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            assertNotNull("Keyboard did not enter history", info);
            String actual = info.getContentDescription().toString();
            assertTrue(actual, actual.contains(label));
            assertEquals(actual, selected, info.isSelected());
            assertTrue(info.isClickable());
            assertTrue(info.isVisibleToUser());
            Rect bounds = new Rect();
            info.getBoundsInScreen(bounds);
            assertFalse(bounds.isEmpty());
            int[] top = new int[2], bottom = new int[2];
            activity.findViewById(R.id.scrollView).getLocationOnScreen(top);
            activity.findViewById(R.id.scrollViewBot).getLocationOnScreen(bottom);
            assertTrue(bounds + " in " + top[1] + ".." + bottom[1],
                    bounds.top >= top[1] && bounds.bottom <= bottom[1]);
            info.recycle();
        });
    }

    @Test public void browseAndActivateRepeatedMovesInDifferentBranches() {
        load(GAME);
        enter();
        checkFocus("White, e4", false);
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        checkFocus("Black, e5, Good move, Open game", false);
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        checkFocus("Start of variation, level 1, Move 1, Black, c6, Caro-Kann draft", false);
        key(KeyEvent.KEYCODE_DPAD_DOWN);
        checkFocus("Variation, level 1, Move 2, White, Nf3, End of variation", false);
        main(() -> assertEquals(TextIO.startPosFEN, activity.ctrl.getFEN()));
        key(KeyEvent.KEYCODE_ENTER);
        checkFocus("End of variation", true);
        main(() -> {
            assertEquals(Piece.BPAWN, board.pos.getPiece(sq("c6")));
            assertEquals(Piece.WKNIGHT, board.pos.getPiece(sq("f3")));
        });
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        checkFocus("Move 2, White, Nf3", false);
        key(KeyEvent.KEYCODE_SPACE);
        main(() -> {
            assertEquals(Piece.BPAWN, board.pos.getPiece(sq("e5")));
            assertEquals(Piece.EMPTY, board.pos.getPiece(sq("c6")));
            assertEquals(Piece.WKNIGHT, board.pos.getPiece(sq("f3")));
        });
        key(KeyEvent.KEYCODE_DPAD_LEFT);
        key(KeyEvent.KEYCODE_DPAD_UP);
        key(KeyEvent.KEYCODE_DPAD_CENTER);
        checkFocus("Caro-Kann draft", true);
    }

    @Test public void tabReturnsAndRebuildKeepsUnplayedCursor() {
        load(GAME);
        enter();
        checkFocus("White, e4", false);
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        checkFocus("Move 1, Black, c6, Caro-Kann draft", false);
        key(KeyEvent.KEYCODE_TAB);
        main(() -> {
            assertFalse(history().hasFocus());
            // A metadata update rebuilds the notation while another control owns focus.
            java.util.Map<String,String> headers = new java.util.HashMap<>();
            activity.ctrl.getHeaders(headers);
            headers.put("Event", "Practice");
            activity.ctrl.setHeaders(headers);
            assertFalse(history().hasFocus());
        });
        instrumentation.waitForIdleSync();
        long time = SystemClock.uptimeMillis();
        for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP})
            instrumentation.sendKeySync(new KeyEvent(time, SystemClock.uptimeMillis(), action,
                    KeyEvent.KEYCODE_TAB, 0, KeyEvent.META_SHIFT_ON));
        instrumentation.waitForIdleSync();
        checkFocus("Caro-Kann draft", false);
        main(() -> {
            MoveListView old = history();
            activity.onConfigurationChanged(new Configuration(activity.getResources().getConfiguration()));
            assertNotSame(old, history());
            board = activity.findViewById(R.id.chessboard);
        });
        instrumentation.waitForIdleSync();
        checkFocus("Caro-Kann draft", false);
        main(() -> assertEquals(TextIO.startPosFEN, activity.ctrl.getFEN()));
        key(KeyEvent.KEYCODE_ENTER);
        main(() -> assertEquals(Piece.BPAWN, board.pos.getPiece(sq("c6"))));
    }

    @Test public void longScoreStaysAboveAnalysisAndEmptyGameHasNoTargets() {
        StringBuilder game = new StringBuilder();
        for (int i = 1; i < 100; i += 2)
            game.append(i).append(". Nf3 Nf6 ").append(i+1).append(". Ng1 Ng8 ");
        load(game.append('*').toString());
        enter();
        key(KeyEvent.KEYCODE_MOVE_END);
        checkFocus("Move 100, Black, Ng8", false);
        key(KeyEvent.KEYCODE_MOVE_HOME);
        checkFocus("Move 1, White, Nf3", false);
        load(TextIO.startPosFEN);
        main(() -> {
            assertFalse(history().isFocusable());
            AccessibilityNodeProvider provider = history().getAccessibilityNodeProvider();
            AccessibilityNodeInfo root = provider.createAccessibilityNodeInfo(View.NO_ID);
            assertEquals(0, root.getChildCount());
            root.recycle();
        });
    }

    @Test public void blackStartAndNestedRepliesHaveTheirOwnMoveNumbers() {
        load("[SetUp \"1\"]\n[FEN \"rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 17\"]\n\n" +
                "17... e5 (17... c6 18. d4 (18. Nf3 d5) 18... d5) 18. Nf3 *");
        enter();
        checkFocus("Move 17, Black, e5", false);
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        checkFocus("Start of variation, level 1, Move 17, Black, c6", false);
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        checkFocus("Start of variation, level 2, Move 18, White, Nf3", false);
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        checkFocus("Variation, level 2, Move 18, Black, d5, End of variation", false);
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        checkFocus("Variation, level 1, Move 18, Black, d5, End of variation", false);
        key(KeyEvent.KEYCODE_DPAD_RIGHT);
        checkFocus("Move 18, White, Nf3", false);
    }

    @Test public void wrappedMoveOnlyRespondsOnItsGlyphs() {
        load("1. Nf3 *");
        enter();
        main(() -> {
            MoveListView view = history();
            view.setTypeface(null, 20);
            // Force two monospaced characters per line. The second line
            // contains just the 3. Its remaining blank space is not a move.
            int width = Math.round(29 * view.getResources().getDisplayMetrics().scaledDensity);
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                         View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            view.layout(0, 0, width, view.getMeasuredHeight());
            Rect rect = new Rect();
            view.getFocusedRect(rect);
            assertTrue(rect.toString(), rect.height() > view.getLineHeight());
            int y = rect.bottom - view.getLineHeight() / 2;
            tapLocal(view, rect.left + 3 * rect.width() / 4, y);
            assertEquals(TextIO.startPosFEN, activity.ctrl.getFEN());
            tapLocal(view, rect.left + rect.width() / 4, y);
            assertEquals(Piece.WKNIGHT, board.pos.getPiece(sq("f3")));
        });
    }

    private static void tapLocal(View view, int x, int y) {
        long time = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(time, time, action, x, y, 0);
            view.onTouchEvent(event);
            event.recycle();
        }
    }

    @Test public void onlyRenderedMovesAreActionableAndOldActionsExpire() {
        main(() -> {
            PGNOptions options = new PGNOptions();
            options.imp.comments = options.imp.variations = options.imp.nag = true;
            options.view.headers = true;
            GameTree tree = new GameTree(null);
            try {
                assertTrue(tree.readPGN(GAME, options));
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            PgnScreenText text = new PgnScreenText(activity, options);
            tree.pgnTreeWalker(options, text);
            assertEquals(4, text.moves().size());
            assertFalse(text.getText().toString().contains("Open game"));
            assertEquals("Move 1, Black, e5", text.moves().get(1).description());
            history().setMoves(text.getText(), text.moves(), -1, false);
            int stale = text.moves().get(1).id;
            text.clear();
            options.exp.comments = options.exp.variations = options.exp.nag = true;
            tree.pgnTreeWalker(options, text);
            assertEquals(6, text.moves().size());
            assertTrue(text.moves().get(2).description().contains("Caro-Kann draft"));
            history().setMoves(text.getText(), text.moves(), -1, false);
            assertFalse(history().getAccessibilityNodeProvider().performAction(
                    stale, AccessibilityNodeInfo.ACTION_CLICK, null));
        });
    }
}
