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

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.built.FurnishedRoom;
import art.arcane.iris.generation.procedural.built.FurnitureSpot;
import art.arcane.iris.generation.procedural.built.RoomFurniture;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

/** Builds the rooms of a dungeon. */
final class RoomMason {
    private static final int VAULTED_WIDTH = 7;
    private static final int VAULTED_HEIGHT = 6;
    private static final int PILASTER_STEP = 4;
    private static final int LIGHT_SPACING = 7;
    private static final int CAPITAL_HEIGHT = 5;
    private static final int ROUGHNESS = 3;
    private static final double ROUGH_WALL = 0.55D;
    private static final double ROUGH_CEILING = 0.62D;
    private static final double RUBBLE = 0.35D;
    private static final double BROKEN_PILLAR = 0.4D;
    private static final double COBWEBS = 0.6D;
    private static final double DARK = 0.6D;
    private static final double PATHS = 0.4D;
    private static final long SHAPE_SALT = 21L;
    private static final long RUBBLE_SALT = 23L;
    private static final long PILLAR_SALT = 25L;
    private static final long WEB_SALT = 27L;
    private static final long LIGHT_SALT = 29L;
    private static final long PATH_SALT = 31L;

    private final DungeonMason mason;
    private final DungeonMaterials materials;
    private final double decay;

    RoomMason(DungeonMason mason) {
        this.mason = mason;
        this.materials = mason.materials;
        this.decay = mason.set.decay;
    }

    /** @param placed the objects of the pack that already stand, rooms among them */
    void hollow(DungeonRoom room, List<PlacedStructurePiece> placed) {
        if (!room.isBuilt()) {
            hollowObject(room, placed);
            return;
        }
        DungeonFloor plan = room.plan(mason.set.spread);
        LayoutBounds inside = plan.inside();
        for (int x = inside.minX(); x <= inside.maxX(); x++) {
            for (int z = inside.minZ(); z <= inside.maxZ(); z++) {
                if (plan.isOpen(x, z)) {
                    column(x, z, room.floor(), room.height(), !room.isRough());
                }
            }
        }
        if (room.isRough()) {
            roughen(room, plan);
        }
        room.doors().forEach((side, link) -> {
            LayoutBounds row = doorway(room, side, link.spread(), 1);
            for (int x = row.minX(); x <= row.maxX(); x++) {
                for (int z = row.minZ(); z <= row.maxZ(); z++) {
                    column(x, z, room.floor(), doorHeight(room, link), !room.isRough());
                }
            }
        });
    }

    private void column(int x, int z, int floor, int height, boolean walled) {
        for (int y = floor + 1; y <= floor + height; y++) {
            mason.open(x, y, z, walled);
        }
    }

    /** The columns of a door, counted from the last of the corridor (0) into the room. */
    static LayoutBounds doorway(DungeonRoom room, BlockFace side, Spread spread, int row) {
        return spread.across(room.doorX(side, spread) - row * side.stepX(), room.doorZ(side, spread) - row * side.stepZ(), side);
    }

    static int doorHeight(DungeonRoom room, DungeonLink link) {
        return Math.min(link.height(), room.height());
    }

    private void roughen(DungeonRoom room, DungeonFloor plan) {
        LayoutBounds walls = room.walls();
        for (int x = walls.minX(); x <= walls.maxX(); x++) {
            for (int z = walls.minZ(); z <= walls.maxZ(); z++) {
                if (plan.isOpen(x, z)) {
                    if (mason.patches(x, room.floor() + room.height(), z, ROUGHNESS, SHAPE_SALT) > ROUGH_CEILING) {
                        mason.open(x, room.floor() + room.height() + 1, z, false);
                    }
                } else if (plan.walls(x, z) < DungeonFloor.SIDES.length) {
                    for (int y = room.floor() + 1; y <= room.floor() + room.height(); y++) {
                        if (mason.patches(x, y, z, ROUGHNESS, SHAPE_SALT) > ROUGH_WALL) {
                            mason.open(x, y, z, false);
                        }
                    }
                }
            }
        }
    }

    /** Empties an object that was saved without its air, and breaks through its walls where corridors arrive. */
    private void hollowObject(DungeonRoom room, List<PlacedStructurePiece> placed) {
        LayoutBox box = room.box();
        PlacedStructurePiece piece = null;
        for (PlacedStructurePiece candidate : placed) {
            if (room.walls().contains(candidate.getMinX(), candidate.getMinZ()) && room.walls().contains(candidate.getMaxX(), candidate.getMaxZ())
                    && candidate.getMaxY() >= box.minY() && candidate.getMinY() <= box.maxY()) {
                piece = candidate;
            }
        }
        if (piece == null) {
            LayoutBounds inside = room.walls().grown(-1);
            for (int x = inside.minX(); x <= inside.maxX(); x++) {
                for (int z = inside.minZ(); z <= inside.maxZ(); z++) {
                    column(x, z, room.floor(), Math.max(3, room.height() - 2), true);
                }
            }
        } else {
            for (Map.Entry<IrisBlockVector, NativeBlockState> block : piece.getObject().getBlocks()) {
                IrisBlockVector turned = piece.getRotation().rotate(block.getKey().clone());
                if (!block.getValue().isAir()) {
                    mason.keep(piece.getX() + turned.getBlockX(), piece.getY() + turned.getBlockY(), piece.getZ() + turned.getBlockZ());
                }
            }
            flood(room, box);
        }
        room.doors().forEach((side, link) -> breakThrough(room, side, link));
    }

    private void flood(DungeonRoom room, LayoutBox box) {
        LayoutBounds walls = room.walls();
        Deque<int[]> next = new ArrayDeque<>();
        next.add(new int[]{(walls.minX() + walls.maxX()) / 2, room.floor() + 2, (walls.minZ() + walls.maxZ()) / 2});
        room.doors().forEach((side, link) -> next.add(behindDoor(room, side, link)));
        while (!next.isEmpty()) {
            int[] cell = next.poll();
            if (cell[1] <= room.floor() || cell[1] > box.maxY() || !walls.contains(cell[0], cell[2])
                    || mason.isKept(cell[0], cell[1], cell[2]) || mason.isOpen(cell[0], cell[1], cell[2])) {
                continue;
            }
            mason.open(cell[0], cell[1], cell[2], false);
            for (int[] step : Excavation.AROUND) {
                next.add(new int[]{cell[0] + step[0], cell[1] + step[1], cell[2] + step[2]});
            }
        }
    }

    /** The first cell a door leads to that the object leaves free. */
    private int[] behindDoor(DungeonRoom room, BlockFace side, DungeonLink link) {
        int[] cell = {room.doorX(side, link.spread()), room.floor() + 2, room.doorZ(side, link.spread())};
        for (int row = 1; row <= deepest(room, side); row++) {
            cell[0] -= side.stepX();
            cell[2] -= side.stepZ();
            if (!mason.isKept(cell[0], cell[1], cell[2])) {
                break;
            }
        }
        return cell;
    }

    private static int deepest(DungeonRoom room, BlockFace side) {
        return (side.stepX() == 0 ? room.walls().depth() : room.walls().width()) / 2;
    }

    private void breakThrough(DungeonRoom room, BlockFace side, DungeonLink link) {
        int deepest = deepest(room, side);
        for (int row = 1; row <= deepest; row++) {
            int x = room.doorX(side, link.spread()) - row * side.stepX();
            int z = room.doorZ(side, link.spread()) - row * side.stepZ();
            if (mason.isOpen(x, room.floor() + 1, z) && mason.isOpen(x, room.floor() + 2, z)) {
                return;
            }
            LayoutBounds columns = doorway(room, side, link.spread(), row);
            for (int rowX = columns.minX(); rowX <= columns.maxX(); rowX++) {
                for (int rowZ = columns.minZ(); rowZ <= columns.maxZ(); rowZ++) {
                    column(rowX, rowZ, room.floor(), Math.min(3, link.height()), false);
                }
            }
        }
    }

    void finish(DungeonRoom room, RNG rng) {
        if (!room.isBuilt()) {
            return;
        }
        DungeonFloor plan = room.plan(mason.set.spread);
        FurnishedRoom furnished = furnished(room, plan);
        if (room.isRough()) {
            hew(room, plan, furnished);
        } else {
            pave(room, plan);
            pilasters(room, plan);
            vault(room, plan);
            pillars(room, plan, furnished);
            room.doors().forEach((side, link) -> frame(room, side, link));
            lights(room, plan);
        }
        furnish(room, plan, furnished, rng);
        wear(room, plan, furnished);
    }

    /** The part of the floor people walk in on, with everything that stands on it so far. */
    private FurnishedRoom furnished(DungeonRoom room, DungeonFloor plan) {
        FurnishedRoom furnished = enclosed(plan, room.floor(), room.floor() + room.height() + 1, false);
        room.ways().forEach((side, spread) -> {
            LayoutBounds row = doorway(room, side, spread, 2);
            for (int x = row.minX(); x <= row.maxX(); x++) {
                for (int z = row.minZ(); z <= row.maxZ(); z++) {
                    furnished.enterAt(x, z);
                }
            }
        });
        forEach(plan, (x, z) -> {
            if (!plan.isRaised(x, z) && (plan.isTaken(x, z) || plan.isPillar(x, z))) {
                furnished.take(x, z);
            }
        });
        return furnished;
    }

    /** @param raised whether it is the platform of the room instead of the floor before it */
    private static FurnishedRoom enclosed(DungeonFloor plan, int floor, int ceiling, boolean raised) {
        LayoutBounds inside = plan.inside();
        FurnishedRoom furnished = new FurnishedRoom(inside.minX(), inside.minZ(), inside.maxX(), inside.maxZ(), floor, ceiling);
        for (int x = inside.minX() - 1; x <= inside.maxX() + 1; x++) {
            for (int z = inside.minZ() - 1; z <= inside.maxZ() + 1; z++) {
                if (!plan.isOpen(x, z)) {
                    furnished.wall(x, z);
                } else if (plan.isRaised(x, z) == raised && !plan.isStep(x, z)) {
                    furnished.floor(x, z);
                }
            }
        }
        furnished.enclose();
        return furnished;
    }

    private void furnish(DungeonRoom room, DungeonFloor plan, FurnishedRoom furnished, RNG rng) {
        List<RoomFurniture> furniture = new ArrayList<>(room.design().getFurniture());
        furniture.addAll(mason.furniture(room.isEnd() ? DungeonArea.END : DungeonArea.ROOMS, room.zone()));
        if (plan.hasPlatform()) {
            FurnishedRoom platform = enclosed(plan, room.floor() + 1, room.floor() + room.height() + 1, true);
            forEach(plan, (x, z) -> {
                if (plan.isRaised(x, z) && plan.isStep(x - room.ahead().stepX(), z - room.ahead().stepZ()) && plan.isWay(x - room.ahead().stepX(), z - room.ahead().stepZ())) {
                    platform.enterAt(x, z);
                }
            });
            forEach(plan, (x, z) -> {
                if (plan.isRaised(x, z) && (plan.isTaken(x, z) || mason.isBuilt(x, room.floor() + 2, z))) {
                    platform.take(x, z);
                }
            });
            platform.furnish(mason.site(), furniture.stream().filter(piece -> piece.at() == FurnitureSpot.FAR_WALL).toList(), room.zone(), rng);
            furniture.removeIf(piece -> piece.at() == FurnitureSpot.FAR_WALL);
        }
        furnished.furnish(mason.site(), furniture, room.zone(), rng);
    }

    private void pave(DungeonRoom room, DungeonFloor plan) {
        forEach(plan, (x, z) -> {
            boolean edge = plan.walls(x, z) > 0;
            if (edge && !plan.isWay(x, z) || plan.isPattern(x, z)) {
                mason.inlay(x, room.floor(), z, materials.border());
            }
            if (plan.isStep(x, z)) {
                mason.put(x, room.floor() + 1, z, materials.steps(room.ahead()));
            } else if (plan.isRaised(x, z)) {
                boolean rim = edge || plan.isStep(x - room.ahead().stepX(), z - room.ahead().stepZ());
                mason.put(x, room.floor() + 1, z, rim ? materials.border() : materials.floor());
                if (plan.walls(x, z) == 1 && plan.isStep(x - room.ahead().stepX(), z - room.ahead().stepZ()) && !plan.isTaken(x, z) && mason.set.layout.getLights() > 0) {
                    mason.put(x, room.floor() + 2, z, DungeonMaterials.light(false));
                }
            }
        });
    }

    /** Flat pillars in the walls, set out from the middle of each. */
    private void pilasters(DungeonRoom room, DungeonFloor plan) {
        if (room.design().getShape() != DungeonRoomShape.RECTANGLE && room.design().getShape() != DungeonRoomShape.HALL) {
            return;
        }
        forEach(plan, (x, z) -> {
            for (BlockFace side : DungeonFloor.SIDES) {
                int wallX = x + side.stepX();
                int wallZ = z + side.stepZ();
                int middle = side.stepX() == 0 ? plan.inside().minX() + plan.inside().maxX() : plan.inside().minZ() + plan.inside().maxZ();
                int offset = Math.abs(2 * (side.stepX() == 0 ? x : z) - middle) / 2;
                if (!plan.isOpen(wallX, wallZ) && offset > 0 && offset % PILASTER_STEP == 0) {
                    for (int y = room.floor() + 1; y <= room.floor() + room.height(); y++) {
                        mason.inlay(wallX, y, wallZ, materials.pillar());
                    }
                }
            }
        });
    }

    private void vault(DungeonRoom room, DungeonFloor plan) {
        int top = room.floor() + room.height();
        boolean high = Math.min(plan.inside().width(), plan.inside().depth()) >= VAULTED_WIDTH && room.height() >= VAULTED_HEIGHT;
        DungeonMason.Solid wall = (x, y, z) -> !mason.isOpen(x, y, z);
        if (high) {
            forEach(plan, (x, z) -> {
                if (isEdge(plan, x, z)) {
                    mason.put(x, top, z, materials.ceiling());
                    mason.cornice(x, top - 1, z, wall);
                }
            });
            forEach(plan, (x, z) -> {
                if (!isEdge(plan, x, z)) {
                    mason.cornice(x, top, z, (nearX, y, nearZ) -> !plan.isOpen(nearX, nearZ) || isEdge(plan, nearX, nearZ));
                }
            });
        } else {
            forEach(plan, (x, z) -> mason.cornice(x, top, z, wall));
        }
    }

    private static boolean isEdge(DungeonFloor plan, int x, int z) {
        for (int nearX = -1; nearX <= 1; nearX++) {
            for (int nearZ = -1; nearZ <= 1; nearZ++) {
                if (!plan.isOpen(x + nearX, z + nearZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void pillars(DungeonRoom room, DungeonFloor plan, FurnishedRoom furnished) {
        int top = room.floor() + room.height();
        forEach(plan, (x, z) -> {
            if (!plan.isPillar(x, z)) {
                return;
            }
            double wear = mason.roll(x, 0, z, PILLAR_SALT);
            boolean broken = wear < decay * BROKEN_PILLAR;
            int height = broken ? 1 + (int) (wear / (decay * BROKEN_PILLAR) * (room.height() - 2)) : room.height();
            for (int y = 1; y <= height; y++) {
                mason.put(x, room.floor() + y, z, y == 1 || y == room.height() ? materials.trim() : materials.pillar());
            }
            for (BlockFace side : DungeonFloor.SIDES) {
                int besideX = x + side.stepX();
                int besideZ = z + side.stepZ();
                if (!broken && room.height() >= CAPITAL_HEIGHT && !mason.isBuilt(besideX, top, besideZ)) {
                    mason.put(besideX, top, besideZ, materials.cornice(side.opposite(), "straight"));
                }
                double stone = mason.roll(besideX, 1, besideZ, PILLAR_SALT);
                if (broken && stone < 0.5D && !plan.isWay(besideX, besideZ) && furnished.claim(besideX, besideZ)) {
                    mason.put(besideX, room.floor() + 1, besideZ, materials.rubble(2 * stone, side));
                }
            }
        });
    }

    /** The arch or door where a corridor meets the wall. */
    private void frame(DungeonRoom room, BlockFace side, DungeonLink link) {
        LayoutBounds row = doorway(room, side, link.spread(), 1);
        int height = doorHeight(room, link);
        LayoutBounds jambs = side.stepX() == 0 ? new LayoutBounds(row.minX() - 1, row.minZ(), row.maxX() + 1, row.maxZ())
                : new LayoutBounds(row.minX(), row.minZ() - 1, row.maxX(), row.maxZ() + 1);
        for (int x = jambs.minX(); x <= jambs.maxX(); x++) {
            for (int z = jambs.minZ(); z <= jambs.maxZ(); z++) {
                for (int y = 1; y <= height + 1; y++) {
                    if (y <= room.height()) {
                        mason.inlay(x, room.floor() + y, z, materials.trim());
                    }
                }
            }
        }
        if (link.hasDoor(link.from() == room)) {
            door(room, side, link, row, height);
            return;
        }
        for (int x = row.minX(); x <= row.maxX(); x++) {
            for (int z = row.minZ(); z <= row.maxZ(); z++) {
                mason.cornice(x, room.floor() + height, z, (nearX, y, nearZ) -> !mason.isOpen(nearX, y, nearZ));
            }
        }
    }

    private void door(DungeonRoom room, BlockFace side, DungeonLink link, LayoutBounds row, int height) {
        int width = link.spread().width();
        int first = (width - 1) / 2;
        int index = 0;
        for (int x = row.minX(); x <= row.maxX(); x++) {
            for (int z = row.minZ(); z <= row.maxZ(); z++, index++) {
                boolean leaf = index == first || index == width / 2;
                BlockFace facing = side.opposite();
                boolean leftmost = (index == first) == (facing == BlockFace.NORTH || facing == BlockFace.EAST);
                for (int y = 1; y <= height; y++) {
                    mason.put(x, room.floor() + y, z, leaf && y <= 2 ? materials.door(facing, y == 2, width % 2 == 1 || leftmost) : materials.wall());
                }
            }
        }
    }

    private void lights(DungeonRoom room, DungeonFloor plan) {
        LayoutBounds inside = plan.inside();
        int across = Math.max(1, Math.round(inside.width() / (float) LIGHT_SPACING));
        int along = Math.max(1, Math.round(inside.depth() / (float) LIGHT_SPACING));
        double lit = mason.set.layout.getLights() * (1 - DARK * decay);
        for (int column = 0; column < across; column++) {
            for (int row = 0; row < along; row++) {
                int x = inside.minX() + (int) Math.floor((column + 0.5D) * inside.width() / across);
                int z = inside.minZ() + (int) Math.floor((row + 0.5D) * inside.depth() / along);
                int y = room.floor() + room.height();
                if (plan.isOpen(x, z) && !mason.isBuilt(x, y, z) && mason.roll(x, y, z, LIGHT_SALT) < lit) {
                    mason.put(x, y, z, DungeonMaterials.light(true));
                }
            }
        }
    }

    /** Timber frames across a room hewn out of the rock, and trodden ground. */
    private void hew(DungeonRoom room, DungeonFloor plan, FurnishedRoom furnished) {
        forEach(plan, (x, z) -> {
            if (plan.isWay(x, z) || mason.patches(x, 0, z, ROUGHNESS, PATH_SALT) < PATHS) {
                mason.inlay(x, room.floor(), z, materials.path());
            }
        });
        int supports = mason.set.layout.getCorridor().getSupports();
        if (supports <= 0) {
            return;
        }
        LayoutBounds inside = plan.inside();
        BlockFace ahead = room.ahead();
        BlockFace beam = ahead.turned(1);
        int length = ahead.stepX() == 0 ? inside.depth() : inside.width();
        int step = Math.max(3, supports);
        int frames = Math.max(1, (length - 1) / step);
        int first = (length - 1 - (frames - 1) * step) / 2;
        int top = room.floor() + room.height();
        forEach(plan, (x, z) -> {
            int row = plan.behindEntry(x, z) - first;
            if (row < 0 || row % step != 0 || row / step >= frames) {
                return;
            }
            boolean edge = !plan.isOpen(x + beam.stepX(), z + beam.stepZ()) || !plan.isOpen(x - beam.stepX(), z - beam.stepZ());
            mason.put(x, top, z, materials.beam(beam));
            if (edge && !plan.isWay(x, z) && furnished.claim(x, z)) {
                for (int y = room.floor() + 1; y < top; y++) {
                    mason.put(x, y, z, materials.post());
                }
            }
            if (!edge && plan.walls(x + beam.stepX(), z + beam.stepZ()) > 0 && mason.roll(x, top, z, LIGHT_SALT) < mason.set.layout.getLights() * (1 - DARK * decay)) {
                mason.put(x, top - 1, z, DungeonMaterials.light(true));
            }
        });
    }

    private void wear(DungeonRoom room, DungeonFloor plan, FurnishedRoom furnished) {
        if (decay <= 0) {
            return;
        }
        forEach(plan, (x, z) -> {
            int walls = plan.walls(x, z);
            int floor = room.floor();
            if (walls == 0 || plan.isWay(x, z) || plan.isRaised(x, z)) {
                return;
            }
            double stone = mason.roll(x, floor, z, RUBBLE_SALT) / (decay * RUBBLE * walls);
            if (stone < 1 && !mason.isBuilt(x, floor + 1, z) && furnished.claim(x, z)) {
                mason.put(x, floor + 1, z, materials.rubble(stone, plan.wall(x, z)));
            }
            int high = floor + room.height() - (room.isRough() ? 0 : 1);
            if (walls >= 2 && !mason.isBuilt(x, high, z) && mason.roll(x, high, z, WEB_SALT) < decay * COBWEBS) {
                mason.put(x, high, z, DungeonMaterials.cobweb());
            }
        });
    }

    private static void forEach(DungeonFloor plan, Column visitor) {
        LayoutBounds inside = plan.inside();
        for (int x = inside.minX(); x <= inside.maxX(); x++) {
            for (int z = inside.minZ(); z <= inside.maxZ(); z++) {
                if (plan.isOpen(x, z)) {
                    visitor.at(x, z);
                }
            }
        }
    }

    private interface Column {
        void at(int x, int z);
    }
}
