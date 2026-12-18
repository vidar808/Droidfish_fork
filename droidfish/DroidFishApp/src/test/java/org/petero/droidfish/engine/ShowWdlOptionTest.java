package org.petero.droidfish.engine;

import org.junit.Test;
import org.petero.droidfish.EngineOptions;

import java.io.File;
import java.util.ArrayList;

import static org.junit.Assert.*;

/** UCI_ShowWDL is enabled only for engines that declare it. */
public class ShowWdlOptionTest {
    private static class RecordingEngine extends UCIEngineBase {
        final ArrayList<String> written = new ArrayList<>();
        @Override protected void startProcess() {}
        @Override protected File getOptionsFile() { return new File("/dev/null"); }
        @Override public String readLineFromEngine(int timeoutMillis) { return null; }
        @Override public void writeLineToEngine(String data) { written.add(data); }
        @Override public boolean optionsOk(EngineOptions eo) { return true; }
    }

    @Test
    public void sentWhenDeclared() {
        RecordingEngine e = new RecordingEngine();
        e.registerOption("option name UCI_ShowWDL type check default false".split(" "));
        e.initOptions(new EngineOptions());
        assertTrue(e.written.contains("setoption name UCI_ShowWDL value true"));
    }

    @Test
    public void notSentWhenAbsent() {
        RecordingEngine e = new RecordingEngine();
        e.registerOption("option name Hash type spin default 16 min 1 max 1024".split(" "));
        e.initOptions(new EngineOptions());
        for (String line : e.written)
            assertFalse(line, line.toLowerCase().contains("uci_showwdl"));
    }

    @Test
    public void notSentWhenNotACheckOption() {
        RecordingEngine e = new RecordingEngine();
        e.registerOption("option name UCI_ShowWDL type string default no".split(" "));
        e.initOptions(new EngineOptions());
        for (String line : e.written)
            assertFalse(line, line.toLowerCase().contains("uci_showwdl"));
    }
}
