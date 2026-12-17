package org.petero.droidfish;

import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.preference.PreferenceManager;
import android.view.View;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.Spinner;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.petero.droidfish.activities.QuickPlayDialog;
import org.petero.droidfish.gamelogic.GameClock;
import org.petero.droidfish.gamelogic.TextIO;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.onData;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.pressBack;
import static androidx.test.espresso.matcher.RootMatchers.isPlatformPopup;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.anything;

/** Actual dialogs/callbacks plus the application's Settings time-control path. */
@RunWith(AndroidJUnit4.class)
public class GameplayConfigurationTest {
    private Instrumentation instrumentation;
    private SharedPreferences preferences;
    private Map<String, ?> previous;
    private DroidFish activity;
    private AlertDialog dialog;

    @Before public void prepare() {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        preferences = PreferenceManager.getDefaultSharedPreferences(context);
        previous = preferences.getAll();
        preferences.edit().putString("gameMode", Integer.toString(GameMode.TWO_PLAYERS))
            .putString("engine", "stockfish").putBoolean("guideShowOnStart", false)
            .putBoolean("lichessExplorerEnabled", false).remove("gameState")
            .putString("timeControl", "420000").putString("movesPerSession", "30")
            .putString("timeIncrement", "2000").remove("quickPlayTimeIdx")
            .remove("quickPlayElo").remove("quickPlayBlack").commit();
        Intent intent = new Intent(context, DroidFish.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity = (DroidFish)instrumentation.startActivitySync(intent);
        instrumentation.waitForIdleSync();
        TestWindows.awaitFocus(instrumentation, activity);
    }

    @After public void cleanup() {
        instrumentation.runOnMainSync(() -> {
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
        });
        TestWindows.finishAndWait(instrumentation, activity);
        SharedPreferences.Editor e = preferences.edit().clear();
        for (Map.Entry<String, ?> item : previous.entrySet()) {
            Object v = item.getValue(); String k = item.getKey();
            if (v instanceof String) e.putString(k, (String)v);
            else if (v instanceof Boolean) e.putBoolean(k, (Boolean)v);
            else if (v instanceof Integer) e.putInt(k, (Integer)v);
            else if (v instanceof Long) e.putLong(k, (Long)v);
            else if (v instanceof Float) e.putFloat(k, (Float)v);
            else if (v instanceof Set) {
                Set<String> values = new HashSet<>();
                for (Object value : (Set<?>)v) values.add((String)value);
                e.putStringSet(k, values);
            }
        }
        e.commit();
    }

    @Test public void explorerSnapshotDoesNotFollowOrChangeFutureMoves() {
        instrumentation.runOnMainSync(() -> {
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

    private int[] pick(int preset, boolean black, int progress, QuickPlayDialog.EloRange range) {
        AtomicReference<int[]> result = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            dialog = (AlertDialog)QuickPlayDialog.create(activity, preferences, range,
                (mode, elo, time, increment) -> result.set(new int[]{mode, elo, time, increment}));
            dialog.show();
            ((RadioGroup)dialog.findViewById(R.id.quick_play_color)).check(black ? R.id.quick_play_black : R.id.quick_play_white);
            ((Spinner)dialog.findViewById(R.id.quick_play_time)).setSelection(preset);
            SeekBar strength = dialog.findViewById(R.id.quick_play_elo);
            strength.setProgress(progress < 0 ? strength.getMax() : progress);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        });
        instrumentation.waitForIdleSync();
        assertNotNull("Start Game callback omitted", result.get());
        return result.get();
    }

    private void preset(int index, boolean black, int time, int increment) {
        int[] result = pick(index, black, 0, QuickPlayDialog.EloRange.of(1320, 3190));
        assertArrayEquals(new int[]{black ? GameMode.PLAYER_BLACK : GameMode.PLAYER_WHITE, 1320, time, increment}, result);
        assertEquals(index, preferences.getInt("quickPlayTimeIdx", -1));
        assertEquals(black, preferences.getBoolean("quickPlayBlack", !black));
    }

    @Test public void whiteBullet() { preset(0, false, 60000, 0); }
    @Test public void blackBullet() { preset(0, true, 60000, 0); }
    @Test public void whiteThreeMinutes() { preset(1, false, 180000, 0); }
    @Test public void blackThreeMinutes() { preset(1, true, 180000, 0); }
    @Test public void whiteFiveMinutes() { preset(2, false, 300000, 0); }
    @Test public void blackFiveMinutes() { preset(2, true, 300000, 0); }
    @Test public void whiteTenMinutes() { preset(3, false, 600000, 0); }
    @Test public void blackTenMinutes() { preset(3, true, 600000, 0); }
    @Test public void whiteIncrement() {
        preset(4, false, 900000, 10000);
        clockApplied(false, 4, new int[]{900000, 0, 10000});
    }
    @Test public void blackIncrement() { preset(4, true, 900000, 10000); }
    @Test public void whiteClassical() { preset(5, false, 1800000, 0); }
    @Test public void blackClassical() { preset(5, true, 1800000, 0); }
    @Test public void whiteSettingsCallback() { preset(6, false, 0, 0); }
    @Test public void blackSettingsCallback() { preset(6, true, 0, 0); }

    @Test public void differentEngineStrengthEndpoints() {
        for (int[] range : new int[][]{{1320,3190}, {800,2800}, {2011,2777}}) {
            assertEquals(range[0], pick(0, false, 0, QuickPlayDialog.EloRange.of(range[0], range[1]))[1]);
            assertEquals(range[1], pick(0, false, -1, QuickPlayDialog.EloRange.of(range[0], range[1]))[1]);
        }
    }

    @Test public void unsupportedStrengthUsesFullStrength() {
        assertEquals(Integer.MAX_VALUE, pick(0, false, 0, QuickPlayDialog.EloRange.unsupported())[1]);
        assertEquals(View.GONE, dialog.findViewById(R.id.quick_play_elo).getVisibility());
    }

    @Test public void rememberedChoicesAndCancelDoNotApplyNewChoices() {
        pick(4, true, -1, QuickPlayDialog.EloRange.of(800, 2800));
        AtomicReference<int[]> result = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            dialog = (AlertDialog)QuickPlayDialog.create(activity, preferences, QuickPlayDialog.EloRange.of(800,2800),
                (mode, elo, time, increment) -> result.set(new int[]{mode,elo,time,increment}));
            dialog.show();
            assertEquals(4, ((Spinner)dialog.findViewById(R.id.quick_play_time)).getSelectedItemPosition());
            assertEquals(R.id.quick_play_black, ((RadioGroup)dialog.findViewById(R.id.quick_play_color)).getCheckedRadioButtonId());
            ((Spinner)dialog.findViewById(R.id.quick_play_time)).setSelection(0);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        });
        assertNull(result.get());
        assertEquals(4, preferences.getInt("quickPlayTimeIdx", -1));
        assertEquals(2800, preferences.getInt("quickPlayElo", -1));
    }

    @Test public void invalidSavedPresetFallsBackToFiveMinutes() {
        preferences.edit().putInt("quickPlayTimeIdx", 99).commit();
        AtomicReference<int[]> result = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            dialog = (AlertDialog)QuickPlayDialog.create(activity, preferences, QuickPlayDialog.EloRange.unsupported(),
                (mode,elo,time,increment) -> result.set(new int[]{time,increment}));
            dialog.show();
            assertEquals(2, ((Spinner)dialog.findViewById(R.id.quick_play_time)).getSelectedItemPosition());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        });
        instrumentation.waitForIdleSync();
        assertArrayEquals(new int[]{300000,0}, result.get());
    }

    private void clockApplied(boolean black, int preset, int[] expected) {
        // Each click opens a menu, dialog or popup: retry the next lookup until it is up.
        // A tap that arrives late on a busy device counts as a long press, which opens
        // the left drawer: close it (Back) and tap again.
        TestWindows.retry(() -> onView(withId(R.id.modeButton)).perform(click(pressBack())));
        TestWindows.retry(() -> onView(withText(R.string.quick_play)).perform(click()));
        TestWindows.retry(() -> onView(withId(black ? R.id.quick_play_black : R.id.quick_play_white)).perform(click()));
        TestWindows.retry(() -> onView(withId(R.id.quick_play_time)).perform(click()));
        TestWindows.retry(() -> onData(anything()).inRoot(isPlatformPopup()).atPosition(preset).perform(click()));
        TestWindows.retry(() -> onView(withText(R.string.start_game)).perform(click()));
        AtomicReference<int[]> actual = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> actual.set(activity.ctrl.getTimeLimit()));
        assertArrayEquals(expected, actual.get());
        assertEquals(Integer.toString(black ? GameMode.PLAYER_BLACK : GameMode.PLAYER_WHITE), preferences.getString("gameMode", ""));
    }

    @Test public void whiteSettingsClockAppliedByActualController() { clockApplied(false, 6, new int[]{420000, 30, 2000}); }
    @Test public void blackSettingsClockAppliedByActualController() { clockApplied(true, 6, new int[]{420000, 30, 2000}); }

    @Test public void monotonicGameClockAdvancesDuringSleep() {
        long before = GameClock.now();
        SystemClock.sleep(60);
        long elapsed = GameClock.now() - before;
        assertTrue("Clock did not advance monotonically: " + elapsed, elapsed >= 30);
    }
}
