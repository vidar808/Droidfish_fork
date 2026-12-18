package org.petero.droidfish;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.petero.droidfish.activities.util.ExplorerMoveAdapter;
import org.petero.droidfish.book.OpeningExplorer.ExplorerMove;
import org.petero.droidfish.book.OpeningExplorer.ExplorerResult;

import java.util.ArrayList;
import java.util.Locale;

import static android.view.View.MeasureSpec.EXACTLY;
import static android.view.View.MeasureSpec.makeMeasureSpec;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ExplorerLayoutTest {
    @Test public void compactBoardLeavesRoomForControlsAndAMoveAcrossResize() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
            for (float scale : new float[]{1f, 2f}) {
                Configuration config = new Configuration(context.getResources().getConfiguration());
                config.fontScale = scale;
                Context scaled = context.createConfigurationContext(config);
                View root = View.inflate(scaled, R.layout.activity_opening_explorer, null);
                TextView path = root.findViewById(R.id.movePath);
                path.setText("1. d4 d5 2. Nf3 Nf6 3. c4");
                path.setVisibility(View.VISIBLE);
                ListView moves = root.findViewById(R.id.moveList);
                moves.setAdapter(new ArrayAdapter<>(scaled, R.layout.explorer_move_row, R.id.moveSan,
                        new String[]{"e4", "d4", "Nf3"}));
                checkLayout(root, 320, 520);
                checkLayout(root, 568, 272);
                checkLayout(root, 393, 803);
                checkLayout(root, 851, 345);
                checkLayout(root, 800, 1232);
                checkLayout(root, 1280, 752);
                checkLayout(root, 320, 520);
            }
        });
    }

    @Test public void localizedLabelsAndRealResultsFitAtDoubleTextSize() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
            for (String lang : new String[]{"de", "en", "be", "es", "fr", "it", "ko", "nl",
                    "pl", "pt", "ru", "tr", "uk", "zh-CN"}) {
                Locale locale = Locale.forLanguageTag(lang);
                Configuration config = new Configuration(context.getResources().getConfiguration());
                config.fontScale = 2f;
                config.setLocale(locale);
                Context scaled = context.createConfigurationContext(config);
                View root = View.inflate(scaled, R.layout.activity_opening_explorer, null);
                ExplorerMoveAdapter adapter = new ExplorerMoveAdapter(scaled, new ArrayList<>());
                ArrayList<ExplorerMove> data = new ArrayList<>();
                data.add(new ExplorerMove("e1c1", "O-O-O+", 1208, 0, 0, 0));
                adapter.updateMoves(new ExplorerResult("", 1208, 0, 0, data));
                ListView list = root.findViewById(R.id.moveList);
                list.setAdapter(adapter);
                for (int width : new int[]{568, 320, 393, 851}) {
                    checkLayout(root, width, width == 568 ? 272 : width == 851 ? 345 : 520);
                    // The labels shrink to fit by automatic text sizing, which Android has
                    // from version 8. On Android 5 to 7 a long label, such as the German
                    // "Schwarz", wraps onto a second line even at the largest text size
                    // those versions offer (130 %). The controls stay in place (above).
                    if (android.os.Build.VERSION.SDK_INT < 26)
                        continue;
                    ViewGroup columns = root.findViewById(R.id.explorerColumns);
                    for (int i = 0; i < columns.getChildCount(); i++)
                        assertFits((TextView)columns.getChildAt(i));
                    for (int id : new int[]{R.id.moveSan, R.id.gameCount, R.id.gamePct, R.id.whitePct,
                            R.id.drawPct, R.id.blackPct, R.id.explorerSource, R.id.btnUseBook, R.id.btnImportBook})
                        assertFits(root.findViewById(id));
                }
            }
        });
    }

    private void assertFits(TextView view) {
        String text = view.getText().toString();
        assertFalse(text.isEmpty());
        assertEquals(text, 1, view.getLineCount());
        assertEquals(text, text.length(), view.getLayout().getLineEnd(0));
        assertEquals(text, 0, view.getLayout().getEllipsisCount(0));
        int width = view.getWidth() - view.getCompoundPaddingLeft() - view.getCompoundPaddingRight();
        assertTrue(text + " in " + width, view.getLayout().getLineWidth(0) <= width + 1);
    }

    private void checkLayout(View root, int width, int height) {
        float density = root.getResources().getDisplayMetrics().density;
        int w = Math.round(width * density), h = Math.round(height * density);
        root.measure(makeMeasureSpec(w, EXACTLY), makeMeasureSpec(h, EXACTLY));
        root.layout(0, 0, w, h);
        String size = width + "x" + height + " at " + root.getResources().getConfiguration().fontScale;
        View board = root.findViewById(R.id.explorerBoard);
        assertTrue(Math.min(board.getWidth(), board.getHeight()) >= 220 * density);
        Rect boardBounds = new Rect();
        assertTrue(TestWindows.visibleBounds(board, boardBounds));
        for (int id : new int[] { R.id.btnBack, R.id.btnForward, R.id.tabLocal, R.id.btnUseBook,
                R.id.btnImportBook, R.id.explorerSource, R.id.moveList }) {
            View view = root.findViewById(id);
            Rect bounds = new Rect();
            String name = size + " " + root.getResources().getResourceEntryName(id);
            assertTrue(name, TestWindows.visibleBounds(view, bounds));
            assertFalse(name, Rect.intersects(boardBounds, bounds));
            assertTrue(name, bounds.height() >= Math.round(40 * density));
            assertTrue(name, bounds.width() >= Math.round(48 * density));
        }
        ListView list = root.findViewById(R.id.moveList);
        assertTrue(size, list.getChildCount() > 0);
        assertTrue(size, list.getChildAt(0).getBottom() <= list.getHeight());
        for (int id : new int[]{R.id.tabLocal, R.id.tabImported, R.id.tabMasters, R.id.tabLichess, R.id.tabPlayer}) {
            TextView tab = root.findViewById(id);
            assertEquals(size, 1, tab.getLineCount());
        }
    }
}
