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

package org.petero.droidfish.book;

import org.petero.droidfish.gamelogic.Move;
import org.petero.droidfish.gamelogic.MoveGen;
import org.petero.droidfish.gamelogic.Position;
import org.petero.droidfish.gamelogic.TextIO;
import org.petero.droidfish.gamelogic.UndoInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Quizzes the user on an opening repertoire. The trainer plays the opponent's
 *  repertoire moves; at the user's turn the user must find a prepared move. Moves
 *  marked as mistakes in the repertoire are never accepted as the user's answer
 *  (an opponent may still play them, so refutations are trained too). Positions
 *  are scheduled with {@link RepertoireSchedule}: misses return soon, known
 *  positions less often. Pure Java, so it is unit tested without a device. */
public final class RepertoireTrainer {
    /** One repertoire move from a position. */
    public static final class Choice {
        public final Move move;
        public final int weight;
        public final boolean mistake;
        public Choice(Move move, int weight, boolean mistake) {
            this.move = move;
            this.weight = Math.max(1, weight);
            this.mistake = mistake;
        }
    }

    /** Repertoire moves for a position (empty when out of book). */
    public interface Source {
        List<Choice> moves(Position pos);
    }

    public enum Answer { CORRECT, WRONG, NOT_YOUR_TURN }

    /** Plies explored from the start position, and positions kept, at most. */
    static final int MAX_PLIES = 40, MAX_POSITIONS = 20000;

    private final Source source;
    private final RepertoireSchedule schedule;
    private final boolean userWhite;
    private final Random random;
    /** User-to-move positions with a prepared answer -> moves leading there. */
    private final Map<String, List<Move>> drill = new LinkedHashMap<>();

    private Position pos;
    private List<Move> path = new ArrayList<>();
    private int pathIndex;
    private String target;
    private boolean missedHere;
    private final List<Move> played = new ArrayList<>();

    public RepertoireTrainer(Source source, RepertoireSchedule schedule, boolean userWhite, Random random) {
        this.source = source;
        this.schedule = schedule;
        this.userWhite = userWhite;
        this.random = random;
        explore();
    }

    static Position startPosition() {
        try {
            return TextIO.readFEN(TextIO.startPosFEN);
        } catch (org.petero.droidfish.gamelogic.ChessParseError e) {
            throw new IllegalStateException(e);
        }
    }

    static String key(Position pos) {
        return LocalBookDatabase.positionKey(pos);
    }

    /** Breadth-first walk of the repertoire, so each position keeps its shortest line. */
    private void explore() {
        ArrayDeque<Object[]> queue = new ArrayDeque<>();
        queue.add(new Object[]{startPosition(), new ArrayList<Move>()});
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        while (!queue.isEmpty() && seen.size() < MAX_POSITIONS) {
            Object[] item = queue.poll();
            Position p = (Position)item[0];
            @SuppressWarnings("unchecked") List<Move> line = (List<Move>)item[1];
            if (!seen.add(key(p)) || line.size() >= MAX_PLIES) continue;
            boolean userTurn = p.whiteMove == userWhite;
            List<Choice> choices = legal(p, source.moves(p));
            boolean answer = false;
            for (Choice c : choices) {
                if (userTurn && c.mistake) continue;   // never follow the user's own mistakes
                answer |= userTurn;
                Position next = new Position(p);
                next.makeMove(c.move, new UndoInfo());
                List<Move> longer = new ArrayList<>(line);
                longer.add(c.move);
                queue.add(new Object[]{next, longer});
            }
            if (answer) drill.put(key(p), line);
        }
    }

    private static List<Choice> legal(Position p, List<Choice> choices) {
        ArrayList<Move> legal = new MoveGen().legalMoves(p);
        List<Choice> result = new ArrayList<>();
        if (choices != null)
            for (Choice c : choices)
                if (legal.contains(c.move)) result.add(c);
        return result;
    }

    /** Number of positions where the user has a prepared move. */
    public int size() { return drill.size(); }
    public int dueCount(long now) {
        int n = 0;
        for (String k : drill.keySet()) if (schedule.isDue(k, now)) n++;
        return n;
    }
    public int learnedCount() {
        int n = 0;
        for (String k : drill.keySet()) if (schedule.box(k) >= RepertoireSchedule.LEARNED_BOX) n++;
        return n;
    }

    /** Start the next line: towards the most overdue position (unseen ones count as
     *  due), or a random one when nothing is due. Returns false for an empty repertoire. */
    public boolean nextLine(long now) {
        if (drill.isEmpty()) return false;
        String best = null;
        long bestDue = Long.MAX_VALUE;
        for (String k : drill.keySet()) {
            long due = schedule.due(k);
            if (due <= now && due < bestDue) { best = k; bestDue = due; }
        }
        if (best == null) {
            List<String> all = new ArrayList<>(drill.keySet());
            best = all.get(random.nextInt(all.size()));
        }
        target = best;
        path = drill.get(best);
        pathIndex = 0;
        pos = startPosition();
        played.clear();
        missedHere = false;
        return true;
    }

    public Position position() { return new Position(pos); }
    public List<Move> movesPlayed() { return Collections.unmodifiableList(played); }
    public boolean userTurn() { return pos != null && pos.whiteMove == userWhite && !lineFinished(); }
    /** Out of book for the side to move: the line is complete. */
    public boolean lineFinished() {
        if (pos == null) return true;
        List<Choice> c = legal(pos, source.moves(pos));
        if (pos.whiteMove == userWhite) {
            for (Choice x : c) if (!x.mistake) return false;
            return true;
        }
        return c.isEmpty();
    }

    /** The prepared answers at the current position (for "show answer"). */
    public List<Move> answers() {
        List<Move> result = new ArrayList<>();
        if (pos == null || pos.whiteMove != userWhite) return result;
        for (Choice c : legal(pos, source.moves(pos)))
            if (!c.mistake) result.add(c.move);
        return result;
    }

    /** The opponent's reply: along the line to the target, then weighted by the book. */
    public Move opponentMove() {
        if (pos == null || pos.whiteMove == userWhite || lineFinished()) return null;
        Move m;
        if (pathIndex < path.size()) {
            m = path.get(pathIndex);
        } else {
            List<Choice> c = legal(pos, source.moves(pos));
            int total = 0;
            for (Choice x : c) total += x.weight;
            int r = random.nextInt(total);
            m = c.get(c.size() - 1).move;
            for (Choice x : c) {
                r -= x.weight;
                if (r < 0) { m = x.move; break; }
            }
        }
        advance(m);
        return m;
    }

    /** Check the user's move. A miss reschedules the position and keeps it current. */
    public Answer userMove(Move move, long now) {
        if (!userTurn()) return Answer.NOT_YOUR_TURN;
        String k = key(pos);
        if (!answers().contains(move)) {
            if (!missedHere) schedule.wrong(k, now);
            missedHere = true;
            return Answer.WRONG;
        }
        if (!missedHere) schedule.correct(k, now);
        advance(move);
        return Answer.CORRECT;
    }

    /** Give up on the current position: counts as a miss, then plays a prepared move. */
    public Move reveal(long now) {
        List<Move> a = answers();
        if (!userTurn() || a.isEmpty()) return null;
        if (!missedHere) schedule.wrong(key(pos), now);
        Move m = a.get(0);
        advance(m);
        return m;
    }

    private void advance(Move m) {
        if (pathIndex < path.size() && path.get(pathIndex).equals(m)) pathIndex++;
        else pathIndex = Integer.MAX_VALUE;   // left the planned line
        pos.makeMove(m, new UndoInfo());
        played.add(m);
        missedHere = false;
    }

    /** For tests: the drill keys in walk order. */
    List<String> drillKeys() { return new ArrayList<>(drill.keySet()); }
    String target() { return target; }

    /** Builds a Source from a repertoire database (LocalBookDatabase); for tests,
     *  any map from position key to choices works. */
    public static Source fromMap(final Map<String, List<Choice>> map) {
        return p -> {
            List<Choice> c = map.get(key(p));
            return c == null ? new ArrayList<>() : c;
        };
    }

    /** Convenience for tests and small repertoires: "e2e4 e7e5 g1f3" lines. */
    static Map<String, List<Choice>> mapFromLines(String... lines) {
        Map<String, List<Choice>> map = new HashMap<>();
        for (String line : lines) {
            Position p = startPosition();
            for (String token : line.trim().split("\\s+")) {
                boolean mistake = token.endsWith("?");
                Move m = TextIO.UCIstringToMove(mistake ? token.substring(0, token.length() - 1) : token);
                List<Choice> list = map.get(key(p));
                if (list == null) map.put(key(p), list = new ArrayList<>());
                boolean present = false;
                for (Choice c : list) present |= c.move.equals(m);
                if (!present) list.add(new Choice(m, 1, mistake));
                p.makeMove(m, new UndoInfo());
            }
        }
        return map;
    }
}
