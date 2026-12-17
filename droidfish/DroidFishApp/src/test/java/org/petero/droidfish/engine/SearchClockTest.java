package org.petero.droidfish.engine;

import org.junit.Test;
import org.petero.droidfish.engine.DroidComputerPlayer.SearchRequest;
import org.petero.droidfish.gamelogic.Move;
import org.petero.droidfish.gamelogic.Position;

import java.util.ArrayList;

import static org.junit.Assert.assertEquals;

public class SearchClockTest {
    private SearchRequest request(boolean white, Move ponder) {
        Position pos = new Position();
        pos.setWhiteMove(white);
        return SearchRequest.searchRequest(1, 1000L, pos, new ArrayList<>(), pos, false,
                10000, 20000, 0, 0, 0, true, ponder, "engine", Integer.MAX_VALUE);
    }

    @Test public void onlyActiveClockPaysForStartupAndOnlyOnce() {
        for (boolean white : new boolean[]{true, false}) {
            SearchRequest sr = request(white, null);
            int active = white ? 10000 : 20000;
            assertEquals(active - 340, sr.timeForSearch(white, 1340));
            assertEquals(active - 400, sr.timeForSearch(white, 1400));
            assertEquals(white ? 20000 : 10000, sr.timeForSearch(!white, 1400));
            assertEquals(active, sr.timeForSearch(white, 999));
            assertEquals(1, sr.timeForSearch(white, 1000L + Integer.MAX_VALUE + 1L));
        }
    }

    @Test public void ponderingDoesNotSpendTheEnginesNextMove() {
        SearchRequest sr = request(true, new Move(12, 28, 0));
        assertEquals(10000, sr.timeForSearch(true, 2300));
        assertEquals(20000, sr.timeForSearch(false, 2300));
    }
}
