/*
    DroidFish - An Android chess program.
    Copyright (C) 2026  DroidFish fork contributors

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

package org.petero.droidfish;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.petero.droidfish.activities.OpeningExplorerActivity;
import org.petero.droidfish.book.DroidBook;
import org.petero.droidfish.book.LocalBookDatabase;
import org.petero.droidfish.book.OpeningExplorer;
import org.petero.droidfish.book.RepertoireSchedule;
import org.petero.droidfish.book.RepertoireTrainer;
import org.petero.droidfish.gamelogic.Move;
import org.petero.droidfish.gamelogic.Piece;
import org.petero.droidfish.gamelogic.Position;
import org.petero.droidfish.gamelogic.TextIO;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Repertoire training: the app plays the opponent's moves from the user's imported
 *  repertoire (Opening Explorer &gt; Import) and the user must find the prepared reply.
 *  Progress is kept per colour; misses come back soon, known positions less often. */
public class RepertoireTrainerActivity extends Activity {
    static final String PREF_COLOR = "repertoireTrainerWhite";
    static final String PREF_PROGRESS = "repertoireTrainerProgress_";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences settings;
    private ChessBoardPlay cb;
    private TextView status, feedback;
    private Button showButton, nextButton, colorButton;

    private boolean userWhite;
    private RepertoireSchedule schedule;
    /** Accessed on the UI thread only, after loading. */
    RepertoireTrainer trainer;
    private int loadGeneration;
    private boolean importAvailable;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = PreferenceManager.getDefaultSharedPreferences(this);
        userWhite = settings.getBoolean(PREF_COLOR, true);
        setTitle(R.string.repertoire_training);
        initUI();
        Util.setFullScreenMode(this, settings);
        load();
    }

    @Override protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(DroidFishApp.setLanguage(newBase, false));
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        CharSequence s = status.getText(), f = feedback.getText();
        int selection = cb.getSelectedSquare();
        initUI();
        status.setText(s);
        feedback.setText(f);
        showPosition();
        if (trainer != null) cb.setSelection(selection);
    }

    @Override protected void onPause() {
        save();
        super.onPause();
    }

    @SuppressLint("ClickableViewAccessibility")
    private void initUI() {
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(landscape ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        root.setId(R.id.main);
        int pad = (int)(8 * getResources().getDisplayMetrics().density);

        cb = new ChessBoardPlay(this, null);
        cb.setId(R.id.repertoire_board);
        cb.setFlipped(!userWhite);
        cb.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_UP)
                activate(cb.eventToSquare(e));
            return true;
        });
        cb.setSquareActivationListener(new ChessBoardPlay.SquareActivationListener() {
            @Override public boolean activate(int square) { return RepertoireTrainerActivity.this.activate(square); }
            @Override public boolean canActivate() { return trainer != null && trainer.userTurn(); }
        });
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setPadding(pad, pad, pad, pad);
        status = new TextView(this);
        status.setId(R.id.repertoire_status);
        status.setTextSize(16);
        feedback = new TextView(this);
        feedback.setId(R.id.repertoire_feedback);
        feedback.setTextSize(18);
        feedback.setPadding(0, pad, 0, pad);
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER_HORIZONTAL);
        showButton = button(R.string.repertoire_show, v -> reveal());
        nextButton = button(R.string.repertoire_next, v -> {
            if (importAvailable) startImport();
            else nextLine();
        });
        colorButton = button(userWhite ? R.string.repertoire_as_black : R.string.repertoire_as_white, v -> switchColor());
        for (Button b : new Button[]{showButton, nextButton, colorButton})
            buttons.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        side.addView(buttons);
        side.addView(status);
        side.addView(feedback);
        ScrollView panel = new ScrollView(this);
        panel.addView(side);

        // As in the main layout: fill the width (portrait) or height (landscape) and let
        // ChessBoard.onMeasure size the other side. A fixed square box would hit its
        // landscape branch and shrink the board to 65% of the width.
        root.addView(cb, landscape
                ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
                : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(panel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                                                          ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        Util.overrideViewAttribs(root);
        updateButtons();
    }

    private Button button(int text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(l);
        b.setAllCaps(false);
        return b;
    }

    /** Load the imported repertoire off the UI thread and build the drill. */
    private void load() {
        final int generation = ++loadGeneration;
        trainer = null;
        importAvailable = false;
        schedule = RepertoireSchedule.fromJson(settings.getString(PREF_PROGRESS + (userWhite ? "white" : "black"), ""));
        final RepertoireSchedule sched = schedule;
        final boolean white = userWhite;
        status.setText(R.string.repertoire_loading);
        feedback.setText("");
        updateButtons();
        final File file = LocalBookDatabase.importedFile(this);
        new Thread(() -> {
            RepertoireTrainer t = null;
            String error = null;
            if (!file.isFile()) {
                error = getString(R.string.repertoire_none);
            } else {
                try (LocalBookDatabase db = new LocalBookDatabase(file)) {
                    t = new RepertoireTrainer(cachedSource(db), sched, white, new Random());
                } catch (Exception e) {
                    error = getString(R.string.repertoire_none) + "\n" + e.getMessage();
                }
            }
            final RepertoireTrainer loaded = t;
            final String message = error;
            handler.post(() -> {
                if (generation != loadGeneration || isFinishing()) return;
                if (loaded == null || loaded.size() == 0) {
                    status.setText(message != null ? message : getString(R.string.repertoire_empty));
                    importAvailable = true;
                    updateButtons();
                    return;
                }
                trainer = loaded;
                nextLine();
            });
        }, "RepertoireLoad").start();
    }

    /** Reads every reachable position once while building the drill, so play
     *  afterwards never touches the database (which is closed after loading). */
    private static RepertoireTrainer.Source cachedSource(LocalBookDatabase db) {
        final Map<String, List<RepertoireTrainer.Choice>> cache = new HashMap<>();
        return pos -> {
            String key = LocalBookDatabase.positionKey(pos);
            List<RepertoireTrainer.Choice> c = cache.get(key);
            if (c != null) return c;
            c = new ArrayList<>();
            OpeningExplorer.ExplorerResult r;
            try {
                r = db.query(pos);
            } catch (RuntimeException closed) {
                r = null;
            }
            if (r != null) {
                for (OpeningExplorer.ExplorerMove em : r.moves) {
                    Move m = TextIO.UCIstringToMove(em.uci);
                    if (m == null) continue;
                    long w = em.totalGames() > 0 ? em.totalGames() : em.lineCount;
                    c.add(new RepertoireTrainer.Choice(m, (int)Math.min(Integer.MAX_VALUE, w),
                                                       em.quality == DroidBook.QUALITY_DUBIOUS));
                }
            }
            cache.put(key, c);
            return c;
        };
    }

    private void startImport() {
        Intent i = new Intent(this, OpeningExplorerActivity.class);
        i.putExtra(OpeningExplorerActivity.EXTRA_START_IMPORT, true);
        startActivity(i);
        finish();
    }

    private void nextLine() {
        if (trainer == null) return;
        save();
        trainer.nextLine(System.currentTimeMillis());
        feedback.setText(R.string.repertoire_your_move);
        cb.setSelection(-1);
        playOpponent();
    }

    /** Opponent moves are shown after a short pause so the user can follow them. */
    private void playOpponent() {
        showPosition();
        if (trainer == null) return;
        if (trainer.lineFinished()) {
            feedback.setText(R.string.repertoire_line_done);
            showPosition();
            return;
        }
        if (!trainer.userTurn()) {
            handler.postDelayed(() -> {
                if (trainer == null) return;
                Position before = trainer.position();
                Move m = trainer.opponentMove();
                if (m != null) cb.setAnimMove(before, m, true);
                playOpponent();
            }, 400);
        }
    }

    private boolean activate(int sq) {
        if (trainer == null || !trainer.userTurn()) return false;
        Move m = cb.mousePressed(sq);
        if (m == null) return true;
        Position pos = trainer.position();
        // Promotion: the repertoire's own piece if it has one, else a queen.
        int p = pos.getPiece(m.from);
        if ((p == Piece.WPAWN && m.to >= 56) || (p == Piece.BPAWN && m.to < 8)) {
            m.promoteTo = pos.whiteMove ? Piece.WQUEEN : Piece.BQUEEN;
            for (Move a : trainer.answers())
                if (a.from == m.from && a.to == m.to) m.promoteTo = a.promoteTo;
        }
        RepertoireTrainer.Answer a = trainer.userMove(m, System.currentTimeMillis());
        if (a == RepertoireTrainer.Answer.CORRECT) {
            feedback.setText(R.string.repertoire_correct);
            cb.setAnimMove(pos, m, true);
            playOpponent();
        } else {
            feedback.setText(getString(R.string.repertoire_wrong, TextIO.moveToString(pos, m, false, true)));
            cb.setSelection(-1);
            showPosition();
        }
        cb.announceForAccessibility(feedback.getText());
        return true;
    }

    private void reveal() {
        if (trainer == null || !trainer.userTurn()) return;
        Position pos = trainer.position();
        Move m = trainer.reveal(System.currentTimeMillis());
        if (m == null) return;
        feedback.setText(getString(R.string.repertoire_answer_was, TextIO.moveToString(pos, m, false, true)));
        cb.announceForAccessibility(feedback.getText());
        cb.setAnimMove(pos, m, true);
        playOpponent();
    }

    private void switchColor() {
        save();
        userWhite = !userWhite;
        settings.edit().putBoolean(PREF_COLOR, userWhite).apply();
        cb.setFlipped(!userWhite);
        colorButton.setText(userWhite ? R.string.repertoire_as_black : R.string.repertoire_as_white);
        load();
    }

    private void showPosition() {
        if (trainer == null) {
            updateButtons();
            return;
        }
        cb.setPosition(trainer.position());
        long now = System.currentTimeMillis();
        status.setText(getString(R.string.repertoire_status,
                getString(userWhite ? R.string.white : R.string.black),
                trainer.size(), trainer.learnedCount(), trainer.dueCount(now)));
        updateButtons();
    }

    private void updateButtons() {
        if (showButton == null) return;
        boolean ready = trainer != null;
        showButton.setVisibility(ready ? View.VISIBLE : View.GONE);
        showButton.setEnabled(ready && trainer.userTurn());
        nextButton.setText(importAvailable ? R.string.repertoire_import : R.string.repertoire_next);
        nextButton.setEnabled(ready || importAvailable);
        colorButton.setEnabled(true);
    }

    private void save() {
        if (schedule != null)
            settings.edit().putString(PREF_PROGRESS + (userWhite ? "white" : "black"), schedule.toJson()).apply();
    }
}
