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
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

import androidx.test.espresso.NoMatchingRootException;
import androidx.test.espresso.NoMatchingViewException;
import androidx.test.espresso.PerformException;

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

    /** Close the on-screen keyboard if it is open: it can cover the dialog's buttons.
     *  Espresso reports an error when Android does not confirm the request in time,
     *  which happens on Android 16 when no keyboard was open. That is not a failure
     *  of the test: a keyboard that stays in the way fails the next tap. */
    static void hideKeyboard() {
        try {
            androidx.test.espresso.Espresso.closeSoftKeyboard();
        } catch (androidx.test.espresso.PerformException e) {
            android.util.Log.w("TestWindows", "The keyboard did not confirm closing", e);
        }
    }

    /** The largest text size the system settings offer: 200 % from Android 14,
     *  130 % before. Text is also wider at the same size up to Android 11, so a
     *  layout checked at 200 % there fails for a size no user can choose. */
    static float largestTextScale() {
        return android.os.Build.VERSION.SDK_INT >= 34 ? 2f : 1.3f;
    }

    /** The visible part of "view" in the coordinates of its outermost parent, as
     *  View.getGlobalVisibleRect gives it. For a layout that is measured without
     *  being in a window, Android 5 leaves out the position inside the outermost
     *  parent there, so views below one another seem to overlap.
     *  @return false if nothing of the view is visible */
    static boolean visibleBounds(View view, Rect out) {
        if (view.getWidth() <= 0 || view.getHeight() <= 0)
            return false;
        RectF r = new RectF(0, 0, view.getWidth(), view.getHeight());
        for (View v = view; v.getParent() instanceof View; ) {
            View parent = (View)v.getParent();
            r.offset(v.getLeft() - parent.getScrollX(), v.getTop() - parent.getScrollY());
            if (!r.intersect(0, 0, parent.getWidth(), parent.getHeight()))
                return false;
            v = parent;
        }
        out.set(Math.round(r.left), Math.round(r.top), Math.round(r.right), Math.round(r.bottom));
        return true;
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

    /** Run an Espresso step, retrying while its view or window has not appeared yet,
     *  or is there but not shown yet (a menu drawer before it starts to slide in). */
    static void retry(Runnable step) {
        long deadline = SystemClock.uptimeMillis() + 5000;
        while (true) {
            try {
                step.run();
                return;
            } catch (NoMatchingViewException | NoMatchingRootException | PerformException e) {
                if (SystemClock.uptimeMillis() > deadline)
                    throw e;
                SystemClock.sleep(100);
            }
        }
    }

    /** Tap something that opens a dialog or list ("open"), then act in what it opened
     *  ("then", which must name that window with inRoot). A tap sent while the window
     *  before is still closing can be lost, as seen on slow devices: then nothing
     *  opens, and the tap is sent again. */
    static void openAndThen(Runnable open, Runnable then) {
        for (int attempt = 1; ; attempt++) {
            retry(open);
            try {
                retry(then);
                return;
            } catch (NoMatchingViewException | NoMatchingRootException e) {
                if (attempt == 3)
                    throw e;
            }
        }
    }
}
