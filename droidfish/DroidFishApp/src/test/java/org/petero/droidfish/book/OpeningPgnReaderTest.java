package org.petero.droidfish.book;

import org.junit.Test;
import org.petero.droidfish.gamelogic.Position;
import org.petero.droidfish.gamelogic.TextIO;
import java.io.StringReader;
import static org.junit.Assert.*;

public class OpeningPgnReaderTest {
    @Test public void streamsGamesAndIgnoresHeadersInsideComments() throws Exception {
        OpeningPgnReader reader = new OpeningPgnReader(new StringReader(
                "\ufeff[Event \"A\"]\n[Result \"1-0\"]\n\n1. e4 {comment\n[not a header]\n} e5 1-0\n\n" +
                "[Event \"B\"]\n[Result \"0-1\"]\n\n1. d4 d5 0-1\n"));
        OpeningPgnReader.Game first = OpeningPgnReader.parse(reader.next(), 40);
        OpeningPgnReader.Game second = OpeningPgnReader.parse(reader.next(), 40);
        assertEquals("e2e4", TextIO.moveToUCIString(first.moves.get(0)));
        assertEquals("d2d4", TextIO.moveToUCIString(second.moves.get(0)));
        assertNull(reader.next());
    }

    @Test public void commentsVariationsAndNagsDoNotPolluteMainline() throws Exception {
        OpeningPgnReader.Game game = OpeningPgnReader.parse(
                "[Result \"1/2-1/2\"]\n1.e4 $1 {x} (1. d4 (1. Nf3)) e5 ; ignored\n2.Nf3!? Nc6 1/2-1/2", 40);
        assertNotNull(game);
        assertEquals(4, game.moves.size());
        assertEquals(1, game.result);
        assertEquals("g1f3", TextIO.moveToUCIString(game.moves.get(2)));
    }

    @Test public void rejectsIncompleteVariantAndIllegalGames() throws Exception {
        assertNull(OpeningPgnReader.parse("[Result \"*\"]\n1. e4 e5 *", 40));
        assertNull(OpeningPgnReader.parse("[Variant \"Chess960\"]\n[Result \"1-0\"]\n1. e4 e5 1-0", 40));
        assertNull(OpeningPgnReader.parse("[Result \"1-0\"]\n1. e4 e5 2. Bh6 1-0", 40));
        assertNull(OpeningPgnReader.parse("[Result \"1-0\"]\n1. e4 e5 0-1", 40));
    }

    @Test public void truncatesStoredOpeningButValidatesTheRest() throws Exception {
        OpeningPgnReader.Game game = OpeningPgnReader.parse("[Result \"1-0\"]\n1. e4 e5 2. Nf3 Nc6 1-0", 2);
        assertEquals(2, game.moves.size());
        assertEquals(3, game.positions.size());
        assertNull(OpeningPgnReader.parse("[Result \"1-0\"]\n1. e4 e5 2. Bh6 1-0", 2));
    }

    @Test public void normalizesCountersAndPinnedEnPassant() throws Exception {
        assertEquals(LocalBookDatabase.positionKey(TextIO.readFEN(TextIO.startPosFEN)),
                LocalBookDatabase.positionKey(TextIO.readFEN(TextIO.startPosFEN.replace("0 1", "17 50"))));
        assertEquals("4k3/8/8/r4pPK/8/8/8/8 w - -",
                LocalBookDatabase.positionKey(TextIO.readFEN("4k3/8/8/r4pPK/8/8/8/8 w - f6 0 1")));
    }

    @Test public void transposedMoveOrdersShareAKey() throws Exception {
        OpeningPgnReader.Game a = OpeningPgnReader.parse("[Result \"1-0\"]\n1. Nf3 Nf6 2. Nc3 Nc6 1-0", 40);
        OpeningPgnReader.Game b = OpeningPgnReader.parse("[Result \"0-1\"]\n1. Nc3 Nc6 2. Nf3 Nf6 0-1", 40);
        assertEquals(LocalBookDatabase.positionKey(a.positions.get(4)),
                LocalBookDatabase.positionKey(b.positions.get(4)));
    }

    private static String uci(OpeningPgnReader.Edge e) { return TextIO.moveToUCIString(e.move); }

    private static java.util.List<String> moves(OpeningPgnReader.BookRecord r, boolean mainline) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (OpeningPgnReader.Edge e : r.edges) if (e.mainline == mainline) out.add(uci(e));
        return out;
    }

    @Test public void repertoireLinesWithoutResultAreBookMaterial() throws Exception {
        OpeningPgnReader.BookRecord r = OpeningPgnReader.parseBook("[Result \"*\"]\n1. e4 e5 2. Nf3 *", 40);
        assertNotNull(r);
        assertEquals(-1, r.result);
        assertEquals(java.util.Arrays.asList("e2e4", "e7e5", "g1f3"), moves(r, true));
        // The game-only reader still rejects it.
        assertNull(OpeningPgnReader.parse("[Result \"*\"]\n1. e4 e5 2. Nf3 *", 40));
    }

    @Test public void variationsBranchFromThePositionBeforeTheirFirstMove() throws Exception {
        OpeningPgnReader.BookRecord r = OpeningPgnReader.parseBook(
                "[Result \"*\"]\n1. e4 e5 (1... c5 2. Nf3 (2. c3) d6) (1... e6) 2. Nf3 Nc6 *", 40);
        assertNotNull(r);
        assertEquals(java.util.Arrays.asList("e2e4", "e7e5", "g1f3", "b8c6"), moves(r, true));
        assertEquals(java.util.Arrays.asList("c7c5", "g1f3", "c2c3", "d7d6", "e7e6"), moves(r, false));
        for (OpeningPgnReader.Edge e : r.edges) {
            Position after = new Position(e.from);
            after.makeMove(e.move, new org.petero.droidfish.gamelogic.UndoInfo());
            assertEquals(LocalBookDatabase.positionKey(e.to), LocalBookDatabase.positionKey(after));
        }
        // 2... d6 follows 2. Nf3, not the 2. c3 sub-variation.
        OpeningPgnReader.Edge d6 = null;
        for (OpeningPgnReader.Edge e : r.edges) if (uci(e).equals("d7d6")) d6 = e;
        assertNotNull(d6);
        assertTrue(LocalBookDatabase.positionKey(d6.from).startsWith("rnbqkbnr/pp1ppppp/8/2p5/4P3/5N2/"));
    }

    @Test public void mistakesAreMarkedDubious() throws Exception {
        OpeningPgnReader.BookRecord r = OpeningPgnReader.parseBook(
                "[Result \"*\"]\n1. e4 e5 2. Nf3 f6? (2... d6 $6) (2... Nc6!?) *", 40);
        assertNotNull(r);
        String[] expected = {"e2e4", "e7e5", "g1f3", "f7f6", "d7d6", "b8c6"};
        boolean[] dubious = {false, false, false, true, true, false};
        assertEquals(expected.length, r.edges.size());
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], uci(r.edges.get(i)));
            assertEquals(expected[i], dubious[i], r.edges.get(i).dubious);
        }
    }

    @Test public void badVariationIsDroppedButMainlineKept() throws Exception {
        OpeningPgnReader.BookRecord r = OpeningPgnReader.parseBook(
                "[Result \"1-0\"]\n1. e4 (1. Bh6 d5 (1... e5)) e5 2. Nf3 1-0", 40);
        assertNotNull(r);
        assertEquals(0, r.result);
        assertEquals(java.util.Arrays.asList("e2e4", "e7e5", "g1f3"), moves(r, true));
        assertTrue(moves(r, false).isEmpty());
        assertEquals(1, r.skippedVariations);
        // An illegal main-line move still rejects the record; so do unbalanced parentheses.
        assertNull(OpeningPgnReader.parseBook("[Result \"*\"]\n1. e4 e5 2. Bh6 *", 40));
        assertNull(OpeningPgnReader.parseBook("[Result \"*\"]\n1. e4 (1. d4 e5 *", 40));
        assertNull(OpeningPgnReader.parseBook("[Result \"*\"]\n1. e4 ) e5 *", 40));
    }

    @Test public void variationsRespectThePlyLimit() throws Exception {
        OpeningPgnReader.BookRecord r = OpeningPgnReader.parseBook(
                "[Result \"*\"]\n1. e4 e5 2. Nf3 (2. Nc3 Nf6) Nc6 *", 3);
        assertEquals(java.util.Arrays.asList("e2e4", "e7e5", "g1f3"), moves(r, true));
        assertEquals(java.util.Arrays.asList("b1c3"), moves(r, false));
    }

    @Test public void projectCuratedPgnImportsAsRepertoire() throws Exception {
        java.io.File pgn = new java.io.File("../../book-library/enhanced-eco.pgn");
        org.junit.Assume.assumeTrue(pgn.isFile());
        int records = 0, rejected = 0;
        try (java.io.Reader in = new java.io.InputStreamReader(new java.io.FileInputStream(pgn),
                java.nio.charset.StandardCharsets.UTF_8)) {
            OpeningPgnReader reader = new OpeningPgnReader(in);
            String text;
            while ((text = reader.next()) != null) {
                if (OpeningPgnReader.parseBook(text, 40) == null) rejected++; else records++;
            }
        }
        assertEquals(4107, records);
        assertEquals(0, rejected);
    }
}
