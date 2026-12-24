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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/** One floor of a building: where its walls, rooms, doors and stairs are. */
final class StoreyPlan {
    static final int OPEN_AIR = 0;
    static final int INSIDE = 1;
    static final int WALL = 2;
    /** Values of {@link #roomAt} where there is no room. */
    static final int NO_ROOM = -1;
    static final int INNER_WALL = -2;
    static final int DOORWAY = -3;

    /** Blocks of floor that may be out of reach, such as the corner behind a stairwell. */
    static final int NOOK = 2;
    private static final int STAIRS = 1;
    private static final int HOLE = 2;
    private static final int KEEP_CLEAR = 4;
    private static final int TAKEN = 8;
    /** How long a step is for {@link #way}. */
    private static final int BY_THE_WALL = 2;
    private static final int ACROSS = 3;
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};

    /** A way through an inside wall; {@code through} is one of the two sides it leads to. */
    record InnerDoor(int x, int z, BlockFace through, boolean leaf) {
    }

    private final int level;
    private final int floorY;
    private final int height;
    private final FloorGrid shell;
    private final FloorGrid rooms;
    private final FloorGrid uses;
    private final FloorGrid windows;
    private final List<WallRun> runs = new ArrayList<>();
    private final List<WallOpening> openings = new ArrayList<>();
    private final List<RoomPlan> roomPlans = new ArrayList<>();
    private final List<InnerDoor> innerDoors = new ArrayList<>();
    private final List<List<int[]>> used = new ArrayList<>();
    private int startX;
    private int startZ;

    /**
     * @param level  0 for the ground floor, -1 for the basement
     * @param floorY the height of the floor's blocks
     * @param height blocks from this floor to the next
     */
    StoreyPlan(int level, int floorY, int height, FloorGrid shell) {
        this.level = level;
        this.floorY = floorY;
        this.height = height;
        this.shell = shell;
        this.rooms = FloorGrid.over(shell, NO_ROOM);
        this.uses = FloorGrid.over(shell, 0);
        this.windows = FloorGrid.over(shell, 0);
        findRuns();
    }

    private void findRuns() {
        for (BlockFace out : SIDES) {
            boolean eastWest = out == BlockFace.NORTH || out == BlockFace.SOUTH;
            int lines = eastWest ? shell.maxZ() - shell.minZ() : shell.maxX() - shell.minX();
            int blocks = eastWest ? shell.maxX() - shell.minX() : shell.maxZ() - shell.minZ();
            for (int line = 0; line <= lines; line++) {
                int start = -1;
                for (int block = 0; block <= blocks + 1; block++) {
                    int x = shell.minX() + (eastWest ? block : line);
                    int z = shell.minZ() + (eastWest ? line : block);
                    boolean wall = shell.get(x, z) == WALL && shell.get(x + out.stepX(), z + out.stepZ()) == OPEN_AIR;
                    if (wall && start < 0) {
                        start = block;
                    } else if (!wall && start >= 0) {
                        int length = block - start;
                        int runX = shell.minX() + (eastWest ? start : line);
                        int runZ = shell.minZ() + (eastWest ? line : start);
                        int stepX = eastWest ? 1 : 0;
                        int stepZ = eastWest ? 0 : 1;
                        runs.add(new WallRun(out, runX, runZ, length,
                                shell.get(runX - stepX, runZ - stepZ) == OPEN_AIR,
                                shell.get(runX + stepX * length, runZ + stepZ * length) == OPEN_AIR));
                        start = -1;
                    }
                }
            }
        }
    }

    int level() {
        return level;
    }

    int floorY() {
        return floorY;
    }

    int height() {
        return height;
    }

    /** The height of the floor or roof above. */
    int ceilingY() {
        return floorY + height;
    }

    FloorGrid shell() {
        return shell;
    }

    List<WallRun> runs() {
        return runs;
    }

    List<WallOpening> openings() {
        return openings;
    }

    List<RoomPlan> rooms() {
        return roomPlans;
    }

    List<InnerDoor> innerDoors() {
        return innerDoors;
    }

    boolean isInside(int x, int z) {
        return shell.get(x, z) == INSIDE;
    }

    boolean isWall(int x, int z) {
        return shell.get(x, z) == WALL;
    }

    /** The number of the room, or one of {@link #NO_ROOM}, {@link #INNER_WALL} and {@link #DOORWAY}. */
    int roomAt(int x, int z) {
        return rooms.get(x, z);
    }

    void open(WallOpening opening) {
        openings.add(opening);
        mark(opening, 1);
    }

    void close(WallOpening opening) {
        openings.remove(opening);
        mark(opening, 0);
    }

    private void mark(WallOpening opening, int value) {
        for (int position = opening.start(); position <= opening.end(); position++) {
            windows.set(opening.run().x(position), opening.run().z(position), value);
        }
    }

    /** Whether the wall block has a window or outside door in it. */
    boolean isOpening(int x, int z) {
        return windows.get(x, z) != 0;
    }

    void clearRooms() {
        roomPlans.clear();
        innerDoors.clear();
        rooms.each((x, z, ignored) -> rooms.set(x, z, isInside(x, z) ? INNER_WALL : NO_ROOM));
    }

    void addRoom(RoomPlan room) {
        for (int[] block : room.floor()) {
            rooms.set(block[0], block[1], roomPlans.size());
        }
        roomPlans.add(room);
    }

    void addDoor(InnerDoor door) {
        innerDoors.add(door);
        rooms.set(door.x(), door.z(), DOORWAY);
        keepClear(door.x() + door.through().stepX(), door.z() + door.through().stepZ());
        keepClear(door.x() - door.through().stepX(), door.z() - door.through().stepZ());
    }

    void keepClear(int x, int z) {
        uses.set(x, z, uses.get(x, z) | KEEP_CLEAR);
    }

    /** Lets furniture stand again where {@link #keepClear} kept it off. */
    void release(int x, int z) {
        uses.set(x, z, uses.get(x, z) & ~KEEP_CLEAR);
    }

    boolean isKeptClear(int x, int z) {
        return (uses.get(x, z) & KEEP_CLEAR) != 0;
    }

    void stairsUp(int x, int z) {
        uses.set(x, z, uses.get(x, z) | STAIRS);
    }

    void hole(int x, int z) {
        uses.set(x, z, uses.get(x, z) | HOLE);
    }

    boolean isHole(int x, int z) {
        return (uses.get(x, z) & HOLE) != 0;
    }

    boolean isStairs(int x, int z) {
        return (uses.get(x, z) & STAIRS) != 0;
    }

    void take(int x, int z) {
        uses.set(x, z, uses.get(x, z) | TAKEN);
    }

    void giveBack(int x, int z) {
        uses.set(x, z, uses.get(x, z) & ~TAKEN);
    }

    /** Keeps a side of something people walk up to in reach; one side of all its blocks will do. */
    void use(List<int[]> blocks) {
        used.add(blocks);
    }

    void stopUsing(List<int[]> blocks) {
        used.remove(blocks);
    }

    /** Whether nothing stands on the floor here and nothing may keep it from being used. */
    boolean isFree(int x, int z) {
        return roomAt(x, z) >= 0 && uses.get(x, z) == 0;
    }

    boolean isWalkable(int x, int z) {
        int room = roomAt(x, z);
        return (room >= 0 || room == DOORWAY) && (uses.get(x, z) & (STAIRS | HOLE | TAKEN)) == 0;
    }

    /** Where people arrive on this floor: inside the front door, or off the stairs. */
    void startAt(int x, int z) {
        startX = x;
        startZ = z;
        keepClear(x, z);
    }

    int startX() {
        return startX;
    }

    int startZ() {
        return startZ;
    }

    /** Whether someone who arrives can walk into every room, to all people use there and to all but a nook of its floor. */
    boolean isConnected() {
        return outOfReach() <= NOOK;
    }

    /** The blocks of floor someone who arrives cannot walk to; more than a nook when that keeps them from a door or something they use. */
    int outOfReach() {
        if (!isWalkable(startX, startZ)) {
            return Integer.MAX_VALUE;
        }
        FloorGrid reached = reachedFrom(startX, startZ, this::isWalkable);
        int[] missed = new int[1];
        uses.each((x, z, use) -> {
            if (reached.get(x, z) == 0) {
                missed[0] += (use & KEEP_CLEAR) != 0 ? NOOK + 1 : isWalkable(x, z) ? 1 : 0;
            }
        });
        for (List<int[]> blocks : used) {
            missed[0] += blocks.stream().anyMatch(block -> isBeside(reached, block[0], block[1])) ? 0 : NOOK + 1;
        }
        return missed[0];
    }

    /** The blocks of floor from one spot to another, along the walls rather than across the rooms; empty when there is no way. */
    List<int[]> way(int fromX, int fromZ, int toX, int toZ) {
        FloorGrid lengths = FloorGrid.over(shell, Integer.MAX_VALUE);
        PriorityQueue<int[]> open = new PriorityQueue<>(Comparator.comparingInt(spot -> spot[2]));
        open.add(new int[]{toX, toZ, 0});
        lengths.set(toX, toZ, 0);
        while (!open.isEmpty()) {
            int[] at = open.poll();
            for (BlockFace side : SIDES) {
                int x = at[0] + side.stepX();
                int z = at[1] + side.stepZ();
                int length = at[2] + (isBesideWall(x, z) ? BY_THE_WALL : ACROSS);
                if (isWalkable(x, z) && length < lengths.get(x, z)) {
                    lengths.set(x, z, length);
                    open.add(new int[]{x, z, length});
                }
            }
        }
        List<int[]> way = new ArrayList<>();
        int[] at = {fromX, fromZ};
        while (lengths.get(at[0], at[1]) != Integer.MAX_VALUE) {
            way.add(at);
            if (at[0] == toX && at[1] == toZ) {
                return way;
            }
            int[] from = at;
            at = Arrays.stream(SIDES).map(side -> new int[]{from[0] + side.stepX(), from[1] + side.stepZ()})
                    .min(Comparator.comparingInt(spot -> lengths.get(spot[0], spot[1]))).orElseThrow();
        }
        return List.of();
    }

    private boolean isBesideWall(int x, int z) {
        return Arrays.stream(SIDES).anyMatch(side -> isWall(x + side.stepX(), z + side.stepZ()) || roomAt(x + side.stepX(), z + side.stepZ()) == INNER_WALL);
    }

    private static boolean isBeside(FloorGrid reached, int x, int z) {
        for (BlockFace side : SIDES) {
            if (reached.get(x + side.stepX(), z + side.stepZ()) != 0) {
                return true;
            }
        }
        return false;
    }

    /** The blocks out of reach from a spot on the floor that has no stairs or holes yet when {@code blocked} is taken too. */
    int outOfReachAround(int fromX, int fromZ, FloorGrid blocked) {
        Spot open = (x, z) -> isInside(x, z) && !isStairs(x, z) && !isHole(x, z) && blocked.get(x, z) == 0;
        FloorGrid reached = reachedFrom(fromX, fromZ, open);
        int[] missed = new int[1];
        shell.each((x, z, value) -> missed[0] += open.isOpen(x, z) && reached.get(x, z) == 0 ? 1 : 0);
        return missed[0];
    }

    private FloorGrid reachedFrom(int fromX, int fromZ, Spot spots) {
        FloorGrid reached = FloorGrid.over(shell, 0);
        ArrayDeque<int[]> open = new ArrayDeque<>();
        reached.set(fromX, fromZ, 1);
        open.add(new int[]{fromX, fromZ});
        while (!open.isEmpty()) {
            int[] at = open.poll();
            for (BlockFace side : SIDES) {
                int x = at[0] + side.stepX();
                int z = at[1] + side.stepZ();
                if (reached.get(x, z) == 0 && spots.isOpen(x, z)) {
                    reached.set(x, z, 1);
                    open.add(new int[]{x, z});
                }
            }
        }
        return reached;
    }

    private interface Spot {
        boolean isOpen(int x, int z);
    }
}
