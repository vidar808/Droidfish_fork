package org.petero.droidfish.engine;

import java.util.ArrayDeque;

/**
 * Decides when a silent network connection is lost. A phone that changes
 * network, or a server that loses power, leaves a connection that looks open
 * but never delivers anything again.
 * <p>
 * Outside a search the engine owes a reply to the last command, so a long
 * silence is enough. During a search silence is normal, so an extra "isready"
 * is sent, which an engine must answer without stopping its search. Not all
 * engines do (Rodent IV drops it), so that is first tried at the start of a
 * search, and silence only counts against engines that have answered.
 * <p>
 * Times are in ms from any clock that stops while the device sleeps, since
 * nothing is received then.
 */
final class ConnectionWatchdog {
    /** Queued instead of "isready" for the extra commands sent by this class. */
    static final String PROBE = "isready (probe)";

    enum Action { NONE, SEND_PROBE, CONNECTION_LOST }

    private static final int MAX_FAILED_TRIALS = 3;

    private final long probeAfter;   // Silence during a search before probing
    private final long probeTimeout; // Silence after a probe before giving up
    private final long replyTimeout; // Silence while "uci" or "stop" is unanswered
    private final long readyTimeout; // The same for "isready": engines may load large files

    private long lastActivity;       // Last time a line was received or a wait began
    private boolean searching;
    private boolean awaitUciOk;
    private boolean awaitStop;
    private final ArrayDeque<Boolean> awaitReady = new ArrayDeque<>(); // True for a probe
    private boolean probePending;
    private long probeTime;
    private boolean answersProbes;
    private int failedTrials;

    ConnectionWatchdog() {
        this(15000, 30000, 60000, 300000);
    }

    ConnectionWatchdog(long probeAfter, long probeTimeout, long replyTimeout, long readyTimeout) {
        this.probeAfter = probeAfter;
        this.probeTimeout = probeTimeout;
        this.replyTimeout = replyTimeout;
        this.readyTimeout = readyTimeout;
    }

    /** A command is about to be sent.
     *  @return True if a probe should be sent directly after it. */
    synchronized boolean sending(String command, long now) {
        if (PROBE.equals(command)) {
            awaitReady.add(true);
            return false;
        }
        if (!isWaiting())
            lastActivity = now;
        String verb = command.trim().split("\\s+", 2)[0];
        switch (verb) {
        case "uci":
            awaitUciOk = true;
            break;
        case "isready":
            awaitReady.add(false);
            break;
        case "stop":
            if (searching && !awaitStop) {
                awaitStop = true;
                lastActivity = now; // Silence before this was allowed
            }
            break;
        case "go":
            searching = true;
            if (!answersProbes && !probePending && failedTrials < MAX_FAILED_TRIALS) {
                startProbe(now);
                return true;
            }
            break;
        default:
            break;
        }
        return false;
    }

    /** A line was received.
     *  @return False if it is the answer to a probe, which the GUI must not see. */
    synchronized boolean received(String line, long now) {
        lastActivity = now;
        line = line.trim();
        if (line.equals("readyok")) {
            Boolean probe = awaitReady.poll();
            if (probe != null && probe) {
                probePending = false;
                answersProbes |= searching;
                return false;
            }
        } else if (line.equals("uciok")) {
            awaitUciOk = false;
        } else if (line.equals("bestmove") || line.startsWith("bestmove ")) {
            searching = false;
            awaitStop = false;
            if (probePending && !answersProbes) {
                // Probably dropped by the engine. If the answer is only late, the
                // GUI gets an extra readyok, which it ignores.
                awaitReady.removeFirstOccurrence(true);
                failedTrials++;
            }
            probePending = false;
        }
        return true;
    }

    /** Call regularly, and do what the returned value says. */
    synchronized Action check(long now) {
        long silence = now - lastActivity;
        if (awaitUciOk || awaitStop)
            return silence >= replyTimeout ? Action.CONNECTION_LOST : Action.NONE;
        if (searching) {
            if (!answersProbes)
                return Action.NONE;
            if (probePending) {
                return Math.min(silence, now - probeTime) >= probeTimeout ? Action.CONNECTION_LOST
                                                                          : Action.NONE;
            }
            if (silence >= probeAfter) {
                startProbe(now);
                return Action.SEND_PROBE;
            }
            return Action.NONE;
        }
        if (!awaitReady.isEmpty() && silence >= readyTimeout)
            return Action.CONNECTION_LOST;
        return Action.NONE;
    }

    private boolean isWaiting() {
        return searching || awaitUciOk || !awaitReady.isEmpty();
    }

    private void startProbe(long now) {
        probePending = true;
        probeTime = now;
    }
}
