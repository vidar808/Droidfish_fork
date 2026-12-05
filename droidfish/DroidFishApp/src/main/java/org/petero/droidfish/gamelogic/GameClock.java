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

package org.petero.droidfish.gamelogic;

/** Monotonic time source for chess clocks. Unlike System.currentTimeMillis()
 *  it does not jump when the user or the network changes the wall clock. */
public final class GameClock {
    private static final boolean USE_ELAPSED_REALTIME = probeElapsedRealtime();
    /** JVM fallback origin. Offset so values are always well above 0, which
     *  callers use as a "long ago" sentinel (System.nanoTime() may be negative). */
    private static final long NANO_BASE = System.nanoTime();
    private static final long JVM_OFFSET_MS = 24L * 3600 * 1000;

    private GameClock() {}

    private static boolean probeElapsedRealtime() {
        try {
            // On a device this is the time since boot (> 0). In JVM unit tests the
            // android.jar stub either throws or, with returnDefaultValues, returns 0.
            return android.os.SystemClock.elapsedRealtime() > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Milliseconds since an arbitrary fixed point. Only differences are meaningful.
     *  On Android this is elapsedRealtime(), which keeps counting in deep sleep. */
    public static long now() {
        if (USE_ELAPSED_REALTIME)
            return android.os.SystemClock.elapsedRealtime();
        return (System.nanoTime() - NANO_BASE) / 1000000 + JVM_OFFSET_MS;
    }
}
