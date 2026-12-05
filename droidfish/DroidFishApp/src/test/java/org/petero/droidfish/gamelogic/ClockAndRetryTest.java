package org.petero.droidfish.gamelogic;

import org.junit.Test;
import static org.junit.Assert.*;

import org.petero.droidfish.engine.DroidComputerPlayer.EloData;

public class ClockAndRetryTest {

    @Test
    public void gameClockIsMonotonicAndPositive() throws InterruptedException {
        long t0 = GameClock.now();
        assertTrue("0 is used as a 'long ago' sentinel", t0 > 1000000);
        Thread.sleep(20);
        long t1 = GameClock.now();
        assertTrue(t1 - t0 >= 15);
    }

    @Test
    public void retryBudgetBacksOffAndLimits() {
        RetryBudget b = new RetryBudget(3, 120000, 1000);
        assertEquals(1000, b.nextDelay(0));
        assertEquals(2000, b.nextDelay(10));
        assertEquals(4000, b.nextDelay(20));
        assertEquals(-1, b.nextDelay(30));        // Budget used up
        assertEquals(-1, b.nextDelay(120000));    // Oldest entry still inside window
        assertEquals(1000 << 2, b.nextDelay(120001)); // First entry expired: one slot free
    }

    @Test
    public void clampEloToEngineRange() {
        EloData d = new EloData();
        d.minElo = 800;
        d.maxElo = 2800;
        assertEquals(800, DroidChessController.clampElo(d, 500));
        assertEquals(2800, DroidChessController.clampElo(d, 3190));
        assertEquals(1500, DroidChessController.clampElo(d, 1500));
        assertEquals(Integer.MAX_VALUE, DroidChessController.clampElo(d, Integer.MAX_VALUE));
        EloData none = new EloData(); // Engine without UCI_Elo
        assertEquals(2000, DroidChessController.clampElo(none, 2000));
    }

    @Test
    public void timeControlUnaffectedByWallClock() {
        // TimeControl only sees the timestamps it is given; callers pass
        // GameClock.now(), so a wall-clock change cannot alter chess time.
        TimeControl tc = new TimeControl();
        TimeControlData tcd = new TimeControlData();
        tcd.setTimeControl(60000, 0, 0);
        tc.setTimeControl(tcd);
        tc.setCurrentMove(1, true, 60000, 60000);
        long t = GameClock.now();
        tc.startTimer(t);
        assertEquals(60000 - 1500, tc.getRemainingTime(true, t + 1500));
    }
}
