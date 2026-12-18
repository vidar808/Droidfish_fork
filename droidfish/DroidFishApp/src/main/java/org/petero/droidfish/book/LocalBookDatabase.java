package org.petero.droidfish.book;

import org.petero.droidfish.R;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.JSONObject;
import org.petero.droidfish.gamelogic.Position;
import org.petero.droidfish.gamelogic.TextIO;
import org.petero.droidfish.gamelogic.Move;
import org.petero.droidfish.gamelogic.MoveGen;
import org.petero.droidfish.gamelogic.UndoInfo;
import org.petero.droidfish.book.OpeningExplorer.ExplorerMove;
import org.petero.droidfish.book.OpeningExplorer.ExplorerResult;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/** Indexed, read-only book. All opening/copy/query work runs on a worker thread. */
public final class LocalBookDatabase implements AutoCloseable {
    public static final int APPLICATION_ID = 0x44464f42;
    public static final int SCHEMA_VERSION = 1;
    private static final Object FILE_LOCK = new Object();
    private final SQLiteDatabase db;
    private final Map<String, String> metadata = new HashMap<>();

    public LocalBookDatabase(File path) throws IOException {
        db = SQLiteDatabase.openDatabase(path.getPath(), null,
                SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
        try {
            validate(db);
            try (Cursor c = db.rawQuery("SELECT key,value FROM metadata", null)) {
                while (c.moveToNext()) metadata.put(c.getString(0), c.getString(1));
            }
        } catch (Exception e) {
            db.close();
            throw new IOException("Invalid opening book", e);
        }
    }

    public static File importedFile(Context context) {
        return new File(context.getFilesDir(), "opening-explorer-imported.db");
    }

    public static File bundledFile(Context context) throws Exception {
        String hash;
        try (InputStream in = context.getAssets().open("opening-explorer.json")) {
            ByteArrayOutputStream text = new ByteArrayOutputStream();
            byte[] bytes = new byte[1024];
            int count;
            while ((count = in.read(bytes)) != -1) {
                text.write(bytes, 0, count);
                if (text.size() > 16384) throw new IOException("Book manifest is too large");
            }
            hash = new JSONObject(new String(text.toByteArray(), StandardCharsets.UTF_8)).getString("sha256");
        }
        if (!hash.matches("[0-9a-f]{64}")) throw new IOException("Invalid book manifest");
        File directory = new File(context.getFilesDir(), "opening-books");
        File target = new File(directory, hash + ".db");
        synchronized (FILE_LOCK) {
            if (!target.isFile()) {
                if (!directory.isDirectory() && !directory.mkdirs())
                    throw new IOException("Cannot create opening book directory");
                File temporary = File.createTempFile("starter-", ".tmp", directory);
                try {
                    try (InputStream in = context.getAssets().open("opening-explorer.db");
                         FileOutputStream out = new FileOutputStream(temporary)) {
                        MessageDigest digest = MessageDigest.getInstance("SHA-256");
                        byte[] buffer = new byte[32768];
                        int n;
                        while ((n = in.read(buffer)) != -1) {
                            out.write(buffer, 0, n);
                            digest.update(buffer, 0, n);
                        }
                        StringBuilder actual = new StringBuilder();
                        for (byte b : digest.digest()) actual.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
                        if (!hash.equals(actual.toString())) throw new IOException("Opening book checksum mismatch");
                        out.getFD().sync();
                    }
                    if (!temporary.renameTo(target)) throw new IOException("Cannot install opening book");
                } finally {
                    temporary.delete();
                }
            }
        }
        return target;
    }

    /** Same key convention as python-chess: only a legally usable EP square. */
    public static String positionKey(Position position) {
        Position normalized = new Position(position);
        TextIO.fixupEPSquare(normalized);
        String fen = TextIO.toFEN(normalized);
        int spaces = 0;
        for (int i = 0; i < fen.length(); i++)
            if (fen.charAt(i) == ' ' && ++spaces == 4) return fen.substring(0, i);
        return fen;
    }

    public String metadata(String key) {
        String value = metadata.get(key);
        return value == null ? "" : value;
    }

    public ExplorerResult query(Position position) {
        String key = positionKey(position);
        long id, white, draws, black;
        String opening;
        try (Cursor c = db.rawQuery("SELECT id,opening,white,draws,black FROM positions WHERE fen=?",
                new String[]{key})) {
            if (!c.moveToFirst()) return new ExplorerResult("", 0, 0, 0, new ArrayList<>());
            id = c.getLong(0);
            opening = c.getString(1);
            white = c.getLong(2);
            draws = c.getLong(3);
            black = c.getLong(4);
        }
        ArrayList<ExplorerMove> moves = new ArrayList<>();
        try (Cursor c = db.rawQuery("SELECT uci,san,white,draws,black,line_count,line_type,quality " +
                "FROM moves WHERE position_id=? ORDER BY games DESC,line_count DESC,uci",
                new String[]{Long.toString(id)})) {
            while (c.moveToNext()) {
                moves.add(new ExplorerMove(c.getString(0), c.getString(1), c.getLong(2),
                        c.getLong(3), c.getLong(4), 0, c.getLong(5), c.getInt(6), c.getInt(7)));
            }
        }
        return new ExplorerResult(opening, white, draws, black, moves);
    }

    public static void validate(SQLiteDatabase db) throws IOException {
        if (db.getVersion() != SCHEMA_VERSION) throw LocalBookImporter.userError(R.string.book_invalid_version);
        try (Cursor c = db.rawQuery("PRAGMA application_id", null)) {
            if (!c.moveToFirst() || c.getInt(0) != APPLICATION_ID)
                throw LocalBookImporter.userError(R.string.book_not_pawncraft);
        }
        // Query every required column; fail before publication on incompatible packs.
        db.rawQuery("SELECT id,fen,opening,games,white,draws,black FROM positions LIMIT 0", null).close();
        db.rawQuery("SELECT position_id,uci,san,next_id,games,white,draws,black," +
                "line_count,line_type,quality FROM moves LIMIT 0", null).close();
        db.rawQuery("SELECT key,value FROM metadata LIMIT 0", null).close();
    }

    public static void validateImport(File file) throws IOException {
        try (LocalBookDatabase book = new LocalBookDatabase(file)) {
            try {
                int plies = Integer.parseInt(book.metadata("plies"));
                if (plies < 1 || plies > 200 || Long.parseLong(book.metadata("games")) < 0 ||
                        book.metadata("source").trim().isEmpty() || book.metadata("license").trim().isEmpty())
                    throw new IllegalArgumentException();
            } catch (IllegalArgumentException e) {
                IOException err = LocalBookImporter.userError(R.string.book_invalid_metadata);
                err.initCause(e);
                throw err;
            }
            try (Cursor c = book.db.rawQuery("PRAGMA quick_check", null)) {
                if (!c.moveToFirst() || !"ok".equals(c.getString(0)))
                    throw LocalBookImporter.userError(R.string.book_damaged);
            }
            try (Cursor c = book.db.rawQuery("PRAGMA foreign_key_check", null)) {
                if (c.moveToFirst()) throw LocalBookImporter.userError(R.string.book_broken_refs);
            }
            for (String table : new String[]{"positions", "moves"}) {
                try (Cursor c = book.db.rawQuery("SELECT 1 FROM " + table +
                        " WHERE games<0 OR white<0 OR draws<0 OR black<0 OR games!=white+draws+black LIMIT 1", null)) {
                    if (c.moveToFirst()) throw new IOException("Invalid opening statistics");
                }
            }
            try (Cursor c = book.db.rawQuery("SELECT 1 FROM positions LIMIT 1", null)) {
                if (!c.moveToFirst()) throw new IOException("Empty opening book");
            }
            try (Cursor c = book.db.rawQuery("SELECT 1 FROM moves WHERE line_count<0 OR line_type NOT BETWEEN 0 AND 3 " +
                    "OR quality NOT BETWEEN 0 AND 3 LIMIT 1", null)) {
                if (c.moveToFirst()) throw new IOException("Invalid curated opening metadata");
            }
            try (Cursor c = book.db.rawQuery("SELECT m.uci,p.fen,n.fen FROM moves m " +
                    "LEFT JOIN positions p ON p.id=m.position_id LEFT JOIN positions n ON n.id=m.next_id " +
                    "ORDER BY m.position_id", null)) {
                String previous = "";
                Position position = null;
                ArrayList<Move> legal = null;
                while (c.moveToNext()) {
                    if (Thread.currentThread().isInterrupted()) throw LocalBookImporter.userError(R.string.book_import_cancelled);
                    String fen = c.getString(1), target = c.getString(2);
                    if (fen == null || target == null) throw LocalBookImporter.userError(R.string.book_broken_refs);
                    try {
                        if (!fen.equals(previous)) {
                            position = TextIO.readFEN(fen + " 0 1");
                            if (!positionKey(position).equals(fen)) throw new IOException("Noncanonical opening position");
                            legal = MoveGen.instance.legalMoves(position);
                            previous = fen;
                        }
                        Move move = TextIO.UCIstringToMove(c.getString(0));
                        if (move == null || !legal.contains(move)) throw new IOException("Illegal opening move");
                        Position next = new Position(position);
                        next.makeMove(move, new UndoInfo());
                        if (!positionKey(next).equals(target)) throw new IOException("Incorrect opening move destination");
                    } catch (org.petero.droidfish.gamelogic.ChessParseError e) {
                        throw new IOException("Invalid opening position", e);
                    }
                }
            }
        }
    }

    @Override public void close() { db.close(); }
}
