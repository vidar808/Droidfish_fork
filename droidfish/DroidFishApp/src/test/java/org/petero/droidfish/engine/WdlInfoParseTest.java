package org.petero.droidfish.engine;

import org.junit.Before;
import org.junit.Test;
import org.petero.droidfish.gamelogic.SearchListener.PvInfo;

import java.util.ArrayList;

import static org.junit.Assert.*;

/** Parsing of the "wdl" token in UCI info lines (Stockfish UCI_ShowWDL). */
public class WdlInfoParseTest {
    private DroidComputerPlayer player;

    @Before
    public void setUp() {
        player = new DroidComputerPlayer(null);
    }

    private PvInfo parse(String line, int pvIdx) {
        player.parseInfoCmd(line.trim().split("\\s+"));
        ArrayList<PvInfo> pvs = player.getStatPvInfo();
        assertTrue("PV " + pvIdx + " missing", pvs.size() > pvIdx);
        return pvs.get(pvIdx);
    }

    @Test
    public void stockfishLineWithWdl() {
        PvInfo pv = parse("info depth 20 seldepth 28 multipv 1 score cp 23 wdl 120 840 40 " +
                          "nodes 123456 nps 900000 hashfull 12 tbhits 0 time 137 pv e2e4 e7e5 g1f3", 0);
        assertEquals(20, pv.getDepth());
        assertEquals(23, pv.getScore());
        assertFalse(pv.isMate());
        assertArrayEquals(new int[]{120, 840, 40}, pv.getWdl());
    }

    @Test
    public void lineWithoutWdl() {
        PvInfo pv = parse("info depth 12 seldepth 15 multipv 1 score cp -35 nodes 1000 nps 1000 " +
                          "time 1 pv d2d4", 0);
        assertEquals(-35, pv.getScore());
        assertNull(pv.getWdl());
    }

    @Test
    public void wdlAfterBound() {
        PvInfo pv = parse("info depth 18 seldepth 22 multipv 1 score cp 51 lowerbound wdl 300 650 50 " +
                          "nodes 5 nps 5 time 1 pv e2e4", 0);
        assertEquals(51, pv.getScore());
        assertTrue(pv.isLowerBound());
        assertFalse(pv.isUpperBound());
        assertArrayEquals(new int[]{300, 650, 50}, pv.getWdl());

        pv = parse("info depth 18 seldepth 22 multipv 1 score cp 40 upperbound wdl 250 700 50 " +
                   "nodes 5 nps 5 time 1 pv e2e4", 0);
        assertTrue(pv.isUpperBound());
        assertArrayEquals(new int[]{250, 700, 50}, pv.getWdl());
    }

    @Test
    public void mateWithWdl() {
        PvInfo pv = parse("info depth 30 seldepth 6 multipv 1 score mate 3 wdl 1000 0 0 " +
                          "nodes 9 nps 9 time 1 pv d1h5 g7g6 h5g6", 0);
        assertTrue(pv.isMate());
        assertEquals(3, pv.getScore());
        assertArrayEquals(new int[]{1000, 0, 0}, pv.getWdl());

        pv = parse("info depth 30 seldepth 6 multipv 1 score mate -2 wdl 0 0 1000 " +
                   "nodes 9 nps 9 time 1 pv e8d8", 0);
        assertEquals(-2, pv.getScore());
        assertArrayEquals(new int[]{0, 0, 1000}, pv.getWdl());
    }

    @Test
    public void wdlDoesNotLeakToNextScore() {
        parse("info depth 10 multipv 1 score cp 10 wdl 100 850 50 time 1 pv e2e4", 0);
        PvInfo pv = parse("info depth 11 multipv 1 score cp 12 time 2 pv e2e4", 0);
        assertNull(pv.getWdl());
    }

    @Test
    public void multiPvLinesKeepOwnWdl() {
        parse("info depth 10 multipv 1 score cp 30 wdl 150 800 50 time 1 pv e2e4", 0);
        PvInfo pv2 = parse("info depth 10 multipv 2 score cp 10 wdl 90 850 60 time 1 pv d2d4", 1);
        assertArrayEquals(new int[]{90, 850, 60}, pv2.getWdl());
        assertArrayEquals(new int[]{150, 800, 50}, player.getStatPvInfo().get(0).getWdl());
    }

    @Test
    public void malformedWdlIgnoredButLineKept() {
        PvInfo pv = parse("info depth 9 multipv 1 score cp 5 wdl x y z time 1 pv e2e4", 0);
        assertEquals(5, pv.getScore());
        assertNull(pv.getWdl());
        assertEquals(9, pv.getDepth());

        pv = parse("info depth 9 multipv 1 score cp 6 wdl -1 500 501 time 1 pv e2e4", 0);
        assertEquals(6, pv.getScore());
        assertNull(pv.getWdl());
    }

    @Test
    public void parseWdlHelper() {
        String[] t = "wdl 1 2 3".split(" ");
        assertArrayEquals(new int[]{1, 2, 3}, DroidComputerPlayer.parseWdl(t, 1));
        assertNull(DroidComputerPlayer.parseWdl("wdl 1 2".split(" "), 1));
        assertNull(DroidComputerPlayer.parseWdl("wdl 0 0 0".split(" "), 1));
    }
}
