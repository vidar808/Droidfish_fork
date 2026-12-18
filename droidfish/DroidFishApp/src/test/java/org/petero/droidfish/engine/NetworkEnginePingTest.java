package org.petero.droidfish.engine;

import android.content.Context;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;
import org.petero.droidfish.DroidFishApp;
import org.petero.droidfish.EngineOptions;
import org.petero.droidfish.R;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/** PING against a real socket: a server that says it answers PING, and an
 *  engine behind it that never answers "isready" during a search. */
public class NetworkEnginePingTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private final BlockingQueue<String> errors = new LinkedBlockingQueue<>();
    private final BlockingQueue<String> received = new LinkedBlockingQueue<>();
    private ServerSocket server;
    private volatile boolean silent;
    private volatile String greeting = "AUTH_REQUIRED token protocol=2 caps=ping,limits";
    private volatile String listed = "SERVER protocol=2 caps=ping,limits";
    private MockedStatic<DroidFishApp> app;
    private MockedStatic<NetworkFileLogger> log; // The real one writes a file
    private NetworkEngine engine;

    private void connect(boolean oneEnginePerPort) throws Exception {
        server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(this::runServer);
        t.setDaemon(true);
        t.start();

        File config = folder.newFile("engine");
        try (OutputStream os = new FileOutputStream(config)) {
            os.write(("NETE\n127.0.0.1\n" + server.getLocalPort() + "\nnotls\nsecret\n\ntoken\n" +
                      "\n\n\n\n\n\n" + (oneEnginePerPort ? "" : "Dragon") + "\n\n").getBytes());
        }
        Context context = mock(Context.class);
        when(context.getString(anyInt())).thenAnswer(inv -> "string " + inv.getArgument(0));
        app = mockStatic(DroidFishApp.class);
        app.when(DroidFishApp::getContext).thenReturn(context);
        NetworkFileLogger noLog = mock(NetworkFileLogger.class);
        log = mockStatic(NetworkFileLogger.class);
        log.when(NetworkFileLogger::getInstance).thenReturn(noLog);
        EngineOptions options = new EngineOptions();
        options.networkID = config.getPath();
        engine = new NetworkEngine(config.getPath(), options, errors::add);
        engine.watchdog = new ConnectionWatchdog(60000, 60000, 60000, 60000, 500, 1500);
        engine.initialize();
    }

    @After
    public void disconnect() throws IOException {
        if (engine != null)
            engine.shutDown();
        server.close();
        app.close();
        log.close();
    }

    private void runServer() {
        try (Socket s = server.accept();
             BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()))) {
            OutputStream out = s.getOutputStream();
            out.write((greeting + "\n").getBytes());
            String line;
            while ((line = in.readLine()) != null) {
                received.add(line);
                String reply = null;
                if (line.startsWith("AUTH ")) {
                    reply = "AUTH_OK";
                } else if (line.equals("ENGINE_LIST")) {
                    reply = "ENGINE Dragon\n" + listed + "\nENGINES_END";
                } else if (line.startsWith("SELECT_ENGINE ")) {
                    reply = "ENGINE_SELECTED";
                } else if (line.equals("uci")) {
                    reply = "uciok";
                } else if (line.equals("PING")) {
                    reply = "PONG";
                } else if (line.equals("stop")) {
                    reply = "info string server: search stopped\nbestmove e2e4";
                } // "isready" is never answered: PING must do without it
                if (reply != null && !silent)
                    out.write((reply + "\n").getBytes());
            }
        } catch (IOException ignore) {
        }
    }

    /** Next line for the GUI, "" on timeout, or null if the connection is closed. */
    private String read(int timeoutMs) {
        return engine.readLineFromEngine(timeoutMs);
    }

    private int pings() {
        int n = 0;
        for (String line : received)
            if (line.equals("PING"))
                n++;
        return n;
    }

    @Test
    public void quietConnectionIsPingedAndStaysOpen() throws Exception {
        connect(false);
        engine.writeLineToEngine("uci");
        assertEquals("uciok", read(10000));
        engine.writeLineToEngine("go infinite");
        assertEquals("PONG is not for the GUI", "", read(4000));
        assertNull(errors.poll());
        assertTrue("pings: " + pings(), pings() >= 3);
        engine.writeLineToEngine("stop");
        assertEquals("info string server: search stopped", read(5000));
        assertEquals("bestmove e2e4", read(5000));
        assertFalse("no isready probe with PING", received.contains("isready"));
        assertEquals("[AUTH secret, ENGINE_LIST, SELECT_ENGINE Dragon, uci]",
                     new java.util.ArrayList<>(received).subList(0, 4).toString());
    }

    @Test
    public void idleConnectionThatDiesIsReported() throws Exception {
        connect(false);
        engine.writeLineToEngine("uci");
        assertEquals("uciok", read(10000));
        assertEquals("", read(2000)); // Idle: nothing is owed, PING goes on
        assertNull(errors.poll());

        silent = true;
        assertNull("closed after the unanswered PING", read(10000));
        assertEquals("string " + R.string.conn_lost, errors.poll(5, TimeUnit.SECONDS));
        assertNull("only one message", errors.poll(1, TimeUnit.SECONDS));
    }

    @Test
    public void announcementOnTheLoginLineIsEnough() throws Exception {
        listed = "ENGINE Other";
        connect(true); // No engine list is asked for
        engine.writeLineToEngine("uci");
        assertEquals("uciok", read(10000));
        assertEquals("", read(2500));
        assertTrue("pings: " + pings(), pings() >= 2);
        assertFalse(received.contains("ENGINE_LIST"));
    }

    @Test
    public void serverThatAnnouncesNothingGetsNoPing() throws Exception {
        greeting = "AUTH_REQUIRED";
        listed = "ENGINE Other";
        connect(false);
        engine.writeLineToEngine("uci");
        assertEquals("uciok", read(10000));
        assertEquals("", read(2500));
        assertEquals(0, pings());
        assertNull(errors.poll());
    }
}
