/*
    DroidFish - An Android chess program.
    Copyright (C) 2024  Peter Österlund, peterosterlund2@gmail.com

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/

package org.petero.droidfish.activities;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ArrayAdapter;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import org.petero.droidfish.GameMode;
import org.petero.droidfish.R;

/**
 * Quick Play dialog - lets user start a new game with minimal taps.
 *
 * Shows:
 * - Color selection (White/Black radio buttons)
 * - Elo strength slider, using the selected engine's UCI_Elo range
 *   (hidden when the engine cannot limit its strength)
 * - Time control dropdown (Bullet/Blitz/Rapid/Classical presets)
 *
 * The last choices are remembered. On "Start Game", calls the listener with
 * the selected parameters.
 */
public class QuickPlayDialog {

    /** Strength range of the engine that will play. */
    public static final class EloRange {
        final boolean supported;
        final int min, max;
        private EloRange(boolean supported, int min, int max) {
            this.supported = supported;
            this.min = min;
            this.max = max;
        }
        /** Engine supports UCI_Elo in [min, max]. */
        public static EloRange of(int min, int max) {
            return new EloRange(min < max, min, max);
        }
        /** Engine cannot limit its strength. */
        public static EloRange unsupported() {
            return new EloRange(false, 0, 0);
        }
    }

    private static final int ELO_STEP = 10;
    private static final String PREF_ELO = "quickPlayElo";
    private static final String PREF_TIME = "quickPlayTimeIdx";
    private static final String PREF_BLACK = "quickPlayBlack";

    /** Time control presets: time(ms), increment(ms). Labels: R.array.quick_play_time_labels. */
    private static final int[][] TIME_VALUES = {
        {60000, 0},
        {180000, 0},
        {300000, 0},
        {600000, 0},
        {900000, 10000},
        {1800000, 0},
        {0, 0},  // 0 = use the time control from Settings
    };
    private static final int DEFAULT_TIME_IDX = 2; // 5 min

    /** Callback when user starts a game. elo is Integer.MAX_VALUE for full strength. */
    public interface QuickPlayListener {
        void onQuickPlay(int gameMode, int elo, int timeMs, int incrementMs);
    }

    /** Show the Quick Play dialog. */
    public static Dialog create(Context context, SharedPreferences prefs, EloRange range,
                                QuickPlayListener listener) {
        View content = View.inflate(context, R.layout.quick_play_dialog, null);

        RadioGroup colorGroup = content.findViewById(R.id.quick_play_color);
        SeekBar eloSeekBar = content.findViewById(R.id.quick_play_elo);
        TextView eloLabel = content.findViewById(R.id.quick_play_elo_label);
        Spinner timeSpinner = content.findViewById(R.id.quick_play_time);

        colorGroup.check(prefs.getBoolean(PREF_BLACK, false) ? R.id.quick_play_black
                                                             : R.id.quick_play_white);

        if (range.supported) {
            eloSeekBar.setMax(stepsFor(range));
            eloSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    updateStrength(eloLabel, seekBar, progressToElo(range, progress));
                }
                @Override
                public void onStartTrackingTouch(SeekBar seekBar) { }
                @Override
                public void onStopTrackingTouch(SeekBar seekBar) { }
            });
            int lastElo = prefs.getInt(PREF_ELO, (range.min + range.max) / 2);
            int progress = eloToProgress(range, lastElo);
            eloSeekBar.setProgress(progress);
            updateStrength(eloLabel, eloSeekBar, progressToElo(range, progress));
        } else {
            eloSeekBar.setVisibility(View.GONE);
            eloLabel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            eloLabel.setText(R.string.quick_play_full_strength);
        }

        // Time control dropdown
        String[] timeLabels = context.getResources().getStringArray(R.array.quick_play_time_labels);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
            context, R.layout.quick_play_time_item, timeLabels);
        timeSpinner.setAdapter(adapter);
        int timeIdx = prefs.getInt(PREF_TIME, DEFAULT_TIME_IDX);
        if (timeIdx < 0 || timeIdx >= TIME_VALUES.length || timeIdx >= timeLabels.length)
            timeIdx = DEFAULT_TIME_IDX;
        timeSpinner.setSelection(timeIdx);
        // Spinner prompts only label the popup. Announce both the purpose
        // and the current preset when the collapsed control receives focus.
        timeSpinner.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setContentDescription(context.getString(R.string.time_control_label)
                        + ", " + timeSpinner.getSelectedItem());
            }
        });

        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setView(content);
        builder.setPositiveButton(R.string.start_game, (dialog, which) -> {
            boolean black = colorGroup.getCheckedRadioButtonId() == R.id.quick_play_black;
            int gameMode = black ? GameMode.PLAYER_BLACK : GameMode.PLAYER_WHITE;
            int elo = range.supported ? progressToElo(range, eloSeekBar.getProgress())
                                      : Integer.MAX_VALUE;
            int idx = timeSpinner.getSelectedItemPosition();
            if (idx < 0 || idx >= TIME_VALUES.length)
                idx = DEFAULT_TIME_IDX;

            SharedPreferences.Editor ed = prefs.edit();
            ed.putBoolean(PREF_BLACK, black);
            ed.putInt(PREF_TIME, idx);
            if (range.supported)
                ed.putInt(PREF_ELO, elo);
            ed.apply();

            listener.onQuickPlay(gameMode, elo, TIME_VALUES[idx][0], TIME_VALUES[idx][1]);
        });
        builder.setNegativeButton(R.string.cancel, null);

        return builder.create();
    }

    private static void updateStrength(TextView label, SeekBar slider, int elo) {
        String rating = label.getContext().getString(R.string.quick_play_elo, elo);
        label.setText(rating);
        // The slider's native range is a step index, not an Elo rating.
        if (android.os.Build.VERSION.SDK_INT >= 30)
            slider.setStateDescription(rating);
        else
            slider.setContentDescription(label.getContext().getString(R.string.engine_strength) + ", " + rating);
    }

    static int stepsFor(EloRange range) {
        return Math.max(1, (range.max - range.min + ELO_STEP - 1) / ELO_STEP);
    }

    /** Convert seekbar progress to an Elo rating within the range. */
    static int progressToElo(EloRange range, int progress) {
        return Math.min(range.max, range.min + progress * ELO_STEP);
    }

    /** Convert an Elo rating to seekbar progress, clamped to the range. */
    static int eloToProgress(EloRange range, int elo) {
        int e = Math.max(range.min, Math.min(range.max, elo));
        return Math.min(stepsFor(range), (e - range.min + ELO_STEP / 2) / ELO_STEP);
    }
}
