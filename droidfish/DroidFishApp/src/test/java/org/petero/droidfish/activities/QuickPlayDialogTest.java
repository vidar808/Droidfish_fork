package org.petero.droidfish.activities;

import org.junit.Test;
import static org.junit.Assert.*;

public class QuickPlayDialogTest {
    @Test
    public void sliderCoversStockfishRange() {
        QuickPlayDialog.EloRange r = QuickPlayDialog.EloRange.of(1320, 3190);
        assertTrue(r.supported);
        assertEquals(1320, QuickPlayDialog.progressToElo(r, 0));
        assertEquals(3190, QuickPlayDialog.progressToElo(r, QuickPlayDialog.stepsFor(r)));
    }

    @Test
    public void sliderCoversRodentRange() {
        QuickPlayDialog.EloRange r = QuickPlayDialog.EloRange.of(800, 2800);
        assertEquals(800, QuickPlayDialog.progressToElo(r, 0));
        assertEquals(2800, QuickPlayDialog.progressToElo(r, QuickPlayDialog.stepsFor(r)));
        assertEquals(1500, QuickPlayDialog.progressToElo(r, QuickPlayDialog.eloToProgress(r, 1500)));
    }

    @Test
    public void rememberedEloOutsideRangeIsClamped() {
        QuickPlayDialog.EloRange r = QuickPlayDialog.EloRange.of(800, 2800);
        assertEquals(QuickPlayDialog.stepsFor(r), QuickPlayDialog.eloToProgress(r, 3190));
        assertEquals(0, QuickPlayDialog.eloToProgress(r, 100));
    }

    @Test
    public void unsupportedEngine() {
        assertFalse(QuickPlayDialog.EloRange.unsupported().supported);
        assertFalse(QuickPlayDialog.EloRange.of(2000, 2000).supported);
    }
}
