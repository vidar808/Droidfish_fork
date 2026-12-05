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

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Locale;

/** Copies files chosen in the system file picker into the DroidFish folder tree
 *  ({@link FileUtil#storageRoot()}), so games, positions, books, tablebases and
 *  engines can be used without all-files storage access. */
public final class StorageImport {
    /** Folder (relative to the storage root) for each kind of file. */
    static final String PGN = "DroidFish/pgn", FEN = "DroidFish/epd", BOOK = "DroidFish/book",
            ENGINE = "DroidFish/uci", GTB = "DroidFish/gtb", RTB = "DroidFish/rtb";

    private StorageImport() { }

    /** Destination folder for a file name, or null if the type is not importable. */
    static String folderFor(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".pgn")) return PGN;
        if (n.endsWith(".fen") || n.endsWith(".epd")) return FEN;
        if (n.endsWith(".bin") || n.endsWith(".abk") || n.endsWith(".ctg") ||
            n.endsWith(".ctb") || n.endsWith(".cto")) return BOOK;
        if (n.endsWith(".rtbw") || n.endsWith(".rtbz")) return RTB;
        if (n.matches(".*\\.gtb(\\.(cp[1-4]|bz2|lzf|zip))?")) return GTB;
        if (n.endsWith(".nnue")) return ENGINE;
        // Engine executables usually have no extension.
        if (!n.contains(".")) return ENGINE;
        return null;
    }

    /** Result of an import: counts and the folders that received files. */
    public static final class Result {
        public int imported, skipped, failed;
        public String lastError;
    }

    public static Result importAll(Context context, List<Uri> uris) {
        Result r = new Result();
        File root = FileUtil.storageRoot();
        for (Uri uri : uris) {
            String name = sanitize(displayName(context, uri));
            String folder = folderFor(name);
            if (folder == null) {
                r.skipped++;
                continue;
            }
            try {
                copy(context, uri, new File(new File(root, folder), name));
                r.imported++;
            } catch (IOException e) {
                r.failed++;
                r.lastError = e.getMessage();
            }
        }
        return r;
    }

    /** Safe file name: last path segment, restricted characters, no leading dot. */
    static String sanitize(String displayName) {
        String name = displayName == null ? "" : displayName;
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        name = name.replaceAll("[^A-Za-z0-9 ._+-]", "_").trim();
        while (name.startsWith("."))
            name = name.substring(1);
        if (name.length() > 120)
            name = name.substring(name.length() - 120);
        return name.isEmpty() ? "file" : name;
    }

    static String displayName(Context context, Uri uri) {
        try (Cursor c = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0))
                return c.getString(0);
        } catch (RuntimeException ignore) {
        }
        String last = uri.getLastPathSegment();
        return last == null ? "file" : last;
    }

    /** Copy to a temporary file next to the target, then rename over it. */
    static void copy(Context context, Uri uri, File target) throws IOException {
        File dir = target.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs())
            throw new IOException("Cannot create " + dir);
        File tmp = new File(dir, "." + target.getName() + ".part");
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null)
                throw new IOException("Cannot open " + target.getName());
            try (OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) != -1)
                    out.write(buf, 0, n);
            }
            if (target.exists() && !target.delete())
                throw new IOException("Cannot replace " + target.getName());
            if (!tmp.renameTo(target))
                throw new IOException("Cannot write " + target.getName());
        } finally {
            tmp.delete();
        }
    }

    /** Write text to a document the user created with the system file picker. */
    public static void writeText(Context context, Uri uri, String text) throws IOException {
        try (OutputStream out = context.getContentResolver().openOutputStream(uri, "wt")) {
            if (out == null)
                throw new IOException("Cannot open the selected file");
            out.write(text.getBytes("UTF-8"));
        }
    }
}
