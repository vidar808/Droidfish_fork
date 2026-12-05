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

package org.petero.droidfish.book;

import org.junit.Test;

import static org.junit.Assert.*;

public class GambitStyleTest {
    private static final double[] W = {600, 20, 10, 1};
    private static final boolean[] G = {false, true, true, false};

    private static double share(double[] w, boolean[] g) {
        double gs = 0, all = 0;
        for (int i = 0; i < w.length; i++) { all += w[i]; if (g[i]) gs += w[i]; }
        return gs / all;
    }

    @Test public void normalKeepsPopularityWeights() {
        assertArrayEquals(W, DroidBook.applyGambitStyle(W, G, DroidBook.GAMBIT_STYLE_NORMAL), 0);
    }

    @Test public void preferGivesGambitsAFixedShareKeepingRelativeOrder() {
        double[] w = DroidBook.applyGambitStyle(W, G, DroidBook.GAMBIT_STYLE_PREFER);
        assertEquals(DroidBook.PREFER_GAMBIT_SHARE, share(w, G), 1e-9);
        assertEquals(2.0, w[1] / w[2], 1e-9);   // among gambits, popularity still decides
        assertEquals(600.0, w[0] / w[3], 1e-9); // and among the others
    }

    @Test public void onlyAndAvoidFilterButNeverEmptyTheBook() {
        double[] only = DroidBook.applyGambitStyle(W, G, DroidBook.GAMBIT_STYLE_ONLY);
        assertArrayEquals(new double[]{0, 20, 10, 0}, only, 0);
        double[] avoid = DroidBook.applyGambitStyle(W, G, DroidBook.GAMBIT_STYLE_AVOID);
        assertArrayEquals(new double[]{600, 0, 0, 1}, avoid, 0);
        boolean[] allGambits = {true, true, true, true};
        assertArrayEquals(W, DroidBook.applyGambitStyle(W, allGambits, DroidBook.GAMBIT_STYLE_AVOID), 0);
        boolean[] none = {false, false, false, false};
        assertArrayEquals(W, DroidBook.applyGambitStyle(W, none, DroidBook.GAMBIT_STYLE_ONLY), 0);
    }

    @Test public void gambitTagCountsOnlyForItsSide() {
        assertTrue(DroidBook.gambitFor(DroidBook.LINE_GAMBIT_WHITE, true));
        assertFalse(DroidBook.gambitFor(DroidBook.LINE_GAMBIT_WHITE, false));
        assertTrue(DroidBook.gambitFor(DroidBook.LINE_GAMBIT_BLACK, false));
        assertFalse(DroidBook.gambitFor(DroidBook.LINE_GAMBIT_BLACK, true));
        assertTrue(DroidBook.gambitFor(DroidBook.LINE_GAMBIT_MUTUAL, true));
        assertTrue(DroidBook.gambitFor(DroidBook.LINE_GAMBIT_MUTUAL, false));
        assertFalse(DroidBook.gambitFor(DroidBook.LINE_NORMAL, true));
    }
}
