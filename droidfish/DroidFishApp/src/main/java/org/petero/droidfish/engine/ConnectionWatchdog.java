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
 * A server that answers PING itself (see ServerProtocol) makes this simple:
 * after a silence a PING is sent, and no line after that means the connection
 * is lost, in a search or not and whatever the engine does.
 * <p>
 * Times are in ms from any clock that stops while the device sleeps, since
 * nothing is received then.
 */
final class ConnectionWatchdog {
    /** Queued instead of "isready" for the extra commands sent by this class. */
    static final String PROBE = "isready (probe)";

    enum Action { NONE, SEND_PROBE, SEND_PING, CONNECTION_LOST }

    private static final int MAX_FAILED_TRIALS = 3;

    private final long probeAfter;   // Silence during a search before probing
    private final long probeTimeout; // Silence after a probe before giving up
    private final long replyTimeout; // Silence while "uci" or "stop" is unanswered
    private final long readyTimeout; // The same for "isready": engines may load large files
    private final long pingAfter;    // Silence before a PING, with a server that answers it
    private final long pingTimeout;  // Silence after a PING before giving up

    private long lastActivity;       // Last time a line was received or a wait began
    private boolean searching;
    private boolean awaitUciOk;
    private boolean awaitStop;
    private final ArrayDeque<Boolean> awaitReady = new ArrayDeque<>(); // True for a probe
    private boolean probePending;
    private long probeTime;
    private boolean answersProbes;
    private int failedTrials;
    private boolean serverPing;      // The server answers PING
    private long lastReceived;       // Last time any line was received
    private boolean pingPending;     // No line since the last PING
    private long pingTime;

    ConnectionWatchdog() {
        this(15000, 30000, 60000, 300000);
    }

    ConnectionWatchdog(long probeAfter, long probeTimeout, long replyTimeout, long readyTimeout) {
        this(probeAfter, probeTimeout, replyTimeout, readyTimeout, 15000, 30000);
    }

    ConnectionWatchdog(long probeAfter, long probeTimeout, long replyTimeout, long readyTimeout,
                       long pingAfter, long pingTimeout) {
        this.probeAfter = probeAfter;
        this.probeTimeout = probeTimeout;
        this.replyTimeout = replyTimeout;
        this.readyTimeout = readyTimeout;
        this.pingAfter = pingAfter;
        this.pingTimeout = pingTimeout;
    }

    /** The server answers PING, so that is used instead of "isready" probes. */
    synchronized void useServerPing(long now) {
        serverPing = true;
        lastReceived = now;
        pingPending = false;
    }

    /** A command is about to be sent.
     *  @return True if a probe should be sent directly after it. */
    synchronized boolean sending(String command, long now) {
        if (PROBE.equals(command)) {
            awaitReady.add(true);
            return false;
        }
        if (ServerProtocol.PING.equals(command))
            return false;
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
            if (!serverPing && !answersProbes && !probePending && failedTrials < MAX_FAILED_TRIALS) {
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
        lastReceived = now;
        pingPending = false;
        line = line.trim();
        if (serverPing && line.equals(ServerProtocol.PONG))
            return false; // The connection works. It says nothing about the engine.
        lastActivity = now;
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
        Action action = checkEngine(now);
        if (!serverPing || action != Action.NONE)
            return action;
        if (pingPending) {
            // Counted from the PING, not from the last line: this thread may
            // not have run for a long time, e.g. while Android kept the app frozen.
            return now - pingTime >= pingTimeout ? Action.CONNECTION_LOST : Action.NONE;
        }
        if (now - lastReceived >= pingAfter) {
            pingPending = true;
            pingTime = now;
            return Action.SEND_PING;
        }
        return Action.NONE;
    }

    /** What the engine owes: an answer to "uci", "stop" or "isready". */
    private Action checkEngine(long now) {
        long silence = now - lastActivity;
        if (awaitUciOk || awaitStop)
            return silence >= replyTimeout ? Action.CONNECTION_LOST : Action.NONE;
        if (searching) {
            if (serverPing || !answersProbes)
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
