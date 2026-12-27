/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Unset;
import art.arcane.iris.pack.schema.annotation.UnsetValue;
import art.arcane.volmlib.util.documentation.Description;

@Description("One finger. What is not set is as for the other fingers.")
public final class HandFinger {
    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_FINGERS)
    @Description("Which finger it is: 1 is the one beside the thumb.")
    private int finger = 1;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_SCALE)
    @Description("How long it is, as a multiple of what it usually is.")
    @Unset(value = UnsetValue.SETTING, setting = "hand")
    private ProceduralValue length;

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_SCALE)
    @Description("How thick it is, as a multiple of what it usually is.")
    @Unset(value = UnsetValue.SETTING, setting = "hand")
    private ProceduralValue thickness;

    @MinNumber(PackLimits.MIN_PROCEDURAL_FACING)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FACING)
    @Description("How far it stands off the middle of the hand toward the thumb, in degrees.")
    @Unset(value = UnsetValue.SETTING, setting = "hand")
    private ProceduralValue spread;

    @MinNumber(PackLimits.MIN_PROCEDURAL_FACING)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FACING)
    @Description("How far it bends at the knuckle, in degrees.")
    @Unset(value = UnsetValue.SETTING, setting = "hand")
    private ProceduralValue bend;

    @MinNumber(-1)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_CURL)
    @Description("How far it rolls in, from 0 (straight) to 1.")
    @Unset(value = UnsetValue.SETTING, setting = "hand")
    private ProceduralValue curl;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance that it is not there.")
    @Unset(value = UnsetValue.SETTING, setting = "hand")
    private ProceduralValue missing;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance that it is broken off, with a stump of bone left.")
    @Unset(value = UnsetValue.SETTING, setting = "hand")
    private ProceduralValue broken;

    public int finger() {
        return finger;
    }

    public ProceduralValue length() {
        return length;
    }

    public ProceduralValue thickness() {
        return thickness;
    }

    public ProceduralValue spread() {
        return spread;
    }

    public ProceduralValue bend() {
        return bend;
    }

    public ProceduralValue curl() {
        return curl;
    }

    public ProceduralValue missing() {
        return missing;
    }

    public ProceduralValue broken() {
        return broken;
    }
}
