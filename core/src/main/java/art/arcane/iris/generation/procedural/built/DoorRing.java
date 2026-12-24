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

/** Draws a round or pointed doorway: a ring of stairs in the wall, wider and higher than the door, filled up with the wood of the door. */
final class DoorRing {
    private static final int ROUND_HEIGHT = 3;
    private static final int POINTED_HEIGHT = 4;
    private static final int LEAF_HEIGHT = 2;

    private final BuildingStyle style;
    private final BuildingPlan plan;
    private final Mason mason;
    private final CurvedWalls.Free free;

    DoorRing(BuildingStyle style, BuildingPlan plan, Mason mason, CurvedWalls.Free free) {
        this.style = style;
        this.plan = plan;
        this.mason = mason;
        this.free = free;
    }

    /** Whether the door asks for a ring and there is wall for it on both sides. */
    static boolean fits(BuildingDoor door, WallOpening opening) {
        return door.isRinged() && opening.start() - 1 >= opening.run().first() && opening.end() + 1 <= opening.run().last();
    }

    /** Rows of wall the ring takes. Walls that move stand still for three. */
    static int heightIn(BuildingDoor door, BuildingSizes sizes) {
        return door.shape() == OpeningShape.ROUND || !sizes.curve().isStraight() ? ROUND_HEIGHT : Math.min(POINTED_HEIGHT, sizes.storeyHeight() - 1);
    }

    void draw(WallOpening door, StoreyPlan storey) {
        WallRun run = door.run();
        BlockFace along = run.along();
        OpeningShape shape = style.door().shape();
        int width = door.width() + 2;
        int height = heightIn(style.door(), plan.sizes());
        List<int[]> stones = style.door().surround() ? stones(shape, width, height) : List.of();
        boolean standOut = !stones.isEmpty() && stones.stream().allMatch(stone -> free.at(run.outsideX(door.start() - 1 + stone[0]), door.bottom() + stone[1], run.outsideZ(door.start() - 1 + stone[0])));
        BuildRole frame = stones.isEmpty() ? FacadeDrawing.doorFrame(style) : BuildRole.FOUNDATION;
        for (int across = -1; across <= width; across++) {
            int position = door.start() - 1 + across;
            BlockFace side = 2 * across < width - 1 ? along.opposite() : along;
            for (int up = 0; up <= height; up++) {
                int y = door.bottom() + up;
                boolean leaf = across > 0 && across < width - 1 && up < LEAF_HEIGHT;
                if (leaf || position < 0 || position >= run.length() || y >= storey.ceilingY()) {
                    continue;
                }
                if (!shape.covers(across, up, width, height)) {
                    if (isBeside(shape, across, up, width, height)) {
                        mason.beam(run.x(position), y, run.z(position), frame, up < height ? BlockFace.UP : along);
                    }
                } else if (shape.cell(across, up, width, height) != OpeningShape.Cell.OPEN) {
                    mason.arch(run.x(position), y, run.z(position), frame, shape.cell(across, up, width, height), side);
                } else if (style.door().open()) {
                    mason.air(run.x(position), y, run.z(position));
                } else {
                    mason.full(run.x(position), y, run.z(position), BuildRole.DOOR);
                }
            }
        }
        for (int[] stone : standOut ? stones : List.<int[]>of()) {
            int position = door.start() - 1 + stone[0];
            int x = run.outsideX(position);
            int z = run.outsideZ(position);
            if (isBeside(shape, stone[0], stone[1], width, height)) {
                mason.full(x, door.bottom() + stone[1], z, BuildRole.FOUNDATION);
            } else {
                mason.stairs(x, door.bottom() + stone[1], z, BuildRole.FOUNDATION, 2 * stone[0] < width - 1 ? along : along.opposite());
            }
        }
    }

    /** The blocks along the edge of the ring and its two upper corners, counted from its lower left block. */
    private static List<int[]> stones(OpeningShape shape, int width, int height) {
        List<int[]> stones = new ArrayList<>();
        for (int across = -1; across <= width; across++) {
            for (int up = 0; up <= height; up++) {
                if (!shape.covers(across, up, width, height) && (isBeside(shape, across, up, width, height) || up == height && (across < 0 || across == width))) {
                    stones.add(new int[]{across, up});
                }
            }
        }
        return stones;
    }

    private static boolean isBeside(OpeningShape shape, int across, int up, int width, int height) {
        return shape.covers(across - 1, up, width, height) || shape.covers(across + 1, up, width, height) || shape.covers(across, up - 1, width, height) || shape.covers(across, up + 1, width, height);
    }
}
