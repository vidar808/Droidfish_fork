package org.petero.droidfish;

import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import org.junit.Test;
import org.petero.droidfish.gamelogic.Game.GameState;
import org.petero.droidfish.gamelogic.GameTree.Node;

import java.util.Map;
import java.util.TreeMap;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.RootMatchers.isPlatformPopup;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.*;

/** Exercise the actual Edit Headers dialog independently of the displayed position. */
public class HeaderEditingTest extends BoardTestFixture {
    private static final String MATE = "1. f3 e5 2. g4 (2. e4 {Alternative}) Qh4# 0-1";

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

    private void open() {
        TestWindows.awaitFocus(instrumentation, activity);
        long time = SystemClock.uptimeMillis();
        for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP})
            instrumentation.sendKeySync(new KeyEvent(time, SystemClock.uptimeMillis(), action,
                    KeyEvent.KEYCODE_E, 0, KeyEvent.META_CTRL_ON));
        TestWindows.retry(() -> onView(withText(R.string.edit_headers)).inRoot(isDialog()).perform(click()));
        TestWindows.retry(() -> onView(withId(R.id.header_heading)).inRoot(isDialog()).check(matches(isDisplayed())));
    }

    private void finish(int button) {
        // While the on-screen keyboard slides in, the buttons move and a tap can miss them.
        TestWindows.hideKeyboard();
        onView(withId(button)).inRoot(isDialog()).perform(click());
        TestWindows.awaitFocus(instrumentation, activity);
    }

    private void edit(int id, String text) {
        onView(withId(id)).inRoot(isDialog()).perform(scrollTo(), replaceText(text));
    }

    /** Choose a result in the list. While the dialog is still settling, the tap that
     *  opens the list can miss (seen on Android 8), and a tap on a row can land
     *  beside it while the list is still opening (seen on Android 5): then the
     *  list is opened again, until the dialog shows the result. */
    private void pick(int label) {
        for (int attempt = 1; ; attempt++) {
            onView(withId(R.id.ed_game_result)).inRoot(isDialog()).perform(scrollTo(), click());
            try {
                TestWindows.retry(() -> onView(withText(label)).inRoot(isPlatformPopup()).perform(click()));
                onView(withText(label)).inRoot(isDialog()).check(matches(isDisplayed()));
                return;
            } catch (androidx.test.espresso.NoMatchingRootException
                     | androidx.test.espresso.NoMatchingViewException e) {
                if (attempt == 4)
                    throw e;
            }
        }
    }

    private void fixed(int score, int reason) {
        onView(withId(R.id.ed_game_result)).inRoot(isDialog()).check(matches(not(isDisplayed())));
        onView(withId(R.id.header_score)).inRoot(isDialog()).check(matches(isDisplayed())).check(matches(withText(score)));
        onView(withId(R.id.header_reason)).inRoot(isDialog()).check(matches(isDisplayed())).check(matches(withText(reason)));
        onView(withId(R.id.header_fixed)).inRoot(isDialog()).check(matches(isDisplayed())).check((view, error) -> {
            if (error != null) throw error;
            String spoken = view.getContentDescription().toString();
            assertTrue(spoken.contains(activity.getString(score)));
            assertTrue(spoken.contains(activity.getString(reason)));
            assertFalse(view.isClickable());
        });
    }

    @Test public void checkmateLocksOnlyTheScoreAtStartAndOnAnotherLine() {
        load(MATE);
        assertNull(activity.ctrl.editTarget().node.getParent());
        open();
        fixed(R.string.header_black_wins, R.string.header_checkmate);
        edit(R.id.ed_header_white, "Ada");
        finish(R.id.header_save);
        main(() -> {
            activity.ctrl.gotoMove(2);
            activity.ctrl.redoMove();
            activity.ctrl.changeVariation(1);
        });
        Node selected = activity.ctrl.editTarget().node;
        assertEquals("Alternative", activity.ctrl.getComments().postComment);
        open();
        fixed(R.string.header_black_wins, R.string.header_checkmate);
        onView(withId(R.id.ed_header_white)).check(matches(withText("Ada")));
        edit(R.id.ed_header_event, "Club championship");
        finish(R.id.header_save);
        assertSame(selected, activity.ctrl.editTarget().node);
        String pgn = activity.ctrl.getPGN();
        assertTrue(pgn, pgn.contains("Alternative") && pgn.contains("Club championship"));
        load(pgn);
        Map<String, String> saved = new TreeMap<>();
        assertSame(GameState.BLACK_MATE, activity.ctrl.getHeaders(saved));
        assertEquals("Ada", saved.get("White"));
        assertEquals("0-1", saved.get("Result"));
    }

    @Test public void explainsWhiteMateStalemateAndInsufficientMaterial() {
        load("1. e4 e5 2. Qh5 Nc6 3. Bc4 Nf6 4. Qxf7# 1-0");
        open();
        fixed(R.string.header_white_wins, R.string.header_checkmate);
        finish(R.id.header_cancel);
        load("7k/5K2/6Q1/8/8/8/8/8 b - - 0 1");
        open();
        fixed(R.string.header_draw, R.string.header_stalemate);
        edit(R.id.ed_header_site, "Stalemate study");
        finish(R.id.header_save);
        load(activity.ctrl.getPGN());
        Map<String, String> saved = new TreeMap<>();
        assertSame(GameState.BLACK_STALEMATE, activity.ctrl.getHeaders(saved));
        assertEquals("Stalemate study", saved.get("Site"));
        assertEquals("1/2-1/2", saved.get("Result"));
        load("7k/8/8/8/8/8/2B5/K7 w - - 0 1");
        open();
        fixed(R.string.header_draw, R.string.header_material);
        finish(R.id.header_cancel);
    }

    @Test public void editableResultSurvivesExportAndKeepsTheSelectedVariation() {
        load("[TimeControl \"300+3\"]\n[Annotator \"Lin\"]\n\n" + MoveHistoryTest.GAME);
        main(() -> {
            activity.ctrl.gotoMove(2);
            activity.ctrl.changeVariation(1);
        });
        Node selected = activity.ctrl.editTarget().node;
        open();
        onView(withId(R.id.header_fixed)).check(matches(not(isDisplayed())));
        pick(R.string.header_draw);
        edit(R.id.ed_header_site, "London");
        finish(R.id.header_save);
        assertSame(selected, activity.ctrl.editTarget().node);
        assertEquals("Caro-Kann draft", activity.ctrl.getComments().postComment);
        String pgn = activity.ctrl.getPGN();
        assertTrue(pgn, pgn.contains("Caro-Kann draft") && pgn.contains("$1") && pgn.contains("Open game"));
        assertTrue(pgn, pgn.contains("[TimeControl \"300+3\"]"));
        assertEquals(pgn.indexOf("[TimeControl "), pgn.lastIndexOf("[TimeControl "));
        load(pgn);
        Map<String, String> saved = new TreeMap<>();
        assertSame(GameState.DRAW_AGREE, activity.ctrl.getHeaders(saved));
        assertEquals("1/2-1/2", saved.get("Result"));
        assertEquals("Lin", saved.get("Annotator"));
        assertEquals("London", saved.get("Site"));
        assertEquals("300+3", saved.get("TimeControl"));
        String reloaded = activity.ctrl.getPGN();
        assertTrue(reloaded, reloaded.contains("Caro-Kann draft") && reloaded.contains("$1") &&
                reloaded.contains("Open game"));
        open();
        onView(withText(R.string.header_draw)).check(matches(isDisplayed()));
        pick(R.string.header_unfinished);
        finish(R.id.header_save);
        assertSame(GameState.ALIVE, activity.ctrl.getHeaders(saved));
    }

    @Test public void bothWinsCanBeSavedAndReopened() {
        load(MoveHistoryTest.GAME);
        for (int id : new int[]{R.string.header_white_wins, R.string.header_black_wins}) {
            open();
            pick(id);
            finish(R.id.header_save);
            load(activity.ctrl.getPGN());
            Map<String, String> headers = new TreeMap<>();
            assertFalse(activity.ctrl.getHeaders(headers).resultFixed);
            assertEquals(id == R.string.header_white_wins ? "1-0" : "0-1", headers.get("Result"));
            open();
            onView(withText(id)).inRoot(isDialog()).check(matches(isDisplayed()));
            finish(R.id.header_cancel);
        }
    }

    @Test public void cancelBackAndChangedPositionDoNotApplyDrafts() {
        load(MoveHistoryTest.GAME);
        String pgn = activity.ctrl.getPGN();
        open();
        pick(R.string.header_black_wins);
        edit(R.id.ed_header_black, "Draft");
        finish(R.id.header_cancel);
        assertEquals(pgn, activity.ctrl.getPGN());
        open();
        pick(R.string.header_white_wins);
        // With the on-screen keyboard open, as on Android 5, Back closes the keyboard first.
        TestWindows.hideKeyboard();
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        TestWindows.awaitFocus(instrumentation, activity);
        assertEquals(pgn, activity.ctrl.getPGN());
        open();
        edit(R.id.ed_header_white, "Another draft");
        main(() -> activity.ctrl.gotoMove(2));
        finish(R.id.header_save);
        assertEquals(pgn, activity.ctrl.getPGN());
    }

    @Test public void labeledFieldsAndActionsFitAboveALandscapeKeyboard() {
        main(() -> {
            View form = View.inflate(activity, R.layout.edit_headers, null);
            for (int id : new int[]{R.id.ed_header_event, R.id.ed_header_site, R.id.ed_header_date,
                    R.id.ed_header_round, R.id.ed_header_white, R.id.ed_header_black}) {
                EditText field = form.findViewById(id);
                assertEquals(id, ((ViewGroup) field.getParent()).getChildAt(0).getLabelFor());
                assertTrue(field.isFocusable());
            }
            assertEquals(R.id.ed_game_result, form.findViewById(R.id.header_result_label).getLabelFor());
            float density = activity.getResources().getDisplayMetrics().density;
            int width = Math.round(384 * density);
            for (int dp : new int[]{420, 69, 400}) {
                int height = Math.round(dp * density);
                form.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST));
                form.layout(0, 0, width, form.getMeasuredHeight());
                View scroll = form.findViewById(R.id.header_scroll);
                View actions = form.findViewById(R.id.header_actions);
                assertTrue(scroll.getHeight() >= Math.round(48 * density));
                assertTrue(actions.getRight() <= width && actions.getBottom() <= height);
                assertTrue(actions.getLeft() >= scroll.getRight() || actions.getTop() >= scroll.getBottom());
                for (int id : new int[]{R.id.header_cancel, R.id.header_save}) {
                    View button = form.findViewById(id);
                    assertTrue(button.getWidth() >= Math.round(48 * density));
                    assertTrue(button.getHeight() >= Math.round(48 * density));
                }
            }
        });
    }
}
