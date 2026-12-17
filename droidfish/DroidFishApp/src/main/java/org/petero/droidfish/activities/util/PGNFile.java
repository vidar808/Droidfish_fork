/*
    DroidFish - An Android chess program.
    Copyright (C) 2011-2013  Peter Österlund, peterosterlund2@gmail.com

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

package org.petero.droidfish.activities.util;

import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.petero.droidfish.DroidFishApp;
import org.petero.droidfish.FileReplacement;
import org.petero.droidfish.R;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.ContentResolver;
import android.net.Uri;
import android.widget.Toast;

public class PGNFile {
    private final File fileName;
    private byte[] indexedContent;
    private Uri contentUri;
    private ContentResolver resolver;

    public PGNFile(String fileName) {
        this.fileName = new File(fileName);
    }

    /** Read-only document. Edit an imported local copy, then export to a new document. */
    public PGNFile(Uri uri, ContentResolver resolver) {
        this.fileName = null;
        this.contentUri = uri;
        this.resolver = resolver;
    }

    /** Returns true if this PGNFile uses a content:// URI. */
    public boolean isContentUri() {
        return contentUri != null;
    }

    public String getName() {
        if (contentUri != null)
            return contentUri.toString();
        return fileName.getAbsolutePath();
    }

    public static final class GameInfo {
        public String info = "";
        public long startPos;
        public long endPos;

        public GameInfo setNull(long currPos) {
            info = null;
            startPos = currPos;
            endPos = currPos;
            return this;
        }

        public boolean isNull() { return info == null; }

        public String toString() {
            if (info == null)
                return "--";
            return info;
        }
    }

    private final static class HeaderInfo {
        int gameNo;
        String event = "";
        String site = "";
        String date = "";
        String round = "";
        String white = "";
        String black = "";
        String result = "";

        HeaderInfo(int gameNo) {
            this.gameNo = gameNo;
        }

        public String toString() {
            StringBuilder info = new StringBuilder(128);
            info.append(gameNo);
            info.append(". ");
            info.append(white);
            info.append(" - ");
            info.append(black);
            if (date.length() > 0) {
                info.append(' ');
                info.append(date);
            }
            if (round.length() > 0) {
                info.append(' ');
                info.append(round);
            }
            if (event.length() > 0) {
                info.append(' ');
                info.append(event);
            }
            if (site.length() > 0) {
                info.append(' ');
                info.append(site);
            }
            info.append(' ');
            info.append(result);
            return info.toString();
        }
    }

    private static class BytesToString {
        private byte[] buf = new byte[256];
        private int len = 0;

        public void write(int c) {
            if (len < 256)
                buf[len++] = (byte)c;
        }
        public void reset() {
            len = 0;
        }
        @Override
        public String toString() {
            return new String(buf, 0, len);
        }
    }
    
    private static class BufferedInput implements Closeable {
        private byte buf[] = new byte[8192];
        private int bufLen = 0;
        private int pos = 0;
        private InputStream is;
        public BufferedInput(InputStream is) {
            this.is = is;
        }
        public int read() throws IOException {
            if (pos >= bufLen) {
                int len = is.read(buf);
                if (len <= 0)
                    return -1;
                pos = 0;
                bufLen = len;
            }
            return buf[pos++] & 0xff;
        }
        @Override
        public void close() {
            try {
                is.close();
            } catch (IOException ignore) {
            }
        }
    }

    private static class ProgressHandler {
        final ProgressDialog progress;
        final Activity activity;
        int percent = -1;
        long fileLen = -1;

        ProgressHandler(File file, Activity activity, ProgressDialog progress) {
            this.activity = activity;
            this.progress = progress;
            try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
                fileLen = raf.length();
            } catch (IOException ignore) {
            }
        }

        void reportProgress(long nRead) {
            int newPercent = fileLen > 0 ? (int)(nRead * 100 / fileLen) : 0;
            if (newPercent > percent) {
                percent = newPercent;
                activity.runOnUiThread(() -> progress.setProgress(newPercent));
            }
        }
    }

    public static class NotPgnFile extends IOException {
        NotPgnFile() {
            super("");
        }
    }

    public static class CancelException extends IOException {
        CancelException() {
            super("");
        }
    }

    /** Return info about all PGN games in a file. */
    public ArrayList<GameInfo> getGameInfo(Activity activity,
                                           ProgressDialog progress) throws IOException {
        if (activity == null || progress == null || isContentUri())
            return getGameInfoFromFile(null, -1);
        ProgressHandler handler = new ProgressHandler(fileName, activity, progress);
        return getGameInfoFromFile(handler, -1);
    }

    /** Return info about up to "maxGames" PGN games in a file. */
    public ArrayList<GameInfo> getGameInfo(int maxGames) throws IOException {
        return getGameInfoFromFile(null, maxGames);
    }

    public static ArrayList<GameInfo> getGameInfo(String pgnData, int maxGames) {
        try (InputStream is = new ByteArrayInputStream(pgnData.getBytes("UTF-8"))) {
            return getGameInfo(is, null, maxGames);
        } catch (IOException ex) {
            return new ArrayList<>();
        }
    }

    private ArrayList<GameInfo> getGameInfoFromFile(ProgressHandler progress,
                                                    int maxGames) throws IOException {
        try (InputStream is = openInputStream()) {
            if (maxGames > 0 || isContentUri())
                return getGameInfo(is, progress, maxGames);
            // A game selection contains byte offsets. Bind them to these exact bytes.
            MessageDigest digest = sha256();
            ArrayList<GameInfo> games = getGameInfo(new DigestInputStream(is, digest), progress, maxGames);
            indexedContent = digest.digest();
            return games;
        } catch (RuntimeException e) {
            throw new IOException("Cannot read PGN", e);
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    /** Open an InputStream for this PGN file (File or content:// URI). */
    private InputStream openInputStream() throws IOException {
        if (contentUri != null && resolver != null) {
            InputStream is = resolver.openInputStream(contentUri);
            if (is == null)
                throw new IOException("Cannot open content URI: " + contentUri);
            return is;
        }
        return new FileInputStream(fileName);
    }

    /** Return info about PGN games in a file. */
    private static ArrayList<GameInfo> getGameInfo(InputStream is, ProgressHandler progress,
                                                   int maxGames) throws IOException {
        ArrayList<GameInfo> gamesInFile = new ArrayList<>();
        long nRead = 0;
        try (BufferedInput f = new BufferedInput(is)) {
            GameInfo gi = null;
            HeaderInfo hi = null;
            boolean inHeader = false;
            boolean inHeaderSection = false;
            long filePos = 0;
            int gameNo = 1;

            final int INITIAL       = 0;
            final int NORMAL        = 1;
            final int BRACE_COMMENT = 2;
            final int LINE_COMMENT  = 3;
            final int STRING        = 4;
            final int STRING_ESCAPE = 5;
            final int HEADER        = 6;
            final int HEADER_SYMBOL = 7;
            final int EOF           = 8;
            int state = INITIAL;

            boolean firstColumn = true;
            BytesToString lastSymbol = new BytesToString();
            BytesToString lastString = new BytesToString();
            while (state != EOF) {
                filePos = nRead;
                int c = f.read();
                nRead++;

                if (c == -1) {
                    state = EOF;
                    continue;
                }

                if (firstColumn) { // Handle % escape mechanism
                    if (c == '%') {
                        state = LINE_COMMENT;
                        continue;
                    }
                }
                firstColumn = (c == '\n' || c == '\r');

                switch (state) {
                case BRACE_COMMENT:
                    if (c == '}')
                        state = NORMAL;
                    break;
                case LINE_COMMENT:
                    if (c == '\n' || c == '\r')
                        state = NORMAL;
                    break;
                case STRING:
                    if (c == '"')
                        state = NORMAL;
                    else if (c == '\\')
                        state = STRING_ESCAPE;
                    else
                        lastString.write(c);
                    break;
                case STRING_ESCAPE:
                    lastString.write(c);
                    state = STRING;
                    break;
                case HEADER_SYMBOL:
                    switch (c) {
                    case '"':
                        state = STRING;
                        lastString.reset();
                        break;
                    case ' ': case '\n': case '\r': case '\t': case 160: case ']':
                        state = NORMAL;
                        break;
                    default:
                        lastSymbol.write(c);
                        break;
                    }
                    break;
                case HEADER:
                case INITIAL:
                case NORMAL:
                    switch (c) {
                    case -1:
                        state = EOF;
                        break;
                    case '[':
                        state = HEADER;
                        inHeader = true;
                        break;
                    case ']':
                        if (inHeader) {
                            inHeader = false;
                            String tag = lastSymbol.toString();
                            String value = lastString.toString();
                            if ("Event".equals(tag)) {
                                hi.event = value.equals("?") ? "" : value;
                            } else if ("Site".equals(tag)) {
                                hi.site = value.equals("?") ? "" : value;
                            } else if ("Date".equals(tag)) {
                                hi.date = value.equals("?") ? "" : value;
                            } else if ("Round".equals(tag)) {
                                hi.round = value.equals("?") ? "" : value;
                            } else if ("White".equals(tag)) {
                                hi.white = value;
                            } else if ("Black".equals(tag)) {
                                hi.black = value;
                            } else if ("Result".equals(tag)) {
                                if (value.equals("1-0")) hi.result = "1-0";
                                else if (value.equals("0-1")) hi.result = "0-1";
                                else if ((value.equals("1/2-1/2")) || (value.equals("1/2"))) hi.result = "1/2-1/2";
                                else hi.result = "*";
                            }
                        }
                        state = NORMAL;
                        break;
                    case '.':
                    case '*':
                    case '(':
                    case ')':
                    case '$':
                        inHeaderSection = false;
                        break;
                    case '{':
                        state = BRACE_COMMENT;
                        inHeaderSection = false;
                        break;
                    case ';':
                        state = LINE_COMMENT;
                        inHeaderSection = false;
                        break;
                    case '"':
                        state = STRING;
                        lastString.reset();
                        break;
                    case ' ': case '\n': case '\r': case '\t': case 160:
                        break;
                    default:
                        if (inHeader) {
                            state = HEADER_SYMBOL;
                            lastSymbol.reset();
                            lastSymbol.write(c);
                        } else {
                            inHeaderSection = false;
                        }
                        break;
                    }
                }

                if (state == HEADER) {
                    if (!inHeaderSection) { // Start of game
                        inHeaderSection = true;
                        if (gi != null) {
                            gi.endPos = filePos;
                            gi.info = hi.toString();
                            gamesInFile.add(gi);
                            if ((maxGames > 0) && gamesInFile.size() >= maxGames) {
                                gi = null;
                                break;
                            }
                            if (progress != null)
                                progress.reportProgress(filePos);
                            if (Thread.currentThread().isInterrupted())
                                throw new CancelException();
                        }
                        gi = new GameInfo();
                        gi.startPos = filePos;
                        gi.endPos = -1;
                        hi = new HeaderInfo(gameNo++);
                    }
                }
            }
            if (gi != null) {
                gi.endPos = filePos;
                gi.info = hi.toString();
                gamesInFile.add(gi);
            }
        }
        if (gamesInFile.isEmpty() && nRead > 1)
            throw new NotPgnFile();

        return gamesInFile;
    }

    /** Read exactly one indexed game. Never parse a partial read as a game. */
    public String readOneGame(GameInfo gi) {
        long size = gi.endPos - gi.startPos;
        if (gi.startPos < 0 || size < 0 || size > Integer.MAX_VALUE)
            return null;
        try (InputStream in = openInputStream()) {
            long left = gi.startPos;
            while (left > 0) {
                long n = in.skip(left);
                if (n == 0) {
                    if (in.read() < 0) return null;
                    n = 1;
                }
                left -= n;
            }
            byte[] data = new byte[(int)size];
            new java.io.DataInputStream(in).readFully(data);
            return new String(data, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public boolean appendPGN(String pgn, boolean silent) {
        if (isContentUri())
            return false;
        return replacePGN(pgn, new GameInfo().setNull(fileName.length()), silent);
    }

    private static void reportSave(boolean ok, boolean silent) {
        if (silent) return;
        if (ok)
            DroidFishApp.toast(R.string.game_saved, Toast.LENGTH_SHORT);
        else
            DroidFishApp.toast(R.string.failed_to_save_game, Toast.LENGTH_LONG);
    }

    /** Save a PGN game first in the file and remove games at the end of the file
     *  to enforce a maximum number of games in the auto-save file.
     *  @return True if the game was completely written. */
    public boolean autoSave(String pgn) {
        final int maxAutoSaveGames = 20;
        if (isContentUri()) return false;
        if (!fileName.exists())
            return appendPGN(pgn, true);
        boolean ok;
        try {
            ArrayList<GameInfo> toRemove = new ArrayList<>();
            int nKept = 0;
            for (GameInfo gi : getGameInfo(null, null)) {
                if (nKept < maxAutoSaveGames - 1) {
                    String previous = readOneGame(gi);
                    if (previous == null) return false;
                    if (!pgn.equals(previous)) {
                        nKept++;
                        continue;
                    }
                }
                toRemove.add(gi);
            }
            rewrite(0, pgn, toRemove);
            ok = true;
        } catch (IOException | SecurityException e) {
            ok = false;
        }
        return ok;
    }

    public boolean deleteGame(GameInfo gi, ArrayList<GameInfo> gamesInFile) {
        try {
            rewrite(gi.startPos, "", Collections.singletonList(gi));

            // Update gamesInFile
            if (gamesInFile != null) {
                gamesInFile.remove(gi);
                int nGames = gamesInFile.size();
                long delta = gi.endPos - gi.startPos;
                for (int i = 0; i < nGames; i++) {
                    GameInfo tmpGi = gamesInFile.get(i);
                    if (tmpGi.startPos > gi.startPos) {
                        tmpGi.startPos -= delta;
                        tmpGi.endPos -= delta;
                    }
                }
            }
            return true;
        } catch (IOException | SecurityException e) {
            DroidFishApp.toast(R.string.failed_to_delete_game, Toast.LENGTH_SHORT);
        }
        return false;
    }

    /** Replace one game, or insert before gi.startPos if gi is a null game.
     *  @return True if the game was completely written. */
    public boolean replacePGN(String pgnToSave, GameInfo gi, boolean silent) {
        boolean ok;
        try {
            rewrite(gi.startPos, pgnToSave, Collections.singletonList(gi));
            ok = true;
        } catch (IOException | SecurityException e) {
            ok = false;
        }
        reportSave(ok, silent);
        return ok;
    }

    /** Insert text at insertPos and leave out some games. The new content is
     *  written to a temporary file that then replaces this one, so the file is
     *  unchanged if anything fails.
     *  @param toRemove Games to leave out, in file order, none before insertPos. */
    private void rewrite(long insertPos, String toInsert,
                         List<GameInfo> toRemove) throws IOException {
        if (isContentUri() || toInsert == null)
            throw new IOException("PGN unavailable");
        MessageDigest source = sha256();
        MessageDigest result = sha256();
        FileReplacement.write(fileName, output -> {
            DigestOutputStream out = new DigestOutputStream(output, result);
            long size = fileName.length();
            try (InputStream in = new DigestInputStream(fileName.exists()
                    ? new FileInputStream(fileName) : new ByteArrayInputStream(new byte[0]), source)) {
                byte[] buffer = new byte[65536];
                int last = copyData(in, out, insertPos, buffer);
                if (!toInsert.isEmpty()) {
                    if (last != -1 && last != '\n' && last != '\r')
                        out.write('\n');
                    out.write(toInsert.getBytes(StandardCharsets.UTF_8));
                }
                long offset = insertPos;
                for (GameInfo gi : toRemove) {
                    copyData(in, out, gi.startPos - offset, buffer);
                    // Hash removed bytes too, even when replacing the entire file.
                    copyData(in, null, gi.endPos - gi.startPos, buffer);
                    offset = gi.endPos;
                }
                if (!toInsert.isEmpty() && !toInsert.endsWith("\n") && offset < size)
                    out.write('\n');
                copyData(in, out, size - offset, buffer);
                if (in.read() != -1 || (indexedContent != null &&
                        !Arrays.equals(indexedContent, source.digest())))
                    throw new IOException("PGN changed after selection");
            }
        });
        indexedContent = result.digest();
    }

    private static int copyData(InputStream in, OutputStream out, long count, byte[] buffer)
            throws IOException {
        if (count < 0)
            throw new IOException("Invalid PGN range");
        int last = -1;
        while (count > 0) {
            if (Thread.currentThread().isInterrupted())
                throw new java.io.InterruptedIOException();
            int n = in.read(buffer, 0, (int)Math.min(buffer.length, count));
            if (n <= 0) throw new EOFException();
            if (out != null) out.write(buffer, 0, n);
            last = buffer[n - 1] & 255;
            count -= n;
        }
        return last;
    }

    /** Delete the file. */
    public boolean delete() {
        try {
            return !isContentUri() && fileName.delete();
        } catch (SecurityException e) {
            return false;
        }
    }
}
