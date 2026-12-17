package org.petero.droidfish;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.net.Uri;
import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.espresso.intent.Intents;

import org.junit.Test;
import org.petero.droidfish.activities.BookChooser;
import org.petero.droidfish.book.UserBookFiles;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicBoolean;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.intent.matcher.IntentMatchers.hasAction;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.*;

public class BookChooserTest extends BoardTestFixture {
    private String selected() {
        return preferences.getString("bookFile", "");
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
        AtomicBoolean applied = new AtomicBoolean();
        main(() -> new BookChooser(activity).create(false, () -> applied.set(true)).show());
        onView(withText(R.string.explorer_local_book)).perform(click());
        assertTrue(applied.get());
        assertEquals("local:", selected());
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
            main(() -> BookChooser.startImport(activity, false));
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
            main(() -> BookChooser.startImport(activity, false));
            TestWindows.retry(() -> onView(withText(R.string.book_install)).perform(click()));
            TestWindows.retry(() -> onView(withText(R.string.book_retry)).perform(click()));
            TestWindows.retry(() -> onView(withText(android.R.string.cancel)).perform(click()));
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
