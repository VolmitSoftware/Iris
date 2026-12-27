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
import art.arcane.iris.structure.object.ObjectDetails;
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
    private static final int PILASTER_STEP = 4;
    private static final int CAPITAL_HEIGHT = 5;
    private static final int ROUGHNESS = 3;
    private static final double ROUGH_WALL = 0.55D;
    private static final double ROUGH_CEILING = 0.62D;
    private static final double RUBBLE = 0.35D;
    private static final double BROKEN_PILLAR = 0.4D;
    private static final double LOOSE = 0.45D;
    private static final int LOOSE_HEIGHT = 3;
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
    private final CeilingMason ceilings;
    private final BasinMason basins;
    private final GalleryMason galleries;
    private final PieceMason pieces;
    private final double decay;

    RoomMason(DungeonMason mason) {
        this.mason = mason;
        this.materials = mason.materials;
        this.ceilings = new CeilingMason(mason);
        this.basins = new BasinMason(mason);
        this.galleries = new GalleryMason(mason);
        this.pieces = new PieceMason(mason, materials.wall());
        this.decay = mason.set.decay;
    }

    /** @param placed the objects of the pack that already stand, rooms among them */
    void hollow(DungeonRoom room, List<PlacedStructurePiece> placed) {
        if (room.fitted() != null) {
            hollow(room.fitted(), placed);
            return;
        }
        if (!room.isBuilt()) {
            hollowObject(room, placed);
            return;
        }
        DungeonFloor plan = room.plan(mason.set);
        LayoutBounds inside = plan.inside();
        for (int x = inside.minX(); x <= inside.maxX(); x++) {
            for (int z = inside.minZ(); z <= inside.maxZ(); z++) {
                if (plan.isOpen(x, z)) {
                    int ground = plan.ground(x, z) / 2;
                    column(x, z, room.floor() + ground, plan.top(x, z) - ground, !room.isRough());
                    if (plan.isInBasin(x, z)) {
                        basins.hollow(room, plan.basin(), x, z);
                    }
                }
            }
        }
        if (room.isRough() && plan.shape() != DungeonRoomShape.CAVERN) {
            roughen(room, plan);
        }
        if (room.isSecret()) {
            return;
        }
        room.doors().forEach((door, link) -> {
            LayoutBounds row = doorway(room, door.side(), link.spread(room), 1);
            for (int x = row.minX(); x <= row.maxX(); x++) {
                for (int z = row.minZ(); z <= row.maxZ(); z++) {
                    column(x, z, room.floor(), doorHeight(room, link), !room.isRough());
                }
            }
        });
    }

    void hollow(FittedPiece piece, List<PlacedStructurePiece> placed) {
        pieces.hollow(piece, PieceMason.placed(piece, placed), PieceMason.NO_SKY, false);
    }

    void close(FittedPiece cap, List<PlacedStructurePiece> placed) {
        pieces.close(cap, PieceMason.placed(cap, placed), PieceMason.NO_SKY);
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
        return Math.min(link.height(room), room.height());
    }

    private void roughen(DungeonRoom room, DungeonFloor plan) {
        LayoutBounds walls = room.walls();
        for (int x = walls.minX(); x <= walls.maxX(); x++) {
            for (int z = walls.minZ(); z <= walls.maxZ(); z++) {
                if (plan.isOpen(x, z)) {
                    if (room.design().getCeiling() == null && mason.patches(x, room.floor() + room.height(), z, ROUGHNESS, SHAPE_SALT) > ROUGH_CEILING) {
                        mason.open(x, room.floor() + room.height() + 1, z, false);
                    }
                } else if (plan.walls(x, z) < DungeonFloor.SIDES.length && !isWalledUp(room, x, z) && !(plan.shape() == DungeonRoomShape.LABYRINTH && plan.inside().contains(x, z))) {
                    for (int y = room.floor() + 1; y <= room.floor() + room.height(); y++) {
                        if (mason.patches(x, y, z, ROUGHNESS, SHAPE_SALT) > ROUGH_WALL) {
                            mason.open(x, y, z, false);
                        }
                    }
                }
            }
        }
    }

    /** Whether the column belongs to the door of a secret room or lies right beside it. */
    private static boolean isWalledUp(DungeonRoom room, int x, int z) {
        return room.isSecret() && room.doors().entrySet().stream().anyMatch(door -> doorway(room, door.getKey().side(), door.getValue().spread(room), 1).grown(1).contains(x, z));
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
            pieces.openEnclosed(box, PieceMason.NO_SKY);
            openPits(room, piece);
        }
        room.doors().forEach((door, link) -> breakThrough(room, door.side(), link));
    }

    /** What the object emptied at its floor and under it stays open, so a pit or a pool of its own gets no floor over it. */
    private void openPits(DungeonRoom room, PlacedStructurePiece piece) {
        ObjectDetails details = piece.getObject().getDetails();
        if (details == null) {
            return;
        }
        for (IrisBlockVector cell : details.cleared()) {
            IrisBlockVector turned = piece.getRotation().rotate(cell.clone());
            int x = piece.getX() + turned.getBlockX();
            int y = piece.getY() + turned.getBlockY();
            int z = piece.getZ() + turned.getBlockZ();
            if (y <= room.floor() && !mason.isKept(x, y, z)) {
                mason.open(x, y, z, false);
            }
        }
    }

    private void flood(DungeonRoom room, LayoutBox box) {
        LayoutBounds walls = room.walls();
        Deque<int[]> next = new ArrayDeque<>();
        next.add(new int[]{(walls.minX() + walls.maxX()) / 2, room.floor() + 2, (walls.minZ() + walls.maxZ()) / 2});
        room.doors().forEach((door, link) -> next.add(behindDoor(room, door.side(), link)));
        while (!next.isEmpty()) {
            int[] cell = next.poll();
            boolean under = cell[1] <= room.floor() && !isOverObject(cell, box.minY());
            if (under || cell[1] > box.maxY() || !walls.contains(cell[0], cell[2])
                    || mason.isKept(cell[0], cell[1], cell[2]) || mason.isOpen(cell[0], cell[1], cell[2])) {
                continue;
            }
            mason.open(cell[0], cell[1], cell[2], false);
            for (int[] step : Excavation.AROUND) {
                next.add(new int[]{cell[0] + step[0], cell[1] + step[1], cell[2] + step[2]});
            }
        }
    }

    /** Whether the object goes on further down, so the cell is part of a pit it has. */
    private boolean isOverObject(int[] cell, int lowest) {
        for (int y = cell[1] - 1; y >= lowest; y--) {
            if (mason.isKept(cell[0], y, cell[2])) {
                return true;
            }
        }
        return false;
    }

    /** The first cell a door leads to that the object leaves free. */
    private int[] behindDoor(DungeonRoom room, BlockFace side, DungeonLink link) {
        int[] cell = {room.doorX(side, link.spread(room)), room.floor() + 2, room.doorZ(side, link.spread(room))};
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
            int x = room.doorX(side, link.spread(room)) - row * side.stepX();
            int z = room.doorZ(side, link.spread(room)) - row * side.stepZ();
            if (mason.isOpen(x, room.floor() + 1, z) && mason.isOpen(x, room.floor() + 2, z)) {
                return;
            }
            LayoutBounds columns = doorway(room, side, link.spread(room), row);
            for (int rowX = columns.minX(); rowX <= columns.maxX(); rowX++) {
                for (int rowZ = columns.minZ(); rowZ <= columns.maxZ(); rowZ++) {
                    column(rowX, rowZ, room.floor(), Math.min(3, link.height(room)), false);
                }
            }
        }
    }

    void finish(DungeonRoom room, RNG rng) {
        if (!room.isBuilt()) {
            return;
        }
        DungeonFloor plan = room.plan(mason.set);
        FurnishedRoom furnished = furnished(room, plan);
        if (room.isRough()) {
            hew(room, plan, furnished);
        } else {
            pave(room, plan);
            pilasters(room, plan);
        }
        innerWalls(room, plan);
        slopes(room, plan);
        raise(room, plan);
        ceilings.build(room, plan);
        pillars(room, plan, furnished);
        if (plan.basin() != null) {
            basins.build(room, plan, plan.basin());
        }
        if (plan.gallery() != null) {
            galleries.build(room, plan, plan.gallery());
        }
        if (room.isSecret()) {
            room.doors().forEach((door, link) -> wallUp(room, door.side(), link));
        } else if (!room.isRough()) {
            boolean grown = plan.shape() == DungeonRoomShape.CAVERN;
            room.doors().forEach((door, link) -> {
                if (!grown || !link.corridor().isBurrow() && !link.corridor().isTunnel()) {
                    frame(room, door.side(), link);
                }
            });
        }
        if (!room.isRough() || room.design().getCeiling() != null || plan.shape() == DungeonRoomShape.CAVERN) {
            ceilings.lights(room, plan);
        }
        furnish(room, plan, furnished, rng);
        wear(room, plan, furnished);
    }

    /** The part of the floor people walk in on, with everything that stands on it so far. */
    private FurnishedRoom furnished(DungeonRoom room, DungeonFloor plan) {
        FurnishedRoom furnished = shell(plan, plan.inside(), room.floor(), room.floor() + plan.lowestTop() + 1, false);
        furnished.enclose();
        enter(room, furnished);
        plan.each((x, z) -> {
            if (!plan.isRaised(x, z) && (plan.isTaken(x, z) || plan.isPillar(x, z))) {
                furnished.take(x, z);
            }
        });
        if (plan.basin() != null) {
            basins.keepClear(plan, plan.basin(), furnished);
        }
        if (plan.gallery() != null) {
            galleries.keepClear(plan, plan.gallery(), furnished);
        }
        return furnished;
    }

    private void enter(DungeonRoom room, FurnishedRoom furnished) {
        room.ways().forEach((side, spread) -> {
            LayoutBounds row = doorway(room, side, spread, 2);
            for (int x = row.minX(); x <= row.maxX(); x++) {
                for (int z = row.minZ(); z <= row.maxZ(); z++) {
                    furnished.enterAt(x, z);
                }
            }
        });
    }

    /** @param raised whether it is the platform of the room instead of the floor before it */
    private static FurnishedRoom shell(DungeonFloor plan, LayoutBounds around, int floor, int ceiling, boolean raised) {
        LayoutBounds inside = plan.inside();
        FurnishedRoom furnished = new FurnishedRoom(around.minX(), around.minZ(), around.maxX(), around.maxZ(), floor, ceiling);
        for (int x = inside.minX() - 1; x <= inside.maxX() + 1; x++) {
            for (int z = inside.minZ() - 1; z <= inside.maxZ() + 1; z++) {
                if (!plan.isOpen(x, z)) {
                    furnished.wall(x, z);
                } else if (plan.isRaised(x, z) == raised && plan.step(x, z) == 0 && plan.ground(x, z) == 0 && (!plan.isInBasin(x, z) || plan.basin().isCrossing(x, z))) {
                    furnished.floor(x, z);
                }
            }
        }
        return furnished;
    }

    /** The far end over its steps, for the furniture of the far wall. */
    private static FurnishedRoom platform(DungeonRoom room, DungeonFloor plan) {
        BlockFace ahead = room.ahead();
        LayoutBounds inside = plan.inside();
        boolean chosen = room.design().getDais() != null;
        int approach = chosen ? Math.max(inside.width(), inside.depth()) : 0;
        FurnishedRoom platform = shell(plan, inside.grown(approach), room.floor() + plan.dais(), room.floor() + plan.lowestTop() + 1, true);
        List<int[]> way = new ArrayList<>();
        plan.each((x, z) -> {
            if (!plan.isRim(x, z)) {
                return;
            }
            if (!chosen && plan.isWay(x - plan.dais() * ahead.stepX(), z - plan.dais() * ahead.stepZ()) || chosen && plan.isInLine(x, z)) {
                way.add(new int[]{x, z});
            }
        });
        // The far wall is the one farthest from the entry, so the entry lies as far back as the platform is wide.
        for (int back = approach; back > 0; back--) {
            for (int[] column : way) {
                platform.floor(column[0] - back * ahead.stepX(), column[1] - back * ahead.stepZ());
            }
        }
        platform.enclose();
        for (int back = approach; back >= 0; back--) {
            for (int[] column : way) {
                platform.enterAt(column[0] - back * ahead.stepX(), column[1] - back * ahead.stepZ());
            }
        }
        return platform;
    }

    private void furnish(DungeonRoom room, DungeonFloor plan, FurnishedRoom furnished, RNG rng) {
        List<RoomFurniture> furniture = new ArrayList<>(room.design().getFurniture());
        furniture.addAll(mason.furniture(room.isEnd() ? DungeonArea.END : DungeonArea.ROOMS, room.zone()));
        if (plan.dais() > 0) {
            FurnishedRoom platform = platform(room, plan);
            plan.each((x, z) -> {
                if (plan.isRaised(x, z) && (plan.isTaken(x, z) || mason.isBuilt(x, room.floor() + plan.dais() + 1, z))) {
                    platform.take(x, z);
                }
            });
            platform.furnish(mason.site(), furniture.stream().filter(piece -> piece.at() == FurnitureSpot.FAR_WALL).toList(), room.zone(), rng);
            furniture.removeIf(piece -> piece.at() == FurnitureSpot.FAR_WALL);
        }
        if (plan.basin() != null) {
            basins.furnish(room, plan, plan.basin(), furniture, rng);
        }
        if (plan.gallery() != null) {
            galleries.furnish(room, plan, plan.gallery(), furniture, rng);
        }
        if (plan.basin() != null || plan.gallery() != null) {
            hang(room, plan, furniture, rng);
        }
        furnished.furnish(mason.site(), furniture, room.zone(), rng);
    }

    /** Hangs what belongs under the ceiling over the middle of the room, whatever is below, and takes it off the list. */
    private void hang(DungeonRoom room, DungeonFloor plan, List<RoomFurniture> furniture, RNG rng) {
        LayoutBounds inside = plan.inside();
        FurnishedRoom under = new FurnishedRoom(inside.minX(), inside.minZ(), inside.maxX(), inside.maxZ(), room.floor(), room.floor() + plan.lowestTop() + 1);
        List<int[]> ways = plan.ways();
        ways.removeIf(way -> plan.standing(way[0], way[1]) > 0);
        if (ways.isEmpty()) {
            return;
        }
        plan.each((x, z) -> {
            if (plan.standing(x, z) == 0) {
                under.floor(x, z);
            }
        });
        under.enclose();
        ways.forEach(way -> under.enterAt(way[0], way[1]));
        under.furnish(mason.site(), furniture.stream().filter(piece -> piece.at() == FurnitureSpot.CEILING).toList(), room.zone(), rng);
        furniture.removeIf(piece -> piece.at() == FurnitureSpot.CEILING);
    }

    private void pave(DungeonRoom room, DungeonFloor plan) {
        plan.each((x, z) -> {
            boolean edge = plan.walls(x, z) > 0;
            if (edge && !plan.isWay(x, z) || plan.isPattern(x, z)) {
                mason.inlay(x, room.floor(), z, materials.border());
            }
        });
    }

    /** The slabs that make half steps of uneven ground. */
    private void slopes(DungeonRoom room, DungeonFloor plan) {
        plan.each((x, z) -> {
            if (plan.ground(x, z) > 0 && plan.ground(x, z) % 2 == 1) {
                mason.put(x, room.floor() + plan.ground(x, z) / 2 + 1, z, materials.floorSlab());
            }
        });
    }

    /** The steps up to the far end and its platform. */
    private void raise(DungeonRoom room, DungeonFloor plan) {
        int dais = plan.dais();
        plan.each((x, z) -> {
            int step = plan.step(x, z);
            boolean raised = plan.isRaised(x, z);
            if (step == 0 && !raised) {
                return;
            }
            for (int up = 1; up < (raised ? dais : step); up++) {
                mason.put(x, room.floor() + up, z, materials.border());
            }
            if (!raised) {
                mason.put(x, room.floor() + step, z, materials.steps(room.ahead()));
                return;
            }
            mason.put(x, room.floor() + dais, z, plan.walls(x, z) > 0 || plan.isRim(x, z) ? materials.border() : materials.floor());
            if (plan.walls(x, z) == 1 && plan.isRim(x, z) && !plan.isTaken(x, z) && mason.set.layout.getLights() > 0) {
                mason.put(x, room.floor() + dais + 1, z, DungeonMaterials.light(false));
            }
        });
    }

    /** The walls of a labyrinth, and the core of a ring with a band at its foot and its top and posts at its corners. */
    private void innerWalls(DungeonRoom room, DungeonFloor plan) {
        LayoutBounds inside = plan.inside();
        boolean maze = plan.shape() == DungeonRoomShape.LABYRINTH;
        for (int x = inside.minX(); x <= inside.maxX(); x++) {
            for (int z = inside.minZ(); z <= inside.maxZ(); z++) {
                if (plan.isOpen(x, z) || !maze && !plan.isCore(x, z) || plan.walls(x, z) == DungeonFloor.SIDES.length) {
                    continue;
                }
                int top = plan.highestBeside(x, z);
                for (int up = 1; up <= top; up++) {
                    boolean corner = plan.walls(x, z) <= DungeonFloor.SIDES.length - 2;
                    if (maze) {
                        mason.inlay(x, room.floor() + up, z, materials.maze());
                    } else if (!room.isRough() && (corner || up == 1 || up == top)) {
                        mason.inlay(x, room.floor() + up, z, corner && up > 1 && up < top ? materials.pillar() : materials.trim());
                    }
                }
            }
        }
    }

    /** Flat pillars in the walls, set out from the middle of each. */
    private void pilasters(DungeonRoom room, DungeonFloor plan) {
        if (plan.shape() != DungeonRoomShape.RECTANGLE && plan.shape() != DungeonRoomShape.HALL && plan.shape() != DungeonRoomShape.APSE) {
            return;
        }
        plan.each((x, z) -> {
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

    private void pillars(DungeonRoom room, DungeonFloor plan, FurnishedRoom furnished) {
        plan.each((x, z) -> {
            if (!plan.isPillar(x, z)) {
                return;
            }
            int high = plan.top(x, z);
            int top = room.floor() + high;
            double wear = mason.roll(x, 0, z, PILLAR_SALT);
            boolean broken = wear < decay * BROKEN_PILLAR;
            int height = broken ? 1 + (int) (wear / (decay * BROKEN_PILLAR) * (high - 2)) : high;
            int foot = plan.isInBasin(x, z) ? 1 - plan.basin().depth(x, z) : 1;
            for (int y = foot; y <= height; y++) {
                mason.put(x, room.floor() + y, z, y == foot || y == high ? materials.trim() : materials.pillar());
            }
            for (BlockFace side : DungeonFloor.SIDES) {
                int besideX = x + side.stepX();
                int besideZ = z + side.stepZ();
                if (!broken && high >= CAPITAL_HEIGHT && !mason.isBuilt(besideX, top, besideZ) && plan.top(besideX, besideZ, 0) >= high) {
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
        LayoutBounds row = doorway(room, side, link.spread(room), 1);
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

    /** Closes the door of a secret room, with a patch of rubble low in the middle of it. */
    private void wallUp(DungeonRoom room, BlockFace side, DungeonLink link) {
        LayoutBounds row = doorway(room, side, link.spread(room), 1);
        int height = doorHeight(room, link);
        for (int x = row.minX() - Math.abs(side.stepZ()); x <= row.maxX() + Math.abs(side.stepZ()); x++) {
            for (int z = row.minZ() - Math.abs(side.stepX()); z <= row.maxZ() + Math.abs(side.stepX()); z++) {
                double aside = Math.abs(2 * x - row.minX() - row.maxX() + 2 * z - row.minZ() - row.maxZ()) / 2D;
                for (int up = 1; up <= height; up++) {
                    boolean loose = aside < 1 && up <= 2 || aside < 2 && up <= LOOSE_HEIGHT && row.contains(x, z) && mason.roll(x, room.floor() + up, z, RUBBLE_SALT) < LOOSE;
                    mason.inlay(x, room.floor() + up, z, loose ? materials.heap() : materials.wall());
                }
            }
        }
    }

    private void door(DungeonRoom room, BlockFace side, DungeonLink link, LayoutBounds row, int height) {
        int width = link.spread(room).width();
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

    /** Timber frames across a room hewn out of the rock, and trodden ground. */
    private void hew(DungeonRoom room, DungeonFloor plan, FurnishedRoom furnished) {
        plan.each((x, z) -> {
            if (plan.isWay(x, z) || mason.patches(x, 0, z, ROUGHNESS, PATH_SALT) < PATHS) {
                mason.inlay(x, room.floor(), z, materials.path());
            }
        });
        int supports = plan.isBroken() || plan.gallery() != null || room.design().getCeiling() != null ? 0 : mason.set.corridors.supports();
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
        plan.each((x, z) -> {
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
        plan.each((x, z) -> {
            int walls = plan.walls(x, z);
            int floor = room.floor();
            if (walls == 0 || plan.isWay(x, z) || plan.isRaised(x, z) || plan.isInBasin(x, z) || plan.ground(x, z) != 0) {
                return;
            }
            double stone = mason.roll(x, floor, z, RUBBLE_SALT) / (decay * RUBBLE * walls);
            if (stone < 1 && !mason.isBuilt(x, floor + 1, z) && furnished.claim(x, z)) {
                mason.put(x, floor + 1, z, materials.rubble(stone, plan.wall(x, z)));
            }
            int high = floor + plan.top(x, z) - (room.isRough() ? 0 : 1);
            if (walls >= 2 && !mason.isBuilt(x, high, z) && mason.roll(x, high, z, WEB_SALT) < decay * COBWEBS) {
                mason.put(x, high, z, DungeonMaterials.cobweb());
            }
        });
    }
}
