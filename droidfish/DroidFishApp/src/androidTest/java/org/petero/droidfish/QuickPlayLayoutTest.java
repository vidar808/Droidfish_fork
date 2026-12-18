package org.petero.droidfish;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.petero.droidfish.activities.QuickPlayDialog;

import static android.view.View.MeasureSpec.EXACTLY;
import static android.view.View.MeasureSpec.makeMeasureSpec;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class QuickPlayLayoutTest {
    @Test public void clockAndStrengthAnnounceCurrentValues() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
            Dialog dialog = QuickPlayDialog.create(context, context.getSharedPreferences("quick-test", 0),
                    QuickPlayDialog.EloRange.of(800, 2800), (m, e, t, i) -> { });
            dialog.create();
            Spinner clock = dialog.findViewById(R.id.quick_play_time);
            SeekBar strength = dialog.findViewById(R.id.quick_play_elo);
            for (int index : new int[]{0, 1}) {
                clock.setSelection(index);
                // Android 5 cannot describe a view that is not in a window: it crashes.
                if (android.os.Build.VERSION.SDK_INT >= 23) {
                    android.view.accessibility.AccessibilityNodeInfo node = clock.createAccessibilityNodeInfo();
                    String label = node.getContentDescription().toString();
                    assertTrue(label.contains(context.getString(R.string.time_control_label)));
                    assertTrue(label.contains(context.getResources().getStringArray(R.array.quick_play_time_labels)[index]));
                    node.recycle();
                }
                strength.setProgress(index * strength.getMax());
                String value = context.getString(R.string.quick_play_elo, index == 0 ? 800 : 2800);
                if (android.os.Build.VERSION.SDK_INT >= 30)
                    assertEquals(value, strength.getStateDescription());
                else
                    assertTrue(strength.getContentDescription().toString().contains(value));
            }
        });
    }

    @Test public void shortViewportKeepsClockVisibleAndPendingChoicesReachable() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
            Dialog dialog = QuickPlayDialog.create(context, context.getSharedPreferences("quick-test", 0),
                    QuickPlayDialog.EloRange.of(800, 2800), (m, e, t, i) -> { });
            dialog.create();
            ScrollView form = dialog.findViewById(R.id.quick_play_choices);
            // Measure the form independently of the unshown window and its zero-size decor.
            ((ViewGroup)form.getParent()).removeView(form);
            Spinner clock = form.findViewById(R.id.quick_play_time);
            RadioGroup side = form.findViewById(R.id.quick_play_color);
            SeekBar strength = form.findViewById(R.id.quick_play_elo);
            resize(form, 260, 320);
            clock.setSelection(4);
            side.check(R.id.quick_play_black);
            strength.setProgress(100);
            resize(form, 360, 120);
            assertVisible(clock);
            assertVisible(clock.getSelectedView());
            form.scrollTo(0, form.getChildAt(0).getHeight());
            assertVisible(strength);
            resize(form, 260, 320);
            assertEquals(4, clock.getSelectedItemPosition());
            assertEquals(R.id.quick_play_black, side.getCheckedRadioButtonId());
            assertEquals(100, strength.getProgress());
        });
    }

    private void assertVisible(View view) {
        Rect rect = new Rect();
        assertTrue(view.getGlobalVisibleRect(rect));
        assertEquals(view.getHeight(), rect.height());
        assertEquals(view.getWidth(), rect.width());
    }

    private void resize(View view, int width, int height) {
        float density = view.getResources().getDisplayMetrics().density;
        int w = Math.round(width * density), h = Math.round(height * density);
        view.measure(makeMeasureSpec(w, EXACTLY), makeMeasureSpec(h, EXACTLY));
        view.layout(0, 0, w, h);
    }
}
