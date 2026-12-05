/*
    DroidFish - An Android chess program.
    Copyright (C) 2026  DroidFish fork contributors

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

package org.petero.droidfish;

import org.junit.Test;

import static org.junit.Assert.*;

public class StorageImportTest {
    @Test public void filesAreRoutedByType() {
        assertEquals(StorageImport.PGN, StorageImport.folderFor("Games.PGN"));
        assertEquals(StorageImport.FEN, StorageImport.folderFor("tests.epd"));
        assertEquals(StorageImport.FEN, StorageImport.folderFor("pos.fen"));
        for (String book : new String[]{"gm.bin", "a.abk", "x.ctg", "x.ctb", "x.cto"})
            assertEquals(book, StorageImport.BOOK, StorageImport.folderFor(book));
        assertEquals(StorageImport.RTB, StorageImport.folderFor("KQvK.rtbw"));
        assertEquals(StorageImport.RTB, StorageImport.folderFor("KQvK.rtbz"));
        assertEquals(StorageImport.GTB, StorageImport.folderFor("kqk.gtb.cp4"));
        assertEquals(StorageImport.GTB, StorageImport.folderFor("kqk.gtb"));
        assertEquals(StorageImport.ENGINE, StorageImport.folderFor("nn-1234.nnue"));
        assertEquals(StorageImport.ENGINE, StorageImport.folderFor("stockfish_arm64"));
        assertNull(StorageImport.folderFor("notes.txt"));
        assertNull(StorageImport.folderFor("photo.jpg"));
    }

    @Test public void namesCannotEscapeTheirFolder() {
        assertEquals("evil.pgn", StorageImport.sanitize("../../evil.pgn"));
        assertEquals("evil.pgn", StorageImport.sanitize("..\\evil.pgn"));
        assertEquals("hidden.pgn", StorageImport.sanitize("...hidden.pgn"));
        assertEquals("a_b.pgn", StorageImport.sanitize("a:b.pgn"));
        assertEquals("file", StorageImport.sanitize(""));
        assertEquals("file", StorageImport.sanitize(null));
        assertEquals(120, StorageImport.sanitize(new String(new char[300]).replace('\0', 'x') + ".pgn").length());
    }
}
