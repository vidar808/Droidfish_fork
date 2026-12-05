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

import android.app.Activity;
import android.app.Instrumentation;
import android.os.SystemClock;

import androidx.test.espresso.NoMatchingRootException;
import androidx.test.espresso.NoMatchingViewException;

/** Waits that keep UI tests independent of device speed. On a busy device a
 *  resumed activity can still lack window focus (key and accessibility events then
 *  go to the previous window or the launcher), a finished one can still be on
 *  screen, and a dialog opened by a click can appear after Espresso looks for it. */
final class TestWindows {
    private TestWindows() {}

    /** Wait until "activity" has window focus. */
    static void awaitFocus(Instrumentation instrumentation, Activity activity) {
        long deadline = SystemClock.uptimeMillis() + 15000;
        boolean[] focused = new boolean[1];
        while (true) {
            instrumentation.runOnMainSync(() -> focused[0] = activity.hasWindowFocus());
            if (focused[0])
                return;
            if (SystemClock.uptimeMillis() > deadline)
                throw new AssertionError(activity.getClass().getSimpleName() + " window never got focus");
            SystemClock.sleep(50);
        }
    }

    /** Finish "activity" and wait until it is destroyed. */
    static void finishAndWait(Instrumentation instrumentation, Activity activity) {
        if (activity == null)
            return;
        instrumentation.runOnMainSync(activity::finish);
        instrumentation.waitForIdleSync();
        long deadline = SystemClock.uptimeMillis() + 10000;
        while (!activity.isDestroyed() && SystemClock.uptimeMillis() < deadline)
            SystemClock.sleep(50);
    }

    /** Run an Espresso step, retrying while its view or window has not appeared yet. */
    static void retry(Runnable step) {
        long deadline = SystemClock.uptimeMillis() + 5000;
        while (true) {
            try {
                step.run();
                return;
            } catch (NoMatchingViewException | NoMatchingRootException e) {
                if (SystemClock.uptimeMillis() > deadline)
                    throw e;
                SystemClock.sleep(100);
            }
        }
    }
}
