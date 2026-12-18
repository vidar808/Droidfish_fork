package org.petero.droidfish.engine;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.petero.droidfish.EngineOptions;
import org.petero.droidfish.book.BookOptions;
import org.petero.droidfish.gamelogic.GameClock;
import org.petero.droidfish.gamelogic.Move;
import org.petero.droidfish.gamelogic.Position;
import org.petero.droidfish.gamelogic.SearchListener;
import org.petero.droidfish.gamelogic.TextIO;

import java.util.ArrayList;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** The clock values the engine really receives in the "go" command. */
public class EngineClockTest {
    private static final String AFTER_E4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1";
    private static final int FIVE_MINUTES = 5 * 60 * 1000;
    private static final int TOLERANCE = 30 * 1000; // For a slow test machine

    private final BlockingQueue<String> fromEngine = new LinkedBlockingQueue<>();
    private final BlockingQueue<String> goCommands = new LinkedBlockingQueue<>();
    private final BlockingQueue<String> ponderHits = new LinkedBlockingQueue<>();
    private MockedStatic<UCIEngineBase> engineFactory;
    private DroidComputerPlayer player;

    @Before
    public void startPlayerWithFakeEngine() {
        UCIEngine engine = mock(UCIEngine.class);
        when(engine.optionsOk(any())).thenReturn(true);
        when(engine.getUCIOptions()).thenReturn(new UCIOptions());
        when(engine.readLineFromEngine(anyInt())).thenAnswer(inv -> {
            try {
                String s = fromEngine.poll(inv.<Integer>getArgument(0), TimeUnit.MILLISECONDS);
                return s == null ? "" : s;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return "";
            }
        });
        doAnswer(inv -> {
            String cmd = inv.getArgument(0);
            if (cmd.equals("uci"))
                fromEngine.add("uciok");
            else if (cmd.equals("isready"))
                fromEngine.add("readyok");
            else if (cmd.startsWith("go "))
                goCommands.add(cmd);
            else if (cmd.equals("ponderhit"))
                ponderHits.add(cmd);
            return null;
        }).when(engine).writeLineToEngine(anyString());

        engineFactory = mockStatic(UCIEngineBase.class);
        engineFactory.when(() -> UCIEngineBase.getEngine(any(), any(), any())).thenReturn(engine);

        player = new DroidComputerPlayer(mock(SearchListener.class));
        player.setEngineOptions(new EngineOptions());
        BookOptions noBook = new BookOptions();
        noBook.filename = "nobook:";
        player.setBookOptions(noBook);
    }

    @After
    public void stop() {
        player.shutdownEngine();
        player.setBookOptions(new BookOptions());
        engineFactory.close();
    }

    private String search(String fen, String ponderMove, long requestTime) throws Exception {
        Position pos = TextIO.readFEN(fen);
        Move ponder = ponderMove == null ? null : TextIO.UCIstringToMove(ponderMove);
        player.queueSearchRequest(DroidComputerPlayer.SearchRequest.searchRequest(
                1, requestTime, new Position(pos), new ArrayList<>(), pos, false,
                FIVE_MINUTES, FIVE_MINUTES, 0, 0, 0, ponder != null, ponder,
                "fake", Integer.MAX_VALUE));
        String go = goCommands.poll(20, TimeUnit.SECONDS);
        assertNotNull("no go command was sent", go);
        return go;
    }

    private static int clock(String go, String name) {
        Matcher m = Pattern.compile("\\b" + name + " (\\d+)").matcher(go);
        assertTrue(go, m.find());
        return Integer.parseInt(m.group(1));
    }

    private static void assertAbout(String go, String name, int expected) {
        int actual = clock(go, name);
        assertTrue(name + " should be just under " + expected + ": " + go,
                   actual <= expected && actual > expected - TOLERANCE);
    }

    @Test
    public void whiteEngineGetsItsRealClock() throws Exception {
        String go = search(TextIO.startPosFEN, null, GameClock.now());
        assertAbout(go, "wtime", FIVE_MINUTES);
        assertEquals(FIVE_MINUTES, clock(go, "btime"));
    }

    @Test
    public void blackEngineGetsItsRealClock() throws Exception {
        String go = search(AFTER_E4, null, GameClock.now());
        assertEquals(FIVE_MINUTES, clock(go, "wtime"));
        assertAbout(go, "btime", FIVE_MINUTES);
    }

    @Test
    public void delayedPonderPreservesBothClocksUntilPonderHit() throws Exception {
        // Black is still waiting for White to play the predicted move.
        String go = search(TextIO.startPosFEN, "e2e4", GameClock.now() - 60 * 1000);
        assertTrue(go, go.contains(" ponder"));
        assertEquals(FIVE_MINUTES, clock(go, "wtime"));
        assertEquals(FIVE_MINUTES, clock(go, "btime"));
        player.ponderHit(1);
        assertNotNull(ponderHits.poll(5, TimeUnit.SECONDS));
    }

    @Test
    public void timeSpentStartingTheEngineIsDeducted() throws Exception {
        String go = search(TextIO.startPosFEN, null, GameClock.now() - 60 * 1000);
        assertAbout(go, "wtime", FIVE_MINUTES - 60 * 1000);
        assertEquals(FIVE_MINUTES, clock(go, "btime"));
    }

    @Test
    public void blackEngineStartupOnlyCostsBlackTime() throws Exception {
        String go = search(AFTER_E4, null, GameClock.now() - 60 * 1000);
        assertEquals(FIVE_MINUTES, clock(go, "wtime"));
        assertAbout(go, "btime", FIVE_MINUTES - 60 * 1000);
    }

    @Test
    public void expiredClockIsSentAsOneMillisecond() throws Exception {
        String go = search(TextIO.startPosFEN, null, GameClock.now() - 2 * FIVE_MINUTES);
        assertEquals(1, clock(go, "wtime"));
    }
}
