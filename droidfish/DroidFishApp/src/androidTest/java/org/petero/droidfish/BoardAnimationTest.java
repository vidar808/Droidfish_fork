package org.petero.droidfish;

import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.SystemClock;

import org.junit.Test;
import org.petero.droidfish.gamelogic.Move;
import org.petero.droidfish.gamelogic.Piece;

import static org.junit.Assert.*;

/** A settled animation must already show its final frame, before a later redraw. */
public class BoardAnimationTest extends BoardTestFixture {
    @Test public void completedMoveHasNoStaleAnimationFrame() {
        Rect bounds = new Rect();
        main(() -> {
            reset(false);
            board.getGlobalVisibleRect(bounds);
            activity.ctrl.makeHumanMove(new Move(sq("e2"), sq("e4"), Piece.EMPTY), true);
        });
        SystemClock.sleep(1000); // Move animation is about 140 ms.
        // Taking a screenshot does not invoke board.draw() and cannot repair a stale frame.
        Bitmap settled = screenshot(bounds);
        main(() -> {
            assertEquals(Piece.WPAWN, board.pos.getPiece(sq("e4")));
            board.invalidate();
        });
        SystemClock.sleep(250);
        Bitmap redrawn = screenshot(bounds);
        assertTrue("an unrelated redraw changed the completed move's board", settled.sameAs(redrawn));
        settled.recycle();
        redrawn.recycle();
    }

    private Bitmap screenshot(Rect bounds) {
        Bitmap screen = automation.takeScreenshot();
        assertNotNull(screen);
        Bitmap crop = Bitmap.createBitmap(screen, bounds.left, bounds.top, bounds.width(), bounds.height());
        screen.recycle();
        return crop;
    }
}
