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
import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/** Apps targeting Android 15+ are drawn edge-to-edge: the window no longer keeps
 *  content clear of the status bar, navigation bar, display cutout or keyboard.
 *  This pads each activity's root view by those insets, so every screen keeps its
 *  pre-Android 15 layout. On older systems the window has already consumed the
 *  insets and the padding stays zero. */
public final class SystemBarInsets implements Application.ActivityLifecycleCallbacks {
    private static final int TYPES = WindowInsetsCompat.Type.systemBars()
            | WindowInsetsCompat.Type.displayCutout();

    private SystemBarInsets() { }

    public static void install(Application app) {
        app.registerActivityLifecycleCallbacks(new SystemBarInsets());
    }

    /** Apply to an activity; safe to call more than once. */
    public static void apply(Activity activity) {
        View decor = activity.getWindow().getDecorView();
        if (!(decor instanceof ViewGroup) || ((ViewGroup)decor).getChildCount() == 0)
            return;
        View root = ((ViewGroup)decor).getChildAt(0);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(TYPES);
            // The keyboard replaces adjustResize, which edge-to-edge windows ignore.
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(root);
    }

    @Override public void onActivityStarted(Activity activity) { apply(activity); }
    @Override public void onActivityCreated(Activity activity, Bundle savedInstanceState) { }
    @Override public void onActivityResumed(Activity activity) { }
    @Override public void onActivityPaused(Activity activity) { }
    @Override public void onActivityStopped(Activity activity) { }
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle outState) { }
    @Override public void onActivityDestroyed(Activity activity) { }
}
