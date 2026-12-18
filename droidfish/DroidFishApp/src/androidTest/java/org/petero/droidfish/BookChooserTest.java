package org.petero.droidfish;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.net.Uri;
import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.espresso.Root;
import androidx.test.espresso.intent.Intents;

import org.hamcrest.Matcher;
import org.junit.Test;
import org.petero.droidfish.activities.BookChooser;
import org.petero.droidfish.book.UserBookFiles;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static androidx.test.espresso.Espresso.onData;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.intent.matcher.IntentMatchers.hasAction;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.RootMatchers.withDecorView;
import static androidx.test.espresso.matcher.ViewMatchers.hasDescendant;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.hasToString;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.*;

public class BookChooserTest extends BoardTestFixture {
    private String selected() {
        return preferences.getString("bookFile", "");
    }

    private AlertDialog showChooser(Runnable onSelected) {
        AtomicReference<AlertDialog> shown = new AtomicReference<>();
        main(() -> {
            AlertDialog dialog = new BookChooser(activity).create(false, onSelected);
            dialog.show();
            shown.set(dialog);
        });
        return shown.get();
    }

    private void choose(AlertDialog chooser, String row) {
        onData(is(row)).inRoot(withDecorView(is(chooser.getWindow().getDecorView()))).perform(click());
    }

    // Import runs on a worker. The outgoing activity or the previous dialog may
    // still be visible. Only wait for a dialog with this action, never replay it.
    private void positiveButton(int label) {
        dialogButton(android.R.id.button1, label, label);
    }

    private void dialogButton(int id, int label, int identifyingAction) {
        Matcher<View> button = allOf(withId(id), withText(label));
        Matcher<View> action = allOf(withId(android.R.id.button1), withText(identifyingAction));
        Matcher<Root> dialog = allOf(isDialog(), withDecorView(hasDescendant(action)));
        TestWindows.retry(() -> onView(button).inRoot(dialog).check(matches(isDisplayed())));
        onView(button).inRoot(dialog).perform(click());
    }

    private void openFromBoard() {
        onView(withId(R.id.white_clock)).perform(click());
        // The drawer is there but hidden until it starts to slide in
        TestWindows.retry(() -> onData(hasToString(activity.getString(R.string.option_select_book)))
                .inAdapterView(withId(R.id.left_drawer)).perform(click()));
        onView(withText(R.string.book_for_play)).inRoot(isDialog()).check(matches(isDisplayed()));
    }

    private static File testBook(Activity context) throws Exception {
        File dir = UserBookFiles.directory(context);
        assertTrue(dir.mkdirs() || dir.isDirectory());
        File book = File.createTempFile("qa-", ".bin", dir);
        writeBook(book);
        return book;
    }

    // One Polyglot record for e2-e4 in the starting position.
    private static final byte[] RECORD = ByteBuffer.allocate(16).putLong(0x463b96181691fc9cL)
            .putShort((short)(12 * 64 + 28)).putShort((short)1).putInt(0).array();

    private static void writeBook(File file) throws Exception {
        try (FileOutputStream out = new FileOutputStream(file)) { out.write(RECORD); }
    }

    @Test public void missingSelectionIsVisibleAndCanBeChangedWithoutEnablingOnlinePlay() {
        String saved = "test-missing-36.bin";
        preferences.edit().putString("bookFile", saved)
                .putBoolean("lichessExplorer", true).putString("lichessApiToken", "").commit();
        for (boolean strict : new boolean[]{false, true}) {
            preferences.edit().putBoolean("bookUserOnly", strict).commit();
            main(() -> {
                AlertDialog dialog = new BookChooser(activity).create(false, () -> fail("Cancelled"));
                dialog.show();
                try {
                    ListView list = dialog.getListView();
                    String row = list.getItemAtPosition(list.getCheckedItemPosition()).toString();
                    assertEquals(activity.getString(strict ? R.string.book_missing_strict
                            : R.string.book_missing_fallback, saved), row);
                    assertEquals(activity.getString(R.string.explorer_import),
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
                    for (int i = 0; i < list.getCount(); i++) {
                        String name = list.getItemAtPosition(i).toString();
                        assertNotEquals(activity.getString(R.string.explorer_online_book), name);
                        assertNotEquals(activity.getString(R.string.import_book_file), name);
                    }
                } finally { dialog.cancel(); }
            });
            assertEquals(saved, selected());
        }
        AtomicInteger applied = new AtomicInteger();
        AlertDialog chooser = showChooser(applied::incrementAndGet);
        choose(chooser, activity.getString(R.string.explorer_local_book));
        TestWindows.awaitFocus(instrumentation, activity);
        assertEquals(1, applied.get());
        assertEquals("local:", selected());
    }

    @Test public void vanishedFileRestoresRadioAndCanBeRetried() throws Exception {
        File book = testBook(activity);
        AtomicInteger applied = new AtomicInteger();
        try {
            AlertDialog chooser = showChooser(applied::incrementAndGet);
            String label = activity.getString(R.string.book_installed_name, book.getName());
            assertTrue(book.delete());
            choose(chooser, label);
            positiveButton(android.R.string.ok);
            String warning = activity.getString(R.string.book_unavailable, book.getName());
            main(() -> {
                ListView list = chooser.getListView();
                assertEquals(1, list.getCheckedItemCount());
                assertEquals(activity.getString(R.string.no_book), list.getItemAtPosition(list.getCheckedItemPosition()));
            });
            assertEquals(0, applied.get());
            assertEquals("nobook:", selected());
            writeBook(book);
            choose(chooser, warning);
            TestWindows.awaitFocus(instrumentation, activity);
            assertEquals(1, applied.get());
            assertEquals(book.getAbsolutePath(), selected());
        } finally {
            book.delete();
        }
    }

    @Test public void savedFileVanishingUpdatesFallbackWithoutChangingTheSelection() throws Exception {
        File book = testBook(activity);
        try {
            preferences.edit().putString("bookFile", book.getAbsolutePath()).putBoolean("bookUserOnly", false).commit();
            AlertDialog chooser = showChooser(() -> fail("Unavailable book selected"));
            String label = activity.getString(R.string.book_installed_name, book.getName()) +
                    "\n" + activity.getString(R.string.book_fallback);
            assertTrue(book.delete());
            choose(chooser, label);
            positiveButton(android.R.string.ok);
            main(() -> {
                ListView list = chooser.getListView();
                assertEquals(activity.getString(R.string.book_missing_fallback, book.getName()),
                        list.getItemAtPosition(list.getCheckedItemPosition()));
            });
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            TestWindows.awaitFocus(instrumentation, activity);
            assertEquals(book.getAbsolutePath(), selected());
        } finally {
            book.delete();
        }
    }

    @Test public void boardCancelRechecksActiveFileAndRefreshesHint() throws Exception {
        File book = testBook(activity);
        try {
            openFromBoard();
            String label = activity.getString(R.string.book_installed_name, book.getName());
            onData(is(label)).inRoot(isDialog()).perform(click());
            TestWindows.awaitFocus(instrumentation, activity);
            assertEquals(book.getAbsolutePath(), selected());
            openFromBoard();
            assertTrue(book.delete());
            dialogButton(android.R.id.button2, R.string.book_cancel, R.string.explorer_import);
            TestWindows.awaitFocus(instrumentation, activity);
            assertEquals(book.getAbsolutePath(), selected());
            main(() -> {
                TextView panel = activity.findViewById(R.id.thinking);
                String text = panel.getText().toString();
                int message = preferences.getBoolean("bookUserOnly", false)
                        ? R.string.book_missing_strict : R.string.book_missing_fallback;
                assertTrue(text, text.contains(activity.getString(message, book.getName())));
            });
        } finally {
            book.delete();
        }
    }

    @Test public void menuKeyAfterTouchMovesTheCursorIntoTheDrawer() {
        openFromBoard();
        onData(is(activity.getString(R.string.no_book))).inRoot(isDialog()).perform(click());
        TestWindows.awaitFocus(instrumentation, activity);
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_MENU);
        onView(withId(R.id.left_drawer)).check(matches(isDisplayed()));
        ListView list = activity.findViewById(R.id.left_drawer);
        // The drawer takes the focus when it has slid in, which Espresso does not wait for.
        boolean[] focused = new boolean[1];
        for (long deadline = android.os.SystemClock.uptimeMillis() + 5000;
                !focused[0] && android.os.SystemClock.uptimeMillis() < deadline; ) {
            main(() -> focused[0] = list.hasFocus());
            if (!focused[0])
                android.os.SystemClock.sleep(50);
        }
        assertTrue("The drawer should receive navigation keys", focused[0]);
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_MOVE_HOME);
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
        main(() -> assertEquals(1, list.getSelectedItemPosition()));
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        assertEquals("nobook:", selected());
    }

    @Test public void keyboardBrowsesWithoutSelectingAndBackReturnsToBoard() {
        instrumentation.setInTouchMode(false);
        AtomicInteger applied = new AtomicInteger();
        for (boolean commit : new boolean[]{false, true}) {
            AlertDialog chooser = showChooser(applied::incrementAndGet);
            onView(withText(R.string.no_book)).inRoot(withDecorView(is(chooser.getWindow().getDecorView())))
                    .check(matches(isDisplayed()));
            main(() -> assertEquals(activity.getString(R.string.no_book), chooser.getListView().getSelectedItem()));
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP);
            main(() -> {
                ListView list = chooser.getListView();
                assertEquals(activity.getString(R.string.eco_book), list.getSelectedItem());
                assertEquals(activity.getString(R.string.no_book), list.getItemAtPosition(list.getCheckedItemPosition()));
            });
            assertEquals("nobook:", selected());
            instrumentation.sendKeyDownUpSync(commit ? KeyEvent.KEYCODE_ENTER : KeyEvent.KEYCODE_BACK);
            TestWindows.awaitFocus(instrumentation, activity);
            assertEquals(commit ? 1 : 0, applied.get());
            assertEquals(commit ? "eco:" : "nobook:", selected());
        }
    }

    @Test public void failedReplacementKeepsWorkingBookAndReturnsToBoard() throws Exception {
        File book = testBook(activity);
        preferences.edit().putString("bookFile", book.getAbsolutePath()).commit();
        File bad = new File(activity.getCacheDir(), book.getName());
        boolean created = false;
        Intents.init();
        try {
            created = bad.createNewFile();
            assertTrue(created);
            Intents.intending(hasAction(Intent.ACTION_OPEN_DOCUMENT))
                    .respondWith(new Instrumentation.ActivityResult(Activity.RESULT_OK,
                            new Intent().setData(Uri.fromFile(bad))));
            openFromBoard();
            positiveButton(R.string.explorer_import);
            positiveButton(R.string.book_replace);
            dialogButton(android.R.id.button2, R.string.book_cancel, R.string.book_retry);
            TestWindows.awaitFocus(instrumentation, activity);
            Intents.intended(hasAction(Intent.ACTION_OPEN_DOCUMENT));
            assertEquals(book.getAbsolutePath(), selected());
            try (DataInputStream in = new DataInputStream(new FileInputStream(book))) {
                byte[] data = new byte[RECORD.length];
                in.readFully(data);
                assertArrayEquals(RECORD, data);
                assertEquals(-1, in.read());
            }
        } finally {
            Intents.release();
            book.delete();
            if (created) bad.delete();
        }
    }

    @Test public void onlineChoiceNeedsBothTokenAndOptInAndNeverShowsTheToken() {
        for (boolean enabled : new boolean[]{false, true}) {
            preferences.edit().putBoolean("lichessExplorer", enabled)
                    .putString("lichessApiToken", "test-placeholder").commit();
            main(() -> {
                AlertDialog dialog = new BookChooser(activity).create(false, () -> fail("Cancelled"));
                dialog.show();
                try {
                    ListView list = dialog.getListView();
                    boolean found = false;
                    for (int i = 0; i < list.getCount(); i++) {
                        String row = list.getItemAtPosition(i).toString();
                        assertFalse(row.contains("test-placeholder"));
                        if (row.equals(activity.getString(R.string.explorer_online_book))) found = true;
                    }
                    assertEquals(enabled, found);
                } finally { dialog.cancel(); }
            });
        }
    }

    @Test public void returningFromSettingsShowsMissingFileAndChooserLink() {
        Activity settings = instrumentation.startActivitySync(
                new Intent(activity, org.petero.droidfish.activities.Preferences.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            TestWindows.awaitFocus(instrumentation, settings);
            preferences.edit().putString("bookFile", "qa-missing.bin").commit();
        } finally { TestWindows.finishAndWait(instrumentation, settings); }
        TestWindows.awaitFocus(instrumentation, activity);
        instrumentation.waitForIdleSync();
        main(() -> {
            TextView panel = activity.findViewById(R.id.thinking);
            Spanned value = (Spanned) panel.getText();
            assertTrue(value.toString(), value.toString().contains("qa-missing.bin"));
            assertTrue(value.getSpans(0, value.length(), ClickableSpan.class).length > 0);
        });
    }

    @Test public void legacyPathsResolveAndIncompleteCtgBooksAreUnavailable() throws Exception {
        String path = UserBookFiles.resolve("lines.ctg");
        assertEquals(new File(new File(FileUtil.storageRoot(), "DroidFish/book"), "lines.ctg").getPath(), path);
        assertEquals(path, UserBookFiles.resolve(path));
        assertEquals("local:", UserBookFiles.resolve("internal:"));
        File book = File.createTempFile("companion-", ".ctg", activity.getCacheDir());
        String basename = book.getPath().substring(0, book.getPath().length() - 1);
        File b = new File(basename + "b"), o = new File(basename + "o");
        try {
            assertTrue(UserBookFiles.version(activity, book.getPath()).isEmpty());
            assertTrue(b.createNewFile());
            assertTrue(o.createNewFile());
            assertFalse(UserBookFiles.version(activity, book.getPath()).isEmpty());
            assertTrue(o.delete());
            assertTrue(UserBookFiles.version(activity, book.getPath()).isEmpty());
        } finally { book.delete(); b.delete(); o.delete(); }
    }

    @Test public void cancelFromChooserReturnsToBoardAndKeepsSelection() {
        Intents.init();
        try {
            Intents.intending(hasAction(Intent.ACTION_OPEN_DOCUMENT))
                    .respondWith(new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null));
            showChooser(() -> fail("Import must not select a row"));
            positiveButton(R.string.explorer_import);
            instrumentation.waitForIdleSync();
            TestWindows.awaitFocus(instrumentation, activity);
            Intents.intended(hasAction(Intent.ACTION_OPEN_DOCUMENT));
            assertEquals("nobook:", selected());
        } finally { Intents.release(); }
    }

    @Test public void invalidBinaryOffersRetryWithoutChangingSelection() throws Exception {
        File bad = File.createTempFile("invalid-book-", ".bin", activity.getCacheDir());
        try (FileOutputStream output = new FileOutputStream(bad)) { output.write(1); }
        Intents.init();
        try {
            Intents.intending(hasAction(Intent.ACTION_OPEN_DOCUMENT))
                    .respondWith(new Instrumentation.ActivityResult(Activity.RESULT_OK,
                            new Intent().setData(Uri.fromFile(bad))));
            showChooser(() -> fail("Import must not select a row"));
            positiveButton(R.string.explorer_import);
            positiveButton(R.string.book_install);
            positiveButton(R.string.book_retry);
            // Both windows have a Cancel button. Wait for the second review.
            dialogButton(android.R.id.button2, R.string.book_cancel, R.string.book_install);
            TestWindows.awaitFocus(instrumentation, activity);
            Intents.intended(hasAction(Intent.ACTION_OPEN_DOCUMENT), Intents.times(2));
            assertEquals("nobook:", selected());
            assertFalse(UserBookFiles.destination(activity, bad.getName()).exists());
        } finally {
            Intents.release();
            bad.delete();
        }
    }
}
