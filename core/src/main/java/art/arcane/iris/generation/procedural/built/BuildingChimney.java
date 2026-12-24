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

@Description("The chimney over the fireplace of a building. It uses the chimney role.")
public final class BuildingChimney {
    @MinNumber(1)
    @MaxNumber(PackLimits.MAX_CHIMNEY_WIDTH)
    @Description("Blocks from side to side. From 2 on it is a stack of stone two or more blocks deep that stands on a wider foot on the ground, and 3 smokes. Where the plot has no room for it the chimney is narrower.")
    private ProceduralValue width = ProceduralValue.constant(1);

    @MinNumber(0)
    @MaxNumber(PackLimits.MAX_CHIMNEY_RISE)
    @Description("Blocks it stands above the roof around it.")
    private ProceduralValue rise = ProceduralValue.constant(2);

    @Description("If true it steps to the side once or twice on its way up. It rises 3 blocks above the roof or more then.")
    private boolean crooked = false;

    @Description("If true pots stand on top of it, some taller than others.")
    private boolean pots = false;

    ProceduralValue width() {
        return width;
    }

    ProceduralValue rise() {
        return rise;
    }

    boolean crooked() {
        return crooked;
    }

    boolean pots() {
        return pots;
    }
}
