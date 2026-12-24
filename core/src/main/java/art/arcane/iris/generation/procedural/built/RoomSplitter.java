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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Splits a floor into rooms with walls on the building's grid, then opens doors until every room is reached. */
final class RoomSplitter {
    private static final double SPLIT_FROM = 1.4;
    private static final int SMALL_SIDE = 2;
    private static final int WIDE_SIDE = 3;
    private static final int HALL_WIDTH = 2;
    private static final int HALL_ACROSS = 2 * WIDE_SIDE + HALL_WIDTH + 2;
    private static final int HALL_LENGTH = 12;
    private static final double EXTRA_DOOR = 0.2;
    private static final double DOOR_LEAF = 0.6;
    /** How deep a room cut off from a larger one is, and the least share of the length the larger one keeps. */
    private static final int OFFCUT_LEAST = 3;
    private static final int OFFCUT_MOST = 5;
    private static final double OFFCUT_KEEPS = 0.6;

    private record Area(int minX, int minZ, int maxX, int maxZ, boolean hall) {
        int width() {
            return maxX - minX + 1;
        }

        int depth() {
            return maxZ - minZ + 1;
        }
    }

    private final StoreyPlan storey;
    private final BayLines lines;
    private final int target;
    private final RNG rng;
    private final BuildingWing main;
    private BuildingWing wing;
    private int offcuts;

    private RoomSplitter(StoreyPlan storey, BuildingWing main, BayLines lines, int target, int offcuts, RNG rng) {
        this.storey = storey;
        this.main = main;
        this.lines = lines;
        this.target = target;
        this.offcuts = offcuts;
        this.rng = rng;
    }

    /**
     * Fills in the rooms and inside doors of a floor.
     *
     * @param target  the floor blocks a room should have
     * @param offcuts how many small rooms to cut off from rooms that would stay whole
     * @return whether every room has a door to the others
     */
    static boolean split(StoreyPlan storey, List<BuildingWing> wings, BayLines lines, int target, int offcuts, RNG rng) {
        storey.clearRooms();
        RoomSplitter splitter = new RoomSplitter(storey, wings.getFirst(), lines, target, offcuts, rng);
        for (BuildingWing wing : wings) {
            splitter.wing = wing;
            splitter.divide(new Area(wing.minX() + 1, wing.minZ() + 1, wing.maxX() - 1, wing.maxZ() - 1, wing.kind() == BuildingWing.Kind.TURRET));
        }
        return splitter.openDoors();
    }

    /** Leaves the floor as one room. */
    static void leaveWhole(StoreyPlan storey) {
        storey.clearRooms();
        List<int[]> floor = new ArrayList<>();
        storey.shell().each((x, z, value) -> {
            if (value == StoreyPlan.INSIDE) {
                floor.add(new int[]{x, z});
            }
        });
        storey.addRoom(new RoomPlan(floor, false));
    }

    private void divide(Area area) {
        List<int[]> floor = floorOf(area);
        if (floor.isEmpty()) {
            return;
        }
        if (!area.hall() && floor.size() >= target * SPLIT_FROM) {
            if (addHall(area)) {
                return;
            }
            boolean wide = area.width() == area.depth() ? rng.nextBoolean() : area.width() > area.depth();
            if (halve(area, wide) || halve(area, !wide)) {
                return;
            }
        }
        if (offcuts > 0 && !area.hall() && cutOff(area)) {
            return;
        }
        storey.addRoom(new RoomPlan(floor, area.hall()));
    }

    /** Takes a small room off the end of an area, the back if it can, as the front door is always in the south. */
    private boolean cutOff(Area area) {
        for (BlockFace end : rng.nextBoolean() ? new BlockFace[]{BlockFace.NORTH, BlockFace.EAST, BlockFace.WEST} : new BlockFace[]{BlockFace.NORTH, BlockFace.WEST, BlockFace.EAST}) {
            boolean acrossX = end != BlockFace.NORTH;
            int length = acrossX ? area.width() : area.depth();
            int best = 0;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (int deep = OFFCUT_LEAST; deep <= Math.min(OFFCUT_MOST, (int) (length * (1 - OFFCUT_KEEPS))); deep++) {
                int line = lineAt(area, end, deep);
                if (canWall(area, acrossX, line)) {
                    double score = rng.nextDouble() + ((acrossX ? lines.hasX(line) : lines.hasZ(line)) ? 1 : 0) - (meetsWindow(area, acrossX, line) ? 4 : 0);
                    best = score > bestScore ? deep : best;
                    bestScore = Math.max(score, bestScore);
                }
            }
            if (best > 0) {
                offcuts--;
                int line = lineAt(area, end, best);
                divide(new Area(end == BlockFace.WEST ? line + 1 : area.minX(), end == BlockFace.NORTH ? line + 1 : area.minZ(),
                        end == BlockFace.EAST ? line - 1 : area.maxX(), area.maxZ(), false));
                addRoom(new Area(end == BlockFace.EAST ? line + 1 : area.minX(), area.minZ(),
                        end == BlockFace.WEST ? line - 1 : area.maxX(), end == BlockFace.NORTH ? line - 1 : area.maxZ(), false));
                return true;
            }
        }
        return false;
    }

    private static int lineAt(Area area, BlockFace end, int deep) {
        return switch (end) {
            case EAST -> area.maxX() - deep;
            case WEST -> area.minX() + deep;
            default -> area.minZ() + deep;
        };
    }

    private void addRoom(Area area) {
        List<int[]> floor = floorOf(area);
        if (!floor.isEmpty()) {
            storey.addRoom(new RoomPlan(floor, false));
        }
    }

    private boolean addHall(Area area) {
        boolean eastWest = area.width() >= area.depth();
        int across = eastWest ? area.depth() : area.width();
        int length = eastWest ? area.width() : area.depth();
        if (across < HALL_ACROSS || length < HALL_LENGTH) {
            return false;
        }
        int middle = (eastWest ? area.minZ() : area.minX()) + (across - HALL_WIDTH) / 2;
        for (int shift : new int[]{0, -1, 1, -2, 2}) {
            int first = middle + shift - 1;
            int second = first + HALL_WIDTH + 1;
            int before = first - (eastWest ? area.minZ() : area.minX());
            int after = (eastWest ? area.maxZ() : area.maxX()) - second;
            if (before >= WIDE_SIDE && after >= WIDE_SIDE && canWall(area, !eastWest, first) && canWall(area, !eastWest, second)) {
                divide(eastWest ? new Area(area.minX(), first + 1, area.maxX(), second - 1, true)
                        : new Area(first + 1, area.minZ(), second - 1, area.maxZ(), true));
                divide(eastWest ? new Area(area.minX(), area.minZ(), area.maxX(), first - 1, false)
                        : new Area(area.minX(), area.minZ(), first - 1, area.maxZ(), false));
                divide(eastWest ? new Area(area.minX(), second + 1, area.maxX(), area.maxZ(), false)
                        : new Area(second + 1, area.minZ(), area.maxX(), area.maxZ(), false));
                return true;
            }
        }
        return false;
    }

    /** Splits an area in two with a wall across x or z where it meets no window and no way through. */
    private boolean halve(Area area, boolean acrossX) {
        int from = acrossX ? area.minX() : area.minZ();
        int to = acrossX ? area.maxX() : area.maxZ();
        int best = Integer.MIN_VALUE;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int line = from + SMALL_SIDE; line <= to - SMALL_SIDE; line++) {
            int before = line - from;
            int after = to - line;
            if (Math.max(before, after) < WIDE_SIDE || !canWall(area, acrossX, line)) {
                continue;
            }
            double score = -Math.abs(before - after) * 0.6 + rng.nextDouble() * 2;
            score += (acrossX ? lines.hasX(line) : lines.hasZ(line)) ? 3 : 0;
            score -= Math.min(before, after) < WIDE_SIDE ? 1.5 : 0;
            if (meetsWindow(area, acrossX, line)) {
                score -= 4;
            }
            if (score > bestScore) {
                bestScore = score;
                best = line;
            }
        }
        if (best == Integer.MIN_VALUE) {
            return false;
        }
        divide(acrossX ? new Area(area.minX(), area.minZ(), best - 1, area.maxZ(), false) : new Area(area.minX(), area.minZ(), area.maxX(), best - 1, false));
        divide(acrossX ? new Area(best + 1, area.minZ(), area.maxX(), area.maxZ(), false) : new Area(area.minX(), best + 1, area.maxX(), area.maxZ(), false));
        return true;
    }

    private boolean canWall(Area area, boolean acrossX, int line) {
        for (int at = acrossX ? area.minZ() : area.minX(); at <= (acrossX ? area.maxZ() : area.maxX()); at++) {
            int x = acrossX ? line : at;
            int z = acrossX ? at : line;
            if (storey.isInside(x, z) && (storey.isKeptClear(x, z) || storey.isStairs(x, z) || storey.isHole(x, z))) {
                return false;
            }
        }
        return true;
    }

    private boolean meetsWindow(Area area, boolean acrossX, int line) {
        return acrossX ? storey.isOpening(line, area.minZ() - 1) || storey.isOpening(line, area.maxZ() + 1)
                : storey.isOpening(area.minX() - 1, line) || storey.isOpening(area.maxX() + 1, line);
    }

    private List<int[]> floorOf(Area area) {
        List<int[]> floor = new ArrayList<>();
        for (int z = area.minZ(); z <= area.maxZ(); z++) {
            for (int x = area.minX(); x <= area.maxX(); x++) {
                if (storey.isInside(x, z) && storey.roomAt(x, z) == StoreyPlan.INNER_WALL && isOwn(x, z)) {
                    floor.add(new int[]{x, z});
                }
            }
        }
        return floor;
    }

    /** Whether the spot is floor of the wing itself, not of the main wing it is built against or of the wall between the two. */
    private boolean isOwn(int x, int z) {
        return wing.isAddition() ? !(main.kind() == BuildingWing.Kind.WING && main.contains(x, z)) : wing.isSquare() || !wing.isEdge(x, z);
    }

    private boolean openDoors() {
        List<RoomPlan> rooms = storey.rooms();
        Map<Long, List<StoreyPlan.InnerDoor>> spots = new TreeMap<>();
        storey.shell().each((x, z, value) -> {
            if (value == StoreyPlan.INSIDE && storey.roomAt(x, z) == StoreyPlan.INNER_WALL) {
                addSpot(spots, x, z, BlockFace.EAST);
                addSpot(spots, x, z, BlockFace.SOUTH);
            }
        });
        List<Long> pairs = new ArrayList<>(spots.keySet());
        Map<Long, Double> order = new HashMap<>();
        for (long pair : pairs) {
            boolean hall = rooms.get((int) (pair >> 32)).hall() || rooms.get((int) pair).hall();
            order.put(pair, rng.nextDouble() + (hall ? 0 : 1) - Math.min(4, spots.get(pair).size()) * 0.05);
        }
        pairs.sort((one, other) -> Double.compare(order.get(one), order.get(other)));
        int[] group = new int[rooms.size()];
        for (int index = 0; index < group.length; index++) {
            group[index] = index;
        }
        int left = rooms.size() - 1;
        for (long pair : pairs) {
            int one = group[(int) (pair >> 32)];
            int other = group[(int) pair];
            if (one == other && rng.nextDouble() >= EXTRA_DOOR) {
                continue;
            }
            StoreyPlan.InnerDoor door = bestSpot(spots.get(pair));
            if (door == null) {
                continue;
            }
            storey.addDoor(door);
            if (one != other) {
                left--;
                for (int index = 0; index < group.length; index++) {
                    group[index] = group[index] == other ? one : group[index];
                }
            }
        }
        return left == 0;
    }

    private void addSpot(Map<Long, List<StoreyPlan.InnerDoor>> spots, int x, int z, BlockFace through) {
        int one = storey.roomAt(x + through.stepX(), z + through.stepZ());
        int other = storey.roomAt(x - through.stepX(), z - through.stepZ());
        if (one < 0 || other < 0 || one == other || !storey.isWalkable(x + through.stepX(), z + through.stepZ())
                || !storey.isWalkable(x - through.stepX(), z - through.stepZ())) {
            return;
        }
        long pair = (long) Math.min(one, other) << 32 | Math.max(one, other);
        spots.computeIfAbsent(pair, ignored -> new ArrayList<>()).add(new StoreyPlan.InnerDoor(x, z, through, rng.nextDouble() < DOOR_LEAF));
    }

    /** A spot with wall on both sides, so the door has something to hang on. */
    private StoreyPlan.InnerDoor bestSpot(List<StoreyPlan.InnerDoor> spots) {
        List<StoreyPlan.InnerDoor> good = new ArrayList<>();
        for (StoreyPlan.InnerDoor spot : spots) {
            BlockFace side = spot.through().turned(1);
            if (isSolid(spot.x() + side.stepX(), spot.z() + side.stepZ()) && isSolid(spot.x() - side.stepX(), spot.z() - side.stepZ())) {
                good.add(spot);
            }
        }
        return good.isEmpty() ? null : good.get(rng.i(good.size()));
    }

    private boolean isSolid(int x, int z) {
        return storey.isWall(x, z) || storey.roomAt(x, z) == StoreyPlan.INNER_WALL;
    }
}
