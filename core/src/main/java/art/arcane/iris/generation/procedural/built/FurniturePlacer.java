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
import art.arcane.iris.pack.PackLimits;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Puts furniture in the rooms of one floor, never where it would cut someone off from a door, the stairs or a room. */
final class FurniturePlacer {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    /** The height above the floor, in blocks, from which something hangs clear of people. */
    private static final int ABOVE_HEADS = 3;
    private static final int RAIL_FROM_FLOOR = 20;
    private static final Set<FurnitureSpot> AGAINST_WALL = EnumSet.of(FurnitureSpot.WALL, FurnitureSpot.CORNER, FurnitureSpot.FAR_WALL, FurnitureSpot.HIGH_ON_WALL);

    private static final Set<FurnitureSpot> STANDING = EnumSet.of(FurnitureSpot.WALL, FurnitureSpot.CORNER, FurnitureSpot.FAR_WALL, FurnitureSpot.MIDDLE, FurnitureSpot.ROWS);

    /** @param back the side the piece has its back to */
    private record Spot(int x, int z, BlockFace back, double score) {
    }

    private record Part(int x, int y, int z, FurnitureBlock block, BlockShape shape, boolean otherHalf) {
    }

    private final StoreyPlan storey;
    private final Mason mason;
    private final RNG rng;

    FurniturePlacer(StoreyPlan storey, Mason mason, RNG rng) {
        this.storey = storey;
        this.mason = mason;
        this.rng = rng;
    }

    void furnish() {
        for (int index = 0; index < storey.rooms().size(); index++) {
            RoomPlan room = storey.rooms().get(index);
            guardHoles(index, room);
            if (room.kind() != null) {
                furnish(index, room.kind().furniture(), 0);
            }
        }
    }

    /** @param t where the room is on the curves of the counts, from 0 to 1 */
    void furnish(int index, List<RoomFurniture> furniture, double t) {
        RoomPlan room = storey.rooms().get(index);
        for (RoomFurniture piece : furniture) {
            if (piece.blocks().isEmpty() || !mason.site().holds(piece.when()) || !Rolled.happens(piece.chance(), rng)) {
                continue;
            }
            int count = Rolled.blocks(piece.count(), t, 1, 0, PackLimits.MAX_BUILDING_SIZE, rng);
            if (piece.at() == FurnitureSpot.ROWS) {
                placeRows(index, room, piece, count);
                continue;
            }
            for (int copy = 0; copy < count; copy++) {
                if (!place(index, room, piece)) {
                    break;
                }
            }
        }
    }

    /** A rail along the stairwell, in rooms with space for one. */
    private void guardHoles(int index, RoomPlan room) {
        if (room.size() < RAIL_FROM_FLOOR) {
            return;
        }
        for (int[] block : room.floor()) {
            boolean beside = false;
            for (BlockFace side : SIDES) {
                beside |= storey.isHole(block[0] + side.stepX(), block[1] + side.stepZ());
            }
            if (!beside || storey.roomAt(block[0], block[1]) != index || !storey.isFree(block[0], block[1])) {
                continue;
            }
            int cutOff = storey.outOfReach();
            storey.take(block[0], block[1]);
            if (storey.outOfReach() <= cutOff) {
                mason.put(block[0], storey.floorY() + 1, block[1], BuildRole.FURNITURE, BlockShape.of(BlockForm.FENCE));
            } else {
                storey.giveBack(block[0], block[1]);
            }
        }
    }

    private boolean place(int index, RoomPlan room, RoomFurniture piece) {
        List<Spot> spots = spots(index, room, piece.at());
        spots.sort((one, other) -> Double.compare(other.score(), one.score()));
        int wanted = Rolled.blocks(piece.row(), 1, 1, PackLimits.MAX_BUILDING_SIZE, rng);
        for (int row = wanted; row > 0; row--) {
            for (Spot spot : spots) {
                if (placeAt(index, piece, spot, row)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Fills rows from the far wall toward the door, leaving two blocks in front of that wall. */
    private void placeRows(int index, RoomPlan room, RoomFurniture piece, int rows) {
        BlockFace ahead = awayFromDoor(index, room);
        BlockFace across = ahead.turned(1);
        int leastAhead = room.floor().stream().mapToInt(block -> along(block, ahead)).min().orElse(0);
        int mostAhead = room.floor().stream().mapToInt(block -> along(block, ahead)).max().orElse(0);
        int deep = 1 + piece.blocks().stream().mapToInt(FurnitureBlock::out).max().orElse(0) - Math.min(0, piece.blocks().stream().mapToInt(FurnitureBlock::out).min().orElse(0));
        int wide = 1 + piece.blocks().stream().mapToInt(FurnitureBlock::right).max().orElse(0) - Math.min(0, piece.blocks().stream().mapToInt(FurnitureBlock::right).min().orElse(0));
        int placed = 0;
        for (int line = mostAhead - 2; line > leastAhead && placed < rows; line -= deep + 1) {
            int row = line;
            List<int[]> blocks = room.floor().stream().filter(block -> along(block, ahead) == row)
                    .sorted((one, other) -> Integer.compare(along(one, across), along(other, across))).toList();
            int length = blocks.size();
            boolean any = false;
            for (int at = 0; at + wide <= length; at += wide) {
                boolean aisle = at <= length / 2 && at + wide - 1 >= (length - 1) / 2;
                int[] block = blocks.get(at);
                any |= !aisle && placeAt(index, piece, new Spot(block[0], block[1], ahead.opposite(), 0), 1);
            }
            placed += any ? 1 : 0;
        }
    }

    private static int along(int[] block, BlockFace side) {
        return block[0] * side.stepX() + block[1] * side.stepZ();
    }

    /** The side of the room farthest from the way in. */
    private BlockFace awayFromDoor(int index, RoomPlan room) {
        int[] entry = {storey.startX(), storey.startZ()};
        for (StoreyPlan.InnerDoor door : storey.innerDoors()) {
            boolean leadsHere = storey.roomAt(door.x() + door.through().stepX(), door.z() + door.through().stepZ()) == index
                    || storey.roomAt(door.x() - door.through().stepX(), door.z() - door.through().stepZ()) == index;
            if (!room.entrance() && leadsHere) {
                entry = new int[]{door.x(), door.z()};
                break;
            }
        }
        BlockFace farthest = BlockFace.NORTH;
        int most = Integer.MIN_VALUE;
        for (BlockFace side : SIDES) {
            int from = along(entry, side);
            int reach = room.floor().stream().mapToInt(block -> along(block, side) - from).max().orElse(0);
            if (reach > most) {
                most = reach;
                farthest = side;
            }
        }
        return farthest;
    }

    private List<Spot> spots(int index, RoomPlan room, FurnitureSpot at) {
        List<Spot> spots = new ArrayList<>();
        double middleX = room.floor().stream().mapToInt(block -> block[0]).average().orElse(0);
        double middleZ = room.floor().stream().mapToInt(block -> block[1]).average().orElse(0);
        BlockFace farSide = at == FurnitureSpot.FAR_WALL ? awayFromDoor(index, room) : null;
        for (int[] block : room.floor()) {
            int x = block[0];
            int z = block[1];
            if (storey.roomAt(x, z) != index) {
                continue;
            }
            int walls = 0;
            for (BlockFace side : SIDES) {
                walls += isBacked(x, z, side) ? 1 : 0;
            }
            double fromMiddle = Math.hypot(x - middleX, z - middleZ);
            switch (at) {
                case WALL, CORNER, HIGH_ON_WALL -> {
                    for (BlockFace side : SIDES) {
                        boolean corner = isBacked(x, z, side.turned(1)) || isBacked(x, z, side.turned(3));
                        if (isBacked(x, z, side) && (corner || at != FurnitureSpot.CORNER)) {
                            boolean beside = isTakenOrWall(x + side.turned(1).stepX(), z + side.turned(1).stepZ())
                                    || isTakenOrWall(x + side.turned(3).stepX(), z + side.turned(3).stepZ());
                            spots.add(new Spot(x, z, side, rng.nextDouble() + (beside ? at == FurnitureSpot.HIGH_ON_WALL ? -0.4 : 0.6 : 0)));
                        }
                    }
                }
                case FAR_WALL -> {
                    if (isBacked(x, z, farSide)) {
                        spots.add(new Spot(x, z, farSide, 2 * along(block, farSide) - Math.abs((x - middleX) * farSide.stepZ()) - Math.abs((z - middleZ) * farSide.stepX())));
                    }
                }
                case MIDDLE, FLOOR, ROWS -> spots.add(new Spot(x, z, SIDES[rng.i(SIDES.length)], rng.nextDouble() - fromMiddle - walls * 2));
                case CEILING -> spots.add(new Spot(x, z, BlockFace.NORTH, rng.nextDouble() * 0.5 - fromMiddle));
            }
        }
        return spots;
    }

    /** Whether the block beside the spot is a wall furniture can stand against. */
    private boolean isBacked(int x, int z, BlockFace side) {
        int wallX = x + side.stepX();
        int wallZ = z + side.stepZ();
        return storey.isWall(wallX, wallZ) || storey.roomAt(wallX, wallZ) == StoreyPlan.INNER_WALL;
    }

    private boolean isBesideOpening(int x, int z) {
        for (BlockFace side : SIDES) {
            if (storey.isOpening(x + side.stepX(), z + side.stepZ())) {
                return true;
            }
        }
        return false;
    }

    private boolean isTakenOrWall(int x, int z) {
        return storey.isWall(x, z) || storey.roomAt(x, z) == StoreyPlan.INNER_WALL || storey.roomAt(x, z) >= 0 && !storey.isWalkable(x, z);
    }

    private boolean placeAt(int index, RoomFurniture piece, Spot spot, int row) {
        BlockFace right = spot.back().turned(1);
        BlockFace out = spot.back().opposite();
        int least = piece.blocks().stream().mapToInt(FurnitureBlock::right).min().orElse(0);
        int most = piece.blocks().stream().mapToInt(FurnitureBlock::right).max().orElse(0);
        List<Part> parts = new ArrayList<>();
        for (int copy = 0; copy < row; copy++) {
            for (FurnitureBlock block : piece.blocks()) {
                int aside = block.right() + copy * (most - least + 1);
                int x = spot.x() + right.stepX() * aside + out.stepX() * block.out();
                int z = spot.z() + right.stepZ() * aside + out.stepZ() * block.out();
                int highestY = storey.ceilingY() - 1;
                int y = switch (piece.at()) {
                    case CEILING -> Math.max(highestY - block.up(), Math.min(highestY, storey.floorY() + ABOVE_HEADS));
                    case HIGH_ON_WALL -> Math.min(storey.floorY() + ABOVE_HEADS, storey.ceilingY() - 1) + block.up();
                    default -> storey.floorY() + 1 + block.up();
                };
                boolean againstWall = AGAINST_WALL.contains(piece.at()) && block.out() == 0;
                if (againstWall && (!isBacked(x, z, spot.back())
                        || block.isOnWall() && !mason.site().isUncut(x + spot.back().stepX(), y, z + spot.back().stepZ())
                        || y > storey.floorY() + 1 && storey.isOpening(x + spot.back().stepX(), z + spot.back().stepZ()))) {
                    return false;
                }
                if (y > storey.floorY() + 1 && piece.at() != FurnitureSpot.CEILING && block.fillsItsSpot() && isBesideOpening(x, z)) {
                    return false;
                }
                if (piece.at() == FurnitureSpot.CEILING) {
                    // Under a low ceiling the end of what hangs takes the place of its chain.
                    parts.removeIf(part -> part.x() == x && part.y() == y && part.z() == z && part.block().up() < block.up());
                    if (parts.stream().anyMatch(part -> part.x() == x && part.y() == y && part.z() == z)) {
                        continue;
                    }
                }
                BlockShape shape = piece.at() == FurnitureSpot.CEILING ? block.shape(spot.back()).with("hanging", "true") : block.shape(spot.back());
                parts.add(new Part(x, y, z, block, shape, false));
                if (block.isBed()) {
                    BlockFace foot = shape.facing().opposite();
                    parts.add(new Part(x + foot.stepX(), y, z + foot.stepZ(), block, shape, true));
                }
            }
        }
        List<int[]> fronts = fronts(piece, parts, out);
        List<int[]> taken = new ArrayList<>();
        boolean fits = fronts.stream().allMatch(front -> storey.isWalkable(front[0], front[1]));
        for (Part part : parts) {
            boolean low = part.y() < storey.floorY() + ABOVE_HEADS && piece.at() != FurnitureSpot.FLOOR;
            if (storey.roomAt(part.x(), part.z()) != index || part.y() >= storey.ceilingY() || mason.has(part.x(), part.y(), part.z())
                    || low && !storey.isFree(part.x(), part.z()) && taken.stream().noneMatch(block -> block[0] == part.x() && block[1] == part.z())
                    || !low && (storey.isStairs(part.x(), part.z()) || storey.isHole(part.x(), part.z()))
                    || part.y() == storey.ceilingY() - 1 && piece.at() == FurnitureSpot.CEILING && !mason.has(part.x(), storey.ceilingY(), part.z())) {
                fits = false;
                break;
            }
            if (low && storey.isFree(part.x(), part.z())) {
                storey.take(part.x(), part.z());
                taken.add(new int[]{part.x(), part.z()});
            }
        }
        List<int[]> kept = fronts.stream().filter(front -> !storey.isKeptClear(front[0], front[1])).toList();
        kept.forEach(front -> storey.keepClear(front[0], front[1]));
        List<List<int[]>> used = STANDING.contains(piece.at()) ? used(parts) : List.of();
        used.forEach(storey::use);
        if (!fits || !storey.isConnected()) {
            taken.forEach(block -> storey.giveBack(block[0], block[1]));
            kept.forEach(front -> storey.release(front[0], front[1]));
            used.forEach(storey::stopUsing);
            return false;
        }
        parts.forEach(this::put);
        return true;
    }

    /** The floor before what holds something, which has to stay in reach. */
    private List<int[]> fronts(RoomFurniture piece, List<Part> parts, BlockFace out) {
        List<int[]> fronts = new ArrayList<>();
        for (Part part : parts) {
            int x = part.x() + out.stepX();
            int z = part.z() + out.stepZ();
            if (part.block().holdsSomething() && AGAINST_WALL.contains(piece.at()) && parts.stream().noneMatch(other -> other.x() == x && other.z() == z)) {
                fronts.add(new int[]{x, z});
            }
        }
        return fronts;
    }

    /** What people walk up to in the piece, a bed with both its halves. */
    private static List<List<int[]>> used(List<Part> parts) {
        List<List<int[]>> used = new ArrayList<>();
        for (Part part : parts) {
            if (part.otherHalf()) {
                used.getLast().add(new int[]{part.x(), part.z()});
            } else if (part.block().isUsed()) {
                used.add(new ArrayList<>(List.of(new int[]{part.x(), part.z()})));
            }
        }
        return used;
    }

    private void put(Part part) {
        mason.site().put(part.x(), part.y(), part.z(), part.block().placed(mason.site(), part.shape(), BuildRole.FURNITURE.key(), part.otherHalf()));
    }
}
