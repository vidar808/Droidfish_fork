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
import android.preference.PreferenceManager;

import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.Map;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withSubstring;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.*;

/** The network engine dialogs list the engine folder's network engine files:
 *  one entry per server in "Configure Network Server", only files that select an
 *  engine in the UCI options picker, and deleting a server removes its engines. */
@RunWith(AndroidJUnit4.class)
public class NetworkEngineDialogTest {
    // Documentation addresses (RFC 5737): nothing is contacted.
    private static final String HOST_A = "192.0.2.10", HOST_B = "192.0.2.11";

    private Instrumentation instrumentation;
    private SharedPreferences preferences;
    private Map<String, ?> previousEngine;
    private DroidFish activity;
    private File folder, server, serverEngine, other;

    @Before public void prepare() throws IOException {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        preferences = PreferenceManager.getDefaultSharedPreferences(context);
        previousEngine = preferences.getAll();
        preferences.edit().putString("engine", "stockfish").putBoolean("guideShowOnStart", false)
                .putString("gameMode", Integer.toString(GameMode.TWO_PLAYERS)).commit();
        folder = new File(FileUtil.storageRoot(), "DroidFish/uci");
        assertTrue(folder.isDirectory() || folder.mkdirs());
        server = nete("QA Server", HOST_A, "");
        serverEngine = nete("QA Server stockfish", HOST_A, "stockfish");
        other = nete("QA Other", HOST_B, "stockfish");
        activity = (DroidFish)instrumentation.startActivitySync(
                new Intent(context, DroidFish.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        instrumentation.waitForIdleSync();
        TestWindows.awaitFocus(instrumentation, activity);
    }

    @After public void cleanup() {
        TestWindows.finishAndWait(instrumentation, activity);
        for (File f : new File[]{server, serverEngine, other})
            if (f != null) f.delete();
        SharedPreferences.Editor e = preferences.edit();
        Object engine = previousEngine.get("engine");
        if (engine instanceof String) e.putString("engine", (String)engine); else e.remove("engine");
        Object mode = previousEngine.get("gameMode");
        if (mode instanceof String) e.putString("gameMode", (String)mode); else e.remove("gameMode");
        e.commit();
    }

    private File nete(String name, String host, String selected) throws IOException {
        StringBuilder sb = new StringBuilder("NETE\n").append(host).append("\n9998\n");
        for (int i = 4; i <= 13; i++) sb.append('\n');
        sb.append(selected).append('\n');
        File f = new File(folder, name);
        try (FileWriter w = new FileWriter(f)) { w.write(sb.toString()); }
        return f;
    }

    private static int dialogId(String name) throws Exception {
        Field f = DroidFish.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.getInt(null);
    }

    private void show(String dialog) throws Exception {
        int id = dialogId(dialog);
        instrumentation.runOnMainSync(() -> activity.reShowDialog(id));
        instrumentation.waitForIdleSync();
    }

    @Test public void serverDialogGroupsEnginesOfOneServer() throws Exception {
        show("NETWORK_ENGINE_DIALOG");
        TestWindows.retry(() -> onView(withText(HOST_A + ":9998 (2 engines)")).inRoot(isDialog()).check(matches(isDisplayed())));
        onView(withText("QA Other")).inRoot(isDialog()).check(matches(isDisplayed()));
        onView(withText(R.string.new_engine)).inRoot(isDialog()).check(matches(isDisplayed()));
        onView(withText("QA Server")).inRoot(isDialog()).check(doesNotExist());
    }

    @Test public void uciPickerListsOnlyFilesThatSelectAnEngine() throws Exception {
        show("NETWORK_ENGINE_UCI_DIALOG");
        TestWindows.retry(() -> onView(withText("QA Server stockfish")).inRoot(isDialog()).check(matches(isDisplayed())));
        onView(withText("QA Other")).inRoot(isDialog()).check(matches(isDisplayed()));
        onView(withText("QA Server")).inRoot(isDialog()).check(doesNotExist());
    }

    @Test public void deletingAServerRemovesItsEngines() throws Exception {
        Field target = DroidFish.class.getDeclaredField("networkEngineToConfig");
        target.setAccessible(true);
        instrumentation.runOnMainSync(() -> {
            try { target.set(activity, server.getPath()); } catch (IllegalAccessException e) { throw new AssertionError(e); }
        });
        show("DELETE_NETWORK_ENGINE_DIALOG");
        TestWindows.retry(() -> onView(withSubstring("1 associated engine(s)")).inRoot(isDialog()).check(matches(isDisplayed())));
        onView(withText(R.string.yes)).inRoot(isDialog()).perform(click());
        instrumentation.waitForIdleSync();
        assertFalse("server config deleted", server.exists());
        assertFalse("its engine deleted", serverEngine.exists());
        assertTrue("other server kept", other.exists());
        assertEquals("stockfish", preferences.getString("engine", ""));
    }
}
