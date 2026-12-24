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

import java.util.List;

/** Places the blocks of built parts by role, so the drawing code reads as what goes where. */
record Mason(BuildSite site) {
    void full(int x, int y, int z, BuildRole role) {
        put(x, y, z, role, BlockShape.FULL);
    }

    void put(int x, int y, int z, BuildRole role, BlockShape shape) {
        site.put(x, y, z, BuildBlock.of(role.key(), shape));
    }

    /** A block with an axis, such as a log, lying along {@code along}. */
    void beam(int x, int y, int z, BuildRole role, BlockFace along) {
        put(x, y, z, role, BlockShape.facing(BlockForm.FULL, along));
    }

    /** Stairs whose tall side is toward {@code tall}. */
    void stairs(int x, int y, int z, BuildRole role, BlockFace tall) {
        put(x, y, z, role, BlockShape.facing(BlockForm.STAIRS, tall));
    }

    void stairsUnder(int x, int y, int z, BuildRole role, BlockFace tall) {
        put(x, y, z, role, BlockShape.facing(BlockForm.STAIRS, tall).onUpperHalf());
    }

    void slab(int x, int y, int z, BuildRole role) {
        put(x, y, z, role, BlockShape.of(BlockForm.SLAB));
    }

    void slabUnder(int x, int y, int z, BuildRole role) {
        put(x, y, z, role, BlockShape.of(BlockForm.SLAB).onUpperHalf());
    }

    void exact(int x, int y, int z, BuildRole role, String block, BlockShape shape) {
        site.put(x, y, z, BuildBlock.exact(role.key(), block, shape));
    }

    /** Both halves of a door in a wall whose outside is toward {@code out}. */
    void door(int x, int y, int z, BuildRole role, BlockFace out, boolean hingeRight) {
        BlockShape lower = BlockShape.facing(BlockForm.DOOR, out.opposite()).with("hinge", hingeRight ? "right" : "left");
        put(x, y, z, role, lower);
        put(x, y + 1, z, role, lower.onUpperHalf());
    }

    /** Keeps the block through any wear, and the space over it open. */
    void spare(int x, int y, int z) {
        site.spare(x, y, z);
    }

    void corners(List<int[]> tops) {
        site.corners(tops);
    }

    boolean has(int x, int y, int z) {
        return site.has(x, y, z);
    }

    void air(int x, int y, int z) {
        site.clear(x, y, z);
    }
}
