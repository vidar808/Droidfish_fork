package org.petero.droidfish.book;

import org.petero.droidfish.R;

import org.petero.droidfish.DroidFishApp;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import org.petero.droidfish.gamelogic.ChessParseError;
import org.petero.droidfish.gamelogic.TextIO;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PushbackInputStream;
import java.io.FilterInputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.nio.charset.StandardCharsets;

/** Builds a new private book, then atomically replaces the previous import. */
public final class LocalBookImporter {
    public static final int PLIES = 40;
    private static final long MAX_BYTES = 128L * 1024 * 1024;
    private LocalBookImporter() { }

    /** An IOException whose message is shown to the user, in the app's language. */
    static IOException userError(int resId, Object... args) {
        Context context = DroidFishApp.getContext();
        if (context == null)
            return new IOException("Opening book import failed (" + resId + ")");
        return new IOException(context.getString(resId, args));
    }

    public static synchronized void importBook(Context context, Uri uri, String name) throws Exception {
        File target = LocalBookDatabase.importedFile(context);
        File temporary = File.createTempFile("opening-import-", ".db", context.getFilesDir());
        try {
            InputStream input = context.getContentResolver().openInputStream(uri);
            if (input == null) throw userError(R.string.book_import_cannot_open);
            try (PushbackInputStream in = new PushbackInputStream(new LimitedInput(input), 16)) {
                byte[] magic = new byte[16];
                int count = 0, n;
                while (count < magic.length && (n = in.read(magic, count, magic.length - count)) > 0) count += n;
                in.unread(magic, 0, count);
                if (new String(magic, StandardCharsets.US_ASCII).startsWith("SQLite format 3")) {
                    try (FileOutputStream out = new FileOutputStream(temporary)) {
                        byte[] bytes = new byte[32768];
                        while ((n = in.read(bytes)) != -1) { checkCancelled(); out.write(bytes, 0, n); }
                        out.getFD().sync();
                    }
                } else {
                    buildPgn(in, temporary, name);
                }
            }
            LocalBookDatabase.validateImport(temporary);
            checkCancelled();
            if (!temporary.renameTo(target)) throw userError(R.string.book_import_cannot_install);
            DroidBook.getInstance().reloadImportedBook();
        } finally {
            temporary.delete();
            new File(temporary + "-journal").delete();
        }
    }

    private static void buildPgn(InputStream input, File target, String name) throws Exception {
        try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(target, null)) {
            db.setVersion(LocalBookDatabase.SCHEMA_VERSION);
            db.execSQL("PRAGMA application_id=" + LocalBookDatabase.APPLICATION_ID);
            db.execSQL("CREATE TABLE metadata (key TEXT PRIMARY KEY,value TEXT NOT NULL)");
            db.execSQL("CREATE TABLE positions (id INTEGER PRIMARY KEY,fen TEXT NOT NULL UNIQUE," +
                    "opening TEXT NOT NULL,games INTEGER NOT NULL,white INTEGER NOT NULL,draws INTEGER NOT NULL,black INTEGER NOT NULL)");
            db.execSQL("CREATE TABLE moves (position_id INTEGER NOT NULL REFERENCES positions(id)," +
                    "uci TEXT NOT NULL,san TEXT NOT NULL,next_id INTEGER NOT NULL REFERENCES positions(id)," +
                    "games INTEGER NOT NULL,white INTEGER NOT NULL,draws INTEGER NOT NULL,black INTEGER NOT NULL," +
                    "line_count INTEGER NOT NULL,line_type INTEGER NOT NULL,quality INTEGER NOT NULL,PRIMARY KEY(position_id,uci))");
            Map<String,Long> ids = new HashMap<>();
            String[] resultColumns = {"white", "draws", "black"};
            int accepted = 0, games = 0, lines = 0, skipped = 0;
            OpeningPgnReader reader = new OpeningPgnReader(new InputStreamReader(input, StandardCharsets.UTF_8));
            db.beginTransaction();
            try {
                String text;
                while ((text = reader.next()) != null) {
                    checkCancelled();
                    OpeningPgnReader.BookRecord record;
                    try { record = OpeningPgnReader.parseBook(text, PLIES); }
                    catch (ChessParseError | IllegalArgumentException e) { record = null; }
                    if (record == null) { skipped++; continue; }
                    if (++accepted > 50000) throw userError(R.string.book_import_game_limit, 50000);
                    boolean finished = record.result >= 0;
                    // A finished game's main line adds results; unfinished lines and
                    // variations are prepared repertoire moves (line_count). Each
                    // record counts once per position and per move.
                    Map<String,RecordEdge> recordEdges = new LinkedHashMap<>();
                    Set<Long> gamePositions = new LinkedHashSet<>();
                    boolean hasLines = false;
                    for (OpeningPgnReader.Edge e : record.edges) {
                        long from = positionId(db, ids, LocalBookDatabase.positionKey(e.from));
                        long to = positionId(db, ids, LocalBookDatabase.positionKey(e.to));
                        String uci = TextIO.moveToUCIString(e.move);
                        boolean game = finished && e.mainline;
                        if (game) { gamePositions.add(from); gamePositions.add(to); }
                        else hasLines = true;
                        String key = from + ":" + uci;
                        RecordEdge re = recordEdges.get(key);
                        if (re == null) {
                            re = new RecordEdge(from, uci, TextIO.moveToString(e.from, e.move, false, false), to);
                            re.dubious = e.dubious;
                            recordEdges.put(key, re);
                        } else re.dubious &= e.dubious;
                        if (game) re.game = true; else re.line = true;
                    }
                    if (finished && !gamePositions.isEmpty()) games++;
                    if (hasLines) lines++;
                    for (long id : gamePositions)
                        db.execSQL("UPDATE positions SET games=games+1," + resultColumns[record.result] +
                                "=" + resultColumns[record.result] + "+1 WHERE id=?", new Object[]{id});
                    for (RecordEdge re : recordEdges.values()) {
                        db.execSQL("INSERT OR IGNORE INTO moves VALUES (?,?,?,?,0,0,0,0,0,0,?)",
                                new Object[]{re.from, re.uci, re.san, re.to, re.dubious ? DroidBook.QUALITY_DUBIOUS : 0});
                        // Dubious only while every record that has the move marks it so.
                        if (!re.dubious) db.execSQL("UPDATE moves SET quality=0 WHERE position_id=? AND uci=?",
                                new Object[]{re.from, re.uci});
                        if (re.game) {
                            db.execSQL("UPDATE moves SET games=games+1," + resultColumns[record.result] +
                                    "=" + resultColumns[record.result] + "+1 WHERE position_id=? AND uci=?",
                                    new Object[]{re.from, re.uci});
                        } else if (re.line) {
                            db.execSQL("UPDATE moves SET line_count=line_count+1 WHERE position_id=? AND uci=?",
                                    new Object[]{re.from, re.uci});
                        }
                    }
                }
                if (accepted == 0) throw userError(R.string.book_import_no_games);
                metadata(db, "schema", "1");
                metadata(db, "source", name);
                metadata(db, "games", Integer.toString(games));
                metadata(db, "lines", Integer.toString(lines));
                metadata(db, "skipped", Integer.toString(skipped));
                metadata(db, "plies", Integer.toString(PLIES));
                metadata(db, "license", "User supplied");
                metadata(db, "source_url", "");
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
    }

    private static final class RecordEdge {
        final long from, to;
        final String uci, san;
        boolean game, line, dubious;
        RecordEdge(long from, String uci, String san, long to) {
            this.from = from; this.uci = uci; this.san = san; this.to = to;
        }
    }

    private static long positionId(SQLiteDatabase db, Map<String,Long> ids, String key) throws IOException {
        Long found = ids.get(key);
        if (found != null) return found;
        if (ids.size() >= 250000) throw userError(R.string.book_import_position_limit, 250000);
        db.execSQL("INSERT OR IGNORE INTO positions VALUES (NULL,?,'',0,0,0,0)", new Object[]{key});
        try (Cursor c = db.rawQuery("SELECT id FROM positions WHERE fen=?", new String[]{key})) {
            if (!c.moveToFirst()) throw userError(R.string.book_import_cannot_store);
            long id = c.getLong(0);
            ids.put(key, id);
            return id;
        }
    }

    private static void metadata(SQLiteDatabase db, String key, String value) {
        db.execSQL("INSERT INTO metadata VALUES (?,?)", new Object[]{key, value});
    }

    private static void checkCancelled() throws IOException {
        if (Thread.currentThread().isInterrupted()) throw userError(R.string.book_import_cancelled);
    }

    private static final class LimitedInput extends FilterInputStream {
        private long total;
        LimitedInput(InputStream input) { super(input); }
        private void count(long n) throws IOException {
            checkCancelled();
            if (n > 0 && (total += n) > MAX_BYTES) throw userError(R.string.book_import_size_limit, MAX_BYTES / (1024 * 1024));
        }
        @Override public int read() throws IOException { int n = in.read(); count(n < 0 ? 0 : 1); return n; }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            int n = in.read(b, off, len); count(n); return n;
        }
    }
}
