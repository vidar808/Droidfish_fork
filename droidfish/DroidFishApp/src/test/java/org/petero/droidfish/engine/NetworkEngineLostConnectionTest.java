package org.petero.droidfish.engine;

import android.content.Context;

import org.junit.After;
import org.junit.Before;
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

/** A connection that stays open but goes silent, against a real socket. */
public class NetworkEngineLostConnectionTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private final BlockingQueue<String> errors = new LinkedBlockingQueue<>();
    private final BlockingQueue<String> received = new LinkedBlockingQueue<>();
    private ServerSocket server;
    private volatile boolean silent;
    private volatile boolean answersDuringSearch = true;
    private MockedStatic<DroidFishApp> app;
    private MockedStatic<NetworkFileLogger> log; // The real one writes a file
    private NetworkEngine engine;

    @Before
    public void connect() throws Exception {
        server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(this::runServer);
        t.setDaemon(true);
        t.start();

        File config = folder.newFile("engine");
        try (OutputStream os = new FileOutputStream(config)) {
            os.write(("NETE\n127.0.0.1\n" + server.getLocalPort() + "\nnotls\n\n\nnone\n").getBytes());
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
        engine.watchdog = new ConnectionWatchdog(1500, 1500, 60000, 60000);
        engine.initialize();
    }

    @After
    public void disconnect() throws IOException {
        engine.shutDown();
        server.close();
        app.close();
        log.close();
    }

    private void runServer() {
        try (Socket s = server.accept();
             BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()))) {
            boolean searching = false;
            String line;
            while ((line = in.readLine()) != null) {
                received.add(line);
                String reply = null;
                if (line.equals("uci")) {
                    reply = "uciok";
                } else if (line.equals("isready") && (!searching || answersDuringSearch)) {
                    reply = "readyok";
                } else if (line.startsWith("go")) {
                    searching = true;
                } else if (line.equals("stop")) {
                    searching = false;
                    reply = "bestmove e2e4";
                }
                if (reply != null && !silent)
                    s.getOutputStream().write((reply + "\n").getBytes());
            }
        } catch (IOException ignore) {
        }
    }

    /** Next line for the GUI, "" on timeout, or null if the connection is closed. */
    private String read(int timeoutMs) {
        return engine.readLineFromEngine(timeoutMs);
    }

    private void startSearch() {
        engine.writeLineToEngine("uci");
        assertEquals("uciok", read(10000));
        engine.writeLineToEngine("go infinite");
    }

    @Test
    public void silentServerIsReportedAndClosed() throws Exception {
        startSearch();
        assertEquals("a quiet search must go on, without extra output", "", read(5000));
        assertNull(errors.poll());

        silent = true;
        assertNull("the player restarts the search when it reads null", read(15000));
        assertEquals("string " + R.string.net_config_test_timeout, errors.poll(5, TimeUnit.SECONDS));
        assertNull("only one message", errors.poll(1, TimeUnit.SECONDS));
    }

    @Test
    public void engineThatIgnoresIsreadyDuringSearchStaysConnected() {
        answersDuringSearch = false;
        startSearch();
        assertEquals("", read(6000));
        engine.writeLineToEngine("stop");
        assertEquals("bestmove e2e4", read(5000));
        engine.writeLineToEngine("isready");
        assertEquals("readyok", read(5000));
        assertNull(errors.poll());
        for (String cmd : received)
            assertFalse(cmd, cmd.contains("probe"));
    }
}
