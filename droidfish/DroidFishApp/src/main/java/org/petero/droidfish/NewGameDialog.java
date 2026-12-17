package org.petero.droidfish;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

/** Confirm a restart with the Settings clock. Changes take effect only on Start Game. */
final class NewGameDialog {
    interface Start {
        void game(int mode);
    }

    static Dialog create(Context context, GameMode current, String time, int moves, int increment,
                         Start start) {
        View content = LayoutInflater.from(context).inflate(R.layout.new_game_dialog, null);
        TextView label = content.findViewById(R.id.new_game_clock_label);
        TextView clock = content.findViewById(R.id.new_game_clock);
        RadioGroup modes = content.findViewById(R.id.new_game_mode);
        RadioButton selected = content.findViewById(R.id.new_game_current);
        selected.setText(modeLabel(current.getModeNr()));
        int[] ids = { R.id.new_game_two_players, R.id.new_game_white, R.id.new_game_black };
        for (int id : ids)
            if (modeFor(id, current) == current.getModeNr())
                modes.findViewById(id).setVisibility(View.GONE);
        String session = preferenceText(context, R.array.moves_per_session_values,
                                        R.array.moves_per_session_texts, moves);
        String bonus = increment == 0 ? "" : "  +" + preferenceText(context, R.array.time_increment_values,
                                                                    R.array.time_increment_texts, increment);
        modes.setOnCheckedChangeListener((group, id) -> {
            boolean timed = new GameMode(modeFor(id, current)).clocksActive();
            String heading = context.getString(R.string.prefs_time_control);
            label.setText(timed ? heading + " · " + context.getString(R.string.option_settings) : heading);
            clock.setText(timed ? time + " / " + session + bonus : context.getString(R.string.none));
        });
        modes.check(R.id.new_game_current);
        return new AlertDialog.Builder(context)
                .setView(content)
                .setPositiveButton(R.string.start_game, (dialog, which) ->
                        start.game(modeFor(modes.getCheckedRadioButtonId(), current)))
                .setNegativeButton(R.string.cancel, null)
                .create();
    }

    private static String preferenceText(Context context, int valuesId, int labelsId, int value) {
        String[] values = context.getResources().getStringArray(valuesId);
        String[] labels = context.getResources().getStringArray(labelsId);
        for (int i = 0; i < values.length && i < labels.length; i++)
            if (values[i].equals(Integer.toString(value)))
                return labels[i];
        return Integer.toString(value);
    }

    private static int modeFor(int id, GameMode current) {
        if (id == R.id.new_game_white) return GameMode.PLAYER_WHITE;
        if (id == R.id.new_game_black) return GameMode.PLAYER_BLACK;
        if (id == R.id.new_game_two_players) return GameMode.TWO_PLAYERS;
        return current.getModeNr();
    }

    static int modeLabel(int mode) {
        switch (mode) {
        case GameMode.PLAYER_WHITE:  return R.string.play_white;
        case GameMode.PLAYER_BLACK:  return R.string.play_black;
        case GameMode.ANALYSIS:      return R.string.analysis_mode;
        case GameMode.EDIT_GAME:     return R.string.edit_replay_game;
        case GameMode.TWO_COMPUTERS: return R.string.comp_vs_comp;
        default:                     return R.string.two_players;
        }
    }
}
