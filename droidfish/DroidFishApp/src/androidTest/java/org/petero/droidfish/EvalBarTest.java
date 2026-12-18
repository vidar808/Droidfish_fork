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

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.ParcelFileDescriptor;
import android.preference.PreferenceManager;
import android.view.View;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

/** The evaluation bar appears during analysis, follows its preference, and the
 *  bundled Stockfish reports win/draw/loss shown in the analysis text. */
@RunWith(AndroidJUnit4.class)
public class EvalBarTest {
    private static final Pattern WDL = Pattern.compile("W \\d+% D \\d+% L \\d+%");

    private Instrumentation instrumentation;
    private SharedPreferences preferences;
    private Map<String, ?> previous;
    private DroidFish activity;

    @After public void cleanup() {
        if (instrumentation == null) return;
        instrumentation.runOnMainSync(() -> { if (activity != null) activity.finish(); });
        instrumentation.waitForIdleSync();
        if (previous != null) {
            SharedPreferences.Editor e = preferences.edit().clear();
            for (Map.Entry<String, ?> item : previous.entrySet()) {
                Object v = item.getValue();
                if (v instanceof String) e.putString(item.getKey(), (String)v);
                else if (v instanceof Boolean) e.putBoolean(item.getKey(), (Boolean)v);
                else if (v instanceof Integer) e.putInt(item.getKey(), (Integer)v);
            }
            e.commit();
        }
    }

    private static Object field(Object owner, String name) throws Exception {
        Field f = owner.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }

    private boolean waitFor(Callable<Boolean> condition, long ms) throws Exception {
        long deadline = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < deadline) {
            if (condition.call()) return true;
            Thread.sleep(100);
        }
        return condition.call();
    }

    private <T> T onMain(Callable<T> c) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Exception> error = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            try { result.set(c.call()); } catch (Exception e) { error.set(e); }
        });
        if (error.get() != null) throw error.get();
        return result.get();
    }

    private void rereadPrefs() throws Exception {
        onMain(() -> {
            Method m = DroidFish.class.getDeclaredMethod("readPrefs", boolean.class);
            m.setAccessible(true);
            m.invoke(activity, false);
            return null;
        });
    }

    @Test public void barFollowsAnalysisAndPreference() throws Exception {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        try (ParcelFileDescriptor pfd = instrumentation.getUiAutomation().executeShellCommand(
                "appops set " + context.getPackageName() + " MANAGE_EXTERNAL_STORAGE allow");
             InputStream done = new ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
            while (done.read() != -1) { }
        }
        preferences = PreferenceManager.getDefaultSharedPreferences(context);
        previous = preferences.getAll();
        preferences.edit().putString("gameMode", Integer.toString(GameMode.ANALYSIS))
                .putString("engine", "stockfish").putBoolean("guideShowOnStart", false)
                .putString("bookFile", "nobook:").putBoolean("showEvalBar", true)
                .putBoolean("showWdl", true).remove("gameState").commit();
        activity = (DroidFish)instrumentation.startActivitySync(
                new Intent(context, DroidFish.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        instrumentation.waitForIdleSync();
        final View bar = activity.findViewById(R.id.evalBar);
        assertNotNull("layout has the evaluation bar", bar);

        assertTrue("bar shown once analysis has a score",
                   waitFor(() -> onMain(() -> bar.getVisibility() == View.VISIBLE), 30000));
        String desc = onMain(() -> String.valueOf(bar.getContentDescription()));
        assertTrue("TalkBack description: " + desc, desc.startsWith("Evaluation: "));
        assertTrue("analysis text shows win/draw/loss",
                   waitFor(() -> onMain(() -> {
                       String s = (String)field(activity, "thinkingStr1");
                       return s != null && WDL.matcher(s).find();
                   }), 30000));

        preferences.edit().putBoolean("showEvalBar", false).commit();
        rereadPrefs();
        assertEquals(View.GONE, (int)onMain(bar::getVisibility));

        preferences.edit().putBoolean("showEvalBar", true).commit();
        rereadPrefs();
        assertEquals(View.VISIBLE, (int)onMain(bar::getVisibility));
    }
}
