/*
    DroidFish - An Android chess program.
    Copyright (C) 2012-2014  Peter Österlund, peterosterlund2@gmail.com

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

package org.petero.droidfish.engine;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.petero.droidfish.DroidFishApp;
import org.petero.droidfish.EngineOptions;
import org.petero.droidfish.R;
import org.petero.droidfish.engine.ServerLink.Failure;
import org.petero.droidfish.engine.ServerLink.Problem;

import android.content.Context;
import android.util.Log;

/** Engine running on a different computer. ServerLink makes the connection;
 *  this class passes the engine's input and output through it. */
public class NetworkEngine extends UCIEngineBase {
    private static final String TAG = "NetworkEngine";

    protected final Context context;
    private final Report report;

    private final String fileName;
    private final String networkID;
    private final NetworkProfile profile;
    private final ServerLink link;
    private Thread startupThread;
    private Thread stdInThread;
    private Thread stdOutThread;
    private final LocalPipe guiToEngine;
    private final LocalPipe engineToGui;
    private volatile boolean startedOk;
    private volatile boolean isRunning;
    private volatile boolean isError;
    private volatile boolean connected; // Logged in and engine selected
    private final AtomicBoolean errorReported = new AtomicBoolean(false);
    ConnectionWatchdog watchdog = new ConnectionWatchdog(); // Replaced by tests

    // File logger for connection debugging (writes to DroidFish/logs/network.log)
    private final NetworkFileLogger fileLog = NetworkFileLogger.getInstance();

    // Retries of the initial connection. After a mid-session drop the computer
    // player starts a new NetworkEngine.
    private static final int MAX_ATTEMPTS = 5;
    private static final long INITIAL_BACKOFF_MS = 1000;
    /** No new attempt after this time, so that the user hears about a server that
     *  is off within half a minute. */
    private static final int RETRY_TIME_MS = 20000;
    private static final int STARTUP_TIMEOUT_MS = 10000;
    private static final int WATCHDOG_INTERVAL_MS = 1000;
    /** Read timeout until the engine is selected. There is none after that, since an
     *  engine may be silent for a long time, e.g. during "go infinite".
     *  ConnectionWatchdog takes over. */
    private static final int REPLY_TIMEOUT_MS = 15000;
    private volatile boolean shutdownRequested;
    private volatile boolean failedForGood;

    public NetworkEngine(String engine, EngineOptions engineOptions, Report report) {
        context = DroidFishApp.getContext();
        this.report = report;
        fileName = engine;
        networkID = engineOptions.networkID;
        startupThread = null;
        stdInThread = null;
        guiToEngine = new LocalPipe();
        engineToGui = new LocalPipe();
        startedOk = false;
        isRunning = false;
        isError = false;
        shutdownRequested = false;
        connected = false;
        profile = readProfile();
        link = new ServerLink(profile, new MdnsFinder(context), REPLY_TIMEOUT_MS);
    }

    private NetworkProfile readProfile() {
        try {
            return NetworkProfile.read(fileName);
        } catch (IOException e) {
            Log.e(TAG, "Failed to read network engine config", e);
            fileLog.e(TAG, "Failed to read network engine config", e);
            return NetworkProfile.parse(new String[0]);
        }
    }

    /** Set error state and report the error, at most once per engine instance. */
    private void reportError(String msg) {
        isError = true;
        if (errorReported.compareAndSet(false, true))
            report.reportError(msg);
    }

    /** Connect by the first route that works, log in and select the engine. */
    private void connect() throws Failure {
        long start = monotonicTime();
        long backoff = INITIAL_BACKOFF_MS;
        for (int attempt = 1; ; attempt++) {
            try {
                link.openAny();
                break;
            } catch (Failure e) {
                if (!mayPass(e.problem) || attempt >= MAX_ATTEMPTS ||
                        monotonicTime() - start > RETRY_TIME_MS)
                    throw e;
                fileLog.w(TAG, "Attempt " + attempt + " failed, trying again");
                try {
                    Thread.sleep(backoff);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
                backoff *= 2;
            }
        }
        link.login();
        if (!profile.engine.isEmpty()) { // Otherwise each engine has its own port
            List<String> engines = link.engines();
            if (!engines.contains(profile.engine))
                throw new Failure(Problem.ENGINE_MISSING, link.route(), "Offered: " + engines, null);
            link.select(profile.engine);
        }
        link.setReadTimeout(0);
    }

    /** True if the server, or this device, turned the connection down for a reason
     *  that stays until the user changes something: pairs again, picks another
     *  engine, or changes a setting on the computer. Trying again gives the same
     *  answer, and a server that does not accept this device's address counts each
     *  attempt: after a few it can block the address in its firewall. */
    static boolean needsTheUser(Problem problem) {
        switch (problem) {
        case NOT_CONFIGURED:
        case CERTIFICATE_CHANGED: case CERTIFICATE_UNKNOWN:
        case ENCRYPTION_FAILED: case ENCRYPTION_NEEDED: case RELAY_NO_ENCRYPTION:
        case LOGIN_FAILED: case LOGIN_MISSING:
        case NOT_ALLOWED:
        case ENGINE_MISSING:
            return true;
        default:
            return false;
        }
    }

    @Override
    public boolean failedForGood() {
        return failedForGood;
    }

    /** True if trying again can help, e.g. with a server that is starting. */
    private static boolean mayPass(Problem problem) {
        return problem != Problem.CANCELLED && problem != Problem.NOT_CONFIGURED &&
                ServerLink.weight(problem) < 3;
    }

    @Override
    protected void startProcess() {
        // Start thread to check for startup error and lost connection
        startupThread = new Thread(() -> {
            boolean startupChecked = false;
            long startTime = monotonicTime();
            while (!shutdownRequested && !isError) {
                try {
                    Thread.sleep(WATCHDOG_INTERVAL_MS);
                } catch (InterruptedException e) {
                    return;
                }
                long now = monotonicTime();
                if (!startupChecked && now - startTime >= STARTUP_TIMEOUT_MS) {
                    startupChecked = true;
                    if (startedOk && isRunning && !isUCI)
                        reportError(context.getString(R.string.uci_protocol_error));
                }
                switch (watchdog.check(now)) {
                case SEND_PROBE:
                    guiToEngine.addLine(ConnectionWatchdog.PROBE);
                    break;
                case SEND_PING:
                    guiToEngine.addLine(ServerProtocol.PING);
                    break;
                case CONNECTION_LOST:
                    connectionLost();
                    return;
                default:
                    break;
                }
            }
        });
        startupThread.start();

        // Start a thread to read data from engine
        stdInThread = new Thread(() -> {
            fileLog.i(TAG, "=== Connection starting === " + new File(fileName).getName() +
                    " " + profile);
            try {
                connect();
                if (link.serverCan(ServerProtocol.CAN_PING))
                    watchdog.useServerPing(monotonicTime());
                connected = true; // The write thread may send now
                fileLog.i(TAG, "Connected by " + link.route());

                String line;
                boolean first = true;
                while ((line = link.readLine()) != null) {
                    if (Thread.currentThread().isInterrupted())
                        return;
                    boolean forward = watchdog.received(line, monotonicTime());
                    if (line.startsWith(ServerProtocol.NOTICE)) // E.g. a value it lowered
                        fileLog.i(TAG, "Server: " + line.substring(ServerProtocol.NOTICE.length()));
                    synchronized (engineToGui) {
                        if (forward)
                            engineToGui.addLine(line);
                        if (first) {
                            startedOk = true;
                            isRunning = true;
                            first = false;
                        }
                    }
                }
            } catch (Failure e) {
                if (!shutdownRequested) {
                    fileLog.e(TAG, "Could not connect: " + e.problem, e);
                    failedForGood = needsTheUser(e.problem);
                    reportError(ConnectionAdvice.playFailure(context, profile, e));
                }
            } catch (IOException e) {
                if (!shutdownRequested)
                    fileLog.e(TAG, "Connection lost", e);
            } finally {
                // Report an unexpected end of connection unless an error was
                // already reported above.
                if (!shutdownRequested && !isError) {
                    reportError(context.getString(startedOk ? R.string.conn_lost
                                                            : R.string.conn_engine_silent));
                }
                isRunning = false;
                // The connection is dead; make sure the socket and the write thread don't linger
                link.quit();
                engineToGui.close();
            }
        });
        stdInThread.start();

        // Start a thread to write data to engine
        stdOutThread = new Thread(() -> {
            try {
                // UCI commands must not overtake login and engine selection
                while (!connected && !shutdownRequested && !isError)
                    Thread.sleep(50);
                if (!connected || shutdownRequested || isError)
                    return;

                String line;
                while ((line = guiToEngine.readLine()) != null) {
                    if (Thread.currentThread().isInterrupted())
                        return;
                    if (watchdog.sending(line, monotonicTime())) {
                        link.send(line);
                        line = ConnectionWatchdog.PROBE;
                        watchdog.sending(line, monotonicTime());
                    }
                    link.send(ConnectionWatchdog.PROBE.equals(line) ? "isready" : line);
                }
            } catch (IOException e) {
                if (!shutdownRequested)
                    fileLog.e(TAG, "Could not send", e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                if (isRunning && !isError && !shutdownRequested)
                    reportError(context.getString(R.string.conn_lost));
                isRunning = false;
                link.quit();
            }
        });
        stdOutThread.start();
    }

    /** Time in ms that, unlike GameClock, stops while the device sleeps. */
    private static long monotonicTime() {
        return System.nanoTime() / 1000000;
    }

    /** The server stopped answering. Closing the socket ends the read thread,
     *  which makes the computer player restart an interrupted search. */
    private void connectionLost() {
        if (shutdownRequested)
            return;
        fileLog.e(TAG, "No answer from server, closing connection");
        reportError(context.getString(R.string.conn_lost));
        link.close();
    }

    private int hashMB = -1;
    private String gaviotaTbPath = "";
    private String syzygyPath = "";
    private boolean optionsInitialized = false;

    @Override
    public void initOptions(EngineOptions engineOptions) {
        super.initOptions(engineOptions);
        hashMB = engineOptions.hashMB;
        setOption("Hash", engineOptions.hashMB);
        syzygyPath = engineOptions.getEngineRtbPath(true);
        setOption("SyzygyPath", syzygyPath);
        gaviotaTbPath = engineOptions.getEngineGtbPath(true);
        setOption("GaviotaTbPath", gaviotaTbPath);
        optionsInitialized = true;
    }

    @Override
    protected File getOptionsFile() {
        return new File(fileName + ".ini");
    }

    @Override
    public boolean optionsOk(EngineOptions engineOptions) {
        if (isError)
            return false;
        if (!optionsInitialized)
            return true;
        if (!networkID.equals(engineOptions.networkID))
            return false;
        if (hashMB != engineOptions.hashMB)
            return false;
        if (hasOption("gaviotatbpath") && !gaviotaTbPath.equals(engineOptions.getEngineGtbPath(true)))
            return false;
        if (hasOption("syzygypath") && !syzygyPath.equals(engineOptions.getEngineRtbPath(true)))
            return false;
        return true;
    }

    @Override
    public String readLineFromEngine(int timeoutMillis) {
        String ret = engineToGui.readLine(timeoutMillis);
        if (ret == null)
            return null;
        if (ret.length() > 0) {
            Log.d(TAG, "Engine -> GUI: " + ret);
        }
        return ret;
    }

    @Override
    public void writeLineToEngine(String data) {
        Log.d(TAG, "GUI -> Engine: " + data);
        guiToEngine.addLine(data);
    }

    @Override
    public void shutDown() {
        fileLog.i(TAG, "=== Connection shutting down ===");
        shutdownRequested = true;
        isRunning = false;
        // Abort a connect/TLS handshake/login in progress. Once connected, the
        // write thread sends "quit" and closes the socket.
        if (!connected)
            link.close();
        if (startupThread != null)
            startupThread.interrupt();
        super.shutDown();
        if (stdOutThread != null)
            stdOutThread.interrupt();
        if (stdInThread != null)
            stdInThread.interrupt();
    }
}
