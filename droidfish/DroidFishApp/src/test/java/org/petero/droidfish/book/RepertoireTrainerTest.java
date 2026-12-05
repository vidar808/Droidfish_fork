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

import org.junit.Test;
import org.petero.droidfish.gamelogic.Move;
import org.petero.droidfish.gamelogic.TextIO;

import java.util.Random;

import static org.junit.Assert.*;

public class RepertoireTrainerTest {
    /** White repertoire: 1.e4; vs 1...e5 2.Nf3, vs 1...c5 2.Nf3 or 2.c3; vs the
     *  dubious 2...f6? the refutation 3.Nxe5. "2.Qh5?" is marked as White's mistake. */
    private static final String[] WHITE = {
        "e2e4 e7e5 g1f3 b8c6",
        "e2e4 e7e5 g1f3 f7f6? f3e5",
        "e2e4 e7e5 d1h5?",
        "e2e4 c7c5 g1f3",
        "e2e4 c7c5 c2c3",
    };

    private static Move m(String uci) { return TextIO.UCIstringToMove(uci); }

    private static RepertoireTrainer trainer(RepertoireSchedule s, boolean white, long seed) {
        return new RepertoireTrainer(RepertoireTrainer.fromMap(RepertoireTrainer.mapFromLines(WHITE)),
                                     s, white, new Random(seed));
    }

    @Test public void drillHoldsOnlyPositionsWhereTheUserHasAPreparedMove() {
        RepertoireTrainer t = trainer(new RepertoireSchedule(), true, 1);
        // start, after 1...e5, after 1...c5, after 2...f6 (the refutation). Not after
        // 2...Nc6 (out of book), and the mistake 2.Qh5? leads nowhere.
        assertEquals(4, t.size());
        RepertoireTrainer black = trainer(new RepertoireSchedule(), false, 1);
        // As Black: after 1.e4 (e5 or c5) and after 2.Nf3 (Nc6, or f6? which is a mistake).
        assertEquals(2, black.size());
    }

    @Test public void correctAndWrongAnswersAreScheduled() {
        RepertoireSchedule s = new RepertoireSchedule();
        RepertoireTrainer t = trainer(s, true, 2);
        long now = 1_000_000;
        assertTrue(t.nextLine(now));
        assertTrue(t.userTurn());
        String start = RepertoireTrainer.key(t.position());
        assertEquals(RepertoireTrainer.Answer.WRONG, t.userMove(m("d2d4"), now));
        assertEquals(1, s.box(start));
        assertTrue(t.userTurn());   // still at the same position
        // A correct retry after a miss does not promote the position.
        assertEquals(RepertoireTrainer.Answer.CORRECT, t.userMove(m("e2e4"), now));
        assertEquals(1, s.box(start));
        assertFalse(t.userTurn());
        Move reply = t.opponentMove();
        assertNotNull(reply);
        assertTrue(t.userTurn());
        String second = RepertoireTrainer.key(t.position());
        // The prepared mistake is never an accepted answer.
        if (reply.equals(m("e7e5")))
            assertEquals(RepertoireTrainer.Answer.WRONG, t.userMove(m("d1h5"), now));
        else
            assertEquals(RepertoireTrainer.Answer.CORRECT, t.userMove(m("c2c3"), now));
        assertTrue(s.box(second) <= 1);
    }

    @Test public void dueAndMissedPositionsComeFirst() {
        RepertoireSchedule s = new RepertoireSchedule();
        RepertoireTrainer t = trainer(s, true, 3);
        long now = 10 * RepertoireSchedule.DAY;
        // Everything unseen is due immediately.
        assertEquals(4, t.dueCount(now));
        // Answer every position correctly twice: next review a day later.
        for (String k : t.drillKeys()) { s.correct(k, now); s.correct(k, now); }
        assertEquals(0, t.dueCount(now));
        // Miss the refutation position: the next line heads straight for it.
        String refutation = t.drillKeys().get(t.drillKeys().size() - 1);
        s.wrong(refutation, now);
        long later = now + 3 * RepertoireSchedule.MINUTE;
        assertEquals(1, t.dueCount(later));
        assertTrue(t.nextLine(later));
        assertEquals(refutation, t.target());
        // The opponent follows the line to the target: 1.e4 e5 2.Nf3 f6.
        assertEquals(RepertoireTrainer.Answer.CORRECT, t.userMove(m("e2e4"), later));
        assertEquals(m("e7e5"), t.opponentMove());
        assertEquals(RepertoireTrainer.Answer.CORRECT, t.userMove(m("g1f3"), later));
        assertEquals(m("f7f6"), t.opponentMove());
        assertEquals(refutation, RepertoireTrainer.key(t.position()));
        assertEquals(java.util.Collections.singletonList(m("f3e5")), t.answers());
        assertEquals(RepertoireTrainer.Answer.CORRECT, t.userMove(m("f3e5"), later));
        assertTrue(t.lineFinished());
        assertEquals(2, s.box(refutation));   // back up from box 1
    }

    @Test public void revealCountsAsAMissAndPlaysTheMove() {
        RepertoireSchedule s = new RepertoireSchedule();
        RepertoireTrainer t = trainer(s, true, 4);
        t.nextLine(0);
        String start = RepertoireTrainer.key(t.position());
        s.correct(start, 0); s.correct(start, 0); s.correct(start, 0);
        assertEquals(m("e2e4"), t.reveal(0));
        assertEquals(1, s.box(start));
        assertFalse(t.userTurn());
    }

    @Test public void scheduleIntervalsAndPersistence() {
        RepertoireSchedule s = new RepertoireSchedule();
        long now = 5 * RepertoireSchedule.DAY;
        assertTrue(s.isDue("a", now));
        s.correct("a", now);
        assertEquals(1, s.box("a"));
        s.correct("a", now);
        assertEquals(now + RepertoireSchedule.DAY, s.due("a"));
        for (int i = 0; i < 10; i++) s.correct("a", now);
        assertEquals(RepertoireSchedule.MAX_BOX, s.box("a"));
        s.wrong("b", now);
        RepertoireSchedule copy = RepertoireSchedule.fromJson(s.toJson());
        assertEquals(s.box("a"), copy.box("a"));
        assertEquals(s.due("a"), copy.due("a"));
        assertEquals(1, copy.box("b"));
        // Corrupt or foreign data is ignored, not fatal.
        assertEquals(0, RepertoireSchedule.fromJson("{\"x\":\"bad\",\"y\":\"9:z\"}").box("x"));
        assertEquals(0, RepertoireSchedule.fromJson("not json").box("x"));
    }

    @Test public void emptyRepertoireHasNothingToTrain() {
        RepertoireTrainer t = new RepertoireTrainer(RepertoireTrainer.fromMap(new java.util.HashMap<>()),
                new RepertoireSchedule(), true, new Random(0));
        assertEquals(0, t.size());
        assertFalse(t.nextLine(0));
    }
}
