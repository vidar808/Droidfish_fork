/*
    DroidFish - An Android chess program.
    Copyright (C) 2011  Peter Österlund, peterosterlund2@gmail.com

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

import java.util.ArrayList;
import org.petero.droidfish.book.OpeningExplorer.ExplorerResult;

/**
 * Used to get various search information during search.
 */
public interface SearchListener {
    public final static class PvInfo {
        int depth;
        int score;
        int time;
        long nodes;
        int nps;
        long tbHits;
        int hash;
        int seldepth;
        boolean isMate;
        boolean upperBound;
        boolean lowerBound;
        ArrayList<Move> pv;
        String pvStr = "";
        /** Win/draw/loss (UCI "wdl", normally permille) from the side to move's
         *  point of view, or null if the engine did not report it. */
        int[] wdl;

        public PvInfo(int depth, int score, int time, long nodes, int nps, long tbHits, int hash, int seldepth,
                      boolean isMate, boolean upperBound, boolean lowerBound, ArrayList<Move> pv) {
            this(depth, score, time, nodes, nps, tbHits, hash, seldepth,
                 isMate, upperBound, lowerBound, pv, null);
        }

        public PvInfo(int depth, int score, int time, long nodes, int nps, long tbHits, int hash, int seldepth,
                      boolean isMate, boolean upperBound, boolean lowerBound, ArrayList<Move> pv,
                      int[] wdl) {
            this.wdl = wdl;
            this.depth = depth;
            this.score = score;
            this.time = time;
            this.nodes = nodes;
            this.nps = nps;
            this.tbHits = tbHits;
            this.hash = hash;
            this.seldepth = seldepth;
            this.isMate = isMate;
            this.upperBound = upperBound;
            this.lowerBound = lowerBound;
            this.pv = pv;
        }

        public int getDepth() { return depth; }
        public int getScore() { return score; }
        public boolean isMate() { return isMate; }
        public boolean isUpperBound() { return upperBound; }
        public boolean isLowerBound() { return lowerBound; }
        /** Return {win, draw, loss} from the side to move's view, or null if unknown. */
        public int[] getWdl() { return wdl == null ? null : wdl.clone(); }
    }

    /** Report current engine search depth. */
    void notifyDepth(int id, int depth);

    /** Report the move, valid in position pos, that the engine is currently searching. */
    void notifyCurrMove(int id, Position pos, Move m, int moveNr);

    /**
     * Report PV information. If ponderMove is non-null, ponderMove is the first move
     * to play from position pos.
     */
    void notifyPV(int id, Position pos, ArrayList<PvInfo> pvInfo, Move ponderMove);

    /** Report search statistics. */
    void notifyStats(int id, long nodes, int nps, long tbHits, int hash, int time, int seldepth);

    /** Report opening book information.
     *  @param bookMoveTypes parallel array of gambit line types for moveList, or null */
    void notifyBookInfo(int id, String bookInfo, ArrayList<Move> moveList,
                        int[] bookMoveTypes,
                        String eco, int distToEcoTree, ExplorerResult explorerInfo);

    /** Report move (or command, such as "resign") played by the engine. */
    void notifySearchResult(int id, String cmd, Move ponder);

    /** Report engine name. */
    void notifyEngineName(String engineName);

    /** Report engine error. */
    void reportEngineError(String errMsg);

    /** Report that engine has been initialized. */
    void notifyEngineInitialized();

    /** Report that the engine process or connection ended unexpectedly while
     *  search request id was active. The engine has been shut down; queueing
     *  a new request starts (or reconnects) it again. Called on the engine thread. */
    void notifyEngineLost(int id);
}
