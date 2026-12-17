package org.petero.droidfish.gamelogic;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.petero.droidfish.gamelogic.GameTree.Node.parseTimeString;

/** Times in PGN [%clk ...] comments. */
public class ClockCommentTest {
    @Test
    public void wholeSeconds() {
        assertEquals(43000, parseTimeString("0:0:43"));
        assertEquals(((1 * 60 + 2) * 60 + 3) * 1000, parseTimeString("1:2:3"));
        assertEquals(-62000, parseTimeString(" -1:2 "));
    }

    @Test
    public void decimals() {
        assertEquals(179900, parseTimeString("0:02:59.9"));
        assertEquals(179987, parseTimeString("0:02:59.987654"));
        assertEquals(5050, parseTimeString("0:00:05.05"));
        assertEquals(-1500, parseTimeString("-0:00:01.5"));
        assertEquals(60000, parseTimeString("0:01:00."));
    }

    @Test
    public void emptyTimeIsUnknown() {
        assertEquals(Integer.MIN_VALUE, parseTimeString("  "));
    }
}
