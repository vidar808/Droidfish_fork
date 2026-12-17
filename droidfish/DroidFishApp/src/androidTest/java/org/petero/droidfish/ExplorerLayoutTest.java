package org.petero.droidfish;

import android.content.Context;
import android.graphics.Rect;
import android.view.View;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import static android.view.View.MeasureSpec.EXACTLY;
import static android.view.View.MeasureSpec.makeMeasureSpec;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ExplorerLayoutTest {
    @Test public void compactBoardLeavesRoomForControlsAndAMoveAcrossResize() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
            View root = View.inflate(context, R.layout.activity_opening_explorer, null);
            TextView path = root.findViewById(R.id.movePath);
            path.setText("1. d4 d5 2. Nf3 Nf6 3. c4");
            path.setVisibility(View.VISIBLE);
            checkLayout(root, 320, 496);
            checkLayout(root, 520, 272);
            checkLayout(root, 320, 496);
        });
    }

    private void checkLayout(View root, int width, int height) {
        float density = root.getResources().getDisplayMetrics().density;
        int w = Math.round(width * density), h = Math.round(height * density);
        root.measure(makeMeasureSpec(w, EXACTLY), makeMeasureSpec(h, EXACTLY));
        root.layout(0, 0, w, h);
        View board = root.findViewById(R.id.explorerBoard);
        assertTrue(Math.min(board.getWidth(), board.getHeight()) >= 220 * density);
        Rect boardBounds = new Rect();
        assertTrue(board.getGlobalVisibleRect(boardBounds));
        for (int id : new int[] { R.id.btnBack, R.id.btnForward, R.id.tabLocal, R.id.btnUseBook,
                R.id.btnImportBook, R.id.explorerSource, R.id.moveList }) {
            View view = root.findViewById(id);
            Rect bounds = new Rect();
            String name = root.getResources().getResourceEntryName(id);
            assertTrue(name, view.getGlobalVisibleRect(bounds));
            assertFalse(name, Rect.intersects(boardBounds, bounds));
            assertTrue(name, bounds.height() >= Math.round(40 * density));
            assertTrue(name, bounds.width() >= Math.round(48 * density));
        }
    }
}
