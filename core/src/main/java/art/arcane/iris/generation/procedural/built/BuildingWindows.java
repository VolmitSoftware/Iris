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

@Description("The windows of a building. Each sits in the middle of its bay, above the ones below it.")
public final class BuildingWindows {
    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_BAY)
    @Description("Blocks from side to side, held to what the bay has room for.")
    private ProceduralValue width = ProceduralValue.constant(1);

    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_STOREY_HEIGHT)
    @Description("Blocks from bottom to top, held to the height of the floor.")
    private ProceduralValue height = ProceduralValue.constant(2);

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance a bay has a window.")
    private double chance = 0.9;

    @Description("If true a sill sticks out below each window.")
    private boolean sills = true;

    @Description("If true a beam of the trim role lies in the wall above each window.")
    private boolean lintels = false;

    @Description("If true the wall all around each window is of the trim role.")
    private boolean surrounds = false;

    @Description("The outline of the glass. A window too small for it takes the nearest one that fits.")
    private OpeningShape shape = OpeningShape.SQUARE;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance a building has shutters beside its windows.")
    private double shutters = 0;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance a window has a box of plants instead of a sill.")
    private double boxes = 0;

    ProceduralValue width() {
        return width;
    }

    ProceduralValue height() {
        return height;
    }

    double chance() {
        return chance;
    }

    boolean sills() {
        return sills;
    }

    boolean lintels() {
        return lintels;
    }

    boolean surrounds() {
        return surrounds;
    }

    OpeningShape shape() {
        return shape == null ? OpeningShape.SQUARE : shape;
    }

    double shutters() {
        return shutters;
    }

    double boxes() {
        return boxes;
    }
}
