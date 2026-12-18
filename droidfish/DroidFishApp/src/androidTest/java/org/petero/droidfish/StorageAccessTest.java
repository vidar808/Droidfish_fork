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
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.preference.PreferenceManager;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/** The app must work without all-files storage access (Google Play builds, or a
 *  user who declines it): no forced permission screen, the DroidFish folder tree in
 *  app storage, and files arriving through the system file picker. */
@RunWith(AndroidJUnit4.class)
public class StorageAccessTest {
    private Instrumentation instrumentation;
    private Context context;
    private SharedPreferences preferences;
    private Map<String, ?> previous;
    private DroidFish activity;

    private void shell(String command) throws Exception {
        try (ParcelFileDescriptor pfd = instrumentation.getUiAutomation().executeShellCommand(command);
             InputStream done = new ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
            while (done.read() != -1) { }
        }
    }

    /** Revoking the real permission kills the app process (and this test), so the
     *  test simulates its absence; granting is real. */
    private void setAllFilesAccess(boolean allow) throws Exception {
        FileUtil.simulateNoSharedStorage = !allow;
        if (allow && Build.VERSION.SDK_INT >= 30)
            shell("appops set " + context.getPackageName() + " MANAGE_EXTERNAL_STORAGE allow");
    }

    @After public void cleanup() throws Exception {
        if (instrumentation == null) return;
        instrumentation.runOnMainSync(() -> { if (activity != null) activity.finish(); });
        instrumentation.waitForIdleSync();
        setAllFilesAccess(true); // other suites expect the historical shared folder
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

    private void setUp() {
        instrumentation = InstrumentationRegistry.getInstrumentation();
        context = instrumentation.getTargetContext();
        preferences = PreferenceManager.getDefaultSharedPreferences(context);
        previous = preferences.getAll();
    }

    @Test public void startsWithoutAllFilesAccessAndUsesAppStorage() throws Exception {
        setUp();
        setAllFilesAccess(false);
        assertFalse(FileUtil.sharedStorageAvailable());
        File root = FileUtil.storageRoot();
        assertEquals(context.getExternalFilesDir(null), root);

        preferences.edit().putBoolean("guideShowOnStart", false).remove("gameState").commit();
        activity = (DroidFish)instrumentation.startActivitySync(
                new Intent(context, DroidFish.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        instrumentation.waitForIdleSync();
        Thread.sleep(1500);
        // The old code opened the system "All files access" screen, stopping DroidFish.
        AtomicReference<Stage> stage = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> stage.set(
                ActivityLifecycleMonitorRegistry.getInstance().getLifecycleStageOf(activity)));
        assertEquals(Stage.RESUMED, stage.get());
        for (String dir : new String[]{"DroidFish/pgn", "DroidFish/book", "DroidFish/uci", "DroidFish/epd"})
            assertTrue(dir + " in app storage", new File(root, dir).isDirectory());
        // Play builds (the "play" build type) do not declare the permission at all;
        // this debug build does, so the File menu offers the shared folder (Android 11+).
        assertEquals(Build.VERSION.SDK_INT >= 30, FileUtil.allFilesAccessDeclared(context));
    }

    @Test public void pickedFilesAreImportedByTypeAndGamesExported() throws Exception {
        setUp();
        File src = new File(context.getCacheDir(), "storage-import-test");
        assertTrue(src.isDirectory() || src.mkdirs());
        String pgn = "[Event \"Import\"]\n[Result \"1-0\"]\n\n1. e4 e5 2. Qh5 Nc6 3. Bc4 Nf6 4. Qxf7# 1-0\n";
        File game = write(new File(src, "my games.pgn"), pgn.getBytes(StandardCharsets.UTF_8));
        File book = write(new File(src, "tiny.bin"), new byte[32]);
        File other = write(new File(src, "readme.txt"), new byte[]{'x'});

        StorageImport.Result r = StorageImport.importAll(context,
                Arrays.asList(Uri.fromFile(game), Uri.fromFile(book), Uri.fromFile(other)));
        assertEquals(2, r.imported);
        assertEquals(1, r.skipped);
        assertEquals(0, r.failed);
        File root = FileUtil.storageRoot();
        File importedGame = new File(root, "DroidFish/pgn/my games.pgn");
        assertEquals(pgn, new String(TestFiles.read(importedGame),
                                     StandardCharsets.UTF_8));
        assertEquals(32, new File(root, "DroidFish/book/tiny.bin").length());
        assertFalse(new File(root, "DroidFish/pgn/readme.txt").exists());

        // The first copy may now contain annotations. Do not overwrite it on re-import.
        TestFiles.write(importedGame, "annotations".getBytes(StandardCharsets.UTF_8));
        r = StorageImport.importAll(context, Arrays.asList(Uri.fromFile(game)));
        assertEquals(1, r.imported);
        assertEquals("my games (2).pgn", r.lastPgn);
        assertEquals("annotations", new String(TestFiles.read(importedGame), StandardCharsets.UTF_8));
        File copy = new File(importedGame.getParentFile(), r.lastPgn);
        assertEquals(pgn, new String(TestFiles.read(copy), StandardCharsets.UTF_8));
        assertTrue(copy.delete());

        File exported = new File(src, "exported.pgn");
        StorageImport.writeText(context, Uri.fromFile(exported), pgn);
        assertEquals(pgn.length(), exported.length());
        StorageImport.writeText(context, Uri.fromFile(exported), "short");
        assertEquals("truncates existing content", 5, exported.length());

        assertTrue(importedGame.delete());
        assertTrue(new File(root, "DroidFish/book/tiny.bin").delete());
    }

    private static File write(File f, byte[] data) throws Exception {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(data);
        }
        return f;
    }
}
