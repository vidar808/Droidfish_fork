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
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.preference.PreferenceManager;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.Map;

import static org.junit.Assert.*;

/** Infinite analysis pauses when the platform reports severe overheating and
 *  resumes when the device cools. Uses the thermal service's test override. */
@RunWith(AndroidJUnit4.class)
public class ThermalAnalysisTest {
    private Instrumentation instrumentation;
    private SharedPreferences preferences;
    private Map<String, ?> previous;
    private DroidFish activity;

    private void shell(String command) throws Exception {
        try (ParcelFileDescriptor pfd = instrumentation.getUiAutomation().executeShellCommand(command);
             InputStream done = new ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
            while (done.read() != -1) { }
        }
    }

    @After public void cleanup() throws Exception {
        if (instrumentation == null) return;
        shell("cmd thermalservice reset");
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

    /** The engine's latest PV text, or null before the first update. */
    private String thinking() throws Exception {
        Object ti = field(activity.ctrl, "latestThinkingInfo");
        return ti == null ? null : (String)field(ti, "pvStr");
    }

    private boolean waitFor(java.util.concurrent.Callable<Boolean> condition, long ms) throws Exception {
        long deadline = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < deadline) {
            if (condition.call()) return true;
            Thread.sleep(100);
        }
        return condition.call();
    }

    @Test public void severeHeatPausesAnalysisUntilCool() throws Exception {
        Assume.assumeTrue("thermal status API is Android 10+", Build.VERSION.SDK_INT >= 29);
        instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        shell("appops set " + context.getPackageName() + " MANAGE_EXTERNAL_STORAGE allow");
        shell("cmd thermalservice override-status 0");
        preferences = PreferenceManager.getDefaultSharedPreferences(context);
        previous = preferences.getAll();
        preferences.edit().putString("gameMode", Integer.toString(GameMode.ANALYSIS))
                .putString("engine", "stockfish").putBoolean("guideShowOnStart", false)
                .putBoolean("thermalPause", true).putString("bookFile", "nobook:")
                .remove("gameState").commit();
        activity = (DroidFish)instrumentation.startActivitySync(
                new Intent(context, DroidFish.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        instrumentation.waitForIdleSync();
        assertTrue("analysis starts", waitFor(() -> thinking() != null, 20000));

        shell("cmd thermalservice override-status " + ThermalPolicy.SEVERE);
        assertTrue("paused at SEVERE", waitFor(() -> activity.ctrl.isAnalysisPaused(), 5000));
        Thread.sleep(1500);   // let the engine's last output drain
        String frozen = thinking();
        Thread.sleep(3000);
        assertEquals("no analysis output while paused", frozen, thinking());

        shell("cmd thermalservice override-status " + ThermalPolicy.MODERATE);
        Thread.sleep(1000);
        assertTrue("hysteresis: still paused at MODERATE", activity.ctrl.isAnalysisPaused());

        shell("cmd thermalservice override-status " + ThermalPolicy.NONE);
        assertTrue("resumed when cool", waitFor(() -> !activity.ctrl.isAnalysisPaused(), 5000));
        // Resuming starts a new search (a new search id). Its lines can repeat the frozen
        // text exactly (a warm hash table returns to the same depth and PV at once), so
        // wait for output from the new search rather than for different text.
        int resumedId = (Integer)field(activity.ctrl, "searchId");
        assertTrue("analysis output resumes (search " + resumedId + ")", waitFor(() -> {
            Object ti = field(activity.ctrl, "latestThinkingInfo");
            return ti != null && (Integer)field(ti, "id") == resumedId;
        }, 20000));
    }
}
