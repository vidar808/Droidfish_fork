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

import android.os.Build;
import android.os.ParcelFileDescriptor;

import androidx.test.runner.AndroidJUnitRunner;

import java.io.InputStream;

/** Grants all-files access and the notification permission before any test starts,
 *  so a system dialog never takes the window away from a test. The storage permission
 *  of Android 6-10 is NOT granted here: granted to the running process it is reported
 *  as held, but the process still cannot write shared storage. Install with
 *  "adb install -g" on those versions (qa/android/run_instrumentation.py does). */
public class DroidFishTestRunner extends AndroidJUnitRunner {
    @Override public void onStart() {
        String pkg = getTargetContext().getPackageName();
        if (Build.VERSION.SDK_INT >= 30)
            shell("appops set " + pkg + " MANAGE_EXTERNAL_STORAGE allow");
        if (Build.VERSION.SDK_INT >= 33)
            shell("pm grant " + pkg + " android.permission.POST_NOTIFICATIONS");
        super.onStart();
    }

    private void shell(String command) {
        try (ParcelFileDescriptor pfd = getUiAutomation().executeShellCommand(command);
             InputStream done = new ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
            while (done.read() != -1) { }
        } catch (Exception e) {
            android.util.Log.w("DroidFishTestRunner", command + ": " + e);
        }
    }
}
