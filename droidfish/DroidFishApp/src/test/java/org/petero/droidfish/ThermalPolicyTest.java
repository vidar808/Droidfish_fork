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

import org.junit.Test;

import static org.junit.Assert.*;

public class ThermalPolicyTest {
    @Test public void pausesAtSevereAndResumesOnlyWhenCool() {
        assertFalse(ThermalPolicy.paused(false, ThermalPolicy.NONE));
        assertFalse(ThermalPolicy.paused(false, ThermalPolicy.MODERATE));
        assertTrue(ThermalPolicy.paused(false, ThermalPolicy.SEVERE));
        assertTrue(ThermalPolicy.paused(false, ThermalPolicy.SHUTDOWN));
        // Hysteresis: still paused at MODERATE, resumed at LIGHT.
        assertTrue(ThermalPolicy.paused(true, ThermalPolicy.MODERATE));
        assertFalse(ThermalPolicy.paused(true, ThermalPolicy.LIGHT));
        assertFalse(ThermalPolicy.paused(true, ThermalPolicy.NONE));
    }
}
