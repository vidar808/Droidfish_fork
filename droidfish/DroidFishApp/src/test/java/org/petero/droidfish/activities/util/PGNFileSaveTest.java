package org.petero.droidfish.activities.util;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;
import org.petero.droidfish.DroidFishApp;
import org.petero.droidfish.FileReplacement;
import org.petero.droidfish.activities.util.PGNFile.GameInfo;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;

import static org.junit.Assert.*;
import static org.mockito.Mockito.mockStatic;

/** Saving must never damage existing games or report success when it failed. */
public class PGNFileSaveTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private MockedStatic<DroidFishApp> app; // Toasts need a running app
    private File file;
    private PGNFile pgn;

    @Before
    public void setUp() throws IOException {
        app = mockStatic(DroidFishApp.class);
        file = new File(folder.getRoot(), "games.pgn");
        pgn = new PGNFile(file.getPath());
    }

    @After
    public void tearDown() {
        app.close();
    }

    private static String game(String white, int length) {
        StringBuilder sb = new StringBuilder();
        sb.append("[Event \"E\"]\n[White \"").append(white).append("\"]\n[Black \"B\"]\n\n");
        for (int i = 1; i <= length; i++)
            sb.append(i).append(". Nf3 Nf6 ").append(i + 1).append(". Ng1 Ng8\n");
        return sb.append("*\n\n").toString();
    }

    private static void write(File f, String s) throws IOException {
        try (OutputStream os = new FileOutputStream(f)) {
            os.write(s.getBytes("UTF-8"));
        }
    }

    private static String read(File f) throws IOException {
        byte[] buf = new byte[(int)f.length()];
        try (InputStream is = new FileInputStream(f)) {
            int n = 0;
            while (n < buf.length)
                n += is.read(buf, n, buf.length - n);
        }
        return new String(buf, "UTF-8");
    }

    private ArrayList<GameInfo> games() throws IOException {
        return pgn.getGameInfo(null, null);
    }

    private File tempFile() {
        return new File(file.getPath() + ".tmp_delete");
    }

    @Test
    public void replaceInsertAndDelete() throws IOException {
        String a = game("A", 3), b = game("Bö", 5), c = game("C", 2), n = game("New", 4);
        write(file, a + b + c);
        assertTrue(pgn.replacePGN(n, games().get(1), true));
        assertEquals(a + n + c, read(file));

        GameInfo last = games().get(2);
        assertTrue(pgn.replacePGN(b, new GameInfo().setNull(last.endPos), true));
        assertEquals(a + n + c + b, read(file));

        ArrayList<GameInfo> info = games();
        assertTrue(pgn.deleteGame(info.get(0), info));
        assertEquals(n + c + b, read(file));
        assertEquals(3, info.size());
        assertEquals(c, pgn.readOneGame(info.get(1)));
        assertFalse(tempFile().exists());
    }

    @Test
    public void leftoverTemporaryFileDoesNotEndUpInTheGames() throws IOException {
        String a = game("A", 3), b = game("B", 3);
        write(file, a + b);
        write(tempFile(), game("Stale", 500));
        assertTrue(pgn.replacePGN(game("N", 1), games().get(0), true));
        assertEquals(game("N", 1) + b, read(file));

        write(tempFile(), game("Stale", 500));
        assertTrue(pgn.deleteGame(games().get(0), null));
        assertEquals(b, read(file));
    }

    @Test
    public void failedRewriteIsReportedAndKeepsTheFile() throws IOException {
        String content = game("A", 3) + game("B", 3);
        write(file, content);
        GameInfo first = games().get(0);
        Thread.currentThread().interrupt();
        try {
            assertFalse(pgn.replacePGN(game("N", 1), first, false));
            assertFalse(pgn.deleteGame(first, null));
            assertFalse(pgn.autoSave(game("N", 1)));
            assertFalse(pgn.appendPGN(game("N", 1), true));
        } finally {
            Thread.interrupted();
        }
        assertArrayEquals(new String[]{file.getName()}, folder.getRoot().list());
        assertEquals(content, read(file));
    }

    @Test
    public void fileThatShrankIsAnErrorNotAnEndlessLoop() throws IOException {
        String content = game("A", 3);
        write(file, content);
        GameInfo beyondEnd = new GameInfo().setNull(content.length() + 100000);
        assertFalse(pgn.replacePGN(game("N", 1), beyondEnd, true));
        assertEquals(content, read(file));
        assertFalse(tempFile().exists());
    }

    @Test
    public void sameSizeChangeAfterSelectionRejectsStaleOffsets() throws IOException {
        String original = game("A", 1) + game("B", 1);
        write(file, original);
        GameInfo first = games().get(0);
        long timestamp = file.lastModified();
        String other = game("C", 1) + game("B", 1);
        write(file, other);
        assertTrue(file.setLastModified(timestamp));
        assertFalse(pgn.replacePGN(game("New", 1), first, true));
        assertFalse(pgn.deleteGame(first, null));
        assertEquals(other, read(file));
    }

    @Test
    public void fullDiskAndInterruptionBeforeRenameKeepOriginal() throws IOException {
        String original = game("A", 2);
        write(file, original);
        try {
            FileReplacement.write(file, out -> {
                out.write(42);
                throw new IOException("ENOSPC");
            });
            fail();
        } catch (IOException expected) {
            assertEquals("ENOSPC", expected.getMessage());
        }
        try {
            FileReplacement.write(file, out -> {
                out.write(42);
                Thread.currentThread().interrupt();
            });
            fail();
        } catch (java.io.InterruptedIOException expected) {
            // The close completed but replacement must still be canceled.
        } finally {
            Thread.interrupted();
        }
        assertArrayEquals(new String[]{file.getName()}, folder.getRoot().list());
        assertEquals(original, read(file));
    }

    @Test
    public void insertAfterMissingFinalNewlineSeparatesGames() throws IOException {
        String a = game("A", 1).trim();
        write(file, a);
        String b = game("B", 2);
        assertTrue(pgn.appendPGN(b, true));
        assertEquals(a + "\n" + b, read(file));
        assertEquals(2, games().size());
    }

    @Test
    public void failedAppendIsReported() throws IOException {
        assertTrue(file.mkdir()); // Cannot be opened for writing
        assertFalse(pgn.appendPGN(game("A", 1), false));
    }

    @Test
    public void appendAddsToTheEnd() throws IOException {
        assertTrue(pgn.appendPGN(game("A", 1), true));
        assertTrue(pgn.appendPGN(game("B", 1), true));
        assertEquals(game("A", 1) + game("B", 1), read(file));
    }

    @Test
    public void autoSaveKeepsTheNewestTwentyGamesWithoutDuplicates() throws IOException {
        for (int i = 1; i <= 25; i++)
            assertTrue(pgn.autoSave(game("G" + i, 1 + i % 4)));
        assertEquals(20, games().size());
        assertEquals(game("G25", 2), pgn.readOneGame(games().get(0)));
        assertEquals(game("G6", 3), pgn.readOneGame(games().get(19)));

        assertTrue(pgn.autoSave(game("G10", 3))); // Already in the file: moved first
        assertEquals(20, games().size());
        assertEquals(game("G10", 3), pgn.readOneGame(games().get(0)));
        assertEquals(game("G6", 3), pgn.readOneGame(games().get(19)));
    }
}
