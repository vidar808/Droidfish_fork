package org.petero.droidfish.book;

import org.petero.droidfish.gamelogic.Position;
import java.math.BigInteger;
import java.util.ArrayList;

/** Source-independent opening observations. Missing statistics are never draws. */
public interface OpeningExplorer {
    ExplorerResult getExplorerResult(Position position);
    void setOnDataReady(Runnable callback);
    void shutdown();

    /** Whole percentages in White, draw, Black order. Award any spare points to
     *  the largest remainders, breaking ties in display order. No data stays empty. */
    static int[] percentages(long white, long draws, long black) {
        int[] pct = new int[3];
        if (white < 0 || draws < 0 || black < 0) return pct;
        // A book stores each count as a long. Both addition and scaling can overflow.
        BigInteger[] counts = { BigInteger.valueOf(white), BigInteger.valueOf(draws), BigInteger.valueOf(black) };
        BigInteger total = counts[0].add(counts[1]).add(counts[2]);
        if (total.signum() == 0) return pct;
        BigInteger[] remainders = new BigInteger[3];
        int left = 100;
        for (int i = 0; i < counts.length; i++) {
            BigInteger[] parts = counts[i].multiply(BigInteger.valueOf(100)).divideAndRemainder(total);
            pct[i] = parts[0].intValue();
            remainders[i] = parts[1];
            left -= pct[i];
        }
        while (left-- > 0) {
            int best = 0;
            for (int i = 1; i < remainders.length; i++)
                if (remainders[i].compareTo(remainders[best]) > 0) best = i;
            pct[best]++;
            remainders[best] = BigInteger.ZERO;
        }
        return pct;
    }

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
