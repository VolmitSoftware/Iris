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

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;

/** The floor of a room the dungeon builds itself: how far it goes, what stands on it and what has to stay free. */
final class DungeonFloor {
    static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    private static final int PILLAR_STEP = 4;
    private static final int PILLARED = 11;
    private static final int PLATFORM_FROM = 9;
    private static final int PATTERNED = 9;
    private static final int DIAMOND = 3;
    private static final int MIN_PLATFORM = 3;
    private static final int MAX_PLATFORM = 6;
    private static final double ROUNDING = 0.08D;
    private static final double CROSS_ARM = 0.45D;

    private final LayoutBounds inside;
    private final BlockFace ahead;
    private final boolean[] open;
    private final boolean[] way;
    private final boolean[] pillar;
    private final boolean[] taken;
    private final int platform;
    private final boolean hall;

    private DungeonFloor(DungeonRoom room) {
        this.inside = room.walls().grown(-1);
        this.ahead = room.ahead();
        this.hall = room.design().getShape() == DungeonRoomShape.HALL;
        int cells = inside.width() * inside.depth();
        this.open = new boolean[cells];
        this.way = new boolean[cells];
        this.pillar = new boolean[cells];
        this.taken = new boolean[cells];
        int length = along(inside);
        this.platform = room.isEnd() && !room.isRough() && length >= PLATFORM_FROM ? Math.clamp(length / 3, MIN_PLATFORM, MAX_PLATFORM) : 0;
    }

    static DungeonFloor of(DungeonRoom room, Spread spread) {
        DungeonFloor floor = new DungeonFloor(room);
        floor.shape(room, spread);
        floor.keepWays(room);
        floor.pillars(room, spread);
        return floor;
    }

    private void shape(DungeonRoom room, Spread spread) {
        double middleX = (inside.minX() + inside.maxX()) / 2D;
        double middleZ = (inside.minZ() + inside.maxZ()) / 2D;
        int armX = arm(inside.width(), spread);
        int armZ = arm(inside.depth(), spread);
        for (int x = inside.minX(); x <= inside.maxX(); x++) {
            for (int z = inside.minZ(); z <= inside.maxZ(); z++) {
                double offX = Math.abs(x - middleX);
                double offZ = Math.abs(z - middleZ);
                open[index(x, z)] = switch (room.design().getShape()) {
                    case RECTANGLE, HALL -> !room.isRough() || Math.min(inside.maxX() - x, x - inside.minX()) + Math.min(inside.maxZ() - z, z - inside.minZ()) > 0;
                    case ROUND -> Math.pow(offX / (inside.width() / 2D), 2) + Math.pow(offZ / (inside.depth() / 2D), 2) <= 1 + ROUNDING;
                    case CROSS -> offX <= (armX - 1) / 2D || offZ <= (armZ - 1) / 2D;
                };
            }
        }
    }

    /** How wide the hall of a cross is that runs through the middle of a side this long. */
    private static int arm(int side, Spread spread) {
        int arm = Math.max(spread.width() + 2, (int) Math.round(side * CROSS_ARM));
        return Math.min(side, (side - arm) % 2 == 0 ? arm : arm + 1);
    }

    /** The straight lines from every way in to the middle, where nothing may stand. */
    private void keepWays(DungeonRoom room) {
        room.ways().forEach((side, spread) -> {
            int x = room.doorX(side, spread);
            int z = room.doorZ(side, spread);
            int steps = (side.stepX() == 0 ? inside.depth() : inside.width()) / 2 + 2 + spread.high();
            for (int step = 1; step <= steps; step++) {
                LayoutBounds row = spread.across(x - side.stepX() * step, z - side.stepZ() * step, side);
                for (int rowX = row.minX(); rowX <= row.maxX(); rowX++) {
                    for (int rowZ = row.minZ(); rowZ <= row.maxZ(); rowZ++) {
                        if (inside.contains(rowX, rowZ)) {
                            open[index(rowX, rowZ)] = true;
                            way[index(rowX, rowZ)] = true;
                        }
                    }
                }
            }
        });
    }

    private void pillars(DungeonRoom room, Spread spread) {
        if (room.isRough()) {
            return;
        }
        int width = inside.width() + inside.depth() - along(inside);
        int length = along(inside);
        int lateral = switch (room.design().getShape()) {
            case HALL -> Math.max((spread.width() + 1) / 2 + 1, Math.round(width / 4F));
            case RECTANGLE, ROUND -> Math.min(width, length) >= PILLARED ? Math.round(width / 4F) : 0;
            case CROSS -> 0;
        };
        if (lateral == 0 || 2 * lateral + 4 > width) {
            return;
        }
        int free = length - platform;
        int rows = room.design().getShape() == DungeonRoomShape.HALL ? Math.max(1, (free - 1) / PILLAR_STEP) : 2;
        double step = room.design().getShape() == DungeonRoomShape.HALL ? PILLAR_STEP : length / 2D;
        double first = (free - 1 - (rows - 1) * step) / 2D;
        for (int row = 0; row < rows; row++) {
            int along = (int) Math.round(first + row * step);
            for (int side = -1; side <= 1; side += 2) {
                double sideways = (width - 1) / 2D + side * lateral;
                int x = ahead.stepX() == 0 ? inside.minX() + (int) (side < 0 ? Math.ceil(sideways) : Math.floor(sideways)) : fromEntry(along, true);
                int z = ahead.stepX() == 0 ? fromEntry(along, false) : inside.minZ() + (int) (side < 0 ? Math.ceil(sideways) : Math.floor(sideways));
                if (isOpen(x, z) && !isWay(x, z) && isAwayFromWalls(x, z)) {
                    pillar[index(x, z)] = true;
                }
            }
        }
    }

    private boolean isAwayFromWalls(int x, int z) {
        for (int nearX = -1; nearX <= 1; nearX++) {
            for (int nearZ = -1; nearZ <= 1; nearZ++) {
                if (!isOpen(x + nearX, z + nearZ)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** The x or z of the row that lies {@code along} blocks behind the wall one enters through. */
    private int fromEntry(int along, boolean onX) {
        return onX ? ahead.stepX() > 0 ? inside.minX() + along : inside.maxX() - along
                : ahead.stepZ() > 0 ? inside.minZ() + along : inside.maxZ() - along;
    }

    /** How far behind the wall one enters through a column lies, from 0. */
    int behindEntry(int x, int z) {
        return ahead.stepX() != 0 ? ahead.stepX() > 0 ? x - inside.minX() : inside.maxX() - x
                : ahead.stepZ() > 0 ? z - inside.minZ() : inside.maxZ() - z;
    }

    /** Whether the column belongs to the pattern in a large floor: a line from pillar to pillar, or a diamond in the middle. */
    boolean isPattern(int x, int z) {
        if (hasPillarBeside(x, z)) {
            return true;
        }
        if (platform > 0 || Math.min(inside.width(), inside.depth()) < PATTERNED) {
            return false;
        }
        int away = (Math.abs(2 * x - inside.minX() - inside.maxX()) + Math.abs(2 * z - inside.minZ() - inside.maxZ())) / 2;
        return away == DIAMOND || away == 0;
    }

    private boolean hasPillarBeside(int x, int z) {
        BlockFace[] sides = hall ? new BlockFace[]{ahead, ahead.opposite()} : new BlockFace[0];
        for (BlockFace side : sides) {
            for (int step = 0; step < PILLAR_STEP; step++) {
                if (isPillar(x + step * side.stepX(), z + step * side.stepZ())) {
                    return true;
                }
            }
        }
        return false;
    }

    private int along(LayoutBounds bounds) {
        return ahead.stepX() == 0 ? bounds.depth() : bounds.width();
    }

    /** The columns between the walls. */
    LayoutBounds inside() {
        return inside;
    }

    boolean isOpen(int x, int z) {
        return inside.contains(x, z) && open[index(x, z)];
    }

    boolean isPillar(int x, int z) {
        return inside.contains(x, z) && pillar[index(x, z)];
    }

    /** Whether the column lies between a door and the middle of the room. */
    boolean isWay(int x, int z) {
        return inside.contains(x, z) && way[index(x, z)];
    }

    boolean hasPlatform() {
        return platform > 0;
    }

    /** Whether the column is on the platform of an end room, one block above the floor. */
    boolean isRaised(int x, int z) {
        return platform > 0 && isOpen(x, z) && behindEntry(x, z) >= along(inside) - platform + 1;
    }

    /** Whether the column is the step up to the platform. */
    boolean isStep(int x, int z) {
        return platform > 0 && isOpen(x, z) && behindEntry(x, z) == along(inside) - platform;
    }

    boolean isTaken(int x, int z) {
        return inside.contains(x, z) && taken[index(x, z)];
    }

    /** Whether something could still stand on the column. */
    boolean isFree(int x, int z) {
        return isOpen(x, z) && !isPillar(x, z) && !isStep(x, z) && !taken[index(x, z)];
    }

    /** The wall beside a column, starting at the side the room is entered from; null when it stands free. */
    BlockFace wall(int x, int z) {
        for (int turn = 0; turn < SIDES.length; turn++) {
            BlockFace side = ahead.turned(turn);
            if (!isOpen(x + side.stepX(), z + side.stepZ())) {
                return side;
            }
        }
        return null;
    }

    int walls(int x, int z) {
        int walls = 0;
        for (BlockFace side : SIDES) {
            walls += isOpen(x + side.stepX(), z + side.stepZ()) ? 0 : 1;
        }
        return walls;
    }

    void take(LayoutBounds columns) {
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                taken[index(x, z)] = true;
            }
        }
    }

    /** Whether one still gets from any way in to any other with the columns blocked. */
    boolean staysPassable(DungeonRoom room, LayoutBounds blocked) {
        boolean[] seen = new boolean[open.length];
        for (int x = inside.minX(); x <= inside.maxX(); x++) {
            for (int z = inside.minZ(); z <= inside.maxZ(); z++) {
                seen[index(x, z)] = !isFree(x, z) || blocked.contains(x, z);
            }
        }
        boolean[] walls = seen.clone();
        Deque<int[]> next = new ArrayDeque<>();
        for (BlockFace side : SIDES) {
            Spread spread = room.ways().get(side);
            if (spread == null) {
                continue;
            }
            int x = room.doorX(side, spread) - 2 * side.stepX();
            int z = room.doorZ(side, spread) - 2 * side.stepZ();
            if (walls[index(x, z)]) {
                return false;
            }
            if (next.isEmpty() && Arrays.equals(seen, walls)) {
                seen[index(x, z)] = true;
                next.add(new int[]{x, z});
                flood(next, seen);
            } else if (!seen[index(x, z)]) {
                return false;
            }
        }
        return true;
    }

    private void flood(Deque<int[]> next, boolean[] seen) {
        while (!next.isEmpty()) {
            int[] cell = next.poll();
            for (BlockFace side : SIDES) {
                int x = cell[0] + side.stepX();
                int z = cell[1] + side.stepZ();
                if (inside.contains(x, z) && !seen[index(x, z)]) {
                    seen[index(x, z)] = true;
                    next.add(new int[]{x, z});
                }
            }
        }
    }

    private int index(int x, int z) {
        return (x - inside.minX()) * inside.depth() + z - inside.minZ();
    }
}
