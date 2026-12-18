package org.petero.droidfish;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.core.content.FileProvider;
import androidx.test.espresso.intent.Intents;

import org.junit.Test;
import org.petero.droidfish.activities.EditPGNSave;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.intent.matcher.IntentMatchers.hasAction;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.*;

/** Exercise the result handlers on the board, including the saved-game hash. */
public class PgnRecoveryTest extends BoardTestFixture {
    private static final String PREVIOUS = "previous.pgn";
    private static final String LINE = "1. e4 e5 (1... c6 {unsaved line} 2. Nf3) 2. Nf3 *";
    private byte[] before;

    private void edit() {
        main(() -> {
            activity.ctrl.setGameMode(new GameMode(GameMode.EDIT_GAME));
            try {
                activity.ctrl.setFENOrPGN(LINE, true);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            preferences.edit().putString("currentPGNFile", PREVIOUS).apply();
            before = activity.ctrl.toByteArray();
            assertNotNull(before);
            assertTrue(activity.ctrl.getPGN().contains("unsaved line"));
        });
    }

    private void assertUnchanged() {
        main(() -> {
            assertEquals(PREVIOUS, preferences.getString("currentPGNFile", ""));
            assertArrayEquals(before, activity.ctrl.toByteArray());
            assertTrue(activity.ctrl.getPGN().contains("unsaved line"));
        });
    }

    // Wait for the result dialog to be the active window. Espresso can otherwise
    // latch onto the outgoing save activity while it is losing focus.
    private void awaitDialog(int text) {
        String expected = activity.getString(text);
        long end = SystemClock.uptimeMillis() + 10000;
        while (SystemClock.uptimeMillis() < end) {
            AccessibilityNodeInfo root = automation.getRootInActiveWindow();
            if (root != null && !root.findAccessibilityNodeInfosByText(expected).isEmpty())
                return;
            SystemClock.sleep(50);
        }
        fail("Missing dialog: " + expected);
    }

    @Test public void canceledPickersDoNotChangeFileGameOrSaveHash() {
        edit();
        main(() -> {
            for (int code : new int[]{PgnDocuments.IMPORT, PgnDocuments.EXPORT_GAME,
                    PgnDocuments.EXPORT_FILE, DroidFish.RESULT_SAVE_PGN})
                activity.onActivityResult(code, Activity.RESULT_CANCELED, null);
        });
        assertUnchanged();
    }

    @Test public void wholeFilePickerExportsBothGamesAndKeepsDraft() throws Exception {
        edit();
        // Stub only the system picker. Let the board dispatch the actual result
        // and use the app's provider to verify the selected file, not the draft.
        File shared = new File(activity.getFilesDir(), "shared");
        assertTrue(shared.isDirectory() || shared.mkdirs());
        File source = File.createTempFile("games-", ".pgn", activity.getCacheDir());
        File target = File.createTempFile("export-", ".pgn", shared);
        byte[] games = ("[Event \"One\"]\n\n1. d4 *\n\n[Event \"Two\"]\n\n1. c4 *\n")
                .getBytes(StandardCharsets.UTF_8);
        Intents.init();
        try {
            try (FileOutputStream out = new FileOutputStream(source)) {
                out.write(games);
            }
            Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".fileprovider", target);
            Intents.intending(hasAction(Intent.ACTION_CREATE_DOCUMENT))
                    .respondWith(new Instrumentation.ActivityResult(Activity.RESULT_OK, new Intent().setData(uri)));
            Field field = DroidFish.class.getDeclaredField("documents");
            field.setAccessible(true);
            PgnDocuments documents = (PgnDocuments)field.get(activity);
            main(() -> documents.chooseExport(source.getAbsolutePath()));
            long deadline = SystemClock.uptimeMillis() + 10000;
            while (target.length() < games.length && SystemClock.uptimeMillis() < deadline)
                SystemClock.sleep(50);
            assertEquals(games.length, target.length());
            try (DataInputStream in = new DataInputStream(new FileInputStream(target))) {
                byte[] actual = new byte[games.length];
                in.readFully(actual);
                assertArrayEquals(games, actual);
            }
            assertUnchanged();
        } finally {
            Intents.release();
            source.delete();
            target.delete();
        }
    }

    @Test public void providerFailureOffersNewDestinationWithoutChangingGame() {
        edit();
        main(() -> activity.onActivityResult(PgnDocuments.EXPORT_GAME, Activity.RESULT_OK,
                new Intent().setData(Uri.parse("content://pgn.offline/game.pgn"))));
        awaitDialog(R.string.pgn_not_exported);
        onView(withText(R.string.pgn_export_recovery)).check(matches(isDisplayed()));
        onView(withId(android.R.id.button2)).perform(click());
        assertUnchanged();
    }

    @Test public void failedLocalSaveReturnsToBoardWithCopyAction() {
        edit();
        main(() -> {
            File invalid = activity.getCacheDir(); // A directory cannot be a PGN destination.
            Intent i = new Intent(activity, EditPGNSave.class)
                    .setAction("org.petero.droidfish.saveFile")
                    .putExtra("org.petero.droidfish.pathname", invalid.getAbsolutePath())
                    .putExtra("org.petero.droidfish.pgn", new ObjectCache().storeString(activity.ctrl.getPGN()));
            activity.startActivityForResult(i, DroidFish.RESULT_SAVE_PGN);
        });
        awaitDialog(R.string.pgn_save_recovery);
        onView(withText(R.string.pgn_save_copy)).perform(click());
        awaitDialog(R.string.pgn_extension_hint);
        onView(withId(R.id.create_pgn_filename)).check(matches(isDisplayed()));
        onView(withId(android.R.id.button1)).perform(click());
        onView(withText(R.string.pgn_name_required)).check(matches(isDisplayed()));
        onView(withId(android.R.id.button2)).perform(click());
        assertUnchanged();
    }
}
