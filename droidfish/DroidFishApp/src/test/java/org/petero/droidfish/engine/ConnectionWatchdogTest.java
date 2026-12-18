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

    // --- A server that answers PING itself ---

    private void pingAnswered() {
        assertEquals(Action.SEND_PING, w.check(now));
        assertFalse(w.sending(ServerProtocol.PING, now));
        assertFalse("the GUI must not see the answer", receive(ServerProtocol.PONG));
    }

    @Test
    public void idleConnectionIsPingedAndGoesOnIfAnswered() {
        w.useServerPing(now);
        for (int i = 0; i < 100; i++) {
            assertEquals(Action.NONE, after(14));
            now += S;
            pingAnswered();
        }
    }

    @Test
    public void unansweredPingMeansConnectionLost() {
        w.useServerPing(now);
        assertEquals(Action.SEND_PING, after(15));
        assertEquals(Action.NONE, after(29));
        assertEquals(Action.CONNECTION_LOST, after(1));
    }

    @Test
    public void anyLineAnswersAPing() {
        w.useServerPing(now);
        send("uci");
        assertEquals(Action.SEND_PING, after(15));
        assertTrue(receive("id name Engine"));
        assertEquals(Action.NONE, after(14));
        assertEquals(Action.SEND_PING, after(1));
        assertEquals(Action.NONE, after(29));
        assertEquals(Action.CONNECTION_LOST, after(1));
    }

    @Test
    public void searchIsWatchedByPingAndNotByProbes() {
        w.useServerPing(now);
        send("uci");
        assertTrue(receive("uciok"));
        assertFalse("no isready during the search", send("go infinite"));
        for (int i = 0; i < 20; i++) {
            assertEquals(Action.NONE, after(14));
            now += S;
            pingAnswered();
        }
        assertTrue(receive("info depth 30"));
        assertEquals(Action.SEND_PING, after(15));
        assertEquals(Action.CONNECTION_LOST, after(30));
    }

    @Test
    public void engineThatDropsProbesIsStillWatched() {
        // Rodent IV does not answer "isready" in a search; with PING that does not matter
        w.useServerPing(now);
        send("go infinite");
        assertEquals(Action.SEND_PING, after(15));
        assertEquals(Action.CONNECTION_LOST, after(30));
    }

    @Test
    public void pongDoesNotStandInForTheEngine() {
        w.useServerPing(now);
        send("uci");
        assertTrue(receive("uciok"));
        send("go infinite");
        send("stop");
        Action last = Action.NONE;
        for (int t = 0; t < 60 && last != Action.CONNECTION_LOST; t++) {
            last = after(1);
            if (last == Action.SEND_PING)
                assertFalse(receive(ServerProtocol.PONG));
        }
        assertEquals("the server answers, the engine never sends bestmove",
                     Action.CONNECTION_LOST, last);
    }

    @Test
    public void longPauseOfTheAppIsNotALostConnection() {
        // Android can keep the app frozen for minutes. The first check after that
        // sends a PING: the time without a line says nothing yet.
        w.useServerPing(now);
        assertEquals(Action.SEND_PING, after(600));
        assertEquals(Action.NONE, after(1));
        assertFalse(receive(ServerProtocol.PONG));
        assertEquals(Action.NONE, after(14));
    }

    @Test
    public void pongFromAServerWithoutPingIsAnOrdinaryLine() {
        assertTrue(receive(ServerProtocol.PONG));
        assertEquals(Action.NONE, after(600));
    }
}
