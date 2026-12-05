/*
    DroidFish - An Android chess program.
    Copyright (C) 2011  Peter Österlund, peterosterlund2@gmail.com

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/

package org.petero.droidfish.book;


import java.util.ArrayList;

import junit.framework.TestCase;

import org.petero.droidfish.book.IOpeningBook.BookPosInput;
import org.petero.droidfish.gamelogic.ChessParseError;
import org.petero.droidfish.gamelogic.Move;
import org.petero.droidfish.gamelogic.MoveGen;
import org.petero.droidfish.gamelogic.Position;
import org.petero.droidfish.gamelogic.TextIO;

public class BookTest extends TestCase {

    public BookTest() {
    }

    @Override protected void setUp() throws Exception {
        super.setUp();
        DroidBook book = DroidBook.getInstance();
        book.setOptions(new BookOptions());
        Position pos = TextIO.readFEN(TextIO.startPosFEN);
        // This API is cache-only; production computer play prepares its book
        // on a worker before requesting a move as well.
        book.fetchBook(new BookPosInput(pos, null, null), 5000);
    }

    @Override protected void tearDown() throws Exception {
        DroidBook.getInstance().shutdownExplorer();
        super.tearDown();
    }

    public void testGetBookMove() throws ChessParseError {
        Position pos = TextIO.readFEN(TextIO.startPosFEN);
        DroidBook book = DroidBook.getInstance();
        BookPosInput posInput = new BookPosInput(pos, null, null);
        Move move = book.getBookMove(posInput);
        checkValid(pos, move);

        // Test "out of book" condition
        pos.setCastleMask(0);
        move = book.getBookMove(posInput);
        assertEquals(null, move);
    }

    public void testGetAllBookMoves() throws ChessParseError {
        Position pos = TextIO.readFEN(TextIO.startPosFEN);
        DroidBook book = DroidBook.getInstance();
        BookPosInput posInput = new BookPosInput(pos, null, null);
        ArrayList<Move> moves = book.getAllBookMoves(posInput, false).second;
        assertTrue(moves.size() > 1);
        for (Move m : moves) {
            checkValid(pos, m);
        }
    }

    /** Check that move is a legal move in position pos. */
    private void checkValid(Position pos, Move move) {
        assertTrue(move != null);
        ArrayList<Move> moveList = new MoveGen().legalMoves(pos);
        assertTrue(moveList.contains(move));
    }
}
