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
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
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

    public static final class Result {
        public int imported, skipped, failed;
        public String lastPgn, failedName;
    }

    public static Result importAll(Context context, List<Uri> uris) {
        Result r = new Result();
        for (Uri uri : uris) {
            String name = null;
            try {
                if (uri == null) throw new IOException("Missing document");
                name = sanitize(displayName(context, uri));
                String folder = folderFor(name);
                if (folder == null) {
                    r.skipped++;
                    continue;
                }
                File dir = new File(FileUtil.storageRoot(), folder);
                File target = new File(dir, name);
                // A re-import must not silently replace a locally annotated game.
                if (PGN.equals(folder)) {
                    for (int i = 2; target.exists(); i++)
                        target = new File(dir, name.substring(0, name.length() - 4) + " (" + i + ").pgn");
                }
                copy(context, uri, target, PGN.equals(folder));
                if (PGN.equals(folder))
                    r.lastPgn = target.getName();
                r.imported++;
            } catch (IOException | RuntimeException e) {
                // Providers can disappear or revoke access between query and open.
                r.failed++;
                r.failedName = name;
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
        }
        String last = uri.getLastPathSegment();
        return last == null ? "file" : last;
    }

    private static long documentLength(Context context, Uri uri) {
        if ("file".equals(uri.getScheme()))
            return new File(uri.getPath()).length();
        try (Cursor cursor = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0))
                return cursor.getLong(0);
        } catch (IllegalArgumentException | UnsupportedOperationException ignored) {
            // Some providers do not expose a size.
        }
        return -1;
    }

    static void copy(Context context, Uri uri, File target, boolean newPgn) throws IOException {
        long expected = documentLength(context, uri);
        FileReplacement.write(target, out -> {
            if (newPgn && target.exists())
                throw new IOException("Name already in use");
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                long length = transfer(in, out, null);
                if ((newPgn && length == 0) || (expected >= 0 && length != expected))
                    throw new IOException("Incomplete document");
            }
        });
    }

    private static long transfer(InputStream in, OutputStream out, MessageDigest digest)
            throws IOException {
        if (in == null) throw new IOException("Document unavailable");
        byte[] buffer = new byte[65536];
        long length = 0;
        int count;
        while ((count = in.read(buffer)) != -1) {
            if (count == 0 || Thread.currentThread().isInterrupted())
                throw new java.io.InterruptedIOException();
            if (out != null) out.write(buffer, 0, count);
            if (digest != null) digest.update(buffer, 0, count);
            length += count;
        }
        return length;
    }

    static final class ExistingDocument extends IOException { }

    public static void writeText(Context context, Uri uri, String text) throws IOException {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        if ("file".equals(uri.getScheme())) {
            FileReplacement.write(new File(uri.getPath()), out -> out.write(data));
            return;
        }
        writeDocument(context, uri, new ByteArrayInputStream(data), data.length);
    }

    static void exportFile(Context context, Uri uri, File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file)) {
            writeDocument(context, uri, in, in.getChannel().size());
        }
    }

    /** SAF has no general atomic replace. Only write to a verified empty document.
     *  Check the very same non-truncating descriptor used for the write, then
     *  read back after close so an incomplete export never reports success. */
    private static void writeDocument(Context context, Uri uri, InputStream in, long expected)
            throws IOException {
        if (expected <= 0 || !"content".equals(uri.getScheme()))
            throw new IOException("Invalid export");
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
        try {
            if (documentLength(context, uri) > 0) throw new ExistingDocument();
            ParcelFileDescriptor fd = context.getContentResolver().openFileDescriptor(uri, "rw");
            if (fd == null) throw new IOException("Document unavailable");
            try (ParcelFileDescriptor.AutoCloseOutputStream out =
                         new ParcelFileDescriptor.AutoCloseOutputStream(fd)) {
                long size = fd.getStatSize();
                if (size > 0) throw new ExistingDocument();
                if (size < 0) throw new IOException("Unknown document size");
                if (transfer(in, out, digest) != expected)
                    throw new IOException("Incomplete source");
                out.getFD().sync();
            }
            byte[] sent = digest.digest();
            try (InputStream check = context.getContentResolver().openInputStream(uri)) {
                if (transfer(check, null, digest) != expected ||
                        !MessageDigest.isEqual(sent, digest.digest()))
                    throw new IOException("Could not verify export");
            }
        } catch (RuntimeException e) {
            throw new IOException("Document unavailable", e);
        }
    }
}
