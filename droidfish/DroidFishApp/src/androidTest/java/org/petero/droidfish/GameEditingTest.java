package org.petero.droidfish;

import android.content.res.Configuration;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import org.junit.Test;
import org.petero.droidfish.gamelogic.Game.CommentInfo;
import org.petero.droidfish.gamelogic.GameTree.Node;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.junit.Assert.*;

/** Exercise the actual board, menu, editor and confirmation windows. */
public class GameEditingTest extends BoardTestFixture {
    private void load() {
        load(MoveHistoryTest.GAME);
    }

    private void load(String game) {
        main(() -> {
            try {
                activity.ctrl.setFENOrPGN(game, true);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            activity.ctrl.gotoMove(2);
            assertEquals("1... e5", activity.ctrl.editTarget().move);
        });
        instrumentation.waitForIdleSync();
    }

    private void menu(String target) {
        TestWindows.awaitFocus(instrumentation, activity);
        long time = SystemClock.uptimeMillis();
        for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP})
            instrumentation.sendKeySync(new KeyEvent(time, SystemClock.uptimeMillis(), action,
                    KeyEvent.KEYCODE_E, 0, KeyEvent.META_CTRL_ON));
        selected(target);
    }

    private void selected(String target) {
        TestWindows.retry(() -> onView(withId(R.id.edit_target)).inRoot(isDialog())
                .check(matches(withText(target))));
    }

    private void choose(int string) {
        TestWindows.retry(() -> onView(withText(string)).inRoot(isDialog()).perform(click()));
    }

    private void write(int field, String value) {
        // On some Android versions the text field brings up the on-screen keyboard,
        // which then covers the dialog's buttons: a tap on them would go to the keyboard.
        onView(withId(field)).inRoot(isDialog()).perform(scrollTo(), replaceText(value), closeSoftKeyboard());
    }

    private void finish(int button) {
        TestWindows.hideKeyboard();
        choose(button);
        TestWindows.awaitFocus(instrumentation, activity);
    }

    private static final String E5 = "Selected move · 1... e5";
    private static final String C6 = "Selected move · 1... c6";

    @Test public void invalidAnnotationKeepsDraftAndSaveUpdatesOnlySelectedMove() {
        load();
        menu(E5);
        choose(R.string.edit_comments);
        selected(E5);
        onView(withId(R.id.ed_comments_nag)).check(matches(withText("!")));
        write(R.id.ed_comments_pre, "Before e5");
        write(R.id.ed_comments_nag, "$256");
        write(R.id.ed_comments_post, "After e5");
        choose(R.string.pgn_save);
        onView(withId(R.id.annotation_error)).check(matches(isDisplayed()));
        main(() -> {
            assertEquals(1, activity.ctrl.getComments().nag);
            activity.onConfigurationChanged(new Configuration(activity.getResources().getConfiguration()));
        });
        selected(E5);
        onView(withId(R.id.ed_comments_post)).check(matches(withText("After e5")));
        write(R.id.ed_comments_nag, "$255");
        finish(R.string.pgn_save);
        main(() -> {
            CommentInfo saved = activity.ctrl.getComments();
            assertEquals("Before e5", saved.preComment);
            assertEquals("After e5", saved.postComment);
            assertEquals(255, saved.nag);
            String pgn = activity.ctrl.getPGN();
            assertTrue(pgn, pgn.contains("Before e5") && pgn.contains("After e5") && pgn.contains("$255"));
            activity.ctrl.changeVariation(1);
            assertEquals("Caro-Kann draft", activity.ctrl.getComments().postComment);
            assertEquals(0, activity.ctrl.getComments().nag);
        });
        load(activity.ctrl.getPGN());
        CommentInfo reopened = activity.ctrl.getComments();
        assertEquals(255, reopened.nag);
        assertEquals("Before e5", reopened.preComment);
        assertEquals("After e5", reopened.postComment);
    }

    @Test public void cancelBackAndChangedSelectionDiscardDraft() {
        load();
        String pgn = activity.ctrl.getPGN();
        for (int exit = 0; exit < 3; exit++) {
            menu(E5);
            choose(R.string.edit_comments);
            write(R.id.ed_comments_post, "Discard me");
            if (exit == 0) {
                finish(R.string.cancel);
            } else if (exit == 1) {
                // With the on-screen keyboard open, Back closes the keyboard first.
                TestWindows.hideKeyboard();
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
                TestWindows.awaitFocus(instrumentation, activity);
            } else {
                main(() -> activity.ctrl.changeVariation(1));
                finish(R.string.pgn_save);
                assertEquals("1... c6", activity.ctrl.editTarget().move);
            }
            assertEquals(pgn, activity.ctrl.getPGN());
        }
    }

    @Test public void nestedForkStillNamesTheEarlierBranch() {
        load("1. e4 e5 (1... c6 2. Nf3 (2. d4)) 2. Nf3 (2. d4) *");
        main(() -> {
            activity.ctrl.redoMove();
            assertEquals("1... e5", activity.ctrl.editTarget().branch);
            activity.ctrl.undoMove();
            activity.ctrl.changeVariation(1);
            activity.ctrl.redoMove();
            assertEquals("1... c6", activity.ctrl.editTarget().branch);
        });
        menu("Selected move · 2. Nf3 via 1... c6");
        choose(R.string.delete_line);
        onView(withId(android.R.id.message)).check(matches(withText(
                activity.getString(R.string.delete_line_question, "2. Nf3 via 1... c6"))));
        finish(R.string.cancel);
    }

    @Test public void bothBoardMenusCanReorderTheSameRepeatedMove() {
        load();
        main(() -> {
            activity.ctrl.changeVariation(1);
            activity.ctrl.redoMove();
        });
        Node selected = activity.ctrl.editTarget().node;
        for (int clock : new int[]{R.id.black_clock, R.id.white_clock}) {
            onView(withId(clock)).perform(click());
            TestWindows.retry(() -> onView(allOf(withText(R.string.edit_game), isDisplayed())).perform(click()));
            selected("Selected move · 2. Nf3 via 1... c6");
            boolean promote = clock == R.id.black_clock;
            finish(promote ? R.string.move_var_up : R.string.move_var_down);
            assertSame(selected, activity.ctrl.editTarget().node);
            assertEquals(promote ? 0 : 1, selected.getParent().getChildNo());
            String pgn = activity.ctrl.getPGN();
            assertEquals(pgn, promote, pgn.indexOf("c6") < pgn.indexOf("e5"));
        }
    }

    @Test public void deleteRequiresCurrentTargetAndPreservesOtherLines() {
        load();
        String pgn = activity.ctrl.getPGN();
        menu(E5);
        choose(R.string.delete_line);
        onView(withId(android.R.id.message)).check(matches(withText(
                activity.getString(R.string.delete_line_question, "1... e5"))));
        finish(R.string.cancel);
        assertEquals(pgn, activity.ctrl.getPGN());
        menu(E5);
        choose(R.string.delete_line);
        main(() -> activity.ctrl.changeVariation(1));
        finish(R.string.delete);
        assertEquals(pgn, activity.ctrl.getPGN());
        menu(C6);
        choose(R.string.delete_line);
        finish(R.string.delete);
        assertEquals("1. e4", activity.ctrl.editTarget().move);
        String kept = activity.ctrl.getPGN();
        assertFalse(kept, kept.contains(" c6") || kept.contains("Caro-Kann draft"));
        assertTrue(kept, kept.contains("Open game") && kept.contains("Nc6"));
        load("[Event \"Two starts\"]\n[White \"Ada\"]\n\n1. e4 (1. d4 d5) e5 *");
        main(() -> activity.ctrl.gotoMove(0));
        String both = activity.ctrl.getPGN();
        assertTrue(both, both.contains("e4") && both.contains("d4"));
        menu("Starting position");
        choose(R.string.delete_all_moves);
        onView(withId(android.R.id.message)).inRoot(isDialog()).check(matches(withText(R.string.delete_all_question)));
        finish(R.string.cancel);
        assertEquals(both, activity.ctrl.getPGN());
        menu("Starting position");
        choose(R.string.delete_all_moves);
        finish(R.string.delete);
        assertNull(activity.ctrl.editTarget().node.getFirstChild());
        String cleared = activity.ctrl.getPGN();
        assertTrue(cleared, cleared.contains("[Event \"Two starts\"]") && cleared.contains("[White \"Ada\"]"));
        assertFalse(cleared, cleared.contains("e4") || cleared.contains("d4"));
    }

    @Test public void keyboardHeightChangesKeepAFieldAndBothActionsReachable() {
        main(() -> {
            View editor = View.inflate(activity, R.layout.edit_comments, null);
            float density = activity.getResources().getDisplayMetrics().density;
            int width = Math.round(384 * density);
            for (int dp : new int[]{440, 69, 370, 69}) {
                int height = Math.round(dp * density);
                editor.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST));
                editor.layout(0, 0, width, editor.getMeasuredHeight());
                View actions = editor.findViewById(R.id.comment_actions);
                View scroll = ((android.view.ViewGroup) editor).getChildAt(0);
                assertTrue(scroll.getHeight() >= Math.round(48 * density));
                assertTrue(actions.getRight() <= width && actions.getBottom() <= height);
                assertTrue(actions.getLeft() >= scroll.getRight() || actions.getTop() >= scroll.getBottom());
                assertEquals(dp == 69, actions.getLeft() >= scroll.getRight());
                for (int id : new int[]{R.id.comment_cancel, R.id.comment_save}) {
                    View button = editor.findViewById(id);
                    assertTrue(button.getWidth() >= Math.round(48 * density));
                    assertTrue(button.getHeight() >= Math.round(48 * density));
                    assertTrue(button.getRight() <= actions.getWidth());
                }
            }
        });
    }

    @Test public void startingPositionHasOneGameCommentAndNoMoveAnnotation() {
        load();
        main(() -> activity.ctrl.gotoMove(0));
        menu("Starting position");
        choose(R.string.edit_comments);
        onView(withId(R.id.move_comment_fields)).check((v, e) -> assertFalse(v.isShown()));
        write(R.id.ed_comments_post, "Opening notes");
        finish(R.string.pgn_save);
        String pgn = activity.ctrl.getPGN();
        assertTrue(pgn, pgn.indexOf("Opening notes") >= 0 && pgn.indexOf("Opening notes") < pgn.indexOf("e4"));
    }

    private static AccessibilityNodeInfo findMove(AccessibilityNodeInfo node) {
        if (node == null) return null;
        if (String.valueOf(node.getContentDescription()).contains("Black, c6,")) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = findMove(node.getChild(i));
            if (child != null) return child;
        }
        return null;
    }

    @Test public void shortcutEditsSelectionWhileKeyboardBrowsesAnotherLine() {
        load();
        main(() -> activity.findViewById(R.id.moveList).requestFocusFromTouch());
        for (int key : new int[]{KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_DPAD_RIGHT,
                                 KeyEvent.KEYCODE_DPAD_RIGHT})
            instrumentation.sendKeyDownUpSync(key);
        instrumentation.waitForIdleSync();
        main(() -> {
            AccessibilityNodeInfo cursor = activity.findViewById(R.id.moveList)
                    .getAccessibilityNodeProvider().findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            assertNotNull(cursor);
            assertTrue(cursor.getContentDescription().toString().contains("Black, c6,"));
            assertFalse(cursor.isSelected());
            cursor.recycle();
        });
        menu(E5);
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        TestWindows.awaitFocus(instrumentation, activity);
        assertEquals("1... e5", activity.ctrl.editTarget().move);
        main(() -> assertTrue(activity.findViewById(R.id.moveList).hasFocus()));
    }

    @Test public void accessibilityHoldOnAnotherMoveNamesBoardSelection() {
        load();
        // A screen reader's copy of a move is no longer valid once the move list has
        // been drawn again, which a slow device does shortly after loading a game
        // (seen once on Android 5 on a busy machine). Then it is read again.
        boolean held = false;
        for (int attempt = 1; !held; attempt++) {
            AccessibilityNodeInfo other = findMove(automation.getRootInActiveWindow());
            assertNotNull(other);
            assertFalse(other.isSelected());
            boolean labeled = false;
            for (AccessibilityNodeInfo.AccessibilityAction action : other.getActionList())
                if (action.getId() == AccessibilityNodeInfo.ACTION_LONG_CLICK)
                    labeled = activity.getString(R.string.edit_selected).contentEquals(action.getLabel());
            assertTrue(labeled);
            held = other.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK);
            if (!held) {
                assertTrue("The move did not take the hold", attempt < 5);
                SystemClock.sleep(300);
            }
        }
        selected(E5);
        choose(R.string.edit_comments);
        onView(withId(R.id.ed_comments_post)).check(matches(withText("Open game")));
        finish(R.string.cancel);
        assertEquals("1... e5", activity.ctrl.editTarget().move);
    }
}
