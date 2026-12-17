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

package org.petero.droidfish.book;

import android.annotation.SuppressLint;
import android.util.Pair;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import org.petero.droidfish.DroidFishApp;
import org.petero.droidfish.Util;
import org.petero.droidfish.book.IOpeningBook.BookPosInput;
import org.petero.droidfish.gamelogic.Move;
import org.petero.droidfish.gamelogic.MoveGen;
import org.petero.droidfish.gamelogic.Position;
import org.petero.droidfish.gamelogic.TextIO;

/** Implements an opening book. */
public final class DroidBook {
    /** Line type constants matching Book.java in buildSrc. */
    public static final int LINE_NORMAL       = 0;
    public static final int LINE_GAMBIT_WHITE  = 1;
    public static final int LINE_GAMBIT_BLACK  = 2;
    public static final int LINE_GAMBIT_MUTUAL = 3;

    /** Quality constants matching Book.java in buildSrc. */
    public static final int QUALITY_UNRATED  = 0;
    public static final int QUALITY_MAINLINE = 1;
    public static final int QUALITY_SIDELINE = 2;
    public static final int QUALITY_DUBIOUS  = 3;

    /** Book play style for gambit-tagged moves (BookOptions.gambitStyle). */
    public static final int GAMBIT_STYLE_NORMAL = 0;
    public static final int GAMBIT_STYLE_PREFER = 1;
    public static final int GAMBIT_STYLE_ONLY   = 2;
    public static final int GAMBIT_STYLE_AVOID  = 3;
    /** Share of the probability given to gambit moves in GAMBIT_STYLE_PREFER. */
    static final double PREFER_GAMBIT_SHARE = 0.75;

    static final class BookEntry {
        Move move;
        float weight;
        int lineType;   // LINE_NORMAL, LINE_GAMBIT_WHITE, etc.
        int quality;    // QUALITY_UNRATED, QUALITY_MAINLINE, etc.
        BookEntry(Move move) {
            this.move = move;
            weight = 1;
            lineType = LINE_NORMAL;
            quality = QUALITY_UNRATED;
        }
        boolean isGambit() {
            return lineType != LINE_NORMAL;
        }
        @Override
        public String toString() {
            return TextIO.moveToUCIString(move) + " (" + weight + ")";
        }
    }
    @SuppressLint("TrulyRandom")
    private Random rndGen = new SecureRandom();

    private IOpeningBook externalBook = new NullBook();
    private IOpeningBook ecoBook = new EcoBook();
    private IOpeningBook noBook = new NoBook();
    private final LichessExplorerBook lichessBook = new LichessExplorerBook();
    private final LocalExplorerBook localExplorerBook = new LocalExplorerBook();
    private final LocalExplorerBook importedExplorerBook = new LocalExplorerBook(true);
    private volatile IOpeningBook primaryBook;
    private volatile BookOptions options = null;

    /** Gambit line types for the most recent getAllBookMoves() result.
     *  Parallel array to the returned move list. null if no gambit info available. */
    private int[] lastBookMoveTypes = null;

    /** Get the gambit line types from the most recent getAllBookMoves() call. */
    public int[] getLastBookMoveTypes() {
        return lastBookMoveTypes;
    }

    private static final DroidBook INSTANCE = new DroidBook();

    /** Get singleton instance. */
    public static DroidBook getInstance() {
        return INSTANCE;
    }

    private DroidBook() {
        setOptions(new BookOptions());
    }

    /** Set opening book options. */
    public final synchronized void setOptions(BookOptions options) {
        options = new BookOptions(options);
        options.filename = BookOptions.normalizeFilename(options.filename);
        this.options = options;
        if (CtgBook.canHandle(options))
            externalBook = new CtgBook();
        else if (PolyglotBook.canHandle(options))
            externalBook = new PolyglotBook();
        else if (AbkBook.canHandle(options))
            externalBook = new AbkBook();
        else
            externalBook = new NullBook();
        externalBook.setOptions(options);
        ecoBook.setOptions(options);
        noBook.setOptions(options);
        localExplorerBook.setOptions(options);
        importedExplorerBook.setOptions(options);
        BookOptions explorerOptions = new BookOptions(options);
        explorerOptions.lichessExplorerEnabled = "lichess:".equals(options.filename)
                && options.lichessExplorerEnabled;
        lichessBook.setOptions(explorerOptions);
        if (noBook.enabled()) primaryBook = noBook;
        else if (importedExplorerBook.enabled() &&
                LocalBookDatabase.importedFile(DroidFishApp.getContext()).isFile())
            primaryBook = importedExplorerBook;
        else if (externalBook.enabled()) primaryBook = externalBook;
        else if (ecoBook.enabled()) primaryBook = ecoBook;
        else if (lichessBook.enabled()) primaryBook = lichessBook;
        // A missing file is still a user selection. Do not promote the bundled
        // fallback to primary and thereby bypass the selected-only rule.
        else if (localExplorerBook.enabled() || !options.userBookOnly) primaryBook = localExplorerBook;
        else primaryBook = noBook;
    }

    /** Return true if getBookMove() would need a network (Lichess explorer)
     *  lookup that is not cached yet. Not synchronized, never blocks. */
    public boolean needsNetworkLookup(BookPosInput posInput) {
        BookOptions o = options;
        if (!lichessBook.enabled())
            return false;
        if ((o != null) && (posInput.getCurrPos().fullMoveCounter > o.maxLength))
            return false;
        return !lichessBook.isCached(posInput);
    }

    /** Fetch network book data for a position into the cache. Blocks for up to
     *  timeoutMs, so must be called on a background thread. Not synchronized,
     *  so it does not block other DroidBook users while waiting. */
    public void fetchNetworkBook(BookPosInput posInput, int timeoutMs) {
        lichessBook.getBookEntriesBlocking(posInput, timeoutMs);
    }

    /** Whether computer play must await a cold local or online book off the UI thread. */
    public boolean needsBookLookup(BookPosInput input) {
        BookOptions current = options;
        if (current != null && input.getCurrPos().fullMoveCounter > current.maxLength) return false;
        IOpeningBook primary = primaryBook;
        if (primary == noBook) return false;
        if (primary == importedExplorerBook && !importedExplorerBook.isCached(input.getCurrPos())) return true;
        if (primary == localExplorerBook) return !localExplorerBook.isCached(input.getCurrPos());
        if (primary == lichessBook && needsNetworkLookup(input)) return true;
        if (!bundledFallback()) return false;
        return legalEntries(primary.getBookEntries(input), input.getCurrPos()).isEmpty()
                && !localExplorerBook.isCached(input.getCurrPos());
    }

    /** Background only; populate the selected book before resuming computer play. */
    public void fetchBook(BookPosInput input, int timeoutMs) {
        IOpeningBook primary = primaryBook;
        if (primary == noBook) return;
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        if (primary == importedExplorerBook) importedExplorerBook.awaitResult(input.getCurrPos(), timeoutMs);
        else if (primary == lichessBook) fetchNetworkBook(input, timeoutMs);
        if (primary != localExplorerBook && (!bundledFallback() ||
                !legalEntries(primary.getBookEntries(input), input.getCurrPos()).isEmpty())) return;
        int remaining = (int)Math.max(0, java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()));
        localExplorerBook.awaitResult(input.getCurrPos(), remaining);
    }

    /** Called only after atomic publication of a new user book. */
    public void reloadImportedBook() { importedExplorerBook.reload(); }

    /** Return a random book move for a position, or null if out of book. */
    public final synchronized Move getBookMove(BookPosInput posInput) {
        Position pos = posInput.getCurrPos();
        if ((options != null) && (pos.fullMoveCounter > options.maxLength))
            return null;
        List<BookEntry> bookMoves = getEffectiveEntries(posInput);
        if (bookMoves == null || bookMoves.isEmpty())
            return null;

        ArrayList<Move> legalMoves = new MoveGen().legalMoves(pos);
        final int nMoves = bookMoves.size();
        for (int i = 0; i < nMoves; i++) {
            if (!legalMoves.contains(bookMoves.get(i).move)) {
                // If an illegal move was found, it means there was a hash collision,
                // or a corrupt external book file.
                return null;
            }
        }
        double[] w = styledWeights(bookMoves, pos.whiteMove);
        double sum = 0;
        for (double x : w)
            sum += x;
        if (sum <= 0) {
            return null;
        }
        double rnd = rndGen.nextDouble() * sum;
        sum = 0;
        for (int i = 0; i < nMoves; i++) {
            sum += w[i];
            if (rnd < sum)
                return bookMoves.get(i).move;
        }
        return bookMoves.get(nMoves-1).move;
    }

    /** Return all book moves, both as a formatted string and as a list of moves.
     *  Also populates lastBookMoveTypes with gambit line types (see getLastBookMoveTypes()). */
    public final synchronized Pair<String,ArrayList<Move>> getAllBookMoves(BookPosInput posInput,
                                                                           boolean localized) {
        Position pos = posInput.getCurrPos();
        StringBuilder ret = new StringBuilder();
        ArrayList<Move> bookMoveList = new ArrayList<>();
        ArrayList<Integer> typeList = new ArrayList<>();
        ArrayList<BookEntry> bookMoves = getEffectiveEntries(posInput);

        // Check legality
        if (bookMoves != null) {
            ArrayList<Move> legalMoves = new MoveGen().legalMoves(pos);
            for (int i = 0; i < bookMoves.size(); i++) {
                BookEntry be = bookMoves.get(i);
                if (!legalMoves.contains(be.move)) {
                    bookMoves = null;
                    break;
                }
            }
        }

        if (bookMoves != null) {
            // Order by actual selection probability, which includes the gambit style.
            final java.util.IdentityHashMap<BookEntry,Double> order = new java.util.IdentityHashMap<>();
            double[] pre = styledWeights(bookMoves, pos.whiteMove);
            for (int i = 0; i < pre.length; i++)
                order.put(bookMoves.get(i), pre[i]);
            Collections.sort(bookMoves, (arg0, arg1) -> {
                double wd = order.get(arg1) - order.get(arg0);
                if (wd != 0)
                    return (wd > 0) ? 1 : -1;
                String str0 = TextIO.moveToUCIString(arg0.move);
                String str1 = TextIO.moveToUCIString(arg1.move);
                return str0.compareTo(str1);
            });
            double[] styled = styledWeights(bookMoves, pos.whiteMove);
            double totalWeight = 0;
            for (double x : styled)
                totalWeight += x;
            if (totalWeight <= 0) totalWeight = 1;
            boolean first = true;
            int index = 0;
            for (BookEntry be : bookMoves) {
                double styledWeight = styled[index++];
                Move m = be.move;
                bookMoveList.add(m);
                // Only show gambit arrow color when the side to move matches the gambit color.
                // e.g., White gambit arrows only when White moves, Black gambit only when Black moves.
                // Mutual gambit arrows show for either side.
                int effectiveType = be.lineType;
                if (effectiveType == LINE_GAMBIT_WHITE && !pos.whiteMove)
                    effectiveType = LINE_NORMAL;
                else if (effectiveType == LINE_GAMBIT_BLACK && pos.whiteMove)
                    effectiveType = LINE_NORMAL;
                typeList.add(effectiveType);
                String moveStr = TextIO.moveToString(pos, m, false, localized);
                if (first)
                    first = false;
                else
                    ret.append(' ');
                ret.append(Util.boldStart);
                ret.append(moveStr);
                ret.append(Util.boldStop);
                ret.append(':');
                int percent = (int)Math.round(styledWeight * 100 / totalWeight);
                ret.append(percent);
            }
        }
        if (!typeList.isEmpty()) {
            lastBookMoveTypes = new int[typeList.size()];
            for (int i = 0; i < typeList.size(); i++)
                lastBookMoveTypes[i] = typeList.get(i);
        } else {
            lastBookMoveTypes = null;
        }
        return new Pair<>(ret.toString(), bookMoveList);
    }

    /** True if a book entry is a gambit for the side to move. */
    static boolean gambitFor(int lineType, boolean whiteMove) {
        return lineType == LINE_GAMBIT_MUTUAL ||
               (lineType == LINE_GAMBIT_WHITE && whiteMove) ||
               (lineType == LINE_GAMBIT_BLACK && !whiteMove);
    }

    /** Selection weights: randomness scaling, then the gambit play style. */
    private double[] styledWeights(List<BookEntry> entries, boolean whiteMove) {
        double[] w = new double[entries.size()];
        boolean[] gambit = new boolean[entries.size()];
        for (int i = 0; i < w.length; i++) {
            w[i] = scaleWeight(entries.get(i).weight);
            gambit[i] = gambitFor(entries.get(i).lineType, whiteMove);
        }
        BookOptions current = options;
        return applyGambitStyle(w, gambit, current == null ? GAMBIT_STYLE_NORMAL : current.gambitStyle);
    }

    /** Reweight moves by gambit tag. Applies only when both gambit and other moves
     *  are available, so a style never leaves the book empty. */
    static double[] applyGambitStyle(double[] weights, boolean[] gambit, int style) {
        double g = 0, n = 0;
        for (int i = 0; i < weights.length; i++) {
            if (gambit[i]) g += weights[i];
            else n += weights[i];
        }
        double[] out = weights.clone();
        if (g <= 0 || n <= 0 || style == GAMBIT_STYLE_NORMAL)
            return out;
        for (int i = 0; i < out.length; i++) {
            switch (style) {
            case GAMBIT_STYLE_PREFER:
                out[i] = gambit[i] ? out[i] * PREFER_GAMBIT_SHARE / g
                                   : out[i] * (1 - PREFER_GAMBIT_SHARE) / n;
                break;
            case GAMBIT_STYLE_ONLY:
                if (!gambit[i]) out[i] = 0;
                break;
            case GAMBIT_STYLE_AVOID:
                if (gambit[i]) out[i] = 0;
                break;
            }
        }
        return out;
    }

    private double scaleWeight(double w) {
        if (w <= 0)
            return 0;
        if (options == null)
            return w;
        return Math.pow(w, Math.exp(-options.random));
    }

    private ArrayList<BookEntry> getEffectiveEntries(BookPosInput input) {
        IOpeningBook primary = primaryBook;
        if (primary == noBook) return new ArrayList<>();
        ArrayList<BookEntry> entries = legalEntries(primary.getBookEntries(input), input.getCurrPos());
        if (entries.isEmpty() && primary != localExplorerBook && bundledFallback())
            entries = legalEntries(localExplorerBook.getBookEntries(input), input.getCurrPos());
        return entries;
    }

    /** Whether the bundled book may fill gaps in a selected user book. */
    private boolean bundledFallback() {
        BookOptions current = options;
        return current == null || !current.userBookOnly;
    }

    /** A user book is authoritative when it supplies usable moves; never mix weights. */
    private static ArrayList<BookEntry> legalEntries(List<BookEntry> entries, Position position) {
        ArrayList<BookEntry> result = new ArrayList<>();
        if (entries == null || entries.isEmpty()) return result;
        ArrayList<Move> legal = MoveGen.instance.legalMoves(position);
        for (BookEntry entry : entries)
            if (entry.weight > 0 && entry.weight <= Float.MAX_VALUE && legal.contains(entry.move)) result.add(entry);
        return result;
    }

    /** Read cached observations for the panel, using the same fallback as play. */
    public OpeningExplorer.ExplorerResult getExplorerResult(Position pos) {
        IOpeningBook primary = primaryBook;
        if (primary == localExplorerBook || primary == importedExplorerBook) {
            LocalExplorerBook selected = primary == importedExplorerBook ? importedExplorerBook : localExplorerBook;
            OpeningExplorer.ExplorerResult result = selected.getExplorerResult(pos);
            if (primary == importedExplorerBook && result != null && result.moves.isEmpty() && bundledFallback())
                result = localExplorerBook.getExplorerResult(pos);
            return result;
        }
        return primary == lichessBook ? lichessBook.getExplorerResult(pos) : null;
    }

    /** Set callback invoked when async explorer data arrives. */
    public void setOnExplorerDataReady(Runnable callback) {
        lichessBook.setOnDataReady(callback);
        localExplorerBook.setOnDataReady(callback);
        importedExplorerBook.setOnDataReady(callback);
    }

    /** Shut down the explorer background thread. */
    public void shutdownExplorer() {
        lichessBook.shutdown();
        localExplorerBook.shutdown();
        importedExplorerBook.shutdown();
    }
}
