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

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** System file picker for imports and non-destructive exports. */
final class PgnDocuments {
    // Request 15 belongs to the connection test in DroidFish.onActivityResult.
    static final int IMPORT = 13, EXPORT_GAME = 14, EXPORT_FILE = 16;
    private static final String SOURCE = "pgnExportSource";
    private final Activity activity;
    private final Runnable openGames;
    private final GameText game;
    private String pendingFile;

    interface GameText {
        String get();
    }

    PgnDocuments(Activity activity, Bundle state, GameText game, Runnable openGames) {
        this.activity = activity;
        this.game = game;
        this.openGames = openGames;
        pendingFile = state == null ? null : state.getString(SOURCE);
    }

    void saveState(Bundle state) {
        state.putString(SOURCE, pendingFile);
    }

    void pickImports() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        launch(i, IMPORT);
    }

    void chooseExport(String source) {
        pendingFile = source;
        String name = source == null ? "game.pgn" : new File(source).getName();
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/x-chess-pgn");
        i.putExtra(Intent.EXTRA_TITLE, name);
        launch(i, source == null ? EXPORT_GAME : EXPORT_FILE);
    }

    private void launch(Intent i, int code) {
        try {
            activity.startActivityForResult(i, code);
        } catch (ActivityNotFoundException | SecurityException e) {
            pendingFile = null;
            DroidFishApp.toast(R.string.no_file_picker, Toast.LENGTH_LONG);
        }
    }

    void result(int request, int result, Intent data) {
        String file = request == EXPORT_FILE ? pendingFile : null;
        pendingFile = null;
        if (result != Activity.RESULT_OK) return;
        Context app = activity.getApplicationContext();
        if (request == IMPORT) {
            List<Uri> uris = new ArrayList<>();
            if (data != null && data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++)
                    uris.add(data.getClipData().getItemAt(i).getUri());
            }
            if (uris.isEmpty())
                uris.add(data == null ? null : data.getData());
            new Thread(() -> {
                StorageImport.Result summary = StorageImport.importAll(app, uris);
                activity.runOnUiThread(() -> showImports(summary));
            }, "StorageImport").start();
            return;
        }
        if (request == EXPORT_FILE && file == null) {
            DroidFishApp.toast(R.string.pgn_open_failed, Toast.LENGTH_LONG);
            return;
        }
        Uri uri = data == null ? null : data.getData();
        String text = file == null ? game.get() : null;
        new Thread(() -> {
            int error = 0;
            try {
                if (uri == null || !"content".equals(uri.getScheme()))
                    throw new IOException("No document");
                if (file == null)
                    StorageImport.writeText(app, uri, text);
                else
                    StorageImport.exportFile(app, uri, new File(file));
            } catch (StorageImport.ExistingDocument e) {
                error = R.string.pgn_existing_document;
            } catch (IOException | SecurityException e) {
                error = R.string.pgn_export_recovery;
            }
            int message = error;
            activity.runOnUiThread(() -> showExport(file, message));
        }, "ExportPGN").start();
    }

    private void showImports(StorageImport.Result r) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        String text = activity.getString(R.string.files_imported, r.imported);
        if (r.lastPgn != null)
            text += "\n" + activity.getString(R.string.pgn_local_copy, r.lastPgn);
        if (r.skipped > 0)
            text += "\n" + activity.getString(R.string.files_skipped, r.skipped);
        if (r.failed > 0) {
            text += "\n" + activity.getString(R.string.pgn_import_failed, r.failed);
            if (r.failedName != null)
                text += " (" + r.failedName + ")";
            text += "\n\n" + activity.getString(R.string.pgn_import_recovery);
        }
        if (r.failed == 0 && r.lastPgn == null) {
            DroidFishApp.toast(text, Toast.LENGTH_LONG);
            return;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(activity)
                .setTitle(R.string.pgn_import_result).setMessage(text)
                .setNegativeButton(android.R.string.ok, null);
        if (r.failed > 0)
            b.setPositiveButton(R.string.pgn_choose_files, (dialog, which) -> pickImports());
        if (r.lastPgn != null)
            b.setNeutralButton(R.string.pgn_open_games, (dialog, which) -> openGames.run());
        b.show();
    }

    private void showExport(String file, int error) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        if (error == 0) {
            DroidFishApp.toast(file == null ? R.string.game_exported : R.string.pgn_exported,
                    Toast.LENGTH_SHORT);
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.pgn_not_exported).setMessage(error)
                .setPositiveButton(R.string.pgn_choose_new, (dialog, which) -> chooseExport(file))
                .setNegativeButton(R.string.cancel, null).show();
    }
}
