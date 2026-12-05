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

import android.content.Context;
import android.os.Build;
import android.os.PowerManager;

/** Follows the device's thermal status (Android 10+) and applies ThermalPolicy to
 *  infinite analysis through a Target. Moved out of DroidFish. */
final class ThermalMonitor {
    interface Target {
        boolean enabled();                // the "thermalPause" setting
        boolean isPaused();
        void setPaused(boolean paused);   // also tells the user
    }

    private final Context context;
    private final Target target;
    private Object listener; // PowerManager.OnThermalStatusChangedListener (API 29)

    ThermalMonitor(Context context, Target target) {
        this.context = context;
        this.target = target;
    }

    void start() {
        if (Build.VERSION.SDK_INT < 29 || listener != null)
            return;
        PowerManager pm = (PowerManager)context.getSystemService(Context.POWER_SERVICE);
        if (pm == null)
            return;
        PowerManager.OnThermalStatusChangedListener l = this::apply;
        listener = l;
        pm.addThermalStatusListener(context.getMainExecutor(), l);
    }

    void stop() {
        if (Build.VERSION.SDK_INT < 29 || listener == null)
            return;
        PowerManager pm = (PowerManager)context.getSystemService(Context.POWER_SERVICE);
        if (pm != null)
            pm.removeThermalStatusListener((PowerManager.OnThermalStatusChangedListener)listener);
        listener = null;
    }

    void apply(int status) {
        boolean was = target.isPaused();
        boolean now = target.enabled() && ThermalPolicy.paused(was, status);
        if (now != was)
            target.setPaused(now);
    }
}
