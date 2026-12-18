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

import java.io.File;
import java.io.FileWriter;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/** Playing on a server: connecting, and what the user is told if it fails. */
public class NetworkEngineConnectTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private final BlockingQueue<String> errors = new LinkedBlockingQueue<>();
    private FakeChessServer server;
    private MockedStatic<DroidFishApp> app;
    private MockedStatic<NetworkFileLogger> log;
    private NetworkEngine engine;

    @Before
    public void start() throws Exception {
        server = new FakeChessServer();
        server.token = "secret";
        Context context = mock(Context.class);
        when(context.getString(anyInt())).thenAnswer(inv -> "string " + inv.getArgument(0));
        when(context.getString(anyInt(), any())).thenAnswer(inv -> "string " + inv.getArgument(0));
        app = mockStatic(DroidFishApp.class);
        app.when(DroidFishApp::getContext).thenReturn(context);
        NetworkFileLogger noLog = mock(NetworkFileLogger.class);
        log = mockStatic(NetworkFileLogger.class);
        log.when(NetworkFileLogger::getInstance).thenReturn(noLog);
    }

    @After
    public void stop() throws Exception {
        if (engine != null)
            engine.shutDown();
        server.close();
        app.close();
        log.close();
    }

    private void connect(String token, String engineName) throws Exception {
        File config = folder.newFile("engine");
        try (FileWriter w = new FileWriter(config)) {
            w.write("NETE\n127.0.0.1\n" + server.port() + "\nnotls\n" + token + "\n\ntoken\n" +
                    "\n\n\n\n\n\n" + engineName + "\n");
        }
        engine = new NetworkEngine(config.getPath(), new EngineOptions(), errors::add);
        engine.initialize();
        engine.writeLineToEngine("uci");
    }

    private void assertFails(int message) throws Exception {
        assertEquals("string " + message, errors.poll(10, TimeUnit.SECONDS));
        assertNull("the player restarts the search when it reads null",
                   engine.readLineFromEngine(5000));
        assertNull("only one message", errors.poll(200, TimeUnit.MILLISECONDS));
    }

    @Test
    public void logsInAndSelectsTheEngine() throws Exception {
        connect("secret", "Dragon");
        assertEquals("id name Test engine 1", engine.readLineFromEngine(10000));
        assertEquals("uciok", engine.readLineFromEngine(10000));
        assertEquals("[AUTH secret, ENGINE_LIST, SELECT_ENGINE Dragon, uci]",
                     server.received.toString());
        assertNull(errors.poll());
        engine.shutDown();
        for (int i = 0; i < 100 && !server.received.contains("quit"); i++)
            Thread.sleep(50);
        assertTrue("says goodbye", server.received.contains("quit"));
        assertNull("no message when stopped on purpose", errors.poll());
    }

    @Test
    public void wrongToken() throws Exception {
        connect("old", "Dragon");
        assertFails(R.string.conn_login_failed);
        assertTrue("a new start gets the same answer", engine.failedForGood());
    }

    @Test
    public void missingEngine() throws Exception {
        connect("secret", "Komodo");
        assertFails(R.string.conn_engine_missing);
        assertTrue(engine.failedForGood());
    }

    @Test
    public void serverSaysItIsFull() throws Exception {
        server.refusal = "full";
        connect("secret", "Dragon");
        assertFails(R.string.conn_server_full);
        assertFalse("another client may leave", engine.failedForGood());
    }

    @Test
    public void onlyRefusalsThatNeedTheUserEndTheRetries() {
        for (ServerLink.Problem problem : ServerLink.Problem.values()) {
            boolean expected;
            switch (problem) {
            case UNKNOWN_HOST: case UNREACHABLE: case REFUSED: case CLOSED: case NO_ANSWER:
            case SERVER_FULL: case RELAY_NO_SERVER: case RELAY_IN_USE: case RELAY_ERROR:
            case CANCELLED:
            case PAIRING_CLOSED: case PAIRING_WRONG_CODE: case PAIRING_UNSUPPORTED:
                expected = false; // Passing states, or never met while playing
                break;
            default:
                expected = true;
                break;
            }
            assertEquals(problem.name(), expected, NetworkEngine.needsTheUser(problem));
        }
    }

    @Test
    public void serverStartsWhileConnecting() throws Exception {
        server.close();
        int port = server.port();
        connect("secret", "Dragon");
        Thread.sleep(500);
        server = new FakeChessServer(port);
        server.token = "secret";
        assertEquals("id name Test engine 1", engine.readLineFromEngine(10000));
        assertNull(errors.poll());
    }
}
