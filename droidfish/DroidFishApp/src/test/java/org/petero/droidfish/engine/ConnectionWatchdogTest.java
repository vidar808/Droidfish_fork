package org.petero.droidfish.engine;

import org.junit.Test;
import org.petero.droidfish.engine.ConnectionWatchdog.Action;

import static org.junit.Assert.*;
import static org.petero.droidfish.engine.ConnectionWatchdog.PROBE;

public class ConnectionWatchdogTest {
    private static final long S = 1000;
    private final ConnectionWatchdog w = new ConnectionWatchdog();
    private long now = 1000000;

    /** Send a command like NetworkEngine does.
     *  @return True if a probe was sent as well. */
    private boolean send(String cmd) {
        boolean probe = w.sending(cmd, now);
        if (probe)
            assertFalse(w.sending(PROBE, now));
        return probe;
    }

    private boolean receive(String line) {
        return w.received(line, now);
    }

    private Action after(long seconds) {
        now += seconds * S;
        return w.check(now);
    }

    /** Connect to an engine that answers "isready" during a search. */
    private void searchWithWorkingEngine() {
        send("uci");
        assertTrue(receive("uciok"));
        send("isready");
        assertTrue(receive("readyok"));
        assertTrue(send("go infinite"));
        assertFalse("the GUI must not see the answer", receive("readyok"));
    }

    @Test
    public void silentSearchIsProbedAndGoesOnIfAnswered() {
        searchWithWorkingEngine();
        for (int i = 0; i < 100; i++) {
            assertEquals(Action.NONE, after(14));
            assertEquals(Action.SEND_PROBE, after(1));
            w.sending(PROBE, now);
            assertEquals(Action.NONE, after(29));
            assertFalse(receive("readyok"));
        }
    }

    @Test
    public void unansweredProbeMeansConnectionLost() {
        searchWithWorkingEngine();
        assertEquals(Action.SEND_PROBE, after(15));
        w.sending(PROBE, now);
        assertEquals(Action.NONE, after(29));
        assertEquals(Action.CONNECTION_LOST, after(1));
    }

    @Test
    public void probeThatCouldNotBeSentAlsoCounts() {
        searchWithWorkingEngine();
        assertEquals(Action.SEND_PROBE, after(15)); // Writing is blocked
        assertEquals(Action.CONNECTION_LOST, after(30));
    }

    @Test
    public void searchOutputIsASignOfLife() {
        searchWithWorkingEngine();
        assertEquals(Action.SEND_PROBE, after(15));
        w.sending(PROBE, now);
        for (int i = 0; i < 100; i++) {
            assertEquals(Action.NONE, after(10));
            assertTrue(receive("info depth 30 score cp 20"));
        }
    }

    /** Rodent IV. */
    @Test
    public void engineThatDropsIsreadyDuringSearchIsNeverCutOff() {
        for (int i = 0; i < 5; i++) {
            assertEquals("trials must stop", i < 3, send("go infinite"));
            assertEquals(Action.NONE, after(3600));
            assertEquals(Action.NONE, after(3600));
            send("stop");
            assertTrue(receive("bestmove e2e4"));
            send("isready");
            assertTrue("the GUI needs its own answer", receive("readyok"));
        }
    }

    @Test
    public void unansweredStopMeansConnectionLostForEveryEngine() {
        send("go infinite");
        assertEquals(Action.NONE, after(3600));
        send("stop"); // The silence so far must not count
        assertEquals(Action.NONE, after(0));
        assertEquals(Action.NONE, after(30));
        send("stop"); // Repeating it must not extend the wait
        assertEquals(Action.NONE, after(29));
        assertEquals(Action.CONNECTION_LOST, after(1));
    }

    @Test
    public void serverThatNeverStartsTheEngineIsNoticed() {
        send("uci");
        assertEquals(Action.NONE, after(59));
        assertEquals(Action.CONNECTION_LOST, after(1));
    }

    @Test
    public void engineMayLoadLargeFilesWhenAskedIfReady() {
        send("isready");
        assertEquals(Action.NONE, after(299));
        assertEquals(Action.CONNECTION_LOST, after(1));
    }

    @Test
    public void idleConnectionIsLeftAlone() {
        searchWithWorkingEngine();
        assertTrue(receive("bestmove e2e4 ponder e7e5"));
        assertEquals(Action.NONE, after(24 * 3600));
        // Time before the search does not count as silence
        assertFalse("already known to answer", send("go movetime 60000"));
        assertEquals(Action.NONE, after(14));
        assertEquals(Action.SEND_PROBE, after(1));
    }

    @Test
    public void lateProbeAnswerIsHiddenAndOwnAnswerIsNot() {
        searchWithWorkingEngine();
        assertEquals(Action.SEND_PROBE, after(15));
        w.sending(PROBE, now);
        assertTrue(receive("bestmove e2e4"));
        send("isready");
        assertFalse(receive("readyok"));
        assertTrue(receive("readyok"));
        assertEquals(Action.NONE, after(3600));
    }
}
