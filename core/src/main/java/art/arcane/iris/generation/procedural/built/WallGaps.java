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

package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.volmlib.util.documentation.Description;

@Description("Openings at even distances along a wall, such as a gate, a row of windows or arrow slits.")
public final class WallGaps {
    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("How many there are, as far as they fit.")
    private ProceduralValue count = ProceduralValue.constant(1);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks from side to side.")
    private ProceduralValue width = ProceduralValue.constant(1);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks from bottom to top.")
    private ProceduralValue height = ProceduralValue.constant(2);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_BUILDING_SIZE)
    @Description("Blocks of wall under each. 0 makes a doorway.")
    private ProceduralValue sill = ProceduralValue.constant(1);

    @Description("The outline of each.")
    private OpeningShape shape = OpeningShape.SQUARE;

    @Description("If true it is filled with the window role: panes or bars.")
    private boolean filled = false;

    ProceduralValue count() {
        return count;
    }

    ProceduralValue width() {
        return width;
    }

    ProceduralValue height() {
        return height;
    }

    ProceduralValue sill() {
        return sill;
    }

    OpeningShape shape() {
        return shape == null ? OpeningShape.SQUARE : shape;
    }

    boolean filled() {
        return filled;
    }
}
