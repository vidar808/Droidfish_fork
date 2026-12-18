package org.petero.droidfish.activities;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.Toast;

import org.petero.droidfish.DroidFishApp;
import org.petero.droidfish.FileUtil;
import org.petero.droidfish.R;
import org.petero.droidfish.book.BookOptions;
import org.petero.droidfish.book.UserBookFiles;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** One set of source names and availability rules for Settings and the board. */
public final class BookChooser {
    private final Activity activity;
    private final SharedPreferences prefs;
    private final String selected;
    private final boolean online, strict;

    public BookChooser(Activity activity) {
        this.activity = activity;
        prefs = PreferenceManager.getDefaultSharedPreferences(activity);
        selected = UserBookFiles.resolve(prefs.getString("bookFile", BookOptions.DEFAULT_FILENAME));
        online = prefs.getBoolean("lichessExplorer", false)
                && !prefs.getString("lichessApiToken", "").isEmpty();
        strict = prefs.getBoolean("bookUserOnly", false);
    }

    public static void startImport(Activity activity, boolean flipped) {
        activity.startActivity(new Intent(activity, OpeningExplorerActivity.class)
                .putExtra(OpeningExplorerActivity.EXTRA_START_IMPORT, true)
                .putExtra(OpeningExplorerActivity.EXTRA_RETURN_AFTER_IMPORT, true)
                .putExtra("flipped", flipped));
    }

    private boolean available(String source) {
        switch (source) {
        case BookOptions.DEFAULT_FILENAME: case "nobook:": case "eco:": return true;
        case "lichess:": return online;
        default: return !UserBookFiles.version(activity, source).isEmpty();
        }
    }

    static String collectionName(Context context) {
        String name = PreferenceManager.getDefaultSharedPreferences(context)
                .getString("importedBookName", "");
        return name.isEmpty() ? context.getString(R.string.explorer_imported_book) : name;
    }

    private String label(String source) {
        switch (source) {
        case BookOptions.DEFAULT_FILENAME: return activity.getString(R.string.explorer_local_book);
        case "imported:": return collectionName(activity);
        case "eco:": return activity.getString(R.string.eco_book);
        case "nobook:": return activity.getString(R.string.no_book);
        case "lichess:": return activity.getString(R.string.explorer_online_book);
        default:
            File file = new File(source);
            if (UserBookFiles.directory(activity).equals(file.getParentFile()) && file.isFile())
                return activity.getString(R.string.book_installed_name, file.getName());
            return file.getName();
        }
    }

    public String warning() {
        if (available(selected)) return "";
        return activity.getString(strict ? R.string.book_missing_strict : R.string.book_missing_fallback,
                label(selected));
    }

    String summary() {
        String warning = warning();
        if (!warning.isEmpty()) return warning;
        if ("nobook:".equals(selected) || BookOptions.DEFAULT_FILENAME.equals(selected))
            return label(selected);
        return label(selected) + "\n" + activity.getString(strict ? R.string.book_strict : R.string.book_fallback);
    }

    public AlertDialog create(boolean flipped, Runnable onSelected) {
        List<String> choices = new ArrayList<>();
        choices.add(BookOptions.DEFAULT_FILENAME);
        if (available("imported:")) choices.add("imported:");
        for (File file : UserBookFiles.list(activity)) choices.add(file.getAbsolutePath());
        for (String name : FileUtil.findFilesInDirectory(UserBookFiles.BOOK_DIR,
                path -> path.endsWith(".ctg") || path.endsWith(".bin") || path.endsWith(".abk"))) {
            if (available(UserBookFiles.resolve(name))) choices.add(name);
        }
        choices.add("eco:");
        choices.add("nobook:");
        if (online) choices.add("lichess:");

        int checked = -1;
        List<String> labels = new ArrayList<>();
        for (String choice : choices) {
            String source = UserBookFiles.resolve(choice);
            if (source.equals(selected)) checked = labels.size();
            labels.add(source.equals(selected) ? summary() : label(source));
        }
        // Keep the saved selection visible even for custom paths and unavailable files.
        if (checked < 0) {
            checked = 0;
            choices.add(0, selected);
            labels.add(0, summary());
        }
        ArrayAdapter<String> rows = new ArrayAdapter<String>(activity,
                android.R.layout.select_dialog_singlechoice, labels) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                TextView row = (TextView) super.getView(position, convertView, parent);
                row.setSingleLine(false);
                row.setEllipsize(null);
                return row;
            }
        };
        final int savedRow = checked;
        AlertDialog chooser = new AlertDialog.Builder(activity)
                .setTitle(R.string.book_for_play)
                .setSingleChoiceItems(rows, savedRow, (dialog, item) -> {
                    String choice = choices.get(item);
                    String resolved = UserBookFiles.resolve(choice);
                    if (!available(resolved)) {
                        // ListView already checked the tapped row. A file can disappear
                        // while this window is open, including the current book.
                        ((AlertDialog) dialog).getListView().setItemChecked(savedRow, true);
                        String message = activity.getString(R.string.book_unavailable, label(resolved));
                        labels.set(item, message);
                        labels.set(savedRow, summary());
                        rows.notifyDataSetChanged();
                        new AlertDialog.Builder(activity)
                                .setMessage(message)
                                .setPositiveButton(android.R.string.ok, null).show();
                        return;
                    }
                    boolean changed = !resolved.equals(selected);
                    if (changed) prefs.edit().putString("bookFile", choice).apply();
                    onSelected.run();
                    dialog.dismiss();
                    if (changed) {
                        String confirmation = "nobook:".equals(resolved)
                                ? activity.getString(R.string.book_play_off)
                                : activity.getString(R.string.book_play_selected, label(resolved));
                        DroidFishApp.toast(confirmation, Toast.LENGTH_SHORT);
                    }
                })
                .setNegativeButton(R.string.book_cancel, (d, which) -> d.cancel())
                .setPositiveButton(R.string.explorer_import, (d, which) -> startImport(activity, flipped))
                .create();
        chooser.setOnShowListener(d -> {
            // A checked radio button and the keyboard cursor are independent.
            if (!chooser.getListView().isInTouchMode())
                chooser.getListView().setSelection(savedRow);
        });
        return chooser;
    }
}
