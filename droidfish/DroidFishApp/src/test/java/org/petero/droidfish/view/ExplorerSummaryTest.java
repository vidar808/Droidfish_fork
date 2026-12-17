package org.petero.droidfish.view;

import org.junit.Test;
import org.petero.droidfish.book.OpeningExplorer.ExplorerMove;
import org.petero.droidfish.book.OpeningExplorer.ExplorerResult;
import java.util.ArrayList;
import static org.junit.Assert.*;

public class ExplorerSummaryTest {
    @Test public void noPanelForMissingOrEmptyData() {
        assertNull(ExplorerSummary.build(null, null, null));
        assertNull(ExplorerSummary.build(null, new ExplorerResult("", 0, 0, 0, new ArrayList<>()), null));
    }

    @Test public void rowsShowNamedLinesAndActualCountsWithoutInventingResults() {
        ExplorerMove capture = new ExplorerMove("d5c4", "dxc4", 5, 3, 0, 0);
        assertEquals("dxc4  63% / 37% / 0%  8", capture.san + ExplorerSummary.details(capture, "Line"));
        ExplorerMove line = new ExplorerMove("e7e6", "e6", 0, 0, 0, 0, 1, 0, 0);
        assertEquals("  Variante", ExplorerSummary.details(line, "Variante"));
        ExplorerMove missing = new ExplorerMove("e7e6", "e6", 0, 0, 0, 0);
        assertEquals("", ExplorerSummary.details(missing, "Line"));
    }

    @Test public void preservesRatingsAndSmallSamples() {
        ExplorerMove e4 = new ExplorerMove("e2e4", "e4", 500, 300, 200, 2650);
        assertEquals("50% / 30% / 20%  1000  ~2650", ExplorerSummary.details(e4, "Line").trim());
    }
}
