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

import java.util.ArrayList;
import java.util.List;

/**
 * A straight stretch of outside wall, from west to east or from north to south.
 *
 * @param out         the side that is outdoors
 * @param firstCorner whether the first block is an outer corner of the building
 */
record WallRun(BlockFace out, int startX, int startZ, int length, boolean firstCorner, boolean lastCorner) {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};

    /** Wall between two posts, corners and posts left out. */
    record Bay(int start, int width) {
    }

    /** The straight stretches of a floor's outside walls. */
    static List<WallRun> around(FloorGrid shell) {
        List<WallRun> runs = new ArrayList<>();
        for (BlockFace out : SIDES) {
            boolean eastWest = out == BlockFace.NORTH || out == BlockFace.SOUTH;
            int lines = eastWest ? shell.maxZ() - shell.minZ() : shell.maxX() - shell.minX();
            int blocks = eastWest ? shell.maxX() - shell.minX() : shell.maxZ() - shell.minZ();
            for (int line = 0; line <= lines; line++) {
                int start = -1;
                for (int block = 0; block <= blocks + 1; block++) {
                    int x = shell.minX() + (eastWest ? block : line);
                    int z = shell.minZ() + (eastWest ? line : block);
                    boolean wall = shell.get(x, z) == StoreyPlan.WALL && shell.get(x + out.stepX(), z + out.stepZ()) == StoreyPlan.OPEN_AIR;
                    if (wall && start < 0) {
                        start = block;
                    } else if (!wall && start >= 0) {
                        int length = block - start;
                        int runX = shell.minX() + (eastWest ? start : line);
                        int runZ = shell.minZ() + (eastWest ? line : start);
                        int stepX = eastWest ? 1 : 0;
                        int stepZ = eastWest ? 0 : 1;
                        runs.add(new WallRun(out, runX, runZ, length,
                                shell.get(runX - stepX, runZ - stepZ) == StoreyPlan.OPEN_AIR,
                                shell.get(runX + stepX * length, runZ + stepZ * length) == StoreyPlan.OPEN_AIR));
                        start = -1;
                    }
                }
            }
        }
        return runs;
    }

    WallRun movedOut(int blocks) {
        return new WallRun(out, startX + out.stepX() * blocks, startZ + out.stepZ() * blocks, length, firstCorner, lastCorner);
    }

    /** Blocks this run stands out over another it was moved from. */
    int beyond(WallRun from) {
        return (startX - from.startX) * out.stepX() + (startZ - from.startZ) * out.stepZ();
    }

    BlockFace along() {
        return out == BlockFace.NORTH || out == BlockFace.SOUTH ? BlockFace.EAST : BlockFace.SOUTH;
    }

    int x(int position) {
        return startX + along().stepX() * position;
    }

    int z(int position) {
        return startZ + along().stepZ() * position;
    }

    int outsideX(int position) {
        return x(position) + out.stepX();
    }

    int outsideZ(int position) {
        return z(position) + out.stepZ();
    }

    int insideX(int position) {
        return x(position) - out.stepX();
    }

    int insideZ(int position) {
        return z(position) - out.stepZ();
    }

    int first() {
        return firstCorner ? 1 : 0;
    }

    int last() {
        return length - (lastCorner ? 2 : 1);
    }

    /** Where posts stand between the corners, from the building's grid lines. */
    List<Integer> posts(BayLines lines) {
        List<Integer> posts = new ArrayList<>();
        for (int position = first() + 1; position < last(); position++) {
            if (along() == BlockFace.EAST ? lines.hasX(x(position)) : lines.hasZ(z(position))) {
                posts.add(position);
            }
        }
        return posts;
    }

    List<Bay> bays(BayLines lines) {
        List<Bay> bays = new ArrayList<>();
        int start = first();
        for (int post : posts(lines)) {
            bays.add(new Bay(start, post - start));
            start = post + 1;
        }
        if (start <= last()) {
            bays.add(new Bay(start, last() - start + 1));
        }
        return bays;
    }
}
