package org.petero.droidfish.gamelogic;

import org.junit.Test;

import static org.junit.Assert.*;

public class WinChanceTest {
    private static final double EPS = 1e-9;

    @Test
    public void equalPositionIsFifty() {
        assertEquals(50.0, WinChance.winPercent(0), EPS);
        assertEquals(50.0, WinChance.whiteWinPercent(0, false, true), EPS);
        assertEquals(50.0, WinChance.whiteWinPercent(0, false, false), EPS);
    }

    @Test
    public void largeScoresApproachBounds() {
        assertTrue(WinChance.winPercent(1000) > 97);
        assertTrue(WinChance.winPercent(3000) > 99.99);
        assertTrue(WinChance.winPercent(-3000) < 0.01);
        assertTrue(WinChance.winPercent(100000) <= 100);
        assertTrue(WinChance.winPercent(-100000) >= 0);
    }

    @Test
    public void knownValue() {
        // 50 + 50 * (2 / (1 + exp(-0.00368208 * 100)) - 1)
        double expected = 50 + 50 * (2 / (1 + Math.exp(-0.368208)) - 1);
        assertEquals(expected, WinChance.winPercent(100), EPS);
        assertEquals(59.1, WinChance.winPercent(100), 0.05);
    }

    @Test
    public void symmetric() {
        for (int cp = 0; cp <= 2000; cp += 37)
            assertEquals(100.0, WinChance.winPercent(cp) + WinChance.winPercent(-cp), 1e-6);
    }

    @Test
    public void monotonic() {
        double prev = -1;
        for (int cp = -1500; cp <= 1500; cp += 10) {
            double p = WinChance.winPercent(cp);
            assertTrue(p > prev);
            prev = p;
        }
    }

    @Test
    public void sideToMoveIsConvertedToWhite() {
        // Black to move and black is better by 1.5: white is worse
        assertEquals(WinChance.winPercent(-150), WinChance.whiteWinPercent(150, false, false), EPS);
        assertEquals(WinChance.winPercent(150), WinChance.whiteWinPercent(150, false, true), EPS);
    }

    @Test
    public void mate() {
        assertEquals(100.0, WinChance.whiteWinPercent(3, true, true), EPS);
        assertEquals(0.0, WinChance.whiteWinPercent(-3, true, true), EPS);
        assertEquals(0.0, WinChance.whiteWinPercent(3, true, false), EPS);
        assertEquals(100.0, WinChance.whiteWinPercent(-3, true, false), EPS);
        // "mate 0": side to move is mated
        assertEquals(0.0, WinChance.whiteWinPercent(0, true, true), EPS);
        assertEquals(100.0, WinChance.whiteWinPercent(0, true, false), EPS);
    }

    @Test
    public void wdlPercentSumsTo100() {
        assertArrayEquals(new int[]{12, 84, 4}, WinChance.wdlPercent(120, 840, 40));
        assertArrayEquals(new int[]{100, 0, 0}, WinChance.wdlPercent(1000, 0, 0));
        int[] p = WinChance.wdlPercent(505, 0, 495);
        assertEquals(100, p[0] + p[1] + p[2]);
        p = WinChance.wdlPercent(333, 334, 333);
        assertArrayEquals(new int[]{33, 34, 33}, p);
        for (int w = 0; w <= 1000; w += 7) {
            for (int l = 0; l + w <= 1000; l += 13) {
                p = WinChance.wdlPercent(w, 1000 - w - l, l);
                assertEquals(100, p[0] + p[1] + p[2]);
                for (int x : p)
                    assertTrue(x >= 0 && x <= 100);
            }
        }
    }

    @Test
    public void wdlInvalid() {
        assertNull(WinChance.wdlPercent(0, 0, 0));
        assertNull(WinChance.wdlPercent(-1, 500, 501));
        assertFalse(WinChance.validWdl(1, -1, 1));
        assertTrue(WinChance.validWdl(0, 1000, 0));
    }

    @Test
    public void flipWdl() {
        assertArrayEquals(new int[]{15, 40, 45}, WinChance.flipWdl(new int[]{45, 40, 15}));
        assertNull(WinChance.flipWdl(null));
    }
}
