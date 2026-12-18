package org.petero.droidfish.book;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.view.View;
import android.widget.ListView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.petero.droidfish.R;
import org.petero.droidfish.Util;
import org.petero.droidfish.activities.OpeningExplorerActivity;
import org.petero.droidfish.activities.util.ChessBoardExplorer;
import org.petero.droidfish.activities.util.ExplorerMoveAdapter;
import org.petero.droidfish.gamelogic.GameClock;
import org.petero.droidfish.gamelogic.Move;
import org.petero.droidfish.gamelogic.TextIO;
import org.petero.droidfish.gamelogic.Position;
import org.petero.droidfish.gamelogic.MoveGen;
import org.petero.droidfish.gamelogic.UndoInfo;
import org.petero.droidfish.gamelogic.SearchListener;
import org.petero.droidfish.engine.DroidComputerPlayer;
import org.petero.droidfish.book.OpeningExplorer.ExplorerResult;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import org.petero.droidfish.TestFiles;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class LocalExplorerTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private static final String GAMES = "[Event \"A\"]\n[Result \"1-0\"]\n\n1. Nf3 Nf6 2. Nc3 Nc6 1-0\n\n" +
            "[Event \"B\"]\n[Result \"0-1\"]\n\n1. Nc3 Nc6 2. Nf3 Nf6 0-1\n";

    private File pgn(String text) throws Exception {
        File file = File.createTempFile("opening-test-", ".pgn", context.getCacheDir());
        try (FileOutputStream out = new FileOutputStream(file)) { out.write(text.getBytes(StandardCharsets.UTF_8)); }
        return file;
    }

    @Test public void bundledDatabaseHasRealResultsAndLegalCuratedMoves() throws Exception {
        File file = LocalBookDatabase.bundledFile(context);
        LocalBookDatabase.validateImport(file);
        try (LocalBookDatabase db = new LocalBookDatabase(file)) {
            Position pos = TextIO.readFEN(TextIO.startPosFEN);
            ExplorerResult root = db.query(pos);
            assertEquals(Long.parseLong(db.metadata("games")), root.totalGames());
            assertTrue(root.totalGames() > 0);
            assertTrue(root.moves.size() > 3);
            for (OpeningExplorer.ExplorerMove move : root.moves)
                assertTrue(MoveGen.instance.legalMoves(pos).contains(TextIO.UCIstringToMove(move.uci)));
            for (String san : new String[]{"e4", "e5"}) {
                pos.makeMove(TextIO.stringToMove(pos, san, null), new UndoInfo());
                TextIO.fixupEPSquare(pos);
            }
            boolean gambit = false;
            for (OpeningExplorer.ExplorerMove move : db.query(pos).moves)
                if (move.uci.equals("f2f4")) { assertTrue(move.lineCount > 0); assertEquals(1, move.lineType); gambit = true; }
            assertTrue(gambit);
        }
    }

    @Test public void bundledResultsHaveConsistentDisplayPercentages() throws Exception {
        File file = LocalBookDatabase.bundledFile(context);
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(), null, SQLiteDatabase.OPEN_READONLY);
             Cursor rows = db.rawQuery("SELECT white,draws,black FROM moves WHERE games > 0 " +
                     "UNION ALL SELECT white,draws,black FROM positions WHERE games > 0", null)) {
            assertTrue(rows.getCount() > 0);
            while (rows.moveToNext()) {
                int[] pct = OpeningExplorer.percentages(rows.getLong(0), rows.getLong(1), rows.getLong(2));
                assertEquals(100, pct[0] + pct[1] + pct[2]);
                for (int i = 0; i < 3; i++) {
                    assertTrue(pct[i] >= 0 && pct[i] <= 100);
                    if (rows.getLong(i) == 0) assertEquals(0, pct[i]);
                }
            }
        }
    }

    @Test public void boardSummaryNamesOutcomesAndLinksOnlyTheHeading() {
        ArrayList<OpeningExplorer.ExplorerMove> moves = new ArrayList<>();
        moves.add(new OpeningExplorer.ExplorerMove("e2e4", "e4", 50, 30, 20, 2650));
        moves.add(new OpeningExplorer.ExplorerMove("d2d4", "d4", 40, 35, 25, 2620));
        ExplorerResult result = new ExplorerResult("C50: Italian Game", 100, 60, 40, moves);
        java.util.concurrent.atomic.AtomicBoolean opened = new java.util.concurrent.atomic.AtomicBoolean();
        android.text.Spanned text = (android.text.Spanned)org.petero.droidfish.view.ExplorerSummary
                .build(context, result, () -> opened.set(true));
        assertTrue(text.toString().contains("C50: Italian Game"));
        assertTrue(text.toString().contains(context.getResources().getQuantityString(R.plurals.explorer_source_games, 200, "200")));
        assertTrue(text.toString().contains(context.getString(R.string.explorer_hdr_wdb)));
        assertTrue(text.toString().contains("50% / 30% / 20%  100  ~2650"));
        android.text.style.ClickableSpan[] links = text.getSpans(0, text.length(), android.text.style.ClickableSpan.class);
        assertEquals(1, links.length);
        assertEquals(0, text.getSpanStart(links[0]));
        assertEquals(context.getString(R.string.opening_explorer_title) + " ›",
                text.subSequence(0, text.getSpanEnd(links[0])).toString());
        links[0].onClick(null);
        assertTrue(opened.get());
        assertEquals(0, text.getSpans(0, text.length(), android.text.style.ForegroundColorSpan.class).length);
    }

    @Test public void explorerBarsDescribeResultsAndClearRecycledRows() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            ExplorerMoveAdapter adapter = new ExplorerMoveAdapter(context, new ArrayList<>());
            ArrayList<OpeningExplorer.ExplorerMove> moves = new ArrayList<>();
            moves.add(new OpeningExplorer.ExplorerMove("d5c4", "dxc4", 5, 3, 0, 0));
            moves.add(new OpeningExplorer.ExplorerMove("e7e6", "e6", 0, 0, 0, 0, 1, 0, 0));
            adapter.updateMoves(new ExplorerResult("", 5, 3, 0, moves));
            ListView list = new ListView(context);
            View row = adapter.getView(0, null, list);
            View bar = row.findViewById(R.id.wdlBar);
            assertTrue(bar.getContentDescription().toString().endsWith("63% / 37% / 0%"));
            adapter.getView(1, row, list);
            assertNull(bar.getContentDescription());
            adapter.getView(2, row, list);
            assertTrue(bar.getContentDescription().toString().endsWith("63% / 37% / 0%"));
        });
    }

    @Test public void rareMovesAndLinesAreDistinctFromZeroResultsAndTotals() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            ExplorerMoveAdapter adapter = new ExplorerMoveAdapter(context, new ArrayList<>());
            ArrayList<OpeningExplorer.ExplorerMove> moves = new ArrayList<>();
            moves.add(new OpeningExplorer.ExplorerMove("e2e4", "e4", 999, 0, 0, 0));
            moves.add(new OpeningExplorer.ExplorerMove("c2c4", "c4", 0, 1, 0, 0));
            moves.add(new OpeningExplorer.ExplorerMove("g1f3", "Nf3", 0, 0, 0, 0, 1, 0, 0));
            adapter.updateMoves(new ExplorerResult("", 999, 1, 0, moves));
            ListView list = new ListView(context);
            View row = adapter.getView(0, null, list);
            android.widget.TextView share = row.findViewById(R.id.gamePct);
            android.widget.TextView draw = row.findViewById(R.id.drawPct);
            assertEquals(">99%", share.getText().toString());
            assertEquals("0%", draw.getText().toString());
            assertTrue(row.getContentDescription().toString().contains("999"));
            adapter.getView(1, row, list);
            assertEquals("<1%", share.getText().toString());
            assertEquals("100%", draw.getText().toString());
            assertTrue(row.getContentDescription().toString().contains(context.getString(R.string.explorer_draw) + " 100%"));
            adapter.getView(2, row, list);
            assertEquals("", draw.getText().toString());
            assertFalse(row.getContentDescription().toString().contains("%"));
            assertFalse(adapter.areAllItemsEnabled());
            assertFalse(adapter.isEnabled(3));
            adapter.getView(3, row, list);
            assertTrue(row.getContentDescription().toString().contains("1000"));
            moves.subList(0, 2).clear();
            moves.add(new OpeningExplorer.ExplorerMove("a2a4", "a4", 0, 0, 0, 0));
            adapter.updateMoves(new ExplorerResult("", 0, 0, 0, moves));
            assertEquals(2, adapter.getCount());
        });
    }

    @Test public void importedTranspositionsKeepEachMoveResultIndependent() throws Exception {
        File source = pgn(GAMES);
        try {
            LocalBookImporter.importBook(context, Uri.fromFile(source), "Synthetic transpositions");
            try (LocalBookDatabase db = new LocalBookDatabase(LocalBookDatabase.importedFile(context))) {
                ExplorerResult root = db.query(TextIO.readFEN(TextIO.startPosFEN));
                assertEquals(2, root.totalGames());
                assertEquals(2, root.moves.size());
                assertEquals(1, root.moves.get(0).totalGames());
            }
            try (SQLiteDatabase db = SQLiteDatabase.openDatabase(LocalBookDatabase.importedFile(context).getPath(), null, SQLiteDatabase.OPEN_READONLY);
                 Cursor c = db.rawQuery("SELECT m.white,m.black FROM moves m JOIN positions p ON m.next_id=p.id " +
                         "WHERE p.games=2 AND m.games=1 ORDER BY m.white", null)) {
                assertTrue(c.moveToFirst()); assertEquals(0, c.getInt(0)); assertEquals(1, c.getInt(1));
                assertTrue(c.moveToNext()); assertEquals(1, c.getInt(0)); assertEquals(0, c.getInt(1));
                assertFalse(c.moveToNext());
            }
        } finally { source.delete(); }
    }

    @Test public void failedAndCancelledImportsPreservePreviousBook() throws Exception {
        File source = pgn(GAMES), bad = pgn("[Variant \"Chess960\"]\n[Result \"1-0\"]\n1. e4 e5 1-0\n\n[Result \"1-0\"]\n1. e5 1-0");
        try {
            LocalBookImporter.importBook(context, Uri.fromFile(source), "Valid");
            File target = LocalBookDatabase.importedFile(context);
            byte[] before = TestFiles.read(target);
            try { LocalBookImporter.importBook(context, Uri.fromFile(bad), "Invalid"); fail("must reject a file with no legal standard games or lines"); }
            catch (java.io.IOException expected) { }
            assertArrayEquals(before, TestFiles.read(target));
            Thread.currentThread().interrupt();
            try { LocalBookImporter.importBook(context, Uri.fromFile(source), "Cancelled"); fail("must cancel"); }
            catch (java.io.IOException expected) { }
            finally { Thread.interrupted(); }
            assertArrayEquals(before, TestFiles.read(target));
        } finally { source.delete(); bad.delete(); }
    }

    @Test public void cacheOnlyProviderLoadsWithoutAnyApiToken() throws Exception {
        LocalExplorerBook provider = new LocalExplorerBook();
        CountDownLatch ready = new CountDownLatch(1);
        provider.setOnDataReady(ready::countDown);
        try {
            Position pos = TextIO.readFEN(TextIO.startPosFEN);
            assertNull(provider.getExplorerResult(pos));
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            assertTrue(provider.getError(), provider.getError().isEmpty());
            assertTrue(provider.getExplorerResult(pos).totalGames() > 0);
        } finally { provider.shutdown(); }
    }

    @Test public void preparedBookCanBeImportedFromDeviceStorage() throws Exception {
        File starter = LocalBookDatabase.bundledFile(context);
        LocalBookImporter.importBook(context, Uri.fromFile(starter), "Prepared book");
        assertArrayEquals(TestFiles.read(starter),
                TestFiles.read(LocalBookDatabase.importedFile(context)));
        File broken = File.createTempFile("broken-opening-", ".db", context.getCacheDir());
        try {
            TestFiles.write(broken, TestFiles.read(starter));
            try (SQLiteDatabase db = SQLiteDatabase.openDatabase(broken.getPath(), null, SQLiteDatabase.OPEN_READWRITE)) {
                db.execSQL("UPDATE moves SET next_id=position_id");
            }
            try { LocalBookImporter.importBook(context, Uri.fromFile(broken), "Broken graph"); fail("must reject wrong move destinations"); }
            catch (java.io.IOException expected) { }
            assertArrayEquals(TestFiles.read(starter),
                    TestFiles.read(LocalBookDatabase.importedFile(context)));
        } finally { broken.delete(); }
    }

    @Test public void offlinePlayBookOverridesAnEnabledOnlinePreference() throws Exception {
        DroidBook book = DroidBook.getInstance();
        BookOptions options = new BookOptions();
        options.filename = "local:";
        options.lichessExplorerEnabled = true;
        options.lichessApiToken = "synthetic-not-a-token";
        try {
            book.setOptions(options);
            IOpeningBook.BookPosInput input = new IOpeningBook.BookPosInput(
                    TextIO.readFEN(TextIO.startPosFEN), null, null);
            assertFalse(book.needsNetworkLookup(input));
            assertTrue(options.lichessExplorerEnabled); // caller preferences remain untouched
        } finally {
            options.filename = "internal:";
            options.lichessExplorerEnabled = false;
            book.setOptions(options);
            book.shutdownExplorer();
        }
    }

    @Test public void computerWaitsForColdLocalBookWithoutBlockingUi() throws Exception {
        exerciseColdGameplay(false);
    }

    @Test public void cancelledColdBookLookupDoesNotPlayAStaleMove() throws Exception {
        exerciseColdGameplay(true);
    }

    @Test public void computerUsesColdImportedBookBeforeBundledMoves() throws Exception {
        File source = pgn("[Result \"1-0\"]\n1. a3 a6 1-0");
        try {
            LocalBookImporter.importBook(context, Uri.fromFile(source), "User repertoire");
            exerciseColdGameplay(false, true);
        } finally { source.delete(); }
    }

    private void exerciseColdGameplay(boolean cancel) throws Exception {
        exerciseColdGameplay(cancel, false);
    }

    private void exerciseColdGameplay(boolean cancel, boolean imported) throws Exception {
        DroidBook book = DroidBook.getInstance();
        book.shutdownExplorer();
        BookOptions options = new BookOptions();
        options.filename = imported ? "imported:" : BookOptions.DEFAULT_FILENAME;
        book.setOptions(options);
        // Deterministically hold the database worker to expose the first-visit
        // race. Verify observable gameplay timing, cancellation and UI progress.
        java.lang.reflect.Field providerField = DroidBook.class.getDeclaredField(imported ? "importedExplorerBook" : "localExplorerBook");
        providerField.setAccessible(true);
        LocalExplorerBook provider = (LocalExplorerBook)providerField.get(book);
        java.lang.reflect.Field executorField = LocalExplorerBook.class.getDeclaredField("executor");
        executorField.setAccessible(true);
        java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        executorField.set(provider, executor);
        CountDownLatch gate = new CountDownLatch(1), moveReady = new CountDownLatch(1);
        executor.submit(() -> { try { gate.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } });
        java.util.concurrent.atomic.AtomicReference<String> command = new java.util.concurrent.atomic.AtomicReference<>();
        SearchListener listener = (SearchListener)java.lang.reflect.Proxy.newProxyInstance(
                SearchListener.class.getClassLoader(), new Class[]{SearchListener.class}, (proxy, method, args) -> {
                    if (method.getName().equals("notifySearchResult")) {
                        command.set((String)args[1]);
                        moveReady.countDown();
                    }
                    return null;
                });
        DroidComputerPlayer player = new DroidComputerPlayer(listener);
        Position position = TextIO.readFEN(TextIO.startPosFEN);
        IOpeningBook.BookPosInput input = new IOpeningBook.BookPosInput(position, position, new java.util.ArrayList<>());
        try {
            assertTrue(book.needsBookLookup(input));
            DroidComputerPlayer.SearchRequest request = DroidComputerPlayer.SearchRequest.searchRequest(
                    701, GameClock.now(), new Position(position), new java.util.ArrayList<>(),
                    new Position(position), false, 60000, 60000, 0, 0, 0, false, null, "stockfish", Integer.MAX_VALUE);
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> player.queueSearchRequest(request));
            assertFalse("Played the internal fallback before the selected database was ready", moveReady.await(150, TimeUnit.MILLISECONDS));
            // This round trip would deadlock if the UI were waiting for SQLite.
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> { });
            if (cancel) player.stopSearch();
            gate.countDown();
            provider.awaitResult(position, 5000);
            assertFalse(book.needsBookLookup(input));
            if (cancel) {
                assertFalse("Cancelled lookup played a stale move", moveReady.await(300, TimeUnit.MILLISECONDS));
            } else {
                assertTrue("Computer did not resume after loading its book", moveReady.await(5, TimeUnit.SECONDS));
                Move played = TextIO.stringToMove(position, command.get(), null);
                assertNotNull(played);
                assertTrue(MoveGen.instance.legalMoves(position).contains(played));
                if (imported) assertEquals(TextIO.UCIstringToMove("a2a3"), played);
            }
        } finally {
            gate.countDown();
            player.stopSearch();
            player.shutdownEngine();
            options.filename = "internal:";
            book.setOptions(options);
            book.shutdownExplorer();
            executor.shutdownNow();
        }
    }

    @Test public void defaultAndLegacySelectionUseOneBundledBook() throws Exception {
        DroidBook book = DroidBook.getInstance();
        Position root = TextIO.readFEN(TextIO.startPosFEN);
        IOpeningBook.BookPosInput input = new IOpeningBook.BookPosInput(root, null, null);
        try {
            for (String selection : new String[]{"local:", "internal:", ""}) {
                BookOptions options = new BookOptions();
                options.filename = selection;
                options.lichessExplorerEnabled = true;
                options.lichessApiToken = "synthetic-not-a-token";
                book.setOptions(options);
                assertFalse(book.needsNetworkLookup(input));
                book.fetchBook(input, 5000);
                assertNotNull(book.getBookMove(input));
                assertTrue(book.getAllBookMoves(input, false).second.size() > 3);
            }
            try (java.io.InputStream old = context.getAssets().open("book.bin")) {
                fail("Legacy book is still packaged");
            } catch (java.io.IOException expected) { }
        } finally { book.setOptions(new BookOptions()); book.shutdownExplorer(); }
    }

    @Test public void importedBookOverridesAndBundledBookFillsItsGaps() throws Exception {
        File source = pgn("[Result \"1-0\"]\n1. a3 a6 1-0");
        DroidBook book = DroidBook.getInstance();
        try {
            LocalBookImporter.importBook(context, Uri.fromFile(source), "User repertoire");
            BookOptions options = new BookOptions();
            options.filename = "imported:";
            options.lichessExplorerEnabled = true;
            options.lichessApiToken = "synthetic-not-a-token";
            book.setOptions(options);
            Position root = TextIO.readFEN(TextIO.startPosFEN);
            IOpeningBook.BookPosInput input = new IOpeningBook.BookPosInput(root, null, null);
            assertFalse(book.needsNetworkLookup(input));
            book.fetchBook(input, 5000);
            assertEquals(1, book.getAllBookMoves(input, false).second.size());
            assertEquals(TextIO.UCIstringToMove("a2a3"), book.getBookMove(input));
            root.makeMove(TextIO.UCIstringToMove("e2e4"), new UndoInfo());
            book.fetchBook(input, 5000);
            assertTrue(book.getAllBookMoves(input, false).second.contains(TextIO.UCIstringToMove("c7c5")));
            assertNotNull(book.getBookMove(input));
            root.setCastleMask(0);
            book.fetchBook(input, 5000);
            assertNull(book.getBookMove(input)); // No source has a move: normal engine search follows.
        } finally { source.delete(); book.setOptions(new BookOptions()); book.shutdownExplorer(); }
    }

    @Test public void replacingAnImportedBookInvalidatesItsGameplayCache() throws Exception {
        File first = pgn("[Result \"1-0\"]\n1. a3 a6 1-0");
        File second = pgn("[Result \"1-0\"]\n1. h3 h6 1-0");
        DroidBook book = DroidBook.getInstance();
        try {
            LocalBookImporter.importBook(context, Uri.fromFile(first), "First repertoire");
            BookOptions options = new BookOptions(); options.filename = "imported:";
            book.setOptions(options);
            Position root = TextIO.readFEN(TextIO.startPosFEN);
            IOpeningBook.BookPosInput input = new IOpeningBook.BookPosInput(root, null, null);
            book.fetchBook(input, 5000);
            assertEquals(TextIO.UCIstringToMove("a2a3"), book.getBookMove(input));
            LocalBookImporter.importBook(context, Uri.fromFile(second), "Replacement repertoire");
            assertTrue(book.needsBookLookup(input));
            book.fetchBook(input, 5000);
            assertEquals(TextIO.UCIstringToMove("h2h3"), book.getBookMove(input));
        } finally { first.delete(); second.delete(); book.setOptions(new BookOptions()); book.shutdownExplorer(); }
    }

    @Test public void unavailableFileRespectsSelectedOnlyForHintsAndPlay() throws Exception {
        DroidBook book = DroidBook.getInstance();
        File path = File.createTempFile("unavailable-", ".bin", context.getCacheDir());
        try {
            Position root = TextIO.readFEN(TextIO.startPosFEN);
            IOpeningBook.BookPosInput input = new IOpeningBook.BookPosInput(root, null, null);
            BookOptions options = new BookOptions();
            options.filename = path.getAbsolutePath();
            assertTrue(path.delete());
            assertTrue(UserBookFiles.version(context, options.filename).isEmpty());
            // Warm the bundled cache first. A stale result must not leak into strict play.
            book.setOptions(options);
            book.fetchBook(input, 5000);
            assertNotNull(book.getBookMove(input));
            assertTrue(book.getAllBookMoves(input, false).second.size() > 3);
            options.userBookOnly = true;
            book.setOptions(options);
            assertFalse(book.needsBookLookup(input));
            book.fetchBook(input, 5000);
            assertNull(book.getBookMove(input));
            assertTrue(book.getAllBookMoves(input, false).second.isEmpty());
            assertNull(book.getExplorerResult(root));

            try (java.io.DataOutputStream out = new java.io.DataOutputStream(new FileOutputStream(path))) {
                out.writeLong(0x463b96181691fc9cL);
                out.writeShort((11 << 6) | 27); // d2-d4
                out.writeShort(1);
                out.writeInt(0);
            }
            assertFalse(UserBookFiles.version(context, options.filename).isEmpty());
            book.setOptions(options);
            assertEquals(TextIO.UCIstringToMove("d2d4"), book.getBookMove(input));
            assertEquals(1, book.getAllBookMoves(input, false).second.size());
            root.makeMove(TextIO.UCIstringToMove("e2e4"), new UndoInfo());
            assertFalse(book.needsBookLookup(input));
            assertNull(book.getBookMove(input));
            assertTrue(book.getAllBookMoves(input, false).second.isEmpty());
            options.filename = BookOptions.DEFAULT_FILENAME;
            book.setOptions(options);
            book.fetchBook(input, 5000);
            assertNotNull(book.getBookMove(input));
        } finally {
            path.delete();
            book.setOptions(new BookOptions());
            book.shutdownExplorer();
        }
    }

    @Test public void polyglotBookOverridesAndZeroWeightFallsBack() throws Exception {
        File file = File.createTempFile("user-opening-", ".bin", context.getCacheDir());
        DroidBook book = DroidBook.getInstance();
        try {
            Position root = TextIO.readFEN(TextIO.startPosFEN);
            IOpeningBook.BookPosInput input = new IOpeningBook.BookPosInput(root, null, null);
            for (int weight : new int[]{100, 0}) {
                try (java.io.DataOutputStream out = new java.io.DataOutputStream(new FileOutputStream(file))) {
                    out.writeLong(0x463b96181691fc9cL);
                    out.writeShort((8 << 6) | 16); // a2-a3 in Polyglot encoding
                    out.writeShort(weight);
                    out.writeInt(0);
                }
                BookOptions options = new BookOptions(); options.filename = file.getAbsolutePath();
                options.lichessExplorerEnabled = true; options.lichessApiToken = "synthetic-not-a-token";
                book.setOptions(options);
                assertFalse(book.needsNetworkLookup(input));
                book.fetchBook(input, 5000);
                if (weight > 0) {
                    assertEquals(1, book.getAllBookMoves(input, false).second.size());
                    assertEquals(TextIO.UCIstringToMove("a2a3"), book.getBookMove(input));
                } else assertTrue(book.getAllBookMoves(input, false).second.size() > 3);
            }
        } finally { file.delete(); book.setOptions(new BookOptions()); book.shutdownExplorer(); }
    }

    @Test public void repertoirePgnImportsLinesVariationsAndHidesMistakes() throws Exception {
        File source = pgn("[Event \"Ch1\"]\n[Result \"*\"]\n\n1. a3 (1. h3 h6) a6 (1... h5?) 2. b3 *\n\n" +
                "[Event \"Ch2\"]\n[Result \"*\"]\n\n1. a3 a6 *\n");
        DroidBook book = DroidBook.getInstance();
        try {
            LocalBookImporter.importBook(context, Uri.fromFile(source), "Repertoire");
            try (LocalBookDatabase db = new LocalBookDatabase(LocalBookDatabase.importedFile(context))) {
                assertEquals("0", db.metadata("games"));
                assertEquals("2", db.metadata("lines"));
                OpeningExplorer.ExplorerResult root = db.query(TextIO.readFEN(TextIO.startPosFEN));
                assertEquals("a2a3", root.moves.get(0).uci);
                assertEquals(2, root.moves.get(0).lineCount);  // both chapters play 1. a3
                assertEquals(1, root.moves.get(1).lineCount);  // 1. h3 only in a variation
            }
            BookOptions options = new BookOptions(); options.filename = "imported:";
            book.setOptions(options);
            Position pos = TextIO.readFEN(TextIO.startPosFEN);
            IOpeningBook.BookPosInput input = new IOpeningBook.BookPosInput(pos, null, null);
            book.fetchBook(input, 5000);
            ArrayList<Move> rootMoves = book.getAllBookMoves(input, false).second;
            assertEquals(2, rootMoves.size());
            assertEquals(TextIO.UCIstringToMove("a2a3"), rootMoves.get(0)); // weight 2 sorts first
            pos.makeMove(TextIO.UCIstringToMove("a2a3"), new UndoInfo());
            book.fetchBook(input, 5000);
            // 1... h5? is navigable in the explorer but never chosen for play.
            assertEquals(java.util.Collections.singletonList(TextIO.UCIstringToMove("a7a6")),
                    book.getAllBookMoves(input, false).second);
            for (int i = 0; i < 20; i++) assertEquals(TextIO.UCIstringToMove("a7a6"), book.getBookMove(input));
        } finally { source.delete(); book.setOptions(new BookOptions()); book.shutdownExplorer(); }
    }

    @Test public void onlySelectedBookDisablesBundledFallback() throws Exception {
        File source = pgn("[Result \"1-0\"]\n1. a3 a6 1-0");
        DroidBook book = DroidBook.getInstance();
        try {
            LocalBookImporter.importBook(context, Uri.fromFile(source), "Narrow repertoire");
            BookOptions options = new BookOptions(); options.filename = "imported:";
            options.userBookOnly = true;
            book.setOptions(options);
            Position pos = TextIO.readFEN(TextIO.startPosFEN);
            IOpeningBook.BookPosInput input = new IOpeningBook.BookPosInput(pos, null, null);
            book.fetchBook(input, 5000);
            assertEquals(TextIO.UCIstringToMove("a2a3"), book.getBookMove(input));
            pos.makeMove(TextIO.UCIstringToMove("e2e4"), new UndoInfo());
            book.fetchBook(input, 5000);
            assertFalse(book.needsBookLookup(input));
            assertNull(book.getBookMove(input));  // engine thinks; bundled 1... c5 is not used
            assertTrue(book.getAllBookMoves(input, false).second.isEmpty());
            options.userBookOnly = false;
            book.setOptions(options);
            book.fetchBook(input, 5000);
            assertTrue(book.getAllBookMoves(input, false).second.contains(TextIO.UCIstringToMove("c7c5")));
        } finally { source.delete(); book.setOptions(new BookOptions()); book.shutdownExplorer(); }
    }

    /** After 1. e4 e5 the bundled book has Nf3 (hundreds of games) and White gambit
     *  moves (Nc3, d4, Bc4, f4 and rarer ones) with a few dozen games between them. */
    @Test public void gambitStyleChangesBundledBookChoices() throws Exception {
        DroidBook book = DroidBook.getInstance();
        try {
            Position pos = TextIO.readFEN(TextIO.startPosFEN);
            for (String uci : new String[]{"e2e4", "e7e5"})
                pos.makeMove(TextIO.UCIstringToMove(uci), new UndoInfo());
            IOpeningBook.BookPosInput input = new IOpeningBook.BookPosInput(pos, null, null);
            // Which moves are gambits for White here, as tagged in the book itself.
            book.setOptions(new BookOptions());
            book.fetchBook(input, 5000);
            java.util.List<Move> listed = book.getAllBookMoves(input, false).second;
            int[] types = book.getLastBookMoveTypes();
            java.util.Set<String> gambits = new java.util.HashSet<>();
            for (int i = 0; i < listed.size(); i++)
                if (types[i] != DroidBook.LINE_NORMAL) gambits.add(TextIO.moveToUCIString(listed.get(i)));
            assertTrue(gambits.toString(), gambits.containsAll(
                    java.util.Arrays.asList("b1c3", "d2d4", "f1c4", "f2f4")));
            assertFalse(gambits.contains("g1f3"));
            int[] counts = new int[4];
            for (int style = 0; style < 4; style++) {
                BookOptions options = new BookOptions();
                options.gambitStyle = style;
                book.setOptions(options);
                book.fetchBook(input, 5000);
                for (int i = 0; i < 400; i++) {
                    Move m = book.getBookMove(input);
                    assertNotNull(m);
                    if (gambits.contains(TextIO.moveToUCIString(m))) counts[style]++;
                }
            }
            assertTrue("normal mostly plays Nf3: " + counts[0], counts[0] < 60);
            assertTrue("prefer gives gambits about 75%: " + counts[1], counts[1] > 240 && counts[1] < 360);
            assertEquals("gambits only", 400, counts[2]);
            assertEquals("avoid gambits", 0, counts[3]);
            // Hints show the same probabilities: a gambit is listed first when preferred.
            BookOptions options = new BookOptions();
            options.gambitStyle = DroidBook.GAMBIT_STYLE_ONLY;
            book.setOptions(options);
            String hints = book.getAllBookMoves(input, false).first;
            assertTrue(hints, hints.contains("Nf3") && hints.contains("Nf3" + Util.boldStop + ":0"));
        } finally { book.setOptions(new BookOptions()); book.shutdownExplorer(); }
    }

    @Test public void polyglotFileInstallsIntoPrivateStorageAndPlays() throws Exception {
        File source = File.createTempFile("picked-", ".bin", context.getCacheDir());
        File tiny = File.createTempFile("picked-", ".abk", context.getCacheDir());
        DroidBook book = DroidBook.getInstance();
        File installed = null;
        try {
            try (java.io.DataOutputStream out = new java.io.DataOutputStream(new FileOutputStream(source))) {
                out.writeLong(0x463b96181691fc9cL);
                out.writeShort((8 << 6) | 16); // a2-a3
                out.writeShort(10);
                out.writeInt(0);
            }
            installed = UserBookFiles.install(context, Uri.fromFile(source), "../My Book?.BIN");
            assertEquals(UserBookFiles.directory(context), installed.getParentFile());
            assertEquals("My Book_.bin", installed.getName());
            String version = UserBookFiles.version(context, installed.getPath());
            assertFalse(version.isEmpty());
            assertEquals(version, UserBookFiles.version(context, installed.getPath()));
            UserBookFiles.install(context, Uri.fromFile(source), "My Book_.bin");
            assertNotEquals(version, UserBookFiles.version(context, installed.getPath()));
            assertTrue(java.util.Arrays.asList(UserBookFiles.list(context)).contains(installed));
            BookOptions options = new BookOptions(); options.filename = installed.getAbsolutePath();
            book.setOptions(options);
            Position pos = TextIO.readFEN(TextIO.startPosFEN);
            IOpeningBook.BookPosInput input = new IOpeningBook.BookPosInput(pos, null, null);
            assertEquals(TextIO.UCIstringToMove("a2a3"), book.getBookMove(input));
            try (FileOutputStream out = new FileOutputStream(tiny)) { out.write(new byte[100]); }
            try {
                UserBookFiles.install(context, Uri.fromFile(tiny), "tiny.abk");
                fail("A truncated Arena book must be rejected");
            } catch (java.io.IOException expected) { }
            assertFalse(new File(UserBookFiles.directory(context), "tiny.abk").exists());
        } finally {
            source.delete(); tiny.delete();
            if (installed != null) installed.delete();
            book.setOptions(new BookOptions()); book.shutdownExplorer();
        }
    }

    @Test public void noBookSuppressesEveryFallback() throws Exception {
        DroidBook book = DroidBook.getInstance();
        try {
            BookOptions options = new BookOptions(); options.filename = "nobook:";
            options.lichessExplorerEnabled = true; options.lichessApiToken = "synthetic-not-a-token";
            book.setOptions(options);
            Position root = TextIO.readFEN(TextIO.startPosFEN);
            IOpeningBook.BookPosInput input = new IOpeningBook.BookPosInput(root, null, null);
            assertFalse(book.needsBookLookup(input));
            assertFalse(book.needsNetworkLookup(input));
            assertNull(book.getBookMove(input));
            assertTrue(book.getAllBookMoves(input, false).second.isEmpty());
            assertNull(book.getExplorerResult(root));
        } finally { book.setOptions(new BookOptions()); book.shutdownExplorer(); }
    }

    @Test public void explorerCanSelectAnImportedBookForPlayAndReturnToBundled() throws Exception {
        File source = pgn("[Result \"1-0\"]\n1. a3 a6 1-0");
        android.content.SharedPreferences preferences = android.preference.PreferenceManager.getDefaultSharedPreferences(context);
        String previous = preferences.getString("bookFile", null);
        try {
            LocalBookImporter.importBook(context, Uri.fromFile(source), "User repertoire");
            preferences.edit().putString("bookFile", "nobook:").commit();
            Intent intent = new Intent(context, OpeningExplorerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try (ActivityScenario<OpeningExplorerActivity> scenario = ActivityScenario.launch(intent)) {
                awaitRows(scenario);
                scenario.onActivity(activity -> activity.findViewById(R.id.tabImported).performClick());
                awaitRows(scenario);
                scenario.onActivity(activity -> activity.findViewById(R.id.btnUseBook).performClick());
                assertEquals("imported:", preferences.getString("bookFile", ""));
                scenario.recreate();
                awaitRows(scenario);
                scenario.onActivity(activity -> {
                    assertFalse(activity.findViewById(R.id.btnUseBook).isEnabled());
                    activity.findViewById(R.id.tabLocal).performClick();
                });
                awaitRows(scenario);
                scenario.onActivity(activity -> activity.findViewById(R.id.btnUseBook).performClick());
                assertEquals("local:", preferences.getString("bookFile", ""));
            }
        } finally {
            source.delete();
            android.content.SharedPreferences.Editor editor = preferences.edit();
            if (previous == null) editor.remove("bookFile"); else editor.putString("bookFile", previous);
            editor.commit();
        }
    }

    private void awaitBoardHint(ActivityScenario<org.petero.droidfish.DroidFish> scenario, String san)
            throws InterruptedException {
        String[] displayed = {""};
        for (int i = 0; i < 100; i++) {
            scenario.onActivity(activity -> displayed[0] =
                    ((android.widget.TextView) activity.findViewById(R.id.thinking)).getText().toString());
            if (displayed[0].contains(san + " ")) return;
            Thread.sleep(50);
        }
        fail("Missing " + san + " from board hints: " + displayed[0]);
    }

    @Test public void mainActivityMigratesLegacyDefaultAndAppliesBookOnResume() throws Exception {
        File source = pgn("[Result \"1-0\"]\n1. a3 a6 1-0");
        android.content.SharedPreferences preferences = android.preference.PreferenceManager.getDefaultSharedPreferences(context);
        java.util.Map<String,?> before = preferences.getAll();
        try {
            LocalBookImporter.importBook(context, Uri.fromFile(source), "User repertoire");
            preferences.edit().putString("bookFile", "internal:")
                    .putString("gameMode", Integer.toString(org.petero.droidfish.GameMode.TWO_PLAYERS))
                    .putString("engine", "stockfish").putBoolean("guideShowOnStart", false)
                    .putBoolean("ponderMode", false).remove("gameState").commit();
            // Without all-files access DroidFish opens the system permission screen on
            // launch and never resumes; grant it like a configured device would have.
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                try (android.os.ParcelFileDescriptor pfd = InstrumentationRegistry.getInstrumentation().getUiAutomation()
                        .executeShellCommand("appops set " + context.getPackageName() + " MANAGE_EXTERNAL_STORAGE allow");
                     java.io.InputStream done = new android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
                    while (done.read() != -1) { }
                }
            }
            Intent intent = new Intent(context, org.petero.droidfish.DroidFish.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try (ActivityScenario<org.petero.droidfish.DroidFish> scenario = ActivityScenario.launch(intent)) {
                assertEquals("local:", preferences.getString("bookFile", ""));
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
                preferences.edit().putString("bookFile", "imported:").commit();
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
                scenario.onActivity(activity -> {
                    try {
                        java.lang.reflect.Field field = org.petero.droidfish.DroidFish.class.getDeclaredField("bookOptions");
                        field.setAccessible(true);
                        assertEquals("imported:", ((BookOptions)field.get(activity)).filename);
                    } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
                });
                DroidBook book = DroidBook.getInstance();
                Position root = TextIO.readFEN(TextIO.startPosFEN);
                IOpeningBook.BookPosInput input = new IOpeningBook.BookPosInput(root, null, null);
                book.fetchBook(input, 5000);
                assertEquals(TextIO.UCIstringToMove("a2a3"), book.getBookMove(input));
                awaitBoardHint(scenario, "a3");
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
                File next = pgn("[Result \"1-0\"]\n1. h4 a6 1-0");
                try {
                    LocalBookImporter.importBook(context, Uri.fromFile(next), "Replacement");
                } finally { next.delete(); }
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
                awaitBoardHint(scenario, "h4");
            }
        } finally {
            source.delete();
            android.content.SharedPreferences.Editor editor = preferences.edit().clear();
            for (java.util.Map.Entry<String,?> entry : before.entrySet()) {
                String key = entry.getKey(); Object value = entry.getValue();
                if (value instanceof String) editor.putString(key, (String)value);
                else if (value instanceof Boolean) editor.putBoolean(key, (Boolean)value);
                else if (value instanceof Integer) editor.putInt(key, (Integer)value);
                else if (value instanceof Long) editor.putLong(key, (Long)value);
                else if (value instanceof Float) editor.putFloat(key, (Float)value);
                else if (value instanceof java.util.Set) editor.putStringSet(key,
                        new java.util.HashSet<>((java.util.Set<String>)value));
            }
            editor.commit();
        }
    }

    @Test public void explorerStartsOnSuppliedLineAndRestoresBrowsingIndex() throws Exception {
        String fen = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 8";
        ArrayList<String> line = new ArrayList<>(java.util.Arrays.asList(fen, "c7c5", "g1f3"));
        Intent intent = new Intent(context, OpeningExplorerActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putStringArrayListExtra(OpeningExplorerActivity.EXTRA_LINE, line)
                .putExtra("flipped", true);
        try (ActivityScenario<OpeningExplorerActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                ChessBoardExplorer board = activity.findViewById(R.id.explorerBoard);
                assertTrue(board.flipped);
                assertFalse(activity.findViewById(R.id.btnForward).isEnabled());
                assertEquals("8... c5 9. Nf3", ((android.widget.TextView)activity.findViewById(R.id.movePath))
                        .getText().toString());
                activity.findViewById(R.id.btnBack).performClick();
            });
            scenario.recreate();
            scenario.onActivity(activity -> {
                ChessBoardExplorer board = activity.findViewById(R.id.explorerBoard);
                assertTrue(board.pos.whiteMove);
                assertTrue(activity.findViewById(R.id.btnForward).isEnabled());
                activity.findViewById(R.id.btnBack).performClick();
                assertEquals(fen, TextIO.toFEN(board.pos));
                assertFalse(activity.findViewById(R.id.btnBack).isEnabled());
                activity.findViewById(R.id.btnForward).performClick();
                assertTrue(board.pos.whiteMove);
            });
        }
    }

    @Test public void studyingAnotherReplyDiscardsBothFutureMoveAndFuturePosition() throws Exception {
        Intent intent = new Intent(context, OpeningExplorerActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putStringArrayListExtra(OpeningExplorerActivity.EXTRA_LINE,
                        new ArrayList<>(java.util.Arrays.asList(TextIO.startPosFEN, "e2e4", "e7e5")));
        try (ActivityScenario<OpeningExplorerActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> activity.findViewById(R.id.btnBack).performClick());
            awaitRows(scenario);
            scenario.onActivity(activity -> {
                ListView list = activity.findViewById(R.id.moveList);
                int index = 0;
                while (index < list.getCount()) {
                    OpeningExplorer.ExplorerMove move = (OpeningExplorer.ExplorerMove)list.getItemAtPosition(index);
                    if (move != null && "c7c5".equals(move.uci)) break;
                    index++;
                }
                assertTrue("Missing c5", index < list.getCount());
                list.performItemClick(list.getChildAt(index), index, list.getItemIdAtPosition(index));
                assertFalse(activity.findViewById(R.id.btnForward).isEnabled());
                activity.findViewById(R.id.btnBack).performClick();
                activity.findViewById(R.id.btnForward).performClick();
                ChessBoardExplorer board = activity.findViewById(R.id.explorerBoard);
                assertEquals("rnbqkbnr/pp1ppppp/8/2p5/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2",
                        TextIO.toFEN(board.pos));
            });
        }
    }

    @Test public void goingBackAfterScrollingShowsTheMostCommonMove() throws Exception {
        Intent intent = new Intent(context, OpeningExplorerActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putStringArrayListExtra(OpeningExplorerActivity.EXTRA_LINE,
                        new ArrayList<>(java.util.Arrays.asList(TextIO.startPosFEN, "e2e4")));
        try (ActivityScenario<OpeningExplorerActivity> scenario = ActivityScenario.launch(intent)) {
            awaitRows(scenario);
            scenario.onActivity(activity -> {
                ListView list = activity.findViewById(R.id.moveList);
                list.setSelection(list.getCount() - 2);
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(activity -> activity.findViewById(R.id.btnBack).performClick());
            awaitRows(scenario);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(activity -> {
                ListView list = activity.findViewById(R.id.moveList);
                assertEquals(0, list.getFirstVisiblePosition());
                assertEquals("e4", ((android.widget.TextView)list.getChildAt(0)
                        .findViewById(R.id.moveSan)).getText().toString());
            });
        }
    }

    @Test public void copiedLineReplaysEnPassantAndCastling() {
        Intent intent = new Intent(context, OpeningExplorerActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putStringArrayListExtra(OpeningExplorerActivity.EXTRA_LINE,
                        new ArrayList<>(java.util.Arrays.asList(TextIO.startPosFEN,
                                "e2e4", "a7a6", "e4e5", "d7d5", "e5d6", "c7d6",
                                "g1f3", "g8f6", "f1e2", "e7e6", "e1g1")));
        try (ActivityScenario<OpeningExplorerActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                ChessBoardExplorer board = activity.findViewById(R.id.explorerBoard);
                assertEquals("rnbqkb1r/1p3ppp/p2ppn2/8/8/5N2/PPPPBPPP/RNBQ1RK1 b kq - 1 6",
                        TextIO.toFEN(board.pos));
            });
        }
    }

    @Test public void explorerOpensLocalWithoutTokenAndSurvivesRecreation() throws Exception {
        Intent intent = new Intent(context, OpeningExplorerActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try (ActivityScenario<OpeningExplorerActivity> scenario = ActivityScenario.launch(intent)) {
            awaitRows(scenario);
            final String[] path = {""};
            scenario.onActivity(activity -> {
                ListView list = activity.findViewById(R.id.moveList);
                list.performItemClick(list.getChildAt(0), 0, list.getAdapter().getItemId(0));
                path[0] = ((android.widget.TextView)activity.findViewById(R.id.movePath)).getText().toString();
            });
            awaitRows(scenario);
            scenario.recreate();
            awaitRows(scenario);
            scenario.onActivity(activity -> {
                assertTrue(activity.findViewById(R.id.tabLocal).isShown());
                assertFalse(path[0].isEmpty());
                assertEquals(path[0], ((android.widget.TextView)activity.findViewById(R.id.movePath)).getText().toString());
                activity.findViewById(R.id.btnBack).performClick();
            });
            awaitRows(scenario);
            android.graphics.Bitmap screenshot = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
            try (FileOutputStream out = new FileOutputStream(new File(context.getCacheDir(), "offline-explorer.png"))) {
                screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
            } finally { screenshot.recycle(); }
        }
    }

    private void awaitRows(ActivityScenario<OpeningExplorerActivity> scenario) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        java.util.concurrent.atomic.AtomicBoolean loaded = new java.util.concurrent.atomic.AtomicBoolean();
        while (!loaded.get() && System.nanoTime() < until) {
            scenario.onActivity(activity -> {
                ListView list = activity.findViewById(R.id.moveList);
                loaded.set(list.isShown() && list.getAdapter() != null && list.getAdapter().getCount() > 0);
            });
            if (!loaded.get()) Thread.sleep(50);
        }
        assertTrue("Local opening rows did not load", loaded.get());
    }
}
