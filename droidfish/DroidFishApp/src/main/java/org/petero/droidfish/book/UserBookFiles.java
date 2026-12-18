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

package org.petero.droidfish.book;

import android.content.Context;
import android.net.Uri;
import android.system.ErrnoException;
import android.system.Os;
import android.system.StructStat;

import org.petero.droidfish.FileUtil;
import org.petero.droidfish.R;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Locale;

/** Polyglot (.bin) and Arena (.abk) books copied into app-private storage through
 *  the system file picker, so no all-files storage permission is needed. */
public final class UserBookFiles {
    private static final long MAX_BYTES = 512L * 1024 * 1024;
    /** Arena books keep their move table at entry 900 (28 bytes per entry). */
    private static final long ABK_MIN_BYTES = 900L * 28 + 28;

    public static final String BOOK_DIR = "DroidFish/book";

    private UserBookFiles() { }

    /** Older installations store filenames relative to the shared book directory. */
    public static String resolve(String selection) {
        String name = BookOptions.normalizeFilename(selection);
        if (name.endsWith(":") || new File(name).isAbsolute()) return name;
        return new File(new File(FileUtil.storageRoot(), BOOK_DIR), name).getAbsolutePath();
    }

    /** Cheap identity check on resume. A rename changes the inode even for two
     *  same-size books installed within the same second. Empty means unavailable. */
    public static String version(Context context, String resolved) {
        if ("imported:".equals(resolved))
            return version(LocalBookDatabase.importedFile(context));
        if (resolved.endsWith(":")) return "";
        BookOptions options = new BookOptions();
        options.filename = resolved;
        if (CtgBook.canHandle(options)) {
            String base = resolved.substring(0, resolved.length() - 1);
            String ctg = version(new File(base + "g"));
            String ctb = version(new File(base + "b"));
            String cto = version(new File(base + "o"));
            if (ctg.isEmpty() || ctb.isEmpty() || cto.isEmpty()) return "";
            return ctg + "/" + ctb + "/" + cto;
        }
        if (!PolyglotBook.canHandle(options) && !AbkBook.canHandle(options)) return "";
        return version(new File(resolved));
    }

    private static String version(File file) {
        if (!file.isFile() || !file.canRead()) return "";
        try {
            StructStat stat = Os.stat(file.getPath());
            return stat.st_dev + ":" + stat.st_ino + ":" + stat.st_size + ":" + stat.st_mtime;
        } catch (ErrnoException e) {
            return "";
        }
    }

    public static File directory(Context context) {
        return new File(context.getFilesDir(), "user-books");
    }

    /** True for book formats that are used directly from a single file. */
    public static boolean isBookFileName(String name) {
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".bin") || lower.endsWith(".abk");
    }

    /** CTG books need three companion files, which a single pick cannot supply. */
    public static boolean isCtgFileName(String name) {
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".ctg") || lower.endsWith(".ctb") || lower.endsWith(".cto");
    }

    /** Installed books, sorted by name. */
    public static File[] list(Context context) {
        File[] files = directory(context).listFiles(f -> f.isFile() && isBookFileName(f.getName()));
        if (files == null) return new File[0];
        Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return files;
    }

    /** Safe file name: last path segment, restricted characters, lower-case extension. */
    static String sanitize(String displayName) {
        String name = displayName == null ? "" : displayName;
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot).toLowerCase(Locale.ROOT);
        String base = (dot < 0 ? name : name.substring(0, dot)).replaceAll("[^A-Za-z0-9 ._-]", "_").trim();
        while (base.startsWith(".")) base = base.substring(1);
        if (base.isEmpty()) base = "book";
        if (base.length() > 80) base = base.substring(0, 80);
        return base + ext;
    }

    /** Use the same normalized name in the replacement warning and the actual install. */
    public static File destination(Context context, String displayName) {
        return new File(directory(context), sanitize(displayName));
    }

    /** Copy, validate and atomically install a book. Replaces a book of the same name. */
    public static File install(Context context, Uri uri, String displayName) throws IOException {
        File target = destination(context, displayName);
        String name = target.getName();
        if (!isBookFileName(name)) throw new IOException("Not a Polyglot .bin or Arena .abk book");
        File dir = directory(context);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create book directory");
        File temporary = File.createTempFile("book-", ".tmp", dir);
        try {
            long total = 0;
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                if (in == null) throw LocalBookImporter.userError(R.string.book_import_cannot_open);
                try (FileOutputStream out = new FileOutputStream(temporary)) {
                    byte[] buffer = new byte[65536];
                    int n;
                    while ((n = in.read(buffer)) != -1) {
                        if (Thread.currentThread().isInterrupted()) throw LocalBookImporter.userError(R.string.book_import_cancelled);
                        total += n;
                        if (total > MAX_BYTES) throw new IOException("Book file limit: 512 MB");
                        out.write(buffer, 0, n);
                    }
                    out.getFD().sync();
                }
            }
            validate(name, total);
            if (Thread.currentThread().isInterrupted()) throw LocalBookImporter.userError(R.string.book_import_cancelled);
            if (!temporary.renameTo(target)) throw new IOException("Cannot install book file");
            return target;
        } finally {
            temporary.delete();
        }
    }

    static void validate(String name, long bytes) throws IOException {
        if (name.toLowerCase(Locale.ROOT).endsWith(".bin")) {
            // Polyglot: a sorted array of 16-byte entries.
            if (bytes == 0 || bytes % 16 != 0) throw new IOException("Not a valid Polyglot book");
        } else if (bytes < ABK_MIN_BYTES) {
            throw new IOException("Not a valid Arena book");
        }
    }
}
