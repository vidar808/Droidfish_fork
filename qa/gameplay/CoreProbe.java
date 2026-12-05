package org.petero.droidfish.gamelogic;

import java.util.ArrayList;

/** Executes the actual app rules; only Android resource IDs/Pair are stubbed. */
public class CoreProbe {
    private static long perft(Position pos, int depth) {
        if (depth == 0) return 1;
        long count = 0;
        for (Move move : new MoveGen().legalMoves(pos)) {
            UndoInfo undo = new UndoInfo();
            pos.makeMove(move, undo);
            count += perft(pos, depth - 1);
            pos.unMakeMove(move, undo);
        }
        return count;
    }

    public static void main(String[] args) throws Exception {
        if (args[0].equals("clock")) {
            int period = Integer.parseInt(args[1]);
            int increment = Integer.parseInt(args[2]);
            TimeControlData data = new TimeControlData();
            data.setTimeControl(300000, period, increment);
            TimeControl clock = new TimeControl();
            clock.setTimeControl(data);
            clock.setCurrentMove(60, true, 10000, 10000);
            System.out.println(clock.moveMade(1000, true));
            return;
        }
        Position pos = TextIO.readFEN(args[1]);
        if (args[0].equals("perft")) {
            String before = TextIO.toFEN(pos);
            long hash = pos.zobristHash();
            long count = perft(pos, Integer.parseInt(args[2]));
            if (!before.equals(TextIO.toFEN(pos)) || hash != pos.zobristHash())
                throw new AssertionError("make/unmake corrupted the position");
            System.out.println(count);
        } else {
            ArrayList<Move> moves = new MoveGen().legalMoves(pos);
            System.out.println("check=" + MoveGen.inCheck(pos));
            for (Move move : moves) System.out.println(TextIO.moveToUCIString(move));
        }
    }
}
