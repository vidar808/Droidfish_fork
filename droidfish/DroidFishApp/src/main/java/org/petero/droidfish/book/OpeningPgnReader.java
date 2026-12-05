package org.petero.droidfish.book;

import org.petero.droidfish.gamelogic.ChessParseError;
import org.petero.droidfish.gamelogic.Move;
import org.petero.droidfish.gamelogic.Position;
import org.petero.droidfish.gamelogic.TextIO;
import org.petero.droidfish.gamelogic.UndoInfo;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bounded streaming PGN import for opening books. parse() reads finished games
 *  (main line only); parseBook() also reads unfinished repertoire lines and variations. */
public final class OpeningPgnReader {
    private static final int MAX_GAME_CHARS = 1024 * 1024;
    private static final Pattern HEADER = Pattern.compile("\\[([A-Za-z0-9_]+)\\s+\"((?:\\\\.|[^\"\\\\])*)\"\\s*\\]");
    private final BufferedReader reader;
    private String pending;

    public OpeningPgnReader(Reader reader) { this.reader = new BufferedReader(reader); }

    public String next() throws IOException {
        StringBuilder game = new StringBuilder();
        boolean moves = false, comment = false;
        String line = pending;
        pending = null;
        while (true) {
            if (line == null) line = readLine();
            if (line == null) break;
            if (line.startsWith("\ufeff")) line = line.substring(1);
            String trim = line.trim();
            if (!comment && trim.startsWith("[") && moves) {
                pending = line;
                break;
            }
            if (!trim.startsWith("%")) {
                if (game.length() + line.length() + 1 > MAX_GAME_CHARS)
                    throw new IOException("A PGN game exceeds the 1 MB import limit");
                game.append(line).append('\n');
                if (!trim.startsWith("[") || comment) {
                    for (int i = 0; i < line.length(); i++) {
                        char c = line.charAt(i);
                        if (!comment && c == ';') break;
                        if (c == '{') comment = true;
                        else if (c == '}') comment = false;
                        else if (!comment && !Character.isWhitespace(c)) moves = true;
                    }
                }
            }
            line = null;
        }
        return game.toString().trim().isEmpty() ? null : game.toString();
    }

    private String readLine() throws IOException {
        StringBuilder line = new StringBuilder();
        int c;
        while ((c = reader.read()) != -1 && c != '\n') {
            if (line.length() >= MAX_GAME_CHARS) throw new IOException("PGN line is too long");
            line.append((char)c);
        }
        return c == -1 && line.length() == 0 ? null : line.toString();
    }

    public static final class Game {
        public final ArrayList<Position> positions = new ArrayList<>();
        public final ArrayList<Move> moves = new ArrayList<>();
        public int result; // 0 white, 1 draw, 2 black
    }

    /** One directed move of a book record. Positions are private copies. */
    public static final class Edge {
        public final Position from, to;
        public final Move move;
        /** Part of the record's main line (not a RAV variation). */
        public final boolean mainline;
        /** Annotated as a mistake: ?, ??, ?! or NAG $2/$4/$6. */
        public boolean dubious;
        Edge(Position from, Move move, Position to, boolean mainline) {
            this.from = from; this.move = move; this.to = to; this.mainline = mainline;
        }
    }

    /** A PGN record read as opening-book material: main line plus variations. */
    public static final class BookRecord {
        /** 0 white, 1 draw, 2 black; -1 for an unfinished line ("*" or no result). */
        public int result = -1;
        public final ArrayList<Edge> edges = new ArrayList<>();
        /** Variations dropped because they contained an illegal or unreadable move. */
        public int skippedVariations;
    }

    /** Validate the entire mainline, retain only its opening. null = skipped record.
     *  Only finished games (1-0, 0-1, 1/2-1/2) are returned. */
    public static Game parse(String pgn, int plies) throws ChessParseError {
        BookRecord record = parseBook(pgn, plies);
        if (record == null || record.result < 0) return null;
        Game game = new Game();
        game.result = record.result;
        for (Edge edge : record.edges) {
            if (!edge.mainline) continue;
            if (game.positions.isEmpty()) game.positions.add(new Position(edge.from));
            game.moves.add(edge.move);
            game.positions.add(new Position(edge.to));
        }
        return game.moves.isEmpty() ? null : game;
    }

    /** Read a record for an opening book. Unlike parse(), unfinished lines ("*") are
     *  kept and RAV variations become book moves too, so repertoire files work.
     *  The main line is validated in full (an illegal main-line move rejects the
     *  record); an illegal move inside a variation drops only that variation.
     *  null = skipped record. */
    public static BookRecord parseBook(String pgn, int plies) throws ChessParseError {
        if (pgn.startsWith("\ufeff")) pgn = pgn.substring(1);
        Map<String,String> headers = new HashMap<>();
        Matcher matcher = HEADER.matcher(pgn);
        int endHeaders = 0;
        while (matcher.find()) {
            // Header matching is restricted to the leading tag section.
            if (!pgn.substring(endHeaders, matcher.start()).trim().isEmpty()) break;
            headers.put(matcher.group(1), matcher.group(2));
            endHeaders = matcher.end();
        }
        String variant = header(headers, "Variant", "Standard");
        if (!"Standard".equalsIgnoreCase(variant) && !"Chess".equalsIgnoreCase(variant)) return null;
        Position start = TextIO.readFEN(header(headers, "FEN", TextIO.startPosFEN));
        if (!LocalBookDatabase.positionKey(start).equals(
                LocalBookDatabase.positionKey(TextIO.readFEN(TextIO.startPosFEN)))) return null;

        // Tokenize the movetext: comments removed, parentheses and NAGs kept.
        ArrayList<String> tokens = new ArrayList<>();
        StringBuilder token = new StringBuilder();
        boolean comment = false, semicolon = false;
        for (int i = endHeaders; i <= pgn.length(); i++) {
            char c = i < pgn.length() ? pgn.charAt(i) : ' ';
            if (semicolon) { if (c == '\n') semicolon = false; continue; }
            if (comment) { if (c == '}') comment = false; continue; }
            boolean separator = Character.isWhitespace(c) || c == '{' || c == ';' || c == '(' || c == ')';
            if (separator) {
                if (token.length() > 0) { tokens.add(token.toString()); token.setLength(0); }
                if (c == '{') comment = true;
                else if (c == ';') semicolon = true;
                else if (c == '(' || c == ')') tokens.add(String.valueOf(c));
            } else {
                token.append(c);
            }
        }
        if (comment) return null;

        BookRecord record = new BookRecord();
        // Parser state for the current line; saved on '(' and restored on ')'.
        final class State {
            Position pos, prev; int ply; boolean mainline, dead; Edge last;
        }
        java.util.ArrayDeque<State> stack = new java.util.ArrayDeque<>();
        State st = new State();
        st.pos = new Position(start);
        st.mainline = true;
        String ending = null;
        int mainMoves = 0;
        for (String raw : tokens) {
            if (raw.equals("(")) {
                stack.push(st);
                State v = new State();
                // A variation replaces the last move of the enclosing line.
                v.dead = st.dead || st.prev == null;
                v.pos = st.prev;
                v.ply = st.ply - 1;
                v.mainline = false;
                st = v;
                continue;
            }
            if (raw.equals(")")) {
                if (stack.isEmpty()) return null;
                if (st.dead && st.pos != null) record.skippedVariations++;
                st = stack.pop();
                continue;
            }
            if (raw.startsWith("$")) {
                if (st.last != null && (raw.equals("$2") || raw.equals("$4") || raw.equals("$6")))
                    st.last.dubious = true;
                continue;
            }
            String text = raw.replaceFirst("^\\d+\\.+", "");
            if (text.isEmpty()) continue;
            if (text.equals("1-0") || text.equals("0-1") || text.equals("1/2-1/2") || text.equals("*")) {
                if (stack.isEmpty()) { ending = text; break; }
                continue; // Some editors put results inside variations.
            }
            if (st.dead) continue;
            int cut = text.length();
            while (cut > 0 && (text.charAt(cut - 1) == '!' || text.charAt(cut - 1) == '?')) cut--;
            String suffix = text.substring(cut);
            text = text.substring(0, cut);
            Move move = text.isEmpty() ? null : TextIO.stringToMove(st.pos, text, null);
            if (move == null) {
                if (st.mainline) return null;
                st.dead = true;
                continue;
            }
            if (st.mainline && ++mainMoves > 2000) return null;
            Position next = new Position(st.pos);
            next.makeMove(move, new UndoInfo());
            TextIO.fixupEPSquare(next);
            st.last = null;
            if (st.ply < plies) {
                Edge edge = new Edge(st.pos, move, next, st.mainline);
                edge.dubious = suffix.equals("?") || suffix.equals("??") || suffix.equals("?!");
                record.edges.add(edge);
                st.last = edge;
            }
            st.prev = st.pos;
            st.pos = next;
            st.ply++;
        }
        if (!stack.isEmpty()) return null;
        String result = header(headers, "Result", ending == null ? "*" : ending);
        if (ending != null && !ending.equals(result)) return null;
        if (record.edges.isEmpty()) return null;
        if ("1-0".equals(result)) record.result = 0;
        else if ("1/2-1/2".equals(result)) record.result = 1;
        else if ("0-1".equals(result)) record.result = 2;
        return record;
    }

    private static String header(Map<String,String> headers, String key, String fallback) {
        String value = headers.get(key);
        return value == null ? fallback : value;
    }
}
