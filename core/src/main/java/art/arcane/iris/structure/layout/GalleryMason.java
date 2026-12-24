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
import art.arcane.iris.generation.procedural.built.FurnishedRoom;
import art.arcane.iris.generation.procedural.built.FurnitureSpot;
import art.arcane.iris.generation.procedural.built.RoomFurniture;
import art.arcane.volmlib.util.math.RNG;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Builds the galleries in the rooms of a dungeon, with their posts, railings and stairs. */
final class GalleryMason {
    /** What stands along the walls of the room stands along those over the walk too, where there is space. */
    private static final Set<FurnitureSpot> ALONG_WALLS = EnumSet.of(FurnitureSpot.WALL, FurnitureSpot.HIGH_ON_WALL);
    private static final double MISSING_FENCE = 0.12D;
    private static final double DARK = 0.6D;
    private static final int LIGHT_STEP = 6;
    private static final long FENCE_SALT = 111L;
    private static final long LIGHT_SALT = 113L;

    private final DungeonMason mason;
    private final DungeonMaterials materials;
    private final double decay;
    private final double lit;

    GalleryMason(DungeonMason mason) {
        this.mason = mason;
        this.materials = mason.materials;
        this.decay = mason.set.decay;
        this.lit = mason.set.layout.getLights() * (1 - DARK * decay);
    }

    void build(DungeonRoom room, DungeonFloor plan, Gallery gallery) {
        int floor = room.floor();
        int deck = floor + gallery.up();
        plan.each((x, z) -> {
            if (gallery.isPost(x, z) && !plan.isPillar(x, z)) {
                post(x, floor, z, gallery.up());
            }
            if (gallery.isDeck(x, z) && !mason.isBuilt(x, deck, z)) {
                mason.put(x, deck, z, gallery.isRim(x, z) ? materials.beam(alongRim(plan, gallery, x, z)) : materials.boards());
            }
            int step = gallery.step(x, z);
            if (step > 0) {
                for (int up = 1; up < Math.min(step, gallery.up()); up++) {
                    mason.put(x, floor + up, z, materials.wall());
                }
                mason.put(x, floor + Math.min(step, gallery.up()), z, step > gallery.up() ? materials.border() : materials.steps(gallery.flight().uphill()));
            }
        });
        if (gallery.ladder() != null) {
            Gallery.Flight ladder = gallery.ladder();
            for (int up = 1; up <= gallery.up(); up++) {
                mason.put(ladder.x(), floor + up, ladder.z(), DungeonMaterials.ladder(ladder.wall().opposite()));
            }
        }
        plan.each((x, z) -> {
            if (gallery.isRim(x, z) && !gallery.isGap(x, z) && !mason.isBuilt(x, deck + 1, z)) {
                railing(gallery, x, deck, z);
            }
            if (gallery.isDeck(x, z) && !gallery.isRim(x, z) && isLit(plan, x, z) && !plan.isWay(x, z) && !mason.isBuilt(x, deck - 1, z) && mason.roll(x, deck - 1, z, LIGHT_SALT) < lit) {
                mason.put(x, deck - 1, z, DungeonMaterials.light(true));
            }
        });
    }

    private void post(int x, int floor, int z, int up) {
        for (int y = 1; y < up; y++) {
            mason.put(x, floor + y, z, y == 1 ? materials.trim() : materials.pillar());
        }
    }

    private void railing(Gallery gallery, int x, int deck, int z) {
        boolean post = false;
        for (BlockFace side : DungeonFloor.SIDES) {
            post |= gallery.isGap(x + side.stepX(), z + side.stepZ());
        }
        if (!post && mason.roll(x, deck, z, FENCE_SALT) < decay * MISSING_FENCE) {
            return;
        }
        mason.put(x, deck + 1, z, materials.fence());
        if (post && mason.roll(x, deck, z, LIGHT_SALT) < lit) {
            mason.put(x, deck + 2, z, DungeonMaterials.light(false));
        }
    }

    /** The side the rim runs to. */
    private static BlockFace alongRim(DungeonFloor plan, Gallery gallery, int x, int z) {
        for (BlockFace side : DungeonFloor.SIDES) {
            if (plan.isOpen(x + side.stepX(), z + side.stepZ()) && !gallery.isDeck(x + side.stepX(), z + side.stepZ())) {
                return side.turned(1);
            }
        }
        return BlockFace.EAST;
    }

    private static boolean isLit(DungeonFloor plan, int x, int z) {
        BlockFace wall = plan.wall(x, z);
        return wall != null && plan.walls(x, z) == 1 && Math.abs(wall.stepX() == 0 ? plan.offMiddleX(x) : plan.offMiddleZ(z)) % LIGHT_STEP == LIGHT_STEP / 2;
    }

    /** Takes what the way up and the posts need from the floor under it. */
    void keepClear(DungeonFloor plan, Gallery gallery, FurnishedRoom furnished) {
        plan.each((x, z) -> {
            if (!gallery.isFree(x, z) && !gallery.isFoot(x, z)) {
                furnished.take(x, z);
            }
        });
        furnished.enterAt(gallery.foot()[0], gallery.foot()[1]);
    }

    /** Stands furniture along the walls over the walk. */
    void furnish(DungeonRoom room, DungeonFloor plan, Gallery gallery, List<RoomFurniture> furniture, RNG rng) {
        LayoutBounds inside = plan.inside();
        FurnishedRoom walk = new FurnishedRoom(inside.minX(), inside.minZ(), inside.maxX(), inside.maxZ(), room.floor() + gallery.up(), room.floor() + plan.lowestTop() + 1);
        for (int x = inside.minX() - 1; x <= inside.maxX() + 1; x++) {
            for (int z = inside.minZ() - 1; z <= inside.maxZ() + 1; z++) {
                if (gallery.isDeck(x, z)) {
                    walk.floor(x, z);
                } else if (!plan.isOpen(x, z)) {
                    walk.wall(x, z);
                }
            }
        }
        walk.enclose();
        plan.each((x, z) -> {
            if (gallery.isGap(x, z)) {
                walk.enterAt(x, z);
            }
        });
        plan.each((x, z) -> {
            if (gallery.isRim(x, z) && !gallery.isGap(x, z)) {
                walk.take(x, z);
            }
        });
        walk.furnish(mason.site(), furniture.stream().filter(piece -> ALONG_WALLS.contains(piece.at())).toList(), room.zone(), rng);
    }
}
