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

@Description("The thumb of a hand.")
public final class HandThumb {
    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_SCALE)
    @Description("How long it is, as a multiple of what it usually is.")
    private ProceduralValue length = ProceduralValue.constant(1);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_SCALE)
    @Description("How thick it is, as a multiple of what it usually is.")
    private ProceduralValue thickness = ProceduralValue.constant(1);

    @MinNumber(PackLimits.MIN_PROCEDURAL_FACING)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FACING)
    @Description("How far it stands off the hand, in degrees.")
    @Unset(value = UnsetValue.SETTING, setting = "pose")
    private ProceduralValue spread;

    @MinNumber(PackLimits.MIN_PROCEDURAL_FACING)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_FACING)
    @Description("How far it reaches across the palm, in degrees.")
    @Unset(value = UnsetValue.SETTING, setting = "pose")
    private ProceduralValue bend;

    @MinNumber(-1)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_CURL)
    @Description("How far it rolls in, from 0 (straight) to 1.")
    @Unset(value = UnsetValue.SETTING, setting = "pose")
    private ProceduralValue curl;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance that it is not there.")
    private ProceduralValue missing = ProceduralValue.constant(0);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance that it is broken off, with a stump of bone left.")
    private ProceduralValue broken = ProceduralValue.constant(0);

    public ProceduralValue length() {
        return length == null ? ProceduralValue.constant(1) : length;
    }

    public ProceduralValue thickness() {
        return thickness == null ? ProceduralValue.constant(1) : thickness;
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
        return missing == null ? ProceduralValue.constant(0) : missing;
    }

    public ProceduralValue broken() {
        return broken == null ? ProceduralValue.constant(0) : broken;
    }
}
