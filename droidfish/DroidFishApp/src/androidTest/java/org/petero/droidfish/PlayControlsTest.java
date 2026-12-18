package org.petero.droidfish;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.Configuration;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.RadioButton;
import android.widget.TextView;

import org.junit.Test;
import org.petero.droidfish.gamelogic.TextIO;
import org.petero.droidfish.view.MoveListView;

import static android.view.View.MeasureSpec.EXACTLY;
import static android.view.View.MeasureSpec.UNSPECIFIED;
import static android.view.View.MeasureSpec.makeMeasureSpec;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.*;

/** Regression coverage for the play surface and game confirmation. */
public class PlayControlsTest extends BoardTestFixture {
    @Test public void explorerSnapshotDoesNotFollowOrChangeFutureMoves() {
        main(() -> {
            activity.ctrl.makeHumanMove(TextIO.UCIstringToMove("e2e4"), false);
            activity.ctrl.makeHumanMove(TextIO.UCIstringToMove("c7c5"), false);
            String afterReply = activity.ctrl.getFEN();
            activity.ctrl.undoMove();
            String before = activity.ctrl.getFEN();
            assertEquals(java.util.Arrays.asList(TextIO.startPosFEN, "e2e4"), activity.ctrl.getExplorerLine());
            assertEquals(before, activity.ctrl.getFEN());
            activity.ctrl.redoMove();
            assertEquals(afterReply, activity.ctrl.getFEN());
        });
    }

    @Test public void modeAndDirectQuickPlayKeepTheirOwnActions() {
        main(() -> {
            assertEquals(View.GONE, activity.findViewById(R.id.title_text).getVisibility());
            TextView mode = activity.findViewById(R.id.modeButton);
            assertTrue(mode.getText().toString().contains(activity.getString(R.string.two_players)));
            assertTrue(mode.getHeight() >= dp(mode, 48));
        });
        TestWindows.openAndThen(
                () -> onView(withId(R.id.quickPlayButton)).perform(click()),
                () -> onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click()));
        TestWindows.awaitFocus(instrumentation, activity);
        main(() -> assertEquals(GameMode.TWO_PLAYERS, activity.ctrl.getGameMode().getModeNr()));
        TestWindows.openAndThen(
                () -> onView(withId(R.id.modeButton)).perform(click()),
                () -> onView(withText(R.string.edit_replay_game)).inRoot(isDialog()).perform(click()));
        TestWindows.awaitFocus(instrumentation, activity);
        main(() -> {
            assertEquals(GameMode.EDIT_GAME, activity.ctrl.getGameMode().getModeNr());
            TextView mode = activity.findViewById(R.id.modeButton);
            assertTrue(mode.getText().toString().contains(activity.getString(R.string.edit_replay_game)));
            assertEquals(View.GONE, activity.findViewById(R.id.title_text).getVisibility());
        });
    }

    @Test public void everyBoardLayoutHasFlipAndReachableNavigation() {
        main(() -> {
            for (int orientation : new int[]{Configuration.ORIENTATION_PORTRAIT, Configuration.ORIENTATION_LANDSCAPE}) {
                Configuration config = new Configuration(activity.getResources().getConfiguration());
                config.orientation = orientation;
                config.fontScale = 2f;
                Context context = new ContextThemeWrapper(activity.createConfigurationContext(config),
                                                          R.style.MainActivityTheme);
                for (int layout : new int[]{R.layout.main, R.layout.main_left_handed}) {
                    View root = LayoutInflater.from(context).inflate(layout, null);
                    assertNotNull(root.findViewById(R.id.modeButton));
                    PlayToolbar bar = root.findViewById(R.id.buttons);
                    for (boolean large : new boolean[]{false, true}) {
                        bar.setLargeButtons(large);
                        measure(bar, 288);
                        checkTargets(bar, R.id.quickPlayButton, R.id.moreShortcuts,
                                     R.id.flipButton, R.id.undoButton, R.id.redoButton);
                        assertEquals(View.GONE, bar.findViewById(R.id.shortcuts).getVisibility());
                        measure(bar, 600);
                        assertEquals(View.GONE, bar.findViewById(R.id.moreShortcuts).getVisibility());
                        checkTargets(bar, R.id.custom1Button, R.id.custom2Button, R.id.custom3Button,
                                     R.id.flipButton, R.id.undoButton, R.id.redoButton);
                    }
                }
            }
        });
    }

    @Test public void largeTextLeavesRoomForTheTurnControlsAndMoveHistory() {
        main(() -> {
            for (int scenario = 0; scenario < 3; scenario++) {
                boolean landscape = scenario != 0;
                Configuration config = new Configuration(activity.getResources().getConfiguration());
                config.screenHeightDp = landscape ? 320 : 568;
                config.screenWidthDp = landscape ? 568 : 320;
                config.orientation = landscape ? Configuration.ORIENTATION_LANDSCAPE
                                               : Configuration.ORIENTATION_PORTRAIT;
                config.fontScale = TestWindows.largestTextScale();
                Context context = new ContextThemeWrapper(activity.createConfigurationContext(config),
                                                          R.style.MainActivityTheme);
                int layout = scenario == 2 ? R.layout.main_left_handed : R.layout.main;
                View root = LayoutInflater.from(context).inflate(layout, null);
                TextView mode = root.findViewById(R.id.modeButton);
                mode.setVisibility(View.VISIBLE);
                mode.setText(R.string.analysis_mode);
                TextView engine = root.findViewById(R.id.title_text);
                engine.setText(R.string.stockfish_engine);
                TextView turn = root.findViewById(R.id.status);
                turn.setText("1. White's move (analyzing)");
                PlayToolbar bar = root.findViewById(R.id.buttons);
                bar.setLargeButtons(true);
                MoveListView moves = root.findViewById(R.id.moveList);
                moves.setTypeface(null, 12);
                moves.setMoves("1. e4 e5", java.util.Collections.emptyList(), -1, false);
                TextView analysis = root.findViewById(R.id.thinking);
                analysis.setText("[20] 0.34 e4 c5 Nf3\n[19] 0.23 d4 Nf6");
                int width = dp(root, config.screenWidthDp);
                int height = dp(root, config.screenHeightDp - 48);
                root.measure(makeMeasureSpec(width, EXACTLY), makeMeasureSpec(height, EXACTLY));
                root.layout(0, 0, width, height);
                assertTrue(root.findViewById(R.id.chessboard).getHeight() >= dp(root, 160));
                assertTrue(turn.getWidth() >= dp(root, 280));
                assertTrue(turn.getHeight() >= turn.getLineCount() * turn.getLineHeight() - dp(root, 2));
                View panel = root.findViewById(R.id.scrollView);
                View thinking = root.findViewById(R.id.scrollViewBot);
                assertEquals("History must stop above analysis " + scenario, thinking.getTop(), panel.getBottom());
                assertTrue("Move history space " + scenario, panel.getHeight() >= moves.getLineHeight());
                assertTrue("Analysis space " + scenario + " actual " + thinking.getHeight()
                           + " required " + analysis.getLineHeight(), thinking.getHeight() >= analysis.getLineHeight());
                checkTargets(bar, R.id.quickPlayButton, R.id.moreShortcuts,
                             R.id.flipButton, R.id.undoButton, R.id.redoButton);
            }
        });
    }

    @Test public void configuredShortcutHasItsRealNameAndDisabledSlotsTakeNoSpace() {
        main(() -> {
            View root = LayoutInflater.from(activity).inflate(R.layout.main_left_handed, null);
            PlayToolbar bar = root.findViewById(R.id.buttons);
            ImageButton first = bar.findViewById(R.id.custom1Button);
            ButtonActions slot = new ButtonActions("test", 1, R.string.select_action);
            slot.setImageButton(first, activity);
            preferences.edit().putString("button_action_test_0", "bookHints").commit();
            slot.readPrefs(preferences, activity.actionFactory);
            assertEquals(activity.getString(R.string.toggle_book_hints), first.getContentDescription());
            bar.findViewById(R.id.custom2Button).setVisibility(View.GONE);
            bar.findViewById(R.id.custom3Button).setVisibility(View.GONE);
            measure(bar, 320);
            assertEquals(View.GONE, bar.findViewById(R.id.moreShortcuts).getVisibility());
            checkTargets(bar, R.id.custom1Button, R.id.quickPlayButton);
            preferences.edit().remove("button_action_test_0").commit();
            slot.readPrefs(preferences, activity.actionFactory);
            assertEquals(View.GONE, first.getVisibility());
        });
    }

    @Test public void restartShowsClockAndKeepsCurrentSideUntilConfirmed() {
        int[] applied = {-1};
        main(() -> {
            AlertDialog dialog = restart(GameMode.PLAYER_BLACK, applied);
            RadioButton current = dialog.findViewById(R.id.new_game_current);
            assertTrue(current.isChecked());
            assertEquals(activity.getString(R.string.play_black), current.getText().toString());
            assertEquals(View.GONE, dialog.findViewById(R.id.new_game_black).getVisibility());
            TextView clock = dialog.findViewById(R.id.new_game_clock);
            assertTrue(clock.getText().toString().startsWith("7:00 / "));
            assertTrue(clock.getText().toString().contains("+2"));
            dialog.findViewById(R.id.new_game_white).performClick();
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        });
        instrumentation.waitForIdleSync();
        assertEquals(-1, applied[0]);
        main(() -> {
            AlertDialog next = restart(GameMode.PLAYER_BLACK, applied);
            next.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        });
        instrumentation.waitForIdleSync();
        assertEquals(GameMode.PLAYER_BLACK, applied[0]);
    }

    @Test public void choosingWhiteInAnalysisRevealsClockAndStartsWhite() {
        int[] applied = {-1};
        main(() -> {
            AlertDialog dialog = restart(GameMode.ANALYSIS, applied);
            TextView clock = dialog.findViewById(R.id.new_game_clock);
            assertEquals(activity.getString(R.string.none), clock.getText().toString());
            dialog.findViewById(R.id.new_game_white).performClick();
            assertTrue(clock.getText().toString().contains("7:00"));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        });
        instrumentation.waitForIdleSync();
        assertEquals(GameMode.PLAYER_WHITE, applied[0]);
    }

    private AlertDialog restart(int mode, int[] applied) {
        AlertDialog dialog = (AlertDialog)NewGameDialog.create(activity, new GameMode(mode),
                "7:00", 30, 2000, selected -> applied[0] = selected);
        dialog.create();
        return dialog;
    }

    private static int dp(View view, int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }

    private static void measure(View bar, int width) {
        bar.measure(makeMeasureSpec(dp(bar, width), EXACTLY), makeMeasureSpec(0, UNSPECIFIED));
        bar.layout(0, 0, bar.getMeasuredWidth(), bar.getMeasuredHeight());
    }

    private static void checkTargets(PlayToolbar bar, int... ids) {
        for (int id : ids) {
            View target = bar.findViewById(id);
            assertNotNull(target);
            assertEquals(View.VISIBLE, target.getVisibility());
            assertTrue(target.getWidth() >= dp(bar, 48));
            assertTrue(target.getHeight() >= dp(bar, 48));
            assertTrue(target.getRight() <= bar.getWidth());
        }
    }
}
