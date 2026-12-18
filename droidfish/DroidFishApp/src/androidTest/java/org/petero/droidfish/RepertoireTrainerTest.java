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

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.net.Uri;
import android.preference.PreferenceManager;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
import android.widget.Button;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.petero.droidfish.book.LocalBookDatabase;
import org.petero.droidfish.book.LocalBookImporter;
import org.petero.droidfish.gamelogic.Piece;
import org.petero.droidfish.gamelogic.TextIO;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/** The training screen with a real imported repertoire, driven through the board's
 *  accessibility actions (the same path as taps, keyboard and TalkBack). */
@RunWith(AndroidJUnit4.class)
public class RepertoireTrainerTest {
    /** White: 1.e4, and against 1...e5 the prepared 2.Nf3. 2.Qh5? is marked a mistake. */
    private static final String REPERTOIRE =
            "[Event \"Rep\"]\n[Result \"*\"]\n\n1. e4 e5 2. Nf3 (2. Qh5?) Nc6 *\n";

    private Instrumentation instrumentation;
    private Context context;
    private SharedPreferences preferences;
    private File backup;
    private boolean hadBook;
    private String savedProgress, savedBlackProgress;
    private Boolean savedColor;
    private RepertoireTrainerActivity activity;

    @Before public void setUp() throws Exception {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        context = instrumentation.getTargetContext();
        preferences = PreferenceManager.getDefaultSharedPreferences(context);
        if (preferences.contains(RepertoireTrainerActivity.PREF_COLOR))
            savedColor = preferences.getBoolean(RepertoireTrainerActivity.PREF_COLOR, true);
        savedBlackProgress = preferences.getString(RepertoireTrainerActivity.PREF_PROGRESS + "black", null);
        savedProgress = preferences.getString(RepertoireTrainerActivity.PREF_PROGRESS + "white", null);
        preferences.edit().putBoolean(RepertoireTrainerActivity.PREF_COLOR, true)
                .remove(RepertoireTrainerActivity.PREF_PROGRESS + "white").commit();
        File imported = LocalBookDatabase.importedFile(context);
        hadBook = imported.isFile();
        if (hadBook) {
            backup = new File(context.getCacheDir(), "imported-backup.db");
            TestFiles.write(backup, TestFiles.read(imported));
        }
        File pgn = new File(context.getCacheDir(), "repertoire.pgn");
        TestFiles.write(pgn, REPERTOIRE.getBytes(StandardCharsets.UTF_8));
        LocalBookImporter.importBook(context, Uri.fromFile(pgn), "Training test");
        assertTrue(pgn.delete());
    }

    @After public void tearDown() throws Exception {
        instrumentation.runOnMainSync(() -> { if (activity != null) activity.finish(); });
        instrumentation.waitForIdleSync();
        File imported = LocalBookDatabase.importedFile(context);
        if (hadBook) {
            TestFiles.write(imported, TestFiles.read(backup));
            backup.delete();
        } else {
            imported.delete();
        }
        SharedPreferences.Editor e = preferences.edit();
        if (savedProgress == null) e.remove(RepertoireTrainerActivity.PREF_PROGRESS + "white");
        else e.putString(RepertoireTrainerActivity.PREF_PROGRESS + "white", savedProgress);
        e.putString(RepertoireTrainerActivity.PREF_PROGRESS + "black", savedBlackProgress);
        if (savedColor == null) e.remove(RepertoireTrainerActivity.PREF_COLOR);
        else e.putBoolean(RepertoireTrainerActivity.PREF_COLOR, savedColor);
        e.commit();
    }

    private <T> T onMain(java.util.concurrent.Callable<T> c) {
        AtomicReference<T> r = new AtomicReference<>();
        AtomicReference<Exception> err = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            try { r.set(c.call()); } catch (Exception ex) { err.set(ex); }
        });
        if (err.get() != null) throw new AssertionError(err.get());
        return r.get();
    }

    private void waitUntil(String what, java.util.concurrent.Callable<Boolean> c) throws Exception {
        long deadline = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < deadline) {
            if (onMain(c)) return;
            Thread.sleep(100);
        }
        fail("timed out: " + what);
    }

    private void click(String square) {
        onMain(() -> {
            ChessBoardPlay cb = activity.findViewById(R.id.repertoire_board);
            AccessibilityNodeProvider p = cb.getAccessibilityNodeProvider();
            return p.performAction(TextIO.getSquare(square), AccessibilityNodeInfo.ACTION_CLICK, null);
        });
    }

    private String feedback() {
        return onMain(() -> ((TextView)activity.findViewById(R.id.repertoire_feedback)).getText().toString());
    }

    private int piece(String square) {
        return onMain(() -> ((ChessBoardPlay)activity.findViewById(R.id.repertoire_board)).pos
                .getPiece(TextIO.getSquare(square)));
    }

    private Button action(int label) {
        ArrayList<View> matches = new ArrayList<>();
        activity.getWindow().getDecorView().findViewsWithText(matches, activity.getText(label), View.FIND_VIEWS_WITH_TEXT);
        for (View v : matches)
            if (v instanceof Button && v.isEnabled()) return (Button)v;
        return null;
    }

    private void rebuild() {
        instrumentation.runOnMainSync(() ->
                activity.onConfigurationChanged(new Configuration(activity.getResources().getConfiguration())));
    }

    @Test public void missingBookRetainsImportThroughRebuilds() throws Exception {
        assertTrue(LocalBookDatabase.importedFile(context).delete());
        activity = (RepertoireTrainerActivity)instrumentation.startActivitySync(
                new Intent(context, RepertoireTrainerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitUntil("import offered", () -> action(R.string.repertoire_import) != null);
        rebuild();
        rebuild();
        assertNotNull(onMain(() -> action(R.string.repertoire_import)));
    }

    @Test public void sideWithNoRepliesCanSwitchBackToNextLine() throws Exception {
        File pgn = new File(context.getCacheDir(), "white-only.pgn");
        TestFiles.write(pgn, "[Event \"White\"]\n[Result \"*\"]\n\n1. e4 *\n".getBytes(StandardCharsets.UTF_8));
        LocalBookImporter.importBook(context, Uri.fromFile(pgn), "One move");
        assertTrue(pgn.delete());
        preferences.edit().putBoolean(RepertoireTrainerActivity.PREF_COLOR, false).commit();
        activity = (RepertoireTrainerActivity)instrumentation.startActivitySync(
                new Intent(context, RepertoireTrainerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitUntil("empty side", () -> action(R.string.repertoire_import) != null);
        rebuild();
        assertNotNull(onMain(() -> action(R.string.repertoire_import)));
        onMain(() -> action(R.string.repertoire_as_white).performClick());
        waitUntil("ready for White", () -> action(R.string.repertoire_next) != null);
        // The old Import listener used to survive on the Next line button.
        click("e2"); click("e4");
        assertTrue(onMain(() -> activity.trainer.lineFinished()));
        onMain(() -> action(R.string.repertoire_next).performClick());
        assertTrue(onMain(() -> !activity.isFinishing() && activity.trainer.userTurn()));
        assertEquals(Piece.WPAWN, piece("e2"));
    }

    @Test public void playsPreparedLineAndRejectsMistakes() throws Exception {
        activity = (RepertoireTrainerActivity)instrumentation.startActivitySync(
                new Intent(context, RepertoireTrainerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitUntil("repertoire loaded", () -> activity.trainer != null && activity.trainer.userTurn());
        // Two positions to drill: the start (1.e4) and after 1...e5 (2.Nf3).
        assertEquals(2, (int)onMain(() -> activity.trainer.size()));
        String status = onMain(() -> ((TextView)activity.findViewById(R.id.repertoire_status)).getText().toString());
        assertTrue(status, status.contains("2"));
        // Theme colours are loaded at application start, so text and squares are
        // visible even when Android restores this screen without the main screen.
        int textColor = onMain(() -> ((TextView)activity.findViewById(R.id.repertoire_status)).getCurrentTextColor());
        assertNotEquals("status text is transparent", 0, android.graphics.Color.alpha(textColor));
        assertNotEquals("dark squares are transparent", 0,
                android.graphics.Color.alpha(ColorTheme.instance().getColor(ColorTheme.DARK_SQUARE)));

        // A move outside the repertoire is refused and the board does not change.
        click("d2"); click("d4");
        assertEquals(context.getString(R.string.repertoire_wrong, "d4"), feedback());
        assertEquals(Piece.WPAWN, piece("d2"));

        click("e2"); click("e4");
        assertEquals(Piece.WPAWN, piece("e4"));
        // The app answers 1...e5 from the repertoire after a short pause.
        waitUntil("opponent reply", () -> activity.trainer.userTurn() && activity.trainer.movesPlayed().size() == 2);
        rebuild();
        assertEquals(Piece.BPAWN, piece("e5"));
        assertEquals(2, (int)onMain(() -> activity.trainer.movesPlayed().size()));
        assertNotNull(onMain(() -> action(R.string.repertoire_next)));

        // 2.Qh5 is in the PGN but marked "?": not an accepted answer.
        click("d1"); click("h5");
        assertTrue(feedback(), feedback().startsWith("Q"));
        assertEquals(Piece.WQUEEN, piece("d1"));
        click("g1"); click("f3");
        waitUntil("line complete", () -> activity.trainer.lineFinished());
        assertEquals(context.getString(R.string.repertoire_line_done), feedback());

        // Progress is saved: the start was answered correctly at the first attempt.
        instrumentation.runOnMainSync(() -> instrumentation.callActivityOnPause(activity));
        String saved = preferences.getString(RepertoireTrainerActivity.PREF_PROGRESS + "white", "");
        assertEquals(saved, 1, org.petero.droidfish.book.RepertoireSchedule.fromJson(saved)
                .box("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"));
        instrumentation.runOnMainSync(() -> instrumentation.callActivityOnResume(activity));
    }
}
