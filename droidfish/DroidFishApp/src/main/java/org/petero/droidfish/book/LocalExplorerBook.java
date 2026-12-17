package org.petero.droidfish.book;

import org.petero.droidfish.DroidFishApp;
import org.petero.droidfish.R;
import org.petero.droidfish.book.DroidBook.BookEntry;
import org.petero.droidfish.gamelogic.Move;
import org.petero.droidfish.gamelogic.MoveGen;
import org.petero.droidfish.gamelogic.Position;
import org.petero.droidfish.gamelogic.TextIO;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Offline provider. UI callers only access a small cache; SQLite runs in a worker. */
public final class LocalExplorerBook implements IOpeningBook, OpeningExplorer {
    private final boolean imported;
    private final Map<String, ExplorerResult> cache = new LinkedHashMap<String, ExplorerResult>(128, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, ExplorerResult> e) { return size() > 128; }
    };
    private final Set<String> pending = new HashSet<>();
    private ExecutorService executor;
    private volatile Runnable callback;
    private volatile boolean enabled, closed;
    private volatile String description = "", error = "";
    private int generation;

    public LocalExplorerBook() { this(false); }
    public LocalExplorerBook(boolean imported) { this.imported = imported; }
    @Override public boolean enabled() { return enabled; }
    @Override public void setOptions(BookOptions options) {
        enabled = (imported ? "imported:" : BookOptions.DEFAULT_FILENAME)
                .equals(BookOptions.normalizeFilename(options.filename));
        closed = false;
    }
    @Override public void setOnDataReady(Runnable callback) { this.callback = callback; }
    public String getDescription() { return description; }
    public String getError() { return error; }

    public synchronized boolean isCached(Position position) {
        return cache.containsKey(LocalBookDatabase.positionKey(position));
    }

    /** Background callers only: wait for the selected book before choosing a move. */
    public synchronized void awaitResult(Position position, int timeoutMs) {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (!closed && getExplorerResult(position) == null) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) return;
            try {
                java.util.concurrent.TimeUnit.NANOSECONDS.timedWait(this, remaining);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    @Override public synchronized ExplorerResult getExplorerResult(Position position) {
        String key = LocalBookDatabase.positionKey(position);
        ExplorerResult cached = cache.get(key);
        if (cached != null || closed || !pending.add(key)) return cached;
        if (executor == null || executor.isShutdown()) executor = Executors.newSingleThreadExecutor();
        final int requestGeneration = generation;
        Position copy = new Position(position);
        executor.submit(() -> {
            ExplorerResult result;
            try {
                File path = imported ? LocalBookDatabase.importedFile(DroidFishApp.getContext())
                        : LocalBookDatabase.bundledFile(DroidFishApp.getContext());
                try (LocalBookDatabase db = new LocalBookDatabase(path)) {
                    result = db.query(copy);
                    String lines = db.metadata("lines");
                    android.content.Context app = DroidFishApp.getContext();
                    description = db.metadata("source") + " · " +
                            app.getString(R.string.explorer_hdr_games) + " " + db.metadata("games") +
                            (lines.isEmpty() || "0".equals(lines) ? "" :
                                    " · " + app.getString(R.string.explorer_source_lines, lines)) +
                            " · " + app.getString(R.string.explorer_source_moves,
                                    Integer.parseInt(db.metadata("plies")) / 2) +
                            " · " + db.metadata("license");
                    error = "";
                }
            } catch (Exception e) {
                error = e.getMessage() == null ? "Cannot read opening book" : e.getMessage();
                result = new ExplorerResult("", 0, 0, 0, new ArrayList<>());
            }
            synchronized (LocalExplorerBook.this) {
                if (closed || generation != requestGeneration) return;
                pending.remove(key);
                cache.put(key, result);
                LocalExplorerBook.this.notifyAll();
            }
            Runnable ready = callback;
            if (ready != null) ready.run();
        });
        return null;
    }

    @Override public ArrayList<BookEntry> getBookEntries(BookPosInput input) {
        ExplorerResult result = getExplorerResult(input.getCurrPos());
        if (result == null) return null;
        ArrayList<Move> legal = MoveGen.instance.legalMoves(input.getCurrPos());
        ArrayList<BookEntry> entries = new ArrayList<>();
        for (ExplorerMove em : result.moves) {
            if (em.totalGames() == 0 && em.quality == DroidBook.QUALITY_DUBIOUS) continue;
            Move move = TextIO.UCIstringToMove(em.uci);
            if (move == null || !legal.contains(move)) continue;
            BookEntry entry = new BookEntry(move);
            // Results decide when present. Otherwise an imported repertoire move is
            // weighted by how many of the user's lines use it; bundled curated-only
            // moves stay at weight 1 so real games keep deciding the default book.
            entry.weight = em.totalGames() > 0 ? em.totalGames()
                    : imported ? Math.max(1, em.lineCount) : 1;
            entry.lineType = em.lineType;
            entry.quality = em.quality;
            entries.add(entry);
        }
        return entries;
    }

    public synchronized void reload() {
        generation++;
        pending.clear();
        cache.clear();
        error = "";
        notifyAll();
    }

    @Override public synchronized void shutdown() {
        closed = true;
        generation++;
        callback = null;
        if (executor != null) executor.shutdownNow();
        pending.clear();
        cache.clear();
        notifyAll();
    }
}
