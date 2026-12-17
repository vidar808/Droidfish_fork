/*
    DroidFish - An Android chess program.
    Copyright (C) 2024  Peter Österlund, peterosterlund2@gmail.com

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

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;
import org.petero.droidfish.BuildConfig;
import org.petero.droidfish.book.DroidBook.BookEntry;
import org.petero.droidfish.gamelogic.Move;
import org.petero.droidfish.gamelogic.Position;
import org.petero.droidfish.gamelogic.TextIO;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Opening book backed by the Lichess Opening Explorer API. */
public class LichessExplorerBook implements IOpeningBook, OpeningExplorer {
    private static final String TAG = "LichessExplorerBook";
    private static final String BASE_URL = "https://explorer.lichess.org"; // per official API spec
    private static final int CACHE_CAPACITY = 128;
    private static final long CACHE_TTL_MS = 5 * 60 * 1000; // 5 minutes
    private static final long CACHE_FAIL_TTL_MS = 30 * 1000; // 30 seconds for failed fetches
    private static final long MIN_REQUEST_INTERVAL_MS = 1500;
    private static final long RATE_LIMIT_BACKOFF_MS = 60 * 1000;
    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 5000;
    private static final int MAX_MOVES = 12;

    // Options
    private volatile boolean explorerEnabled = false;
    private volatile String database = "masters";
    private volatile String playerName = "";
    private volatile String playerColor = "white";
    private String apiToken = "";

    // Cache: FEN (without move counters) -> ExplorerResult
    private final Map<String, ExplorerResult> cache;

    // Async fetch
    private ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Set<String> pendingFetches = Collections.synchronizedSet(new HashSet<String>());
    private volatile long lastRequestTimeMs = 0;
    private volatile long rateLimitUntilMs = 0;
    private volatile Runnable onDataReady;

    @SuppressWarnings("serial")
    public LichessExplorerBook() {
        cache = Collections.synchronizedMap(
            new LinkedHashMap<String, ExplorerResult>(CACHE_CAPACITY + 1, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, ExplorerResult> eldest) {
                    return size() > CACHE_CAPACITY;
                }
            }
        );
    }

    /** Set callback invoked (on background thread) when async fetch completes. */
    public void setOnDataReady(Runnable callback) {
        this.onDataReady = callback;
    }

    @Override
    public boolean enabled() {
        return explorerEnabled;
    }

    @Override
    public void setOptions(BookOptions options) {
        this.explorerEnabled = options.lichessExplorerEnabled
                               && !options.lichessApiToken.isEmpty();
        this.database = options.lichessExplorerDb;
        this.playerName = options.lichessPlayerName;
        this.playerColor = "black".equals(options.lichessPlayerColor) ? "black" : "white";
        this.apiToken = options.lichessApiToken;
    }

    /**
     * Return book entries from cache only (non-blocking).
     * If not cached, fires an async fetch and returns null.
     */
    @Override
    public ArrayList<BookEntry> getBookEntries(BookPosInput posInput) {
        if (!explorerEnabled)
            return null;

        Position pos = posInput.getCurrPos();
        String fen = TextIO.toFEN(pos);
        String cacheKey = makeCacheKey(fen);

        ExplorerResult result = cache.get(cacheKey);
        if (result != null && !result.isExpired()) {
            return resultToBookEntries(result, pos);
        }

        // Fire async fetch
        fetchAsync(fen, cacheKey);
        return null;
    }

    /** Return true if non-expired explorer data for the position is cached. */
    public boolean isCached(BookPosInput posInput) {
        String cacheKey = makeCacheKey(TextIO.toFEN(posInput.getCurrPos()));
        ExplorerResult result = cache.get(cacheKey);
        return result != null && !result.isExpired();
    }

    /**
     * Return book entries with blocking fetch (background threads only).
     * Checks cache first, then does synchronous HTTP with timeout.
     */
    public ArrayList<BookEntry> getBookEntriesBlocking(BookPosInput posInput, int timeoutMs) {
        if (!explorerEnabled)
            return null;

        Position pos = posInput.getCurrPos();
        String fen = TextIO.toFEN(pos);
        String cacheKey = makeCacheKey(fen);

        ExplorerResult result = cache.get(cacheKey);
        if (result != null && !result.isExpired()) {
            return resultToBookEntries(result, pos);
        }

        // Synchronous fetch
        result = doFetch(fen, timeoutMs);
        if (result == null) {
            // Cache empty result to avoid repeated timeouts for the same position
            result = new ExplorerResult("", 0, 0, 0, new ArrayList<>());
        }
        cache.put(cacheKey, result);
        return resultToBookEntries(result, pos);
    }

    /**
     * Get rich HTML-formatted explorer info for display.
     * Returns empty string if no cached data available.
     */
    public String getExplorerInfoHtml(Position pos) {
        if (!explorerEnabled)
            return "";

        String fen = TextIO.toFEN(pos);
        String cacheKey = makeCacheKey(fen);

        ExplorerResult result = cache.get(cacheKey);
        if (result == null || result.isExpired()) {
            fetchAsync(fen, cacheKey);
            return "";
        }

        return formatExplorerHtml(result);
    }

    /** Format an ExplorerResult as HTML for the thinking panel. */
    static String formatExplorerHtml(ExplorerResult result) {
        // Don't show empty explorer header when there's no data
        if (result.totalGames() == 0 && result.moves.isEmpty())
            return "";

        StringBuilder sb = new StringBuilder();

        // Header: database name + opening + total games
        sb.append("<b>Explorer");
        if (result.opening != null && !result.opening.isEmpty()) {
            sb.append(" &#8226; ").append(escapeHtml(result.opening));
        }
        sb.append("</b>");
        long total = result.totalGames();
        if (total > 0) {
            sb.append(" &#8226; ").append(formatNumber(total)).append(" games");
        }

        // Per-move lines
        for (ExplorerMove move : result.moves) {
            sb.append("<br>");
            sb.append("<b>").append(escapeHtml(move.san)).append("</b>");

            long moveTotal = move.totalGames();
            if (moveTotal > 0) {
                int wPct = Math.round(move.white * 100f / moveTotal);
                int dPct = Math.round(move.draws * 100f / moveTotal);
                int bPct = 100 - wPct - dPct;

                sb.append("  ");
                sb.append("<font color=\"#4CAF50\">").append(wPct).append("%</font>");
                sb.append(" / ");
                sb.append("<font color=\"#9E9E9E\">").append(dPct).append("%</font>");
                sb.append(" / ");
                sb.append("<font color=\"#F44336\">").append(bPct).append("%</font>");
                sb.append("  ").append(formatNumber(moveTotal));
            }

            if (move.avgRating > 0) {
                sb.append("  ~").append(move.avgRating);
            }
        }

        return sb.toString();
    }

    /**
     * Return the cached ExplorerResult for the given position (non-blocking).
     * If not cached, fires an async fetch and returns null.
     */
    public ExplorerResult getExplorerResult(Position pos) {
        if (!explorerEnabled)
            return null;
        String fen = TextIO.toFEN(pos);
        String cacheKey = makeCacheKey(fen);
        ExplorerResult result = cache.get(cacheKey);
        if (result != null && !result.isExpired())
            return result;
        fetchAsync(fen, cacheKey);
        return null;
    }

    /** Shut down the background executor. */
    public synchronized void shutdown() {
        executor.shutdownNow();
    }

    /** Ensure executor is alive, recreating it if it was shut down. */
    private synchronized ExecutorService getExecutor() {
        if (executor.isShutdown()) {
            executor = Executors.newSingleThreadExecutor();
        }
        return executor;
    }

    // --- Internal methods ---

    private void fetchAsync(String fen, String cacheKey) {
        if (pendingFetches.contains(cacheKey))
            return;
        pendingFetches.add(cacheKey);

        getExecutor().submit(() -> {
            try {
                ExplorerResult result = doFetch(fen, CONNECT_TIMEOUT_MS + READ_TIMEOUT_MS);
                if (result == null) {
                    // Cache empty result so UI stops showing "Loading..."
                    result = new ExplorerResult("", 0, 0, 0, new ArrayList<>());
                }
                cache.put(cacheKey, result);
                Runnable cb = onDataReady;
                if (cb != null) cb.run();
            } catch (Exception e) {
                Log.w(TAG, "Async fetch failed: " + e.getMessage());
                Runnable cb = onDataReady;
                if (cb != null) cb.run();
            } finally {
                pendingFetches.remove(cacheKey);
            }
        });
    }

    private ExplorerResult doFetch(String fen, int timeoutMs) {
        // Whole-operation deadline: rate-limit wait, connect and the complete
        // (possibly streamed) body must fit in timeoutMs, plus at most one
        // final socket read timeout.
        final long deadline = System.nanoTime() + timeoutMs * 1000000L;
        // Rate limiting
        long now = System.currentTimeMillis();
        if (now < rateLimitUntilMs)
            return null;

        long elapsed = now - lastRequestTimeMs;
        if (elapsed < MIN_REQUEST_INTERVAL_MS) {
            if (MIN_REQUEST_INTERVAL_MS - elapsed >= remainingMs(deadline))
                return null; // Would not finish in time anyway
            try {
                Thread.sleep(MIN_REQUEST_INTERVAL_MS - elapsed);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }

        HttpURLConnection conn = null;
        try {
            String urlStr = buildUrl(fen);
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            int left = (int)Math.max(1, remainingMs(deadline));
            conn.setConnectTimeout(Math.min(left, CONNECT_TIMEOUT_MS));
            conn.setReadTimeout(Math.min(left, READ_TIMEOUT_MS));
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", "Pawncraft/" + BuildConfig.VERSION_NAME);
            if (!apiToken.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + apiToken);
            }

            lastRequestTimeMs = System.currentTimeMillis();

            int responseCode = conn.getResponseCode();
            if (responseCode == 429) {
                rateLimitUntilMs = System.currentTimeMillis() + RATE_LIMIT_BACKOFF_MS;
                Log.w(TAG, "Rate limited, backing off for 60s");
                return null;
            }
            if (responseCode != 200) {
                Log.w(TAG, "HTTP " + responseCode + " from explorer API");
                return null;
            }

            // Masters/Lichess return one JSON object. The Player endpoint streams
            // NDJSON: one complete, progressively updated JSON object per line
            // while the player's games are being indexed. Keep the last complete
            // object; if the stream is still running at the read timeout, use what
            // has arrived so far.
            ArrayList<String> lines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.trim().isEmpty())
                        lines.add(line);
                    if (remainingMs(deadline) <= 0 && !lines.isEmpty())
                        break; // Stream still running: use the newest complete line
                }
            } catch (java.net.SocketTimeoutException e) {
                if (lines.isEmpty())
                    throw e;
            }
            return parseResponseLines(lines);
        } catch (Exception e) {
            Log.w(TAG, "Explorer fetch error: " + e.getMessage());
            return null;
        } finally {
            if (conn != null)
                conn.disconnect();
        }
    }

    private static long remainingMs(long deadlineNanos) {
        return (deadlineNanos - System.nanoTime()) / 1000000L;
    }

    /** Build the API URL for the configured database. */
    String buildUrl(String fen) {
        try {
            String encodedFen = URLEncoder.encode(fen, "UTF-8");
            switch (database) {
                case "lichess":
                    return BASE_URL + "/lichess?fen=" + encodedFen
                            + "&speeds=blitz,rapid,classical"
                            + "&ratings=1600,1800,2000,2200,2500"
                            + "&moves=" + MAX_MOVES;
                case "player":
                    String encodedPlayer = URLEncoder.encode(playerName, "UTF-8");
                    return BASE_URL + "/player?player=" + encodedPlayer
                            + "&color=" + playerColor   // required by the API
                            + "&fen=" + encodedFen
                            + "&moves=" + MAX_MOVES;
                case "masters":
                default:
                    return BASE_URL + "/masters?fen=" + encodedFen
                            + "&moves=" + MAX_MOVES;
            }
        } catch (Exception e) {
            return BASE_URL + "/masters?fen=" + fen + "&moves=" + MAX_MOVES;
        }
    }

    /** Parse a response that may be a single JSON object (possibly spread over
     *  several lines) or NDJSON (one complete object per line, last is newest). */
    static ExplorerResult parseResponseLines(List<String> lines) {
        for (int i = lines.size() - 1; i >= 0; i--) {
            String l = lines.get(i).trim();
            if (l.startsWith("{") && l.endsWith("}")) {
                ExplorerResult r = parseResponse(l);
                if (r != null)
                    return r;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String l : lines)
            sb.append(l);
        return parseResponse(sb.toString());
    }

    /** Parse the JSON response from the Lichess explorer API. */
    static ExplorerResult parseResponse(String json) {
        try {
            JSONObject obj = new JSONObject(json);

            long totalWhite = obj.optLong("white", 0);
            long totalDraws = obj.optLong("draws", 0);
            long totalBlack = obj.optLong("black", 0);

            // Opening name
            String opening = "";
            JSONObject openingObj = obj.optJSONObject("opening");
            if (openingObj != null) {
                String eco = openingObj.optString("eco", "");
                String name = openingObj.optString("name", "");
                if (!eco.isEmpty() && !name.isEmpty())
                    opening = eco + ": " + name;
                else if (!name.isEmpty())
                    opening = name;
                else if (!eco.isEmpty())
                    opening = eco;
            }

            // Moves
            ArrayList<ExplorerMove> moves = new ArrayList<>();
            JSONArray movesArr = obj.optJSONArray("moves");
            if (movesArr != null) {
                for (int i = 0; i < movesArr.length(); i++) {
                    JSONObject m = movesArr.getJSONObject(i);
                    String uci = m.optString("uci", "");
                    String san = m.optString("san", "");
                    long w = m.optLong("white", 0);
                    long d = m.optLong("draws", 0);
                    long b = m.optLong("black", 0);
                    int avg = m.optInt("averageRating", 0);
                    if (!uci.isEmpty() && !san.isEmpty()) {
                        moves.add(new ExplorerMove(uci, san, w, d, b, avg));
                    }
                }
            }

            return new ExplorerResult(opening, totalWhite, totalDraws, totalBlack, moves);
        } catch (Exception e) {
            Log.w(TAG, "JSON parse error: " + e.getMessage());
            return null;
        }
    }

    /** Convert ExplorerResult moves to BookEntry list. Weight = total games. */
    private ArrayList<BookEntry> resultToBookEntries(ExplorerResult result, Position pos) {
        if (result.moves.isEmpty())
            return null;
        ArrayList<BookEntry> entries = new ArrayList<>();
        for (ExplorerMove em : result.moves) {
            Move move = TextIO.UCIstringToMove(em.uci);
            if (move != null) {
                BookEntry be = new BookEntry(move);
                be.weight = em.totalGames();
                entries.add(be);
            }
        }
        return entries.isEmpty() ? null : entries;
    }

    /** Build cache key including database name and FEN (without move counters). */
    private String makeCacheKey(String fen) {
        String db = database;
        if ("player".equals(db)) // Results depend on the player and color
            db = db + ":" + playerName.toLowerCase(Locale.US) + ":" + playerColor;
        return db + ":" + stripMoveCounters(fen);
    }

    /** Strip halfmove clock and fullmove counter from FEN for cache key. */
    static String stripMoveCounters(String fen) {
        // FEN: "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        // We want: "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"
        int spaceCount = 0;
        for (int i = 0; i < fen.length(); i++) {
            if (fen.charAt(i) == ' ') {
                spaceCount++;
                if (spaceCount == 4)
                    return fen.substring(0, i);
            }
        }
        return fen;
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Format a number with K/M suffixes for compactness. */
    public static String formatNumber(long n) {
        if (n >= 1000000000L)
            return String.format("%.1fB", n / 1000000000.0);
        if (n >= 1000000L)
            return String.format("%.1fM", n / 1000000.0);
        if (n >= 10000L)
            return String.format("%.0fK", n / 1000.0);
        if (n >= 1000L)
            return String.format("%.1fK", n / 1000.0);
        return String.valueOf(n);
    }
}
