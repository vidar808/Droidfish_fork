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

/** When to hold back infinite analysis because of device temperature. Uses the
 *  PowerManager thermal status levels (Android 10+). Pauses at SEVERE, where the
 *  system itself starts limiting performance, and resumes only once the device is
 *  back to LIGHT or cooler, so analysis does not flap around a single level. */
public final class ThermalPolicy {
    // Values of android.os.PowerManager.THERMAL_STATUS_* (stable platform constants).
    public static final int NONE = 0, LIGHT = 1, MODERATE = 2, SEVERE = 3, CRITICAL = 4,
            EMERGENCY = 5, SHUTDOWN = 6;

    private ThermalPolicy() { }

    /** New paused state, given the current one and the latest thermal status. */
    public static boolean paused(boolean paused, int status) {
        if (!paused && status >= SEVERE) return true;
        if (paused && status <= LIGHT) return false;
        return paused;
    }
}
