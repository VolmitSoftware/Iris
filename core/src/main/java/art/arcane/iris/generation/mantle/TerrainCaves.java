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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.structure.layout.CaveSpace;
import art.arcane.volmlib.util.matter.MatterCavern;

/** The caves as the terrain has them, whatever was built in them since. */
record TerrainCaves(MantleWriter writer, int minHeight) implements CaveSpace {
    @Override
    public boolean isOpen(int x, int y, int z) {
        return writer.isPrerequisiteCarved(x, y - minHeight, z) || writer.isLandCave(x, y - minHeight, z);
    }

    @Override
    public boolean isFlooded(int x, int y, int z) {
        MatterCavern cave = writer.getPrerequisiteDataIfPresent(x, y - minHeight, z, MatterCavern.class);
        return cave != null && (cave.isWater() || cave.isLava());
    }
}
