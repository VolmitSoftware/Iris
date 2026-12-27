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
import art.arcane.volmlib.util.documentation.Description;

@Description("The arm of a hand.")
public final class HandArm {
    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_ARM)
    @Description("How long the arm is, as a multiple of the size of the hand. 0 leaves only the hand.")
    private ProceduralValue length = ProceduralValue.constant(1.5);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_SCALE)
    @Description("How thick the arm is, as a multiple of what it usually is.")
    private ProceduralValue thickness = ProceduralValue.constant(1);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_HAND_ELBOWS)
    @Description("How many elbows it has. More than one bend to and fro.")
    private ProceduralValue elbows = ProceduralValue.constant(1);

    @MinNumber(-8)
    @MaxNumber(8)
    @Description("How many times the sinews, or the two bones of a bare arm, wind around it.")
    private ProceduralValue winding = ProceduralValue.constant(0.4);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("How crooked it grows, from 0 to 1.")
    private ProceduralValue sway = ProceduralValue.constant(0.3);

    public ProceduralValue length() {
        return length == null ? ProceduralValue.constant(1.5) : length;
    }

    public ProceduralValue thickness() {
        return thickness == null ? ProceduralValue.constant(1) : thickness;
    }

    public ProceduralValue elbows() {
        return elbows == null ? ProceduralValue.constant(1) : elbows;
    }

    public ProceduralValue winding() {
        return winding == null ? ProceduralValue.constant(0.4) : winding;
    }

    public ProceduralValue sway() {
        return sway == null ? ProceduralValue.constant(0.3) : sway;
    }
}
