package org.petero.droidfish;

import android.os.SystemClock;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.petero.droidfish.engine.UCIEngine;
import org.petero.droidfish.engine.UCIEngineBase;
import org.petero.droidfish.gamelogic.MoveGen;
import org.petero.droidfish.gamelogic.TextIO;
import static org.junit.Assert.*;

/** Tests the engines actually installed in this APK, with bounded searches. */
@RunWith(AndroidJUnit4.class)
public class LocalEngineCapabilityTest {
    private String identity;
    private String network; // Stockfish's "NNUE evaluation using ..." report
    private String read(UCIEngine engine, String prefix, long timeout) {
        long end = SystemClock.elapsedRealtime() + timeout;
        while (SystemClock.elapsedRealtime() < end) {
            String line = engine.readLineFromEngine(200);
            if (line == null) break;
            if (line.startsWith("id name ")) identity = line.substring(8);
            if (line.startsWith("info string NNUE evaluation using ")) network = line;
            if (line.startsWith("option ")) engine.registerOption(line.split(" +"));
            if (line.startsWith(prefix)) return line;
        }
        fail("Bundled engine did not return " + prefix);
        return "";
    }

    private void search(String name) throws Exception {
        EngineOptions options = new EngineOptions();
        options.workDir = InstrumentationRegistry.getInstrumentation().getTargetContext()
            .getCacheDir().getAbsolutePath();
        options.hashMB = 16;
        List<String> errors = Collections.synchronizedList(new ArrayList<>());
        UCIEngine engine = UCIEngineBase.getEngine(name, options, errors::add);
        try {
            engine.initialize();
            engine.writeLineToEngine("uci");
            read(engine, "uciok", 20000);
            assertNotNull("Engine omitted its identity", identity);
            String expected = name.equals("rodent4") ? "rodent" : name;
            assertTrue("Wrong bundled engine: " + identity, identity.toLowerCase(java.util.Locale.ROOT).contains(expected));
            android.os.Bundle evidence = new android.os.Bundle();
            evidence.putString("qaEngine", name + ": " + identity);
            InstrumentationRegistry.getInstrumentation().sendStatus(2, evidence);
            engine.initOptions(options);
            engine.setOption("Threads", 1);
            // Match DroidComputerPlayer's first-game initialization before
            // requesting a position/search from the installed adapter.
            if (!"true".equals(InstrumentationRegistry.getArguments().getString("qaOmitNewGame")))
                engine.writeLineToEngine("ucinewgame");
            engine.writeLineToEngine("isready");
            read(engine, "readyok", 15000);
            engine.writeLineToEngine("position startpos");
            engine.writeLineToEngine("go depth 3");
            String move = read(engine, "bestmove ", 15000).split(" +")[1];
            assertTrue(new MoveGen().legalMoves(TextIO.readFEN(TextIO.startPosFEN))
                       .contains(TextIO.UCIstringToMove(move)));
            assertTrue(errors.toString(), errors.isEmpty());
            if (name.equals("stockfish")) {
                // The 98 MB network is read in place from the APK, with no extracted copy.
                assertNotNull("Stockfish did not report its network", network);
                assertTrue(network, network.contains(".apk@"));
                java.io.File copy = new java.io.File(InstrumentationRegistry.getInstrumentation()
                        .getTargetContext().getFilesDir(), "engine/nn-1a298aa575a0.nnue");
                assertFalse("extracted network copy remains: " + copy, copy.exists());
            }
        } finally {
            engine.shutDown();
        }
    }

    /** Rodent's playing styles are files the app unpacks into its own storage.
     *  The engine has to find them there: it then offers them as a list and loads the chosen one. */
    @Test public void rodentOffersItsStylesAndLoadsOne() throws Exception {
        EngineOptions options = new EngineOptions();
        options.workDir = InstrumentationRegistry.getInstrumentation().getTargetContext()
            .getCacheDir().getAbsolutePath();
        options.hashMB = 16;
        List<String> errors = Collections.synchronizedList(new ArrayList<>());
        UCIEngine engine = UCIEngineBase.getEngine("rodent4", options, errors::add);
        try {
            engine.initialize();
            engine.writeLineToEngine("uci");
            String styles = read(engine, "option name Personality type combo ", 20000);
            assertTrue(styles, styles.contains(" var Morphy") && styles.contains(" var Petrosian"));
            read(engine, "uciok", 20000);
            engine.writeLineToEngine("setoption name Verbose value true");
            engine.writeLineToEngine("setoption name Personality value Morphy");
            String loaded = read(engine, "info string reading personality 'morphy.txt'", 15000);
            assertTrue(loaded, loaded.endsWith("(success)"));
            engine.writeLineToEngine("setoption name VerboseBook value true");
            engine.writeLineToEngine("position startpos");
            engine.writeLineToEngine("go depth 3");
            read(engine, "bestmove ", 15000);
            assertTrue(errors.toString(), errors.isEmpty());
        } finally {
            engine.shutDown();
        }
    }

    @Test public void bundledStockfish() throws Exception { search("stockfish"); }
    @Test public void bundledRodent() throws Exception { search("rodent4"); }
    @Test public void bundledPatricia() throws Exception { search("patricia"); }
}
