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

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.petero.droidfish.gamelogic.DroidChessController;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

/** Regression: when the engine finds a mate during infinite analysis it runs
 *  through the remaining depths in a burst and then goes quiet. The UI throttle
 *  used to drop the last updates of that burst, so the display froze on an older
 *  line. The screen must end up showing the controller's latest (mate) line. */
@RunWith(AndroidJUnit4.class)
public class MateAnalysisDisplayTest {
    /** King and queen against king: a forced mate deep enough to need many depths. */
    private static final String FEN = "8/8/8/4k3/8/8/8/KQ6 w - - 0 1";
    private static final Pattern MATE = Pattern.compile("\\bm(\\d+)\\b");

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

    @Test public void finalMateLineReachesTheScreen() throws Exception {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        // Without all-files access DroidFish opens the system permission screen and pauses.
        try (ParcelFileDescriptor pfd = instrumentation.getUiAutomation().executeShellCommand(
                "appops set " + context.getPackageName() + " MANAGE_EXTERNAL_STORAGE allow");
             InputStream done = new ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
            while (done.read() != -1) { }
        }
        preferences = PreferenceManager.getDefaultSharedPreferences(context);
        previous = preferences.getAll();
        preferences.edit().putString("gameMode", Integer.toString(GameMode.ANALYSIS))
                .putString("engine", "stockfish").putBoolean("guideShowOnStart", false)
                .putString("bookFile", "nobook:").remove("gameState").commit();
        activity = (DroidFish)instrumentation.startActivitySync(
                new Intent(context, DroidFish.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        instrumentation.waitForIdleSync();
        final DroidChessController ctrl = activity.ctrl;
        AtomicReference<Exception> error = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            try { ctrl.setFENOrPGN(FEN, false); } catch (Exception e) { error.set(e); }
        });
        if (error.get() != null) throw error.get();

        // Sample the screen and the controller until the engine has been quiet a while.
        List<String> shownMates = new ArrayList<>();
        String latest = null, shown = null;
        long quietSince = 0, deadline = System.currentTimeMillis() + 60000;
        boolean mateSeen = false, quiet = false;
        long t0 = System.currentTimeMillis();
        StringBuilder timeline = new StringBuilder(); // evidence for a failure
        String lastShownLogged = null;
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
            Object ti = field(ctrl, "latestThinkingInfo");
            String now = ti == null ? null : (String)field(ti, "pvStr");
            AtomicReference<String> screen = new AtomicReference<>();
            instrumentation.runOnMainSync(() -> {
                try { screen.set((String)field(activity, "thinkingStr1")); }
                catch (Exception e) { error.set(e); }
            });
            if (error.get() != null) throw error.get();
            shown = screen.get();
            if (shown != null) {
                Matcher m = MATE.matcher(shown);
                if (m.find() && (shownMates.isEmpty() || !shownMates.get(shownMates.size() - 1).equals(m.group())))
                    shownMates.add(m.group());
            }
            if (shown != null && !shown.equals(lastShownLogged)) {
                lastShownLogged = shown;
                timeline.append(String.format(java.util.Locale.US, "\n%5d screen %.20s", System.currentTimeMillis() - t0, shown));
            }
            if (now != null && !now.equals(latest))
                timeline.append(String.format(java.util.Locale.US, "\n%5d ctrl[id %s/%s] %.20s",
                        System.currentTimeMillis() - t0, field(ti, "id"), field(ctrl, "searchId"), now));
            if (now != null && now.equals(latest)) {
                if (quietSince == 0) quietSince = System.currentTimeMillis();
            } else {
                quietSince = 0;
                latest = now;
            }
            mateSeen |= latest != null && MATE.matcher(latest).find();
            // Quiet for 3 s after a mate score: well past the 100 ms UI throttle.
            if (mateSeen && quietSince != 0 && System.currentTimeMillis() - quietSince > 3000) {
                quiet = true;
                break;
            }
        }
        assertTrue("engine never reported a mate; last line: " + latest, mateSeen);
        if (!quiet) {
            // In a mate position Stockfish keeps deepening towards its depth limit; a slow
            // device can still be searching at the deadline. "latest" is then at most one
            // sample old and the throttle may legitimately not have drawn it yet: require
            // the screen to reach its depth (or a deeper line) within 2 s instead.
            int target = depth(latest);
            long catchUp = System.currentTimeMillis() + 2000;
            while (depth(shown) < target && System.currentTimeMillis() < catchUp) {
                Thread.sleep(50);
                AtomicReference<String> screen = new AtomicReference<>();
                instrumentation.runOnMainSync(() -> {
                    try { screen.set((String)field(activity, "thinkingStr1")); }
                    catch (Exception e) { error.set(e); }
                });
                if (error.get() != null) throw error.get();
                shown = screen.get();
            }
            assertTrue("screen did not reach depth " + target + " within 2 s of the controller; shown: "
                    + shown + "; timeline:" + timeline, depth(shown) >= target);
            latest = shown; // the line checked below
        }
        if (latest != null && !latest.equals(shown)) {
            // Throttle state: a stuck flushPending means a trailing flush was lost; false
            // means the final update did not schedule one.
            Object listener = field(ctrl, "listener");
            timeline.append("\nthrottle: flushPending=").append(field(listener, "flushPending"))
                    .append(" lastUIUpdateTime=").append(field(listener, "lastUIUpdateTime"))
                    .append(" now=").append(org.petero.droidfish.gamelogic.GameClock.now());
        }
        assertEquals("screen must show the engine's final line once it goes quiet; timeline:" + timeline,
                latest, shown);
        Matcher m = MATE.matcher(shown);
        assertTrue("final line has a mate score: " + shown, m.find());
        int mateIn = Integer.parseInt(m.group(1));
        int plies = shown.substring(m.end()).trim().split("\\s+").length;
        assertTrue("mate in " + mateIn + " needs a PV of at least " + (2 * mateIn - 1) +
                " plies; shown: " + shown, plies >= 2 * mateIn - 1);
        android.util.Log.i("MateAnalysisDisplayTest", "mate scores shown: " + shownMates + "; final: " + shown);
    }

    private static final Pattern DEPTH = Pattern.compile("^\\s*\\[(\\d+)\\]");

    /** Search depth at the start of a thinking line ("[23] m9 ..."), or -1. */
    private static int depth(String line) {
        if (line == null) return -1;
        Matcher m = DEPTH.matcher(line);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }
}
