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

package org.petero.droidfish.gamelogic;

/** Pure conversions between engine scores, winning chances and WDL values. */
public final class WinChance {
    private WinChance() {}

    /** Slope of the logistic curve that maps centipawns to a winning chance. */
    static final double CP_SLOPE = 0.00368208;

    /** Winning chance in percent (0-100) for a centipawn score, both from the same side's view.
     *  Win% = 50 + 50 * (2 / (1 + exp(-k * cp)) - 1). */
    public static double winPercent(int cp) {
        return 50 + 50 * (2 / (1 + Math.exp(-CP_SLOPE * cp)) - 1);
    }

    /** White's winning chance in percent (0-100) for an engine score.
     * @param score       Score from the side to move's point of view, centipawns or
     *                    moves to mate (UCI "mate N": positive when the side to move mates).
     * @param isMate      True if score is a mate distance.
     * @param whiteToMove True if white is the side to move in the scored position. */
    public static double whiteWinPercent(int score, boolean isMate, boolean whiteToMove) {
        if (isMate) {
            // "mate 0" means the side to move is mated.
            boolean sideToMoveWins = score > 0;
            return (sideToMoveWins == whiteToMove) ? 100 : 0;
        }
        return winPercent(whiteToMove ? score : -score);
    }

    /** Return true if w/d/l (permille or any common scale) can be shown. */
    public static boolean validWdl(int win, int draw, int loss) {
        return win >= 0 && draw >= 0 && loss >= 0 && (long)win + draw + loss > 0;
    }

    /** Convert win/draw/loss counts (normally permille) to whole percentages that sum
     *  to exactly 100 (largest remainder rounding). Returns null if the input is invalid. */
    public static int[] wdlPercent(int win, int draw, int loss) {
        if (!validWdl(win, draw, loss))
            return null;
        long sum = (long)win + draw + loss;
        long[] v = { win, draw, loss };
        int[] pct = new int[3];
        long[] rem = new long[3];
        int used = 0;
        for (int i = 0; i < 3; i++) {
            pct[i] = (int)(v[i] * 100 / sum);
            rem[i] = v[i] * 100 % sum;
            used += pct[i];
        }
        while (used < 100) {
            int best = 0;
            for (int i = 1; i < 3; i++)
                if (rem[i] > rem[best])
                    best = i;
            pct[best]++;
            rem[best] = -1;
            used++;
        }
        return pct;
    }

    /** Return {win, draw, loss} seen from the other side, i.e. win and loss swapped. */
    public static int[] flipWdl(int[] wdl) {
        if (wdl == null)
            return null;
        return new int[]{ wdl[2], wdl[1], wdl[0] };
    }
}
