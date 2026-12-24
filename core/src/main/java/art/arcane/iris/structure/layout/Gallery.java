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
import art.arcane.iris.generation.procedural.part.PartNoise;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The walk halfway up the walls of a room: which columns it covers, where its railing is open and how one gets up. */
final class Gallery {
    static final int LEAST_HEIGHT = 8;
    /** Free blocks between the walk and the ceiling, with a block for its rounded edge. */
    static final int HEADROOM = 3;
    private static final int NARROW = 2;
    private static final int WIDE = 3;
    private static final int WIDE_FROM = 15;
    private static final int LEAST_OPENING = 5;
    private static final int LEAST_WALK = 12;
    private static final int POST_STEP = 4;
    private static final long WAY_SALT = 101L;

    /**
     * Stairs along the walk, or a ladder up to it.
     *
     * @param x      the first step
     * @param uphill the way one goes to climb
     * @param wall   the side the walk is on
     */
    record Flight(int x, int z, BlockFace uphill, BlockFace wall) {
    }

    private final DungeonFloor floor;
    private final LayoutBounds inside;
    private final int width;
    private final int up;
    /** How far a column is from the walls, counted from 1. */
    private final RoomGrid rings;
    /** 1 where it lies over a column. */
    private RoomGrid deck;
    /** What takes a column of the floor for the way up, by its number in the flight; the ladder counts as 1. */
    private final RoomGrid climbs;
    private Flight flight;
    private Flight ladder;

    private Gallery(DungeonFloor floor, int width, int up) {
        this.floor = floor;
        this.inside = floor.inside();
        this.width = width;
        this.up = up;
        this.rings = RoomGrid.depths(inside, (x, z) -> floor.isOpen(x, z) || floor.isInCore(x, z));
        this.climbs = new RoomGrid(inside, 0);
        this.deck = new RoomGrid(inside, 0);
        rings.each((x, z) -> deck.set(x, z, rings.get(x, z) > 0 && rings.get(x, z) <= width && floor.isOpen(x, z) && !floor.isRaised(x, z) && floor.step(x, z) == 0 ? 1 : 0));
    }

    /** Leaves the longest walk where a raised end parts it; returns how many columns of it lie behind the railing. */
    private int keepLongest() {
        RoomGrid seen = new RoomGrid(inside, 0);
        List<int[]> longest = new ArrayList<>();
        rings.each((x, z) -> {
            if (!isBehindRailing(x, z) || seen.get(x, z) == 1) {
                return;
            }
            RoomGrid walk = RoomGrid.reached(inside, List.<int[]>of(new int[]{x, z}), this::isBehindRailing);
            List<int[]> columns = new ArrayList<>();
            walk.each((nearX, nearZ) -> {
                if (walk.get(nearX, nearZ) == 1) {
                    seen.set(nearX, nearZ, 1);
                    columns.add(new int[]{nearX, nearZ});
                }
            });
            if (columns.size() > longest.size()) {
                longest.clear();
                longest.addAll(columns);
            }
        });
        RoomGrid kept = new RoomGrid(inside, 0);
        for (int[] column : longest) {
            kept.set(column[0], column[1], 1);
            for (int[] step : RoomGrid.AROUND) {
                if (isDeck(column[0] + step[0], column[1] + step[1])) {
                    kept.set(column[0] + step[0], column[1] + step[1], 1);
                }
            }
        }
        deck = kept;
        return longest.size();
    }

    private boolean isBehindRailing(int x, int z) {
        return isDeck(x, z) && !isRim(x, z);
    }

    /** Whether one gets from the rim there to the walk behind the railing. */
    private boolean leadsOn(int x, int z) {
        for (BlockFace side : DungeonFloor.SIDES) {
            if (isRim(x, z) && isBehindRailing(x + side.stepX(), z + side.stepZ())) {
                return true;
            }
        }
        return false;
    }

    /** Null where the room has none, or is too low or too small for one. */
    static Gallery of(DungeonRoom room, DungeonFloor floor) {
        int side = Math.min(floor.inside().width(), floor.inside().depth());
        int width = side >= WIDE_FROM ? WIDE : NARROW;
        int up = up(room);
        boolean grown = floor.shape() == DungeonRoomShape.LABYRINTH || floor.shape() == DungeonRoomShape.CAVERN;
        if (!room.design().isGallery() || grown || room.height() < LEAST_HEIGHT || side - 2 * width < LEAST_OPENING || room.height() - up <= HEADROOM) {
            return null;
        }
        return new Gallery(floor, width, up);
    }

    /** How many blocks over the floor of the room the walk lies. */
    private static int up(DungeonRoom room) {
        return Math.max(room.height() / 2, room.doorHeight() + 1);
    }

    /** Finds a place for stairs up, or for a ladder where they do not fit; returns whether there is one. */
    boolean climb() {
        if (keepLongest() < LEAST_WALK) {
            return false;
        }
        RoomGrid walk = RoomGrid.reached(inside, floor.ways(), this::isFloor);
        List<int[]> starts = new ArrayList<>();
        rings.each((x, z) -> {
            if (rings.get(x, z) == width + 1 && walk.get(x, z) == 1) {
                starts.add(new int[]{x, z});
            }
        });
        starts.sort(Comparator.<int[]>comparingDouble(cell -> PartNoise.hash(cell[0], 0, cell[1], floor.seed() + WAY_SALT)).thenComparingInt(cell -> cell[0]).thenComparingInt(cell -> cell[1]));
        for (int[] start : starts) {
            for (BlockFace wall : DungeonFloor.SIDES) {
                for (int turn = -1; turn <= 1; turn += 2) {
                    BlockFace uphill = wall.turned(turn);
                    if (walk.get(start[0] - uphill.stepX(), start[1] - uphill.stepZ(), 0) == 1 && takesFlight(start, uphill, wall)) {
                        flight = new Flight(start[0], start[1], uphill, wall);
                        for (int step = 0; step <= up; step++) {
                            climbs.set(start[0] + step * uphill.stepX(), start[1] + step * uphill.stepZ(), step + 1);
                        }
                        return true;
                    }
                }
                if (ladder == null && leadsOn(start[0] + wall.stepX(), start[1] + wall.stepZ()) && !floor.isWay(start[0], start[1])
                        && !floor.isWay(start[0] + wall.stepX(), start[1] + wall.stepZ())) {
                    BlockFace onto = toLadder(start, wall, walk);
                    ladder = onto == null ? null : new Flight(start[0], start[1], onto, wall);
                }
            }
        }
        if (ladder != null) {
            climbs.set(ladder.x, ladder.z, 1);
        }
        return ladder != null;
    }

    /** The way one walks up to a ladder, straight at it if there is space; null when there is none. */
    private static BlockFace toLadder(int[] at, BlockFace wall, RoomGrid walk) {
        for (BlockFace onto : new BlockFace[]{wall, wall.turned(1), wall.turned(3)}) {
            if (walk.get(at[0] - onto.stepX(), at[1] - onto.stepZ(), 0) == 1) {
                return onto;
            }
        }
        return null;
    }

    /** Whether the steps and the landing after them lie on free floor right beside the walk. */
    private boolean takesFlight(int[] start, BlockFace uphill, BlockFace wall) {
        for (int step = 0; step <= up; step++) {
            int x = start[0] + step * uphill.stepX();
            int z = start[1] + step * uphill.stepZ();
            if (rings.get(x, z, 0) != width + 1 || !isFloor(x, z) || floor.isWay(x, z) || !isRim(x + wall.stepX(), z + wall.stepZ())) {
                return false;
            }
        }
        return leadsOn(start[0] + up * uphill.stepX() + wall.stepX(), start[1] + up * uphill.stepZ() + wall.stepZ());
    }

    /** Whether the column is level floor nothing else takes. */
    private boolean isFloor(int x, int z) {
        Basin basin = floor.basin();
        return floor.isOpen(x, z) && !floor.isRaised(x, z) && floor.step(x, z) == 0 && (basin == null || !basin.isIn(x, z) && !basin.isRail(x, z));
    }

    int up() {
        return up;
    }

    /** How many blocks wide it is, its railing included. */
    int width() {
        return width;
    }

    /** Whether it lies over the column; not over a raised end, which stays open to the ceiling. */
    boolean isDeck(int x, int z) {
        return deck.get(x, z, 0) == 1;
    }

    /** Whether one could fall off it there. */
    boolean isRim(int x, int z) {
        if (!isDeck(x, z)) {
            return false;
        }
        for (int[] step : RoomGrid.AROUND) {
            if (floor.isOpen(x + step[0], z + step[1]) && !isDeck(x + step[0], z + step[1])) {
                return true;
            }
        }
        return false;
    }

    /** Whether one steps onto it there. */
    boolean isGap(int x, int z) {
        Flight way = flight == null ? ladder : flight;
        int along = flight == null ? 0 : up;
        return x == way.x + along * way.uphill.stepX() + way.wall.stepX() && z == way.z + along * way.uphill.stepZ() + way.wall.stepZ();
    }

    /** Whether a post holds it up there: behind a ladder, at the corners and every few blocks from the middle of a side. */
    boolean isPost(int x, int z) {
        if (flight == null && isGap(x, z)) {
            return true;
        }
        if (!isRim(x, z) || rings.get(x, z) != width || floor.isWay(x, z) || isFoot(x, z)) {
            return false;
        }
        int sides = 0;
        for (BlockFace side : DungeonFloor.SIDES) {
            sides += floor.isOpen(x + side.stepX(), z + side.stepZ()) && !isDeck(x + side.stepX(), z + side.stepZ()) ? 1 : 0;
        }
        if (!floor.isRound() && sides != 1) {
            return sides == 0;
        }
        int offX = Math.abs(2 * x - inside.minX() - inside.maxX()) / 2;
        int offZ = Math.abs(2 * z - inside.minZ() - inside.maxZ()) / 2;
        boolean alongX = floor.isRound() ? offZ * inside.width() >= offX * inside.depth() : !isDeck(x, z - 1) || !isDeck(x, z + 1);
        int off = alongX ? offX : offZ;
        return off % POST_STEP == POST_STEP / 2;
    }

    /** Whether the way up is on the column. */
    boolean isClimb(int x, int z) {
        return climbs.get(x, z, 0) > 0;
    }

    /** Which step of the stairs is on the column, from 1; one more than the walk is high for the landing after them, 0 for none. */
    int step(int x, int z) {
        return flight == null ? 0 : climbs.get(x, z, 0);
    }

    /** Null for a ladder. */
    Flight flight() {
        return flight;
    }

    /** Null for stairs. */
    Flight ladder() {
        return flight == null ? ladder : null;
    }

    /** Where one starts to climb. */
    int[] foot() {
        Flight way = flight == null ? ladder : flight;
        return new int[]{way.x - way.uphill.stepX(), way.z - way.uphill.stepZ()};
    }

    boolean isFoot(int x, int z) {
        int[] foot = foot();
        return foot[0] == x && foot[1] == z;
    }

    /** Whether something may stand on the floor there without being in the way of whoever goes up. */
    boolean isFree(int x, int z) {
        return !isClimb(x, z) && !isFoot(x, z) && !isPost(x, z);
    }

    /** Whether a pillar may go through it there. */
    boolean takesPillar(int x, int z) {
        return !isClimb(x, z) && !isFoot(x, z) && !isGap(x, z) && (!isDeck(x, z) || rings.get(x, z) == width);
    }
}
