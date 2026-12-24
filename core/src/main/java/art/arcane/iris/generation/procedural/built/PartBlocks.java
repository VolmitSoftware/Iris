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

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.volmlib.util.math.RNG;

import java.util.List;

/** Single blocks around a spot, such as a bench, a lamp post or a cart. */
public record PartBlocks(List<FurnitureBlock> blocks) implements BuiltPart {
    @Override
    public BuildBox build(BuildSite site, RNG rng) {
        BuildBox box = null;
        for (FurnitureBlock block : blocks) {
            BlockShape shape = block.shape(BlockFace.NORTH);
            box = put(site, block, shape, block.right(), block.out(), false, box);
            if (block.isBed()) {
                BlockFace foot = shape.facing().opposite();
                box = put(site, block, shape, block.right() + foot.stepX(), block.out() + foot.stepZ(), true, box);
            }
        }
        return box == null ? BuildBox.standing(1, 1, 1) : box;
    }

    private static BuildBox put(BuildSite site, FurnitureBlock block, BlockShape shape, int x, int z, boolean foot, BuildBox box) {
        int y = block.up();
        site.put(x, y, z, block.placed(site, shape, null, foot));
        return box == null ? new BuildBox(x, y, z, x, y, z) : new BuildBox(Math.min(box.minX(), x), Math.min(box.minY(), y), Math.min(box.minZ(), z),
                Math.max(box.maxX(), x), Math.max(box.maxY(), y), Math.max(box.maxZ(), z));
    }
}
