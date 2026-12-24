/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.generation.procedural;

import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.decoration.tree.TreeGrounding;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.structure.object.ObjectDetails;

import java.util.List;
import java.util.Map;

/**
 * A procedural object's blocks around its anchor, in the order they were made, and the size of the box they fill.
 *
 * @param stands the copy standing on the ground each block belongs to; the blocks of the object itself are not in it
 */
public record ProceduralShape(int width, int height, int depth, List<ProceduralBlock> blocks,
                              TreeGrounding grounding, Map<IrisBlockVector, IrisBlockVector> attachments, ObjectDetails details,
                              Map<IrisBlockVector, TileData> tiles, Map<IrisBlockVector, Integer> stands) {
    public ProceduralShape(int width, int height, int depth, List<ProceduralBlock> blocks) {
        this(width, height, depth, blocks, null, Map.of(), null, Map.of(), Map.of());
    }
}
