package org.petero.droidfish.book;

import org.petero.droidfish.gamelogic.Position;
import java.util.ArrayList;

/** Source-independent opening observations. Missing statistics are never draws. */
public interface OpeningExplorer {
    ExplorerResult getExplorerResult(Position position);
    void setOnDataReady(Runnable callback);
    void shutdown();

    class ExplorerMove {
        public final String uci, san;
        public final long white, draws, black;
        public final int avgRating;
        public final long lineCount;
        public final int lineType, quality;

        public ExplorerMove(String uci, String san, long white, long draws, long black, int avgRating) {
            this(uci, san, white, draws, black, avgRating, 0, 0, 0);
        }

        public ExplorerMove(String uci, String san, long white, long draws, long black,
                            int avgRating, long lineCount, int lineType, int quality) {
            this.uci = uci;
            this.san = san;
            this.white = white;
            this.draws = draws;
            this.black = black;
            this.avgRating = avgRating;
            this.lineCount = lineCount;
            this.lineType = lineType;
            this.quality = quality;
        }

        public long totalGames() { return white + draws + black; }
    }

    class ExplorerResult {
        public final String opening;
        public final long totalWhite, totalDraws, totalBlack;
        public final ArrayList<ExplorerMove> moves;
        final long fetchTimestamp = System.currentTimeMillis();

        public ExplorerResult(String opening, long white, long draws, long black,
                              ArrayList<ExplorerMove> moves) {
            this.opening = opening;
            totalWhite = white;
            totalDraws = draws;
            totalBlack = black;
            this.moves = moves;
        }

        public long totalGames() { return totalWhite + totalDraws + totalBlack; }

        boolean isExpired() {
            long ttl = totalGames() == 0 && moves.isEmpty() ? 30_000 : 300_000;
            return System.currentTimeMillis() - fetchTimestamp > ttl;
        }
    }
}
