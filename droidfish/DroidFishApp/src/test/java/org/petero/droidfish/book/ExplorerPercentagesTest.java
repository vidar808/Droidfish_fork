package org.petero.droidfish.book;

import org.junit.Test;
import java.util.ArrayList;

import static org.junit.Assert.*;
import static org.petero.droidfish.book.OpeningExplorer.percentages;

public class ExplorerPercentagesTest {
    @Test public void distributesRemaindersInDisplayOrderWithoutInventingGames() {
        assertArrayEquals(new int[]{63, 37, 0}, percentages(5, 3, 0));
        assertArrayEquals(new int[]{0, 63, 37}, percentages(0, 5, 3));
        assertArrayEquals(new int[]{34, 33, 33}, percentages(1, 1, 1));
        assertArrayEquals(new int[]{17, 33, 50}, percentages(1, 2, 3));
        assertArrayEquals(new int[]{0, 0, 0}, percentages(0, 0, 0));
        assertArrayEquals(new int[]{34, 33, 33}, percentages(Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE));
        assertArrayEquals(new int[]{0, 0, 100}, percentages(0, 0, Long.MAX_VALUE));
    }

    @Test public void roundedSharesStayWithinOnePointAndSumToOneHundred() {
        for (int w = 0; w <= 20; w++)
            for (int d = 0; d <= 20; d++)
                for (int b = 0; b <= 20; b++) {
                    int total = w + d + b;
                    if (total == 0) continue;
                    int[] counts = {w, d, b};
                    int[] pct = percentages(w, d, b);
                    assertEquals(100, pct[0] + pct[1] + pct[2]);
                    for (int i = 0; i < 3; i++)
                        assertTrue(Math.abs(pct[i] * total - counts[i] * 100) < total);
                }
    }

    @Test public void thinkingPanelDistinguishesEmptyLinesFromResults() {
        ArrayList<OpeningExplorer.ExplorerMove> moves = new ArrayList<>();
        moves.add(new OpeningExplorer.ExplorerMove("d5c4", "dxc4", 5, 3, 0, 0));
        moves.add(new OpeningExplorer.ExplorerMove("e7e6", "e6", 0, 0, 0, 0, 1, 0, 0));
        String text = LichessExplorerBook.formatExplorerHtml(
                new OpeningExplorer.ExplorerResult("", 5, 3, 0, moves)).replaceAll("<[^>]*>", "");
        assertTrue(text, text.contains("dxc4  63% / 37% / 0%  8"));
        assertTrue(text, text.endsWith("e6"));
    }
}
