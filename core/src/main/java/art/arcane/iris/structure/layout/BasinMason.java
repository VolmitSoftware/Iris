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

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.iris.generation.procedural.built.FurnishedRoom;
import art.arcane.iris.generation.procedural.built.FurnitureSpot;
import art.arcane.iris.generation.procedural.built.RoomFurniture;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Builds the pools and pits in the rooms of a dungeon, with what leads over and into them. */
final class BasinMason {
    /** What goes to the bottom of a dry basin instead of beside it. */
    private static final Set<FurnitureSpot> LOW = EnumSet.of(FurnitureSpot.MIDDLE, FurnitureSpot.ROWS, FurnitureSpot.FLOOR);
    private static final int PIER_STEP = 5;
    private static final double MISSING_FENCE = 0.15D;
    private static final double DARK = 0.6D;
    private static final double LOW_LIGHTS = 0.3D;
    private static final long FENCE_SALT = 91L;
    private static final long LIGHT_SALT = 93L;

    private final DungeonMason mason;
    private final DungeonMaterials materials;
    private final double decay;
    private final double lit;

    BasinMason(DungeonMason mason) {
        this.mason = mason;
        this.materials = mason.materials;
        this.decay = mason.set.decay;
        this.lit = mason.set.layout.getLights() * (1 - DARK * decay);
    }

    /** Opens a column under the floor. */
    void hollow(DungeonRoom room, Basin basin, int x, int z) {
        for (int down = 0; down < basin.depth(x, z); down++) {
            if (basin.fluid() == null) {
                mason.open(x, room.floor() - down, z, !room.isRough());
            } else {
                mason.flood(x, room.floor() - down, z, !room.isRough());
            }
        }
    }

    void build(DungeonRoom room, DungeonFloor plan, Basin basin) {
        int floor = room.floor();
        boolean built = !room.isRough() && plan.shape() != DungeonRoomShape.CAVERN;
        plan.each((x, z) -> {
            if (built && basin.isRim(x, z)) {
                mason.inlay(x, floor, z, materials.border());
            }
            if (basin.isStep(x, z) && !plan.isPillar(x, z)) {
                int ring = basin.ring(x, z);
                mason.step(x, floor - ring + 1, z, (nearX, y, nearZ) -> basin.ring(nearX, nearZ) < ring);
            }
        });
        wayDown(floor, basin);
        plan.each((x, z) -> {
            if (basin.isDecked(x, z)) {
                deck(floor, plan, basin, x, z);
            }
        });
        plan.each((x, z) -> rail(floor, plan, basin, x, z));
        if (basin.fluid() == null) {
            lowLights(floor, plan, basin);
            return;
        }
        BuildBlock fluid = DungeonMaterials.fluid(basin.fluid());
        plan.each((x, z) -> {
            for (int down = 0; down < basin.depth(x, z); down++) {
                if (!mason.isBuilt(x, floor - down, z)) {
                    mason.put(x, floor - down, z, fluid);
                }
            }
        });
    }

    private void wayDown(int floor, Basin basin) {
        for (Basin.Stair stair : basin.stairs()) {
            mason.put(stair.x(), floor - stair.down(), stair.z(), materials.steps(stair.uphill()));
        }
        Basin.Stair ladder = basin.ladder();
        if (ladder != null) {
            for (int down = 0; down < basin.depth(); down++) {
                mason.inlay(ladder.x() + ladder.uphill().stepX(), floor - down, ladder.z() + ladder.uphill().stepZ(), down == 0 ? materials.border() : materials.wall());
                mason.put(ladder.x(), floor - down, ladder.z(), DungeonMaterials.ladder(ladder.uphill().opposite()));
            }
        }
    }

    /** Boards, with a railing over a drop, and posts that go down to the bottom. */
    private void deck(int floor, DungeonFloor plan, Basin basin, int x, int z) {
        mason.put(x, floor, z, basin.isHot() ? materials.border() : materials.boards());
        boolean edge = false;
        for (BlockFace side : DungeonFloor.SIDES) {
            edge |= basin.isIn(x + side.stepX(), z + side.stepZ()) && !basin.isDecked(x + side.stepX(), z + side.stepZ());
        }
        if (basin.isDeckSide(x, z)) {
            fence(floor, basin, x, z, false);
        }
        boolean isPost = Math.floorMod(plan.offMiddleX(x), PIER_STEP) == 0 && Math.floorMod(plan.offMiddleZ(z), PIER_STEP) == 0;
        boolean alongX = basin.isDecked(x - 1, z) && basin.isDecked(x + 1, z);
        boolean pier = alongX ? Math.floorMod(plan.offMiddleX(x), PIER_STEP) == 0 : Math.floorMod(plan.offMiddleZ(z), PIER_STEP) == 0;
        if (edge && basin.ring(x, z) > 1 && !basin.isPlank(x, z) && basin.isDeep(x, z) && (pier || isPost)) {
            for (int down = 1; down < basin.depth(x, z); down++) {
                mason.put(x, floor - down, z, down == 1 && !basin.isHot() ? materials.beam(alongX ? BlockFace.EAST : BlockFace.SOUTH) : materials.pillar());
            }
        }
    }

    private void rail(int floor, DungeonFloor plan, Basin basin, int x, int z) {
        if (!basin.isRail(x, z) || plan.isPillar(x, z)) {
            return;
        }
        boolean post = false;
        for (BlockFace side : DungeonFloor.SIDES) {
            post |= basin.isGap(x + side.stepX(), z + side.stepZ());
        }
        fence(floor, basin, x, z, post);
    }

    private void fence(int floor, Basin basin, int x, int z, boolean post) {
        if (!post && mason.roll(x, floor, z, FENCE_SALT) < decay * MISSING_FENCE) {
            return;
        }
        mason.put(x, floor + 1, z, basin.isHot() ? materials.parapet() : materials.fence());
        if (post && mason.roll(x, floor, z, LIGHT_SALT) < lit) {
            mason.put(x, floor + 2, z, DungeonMaterials.light(false));
        }
    }

    /** Lamps in the corners at the bottom of a pit, so one sees how deep it is. */
    private void lowLights(int floor, DungeonFloor plan, Basin basin) {
        if (basin.isStepped()) {
            return;
        }
        plan.each((x, z) -> {
            int walls = 0;
            boolean narrow = false;
            for (int[] step : RoomGrid.AROUND) {
                int besideX = x + step[0];
                int besideZ = z + step[1];
                walls += Math.abs(step[0] + step[1]) == 1 && !basin.isIn(besideX, besideZ) ? 1 : 0;
                narrow |= basin.isIn(besideX, besideZ) && (!basin.isBed(besideX, besideZ) || plan.isPillar(besideX, besideZ) || plan.isTaken(besideX, besideZ));
            }
            int bed = floor - basin.depth();
            if (walls >= 2 && !narrow && basin.isBed(x, z) && !plan.isPillar(x, z) && !plan.isTaken(x, z) && !basin.isFoot(x, z) && mason.roll(x, bed, z, LIGHT_SALT) < lit * (plan.isRound() ? LOW_LIGHTS : 1)) {
                mason.put(x, bed + 1, z, DungeonMaterials.light(false));
            }
        });
    }

    /** Keeps furniture off the railings, the bridges and the ways onto them. */
    void keepClear(DungeonFloor plan, Basin basin, FurnishedRoom furnished) {
        plan.each((x, z) -> {
            if (basin.isRail(x, z)) {
                furnished.take(x, z);
            } else if (basin.isCrossing(x, z) || basin.isGap(x, z)) {
                furnished.enterAt(x, z);
            }
        });
    }

    /** Puts what belongs into the middle of the room to the bottom of a dry basin, and takes it off the list. */
    void furnish(DungeonRoom room, DungeonFloor plan, Basin basin, List<RoomFurniture> furniture, RNG rng) {
        if (basin.fluid() != null) {
            return;
        }
        List<int[]> entries = new ArrayList<>();
        LayoutBounds inside = plan.inside();
        int bed = room.floor() - basin.depth();
        FurnishedRoom low = new FurnishedRoom(inside.minX(), inside.minZ(), inside.maxX(), inside.maxZ(), bed, room.floor() + plan.lowestTop() + 1);
        plan.each((x, z) -> {
            if (basin.isBed(x, z)) {
                low.floor(x, z);
                if (basin.isFoot(x, z)) {
                    entries.add(new int[]{x, z});
                }
            } else if (!basin.isStepped() && !basin.isIn(x, z)) {
                low.wall(x, z);
            }
        });
        if (entries.isEmpty()) {
            return;
        }
        low.enclose();
        entries.forEach(entry -> low.enterAt(entry[0], entry[1]));
        plan.each((x, z) -> {
            if (basin.isBed(x, z) && (plan.isTaken(x, z) || plan.isPillar(x, z) || mason.isBuilt(x, bed + 1, z))) {
                low.take(x, z);
            }
        });
        low.furnish(mason.site(), furniture.stream().filter(piece -> LOW.contains(piece.at())).toList(), room.zone(), rng);
        furniture.removeIf(piece -> LOW.contains(piece.at()));
    }
}
