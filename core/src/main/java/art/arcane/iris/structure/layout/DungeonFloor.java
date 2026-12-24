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
import art.arcane.iris.pack.PackLimits;

import java.util.ArrayList;
import java.util.List;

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
    private static final int DOOR_REACH = 2;
    /** Columns that may be out of reach behind something. */
    static final int NOOK = 2;

    private final LayoutBounds inside;
    private final BlockFace ahead;
    private final DungeonRoomShape shape;
    private final RoomOutline outline;
    private final long seed;
    private final RoomGrid open;
    private final boolean[] way;
    private final boolean[] pillar;
    private final boolean[] taken;
    private final int platform;
    private final int steps;
    private final int pillarStep;
    private final boolean plain;
    /** Half blocks the ground rises over the floor. */
    private RoomGrid ground;
    /** How high it is over the floor. */
    private RoomGrid tops;
    private Basin basin;
    private Gallery gallery;

    private DungeonFloor(DungeonRoom room, DungeonSetting set) {
        IrisDungeonRoom design = room.design();
        this.inside = room.walls().grown(-1);
        this.ahead = room.ahead();
        this.shape = design.getShape();
        this.outline = new RoomOutline(room, set.spread);
        this.seed = room.seed(set.context.seed());
        this.open = outline.open(seed);
        int cells = inside.width() * inside.depth();
        this.way = new boolean[cells];
        this.pillar = new boolean[cells];
        this.taken = new boolean[cells];
        int length = along(inside);
        this.steps = (!room.isRough() || design.getDais() != null) && length >= PLATFORM_FROM ? dais(room) : 0;
        this.platform = steps == 0 ? 0 : Math.clamp(length / 3, MIN_PLATFORM, MAX_PLATFORM) + steps - 1;
        this.pillarStep = design.getPillars() == null ? PILLAR_STEP : Math.clamp(design.getPillars(), PackLimits.MIN_DUNGEON_PILLARS, PackLimits.MAX_DUNGEON_PILLARS) + 1;
        this.plain = design.getCeiling() == null && shape.compareTo(DungeonRoomShape.OCTAGON) < 0;
        this.ground = new RoomGrid(inside, 0);
        this.tops = new RoomGrid(inside, room.height());
    }

    private static int dais(DungeonRoom room) {
        Integer steps = room.design().getDais();
        if (room.design().getShape() == DungeonRoomShape.LABYRINTH || room.design().getShape() == DungeonRoomShape.RING) {
            return 0;
        }
        return steps == null ? room.isEnd() ? 1 : 0 : Math.clamp(steps, PackLimits.MIN_DUNGEON_DAIS, PackLimits.MAX_DUNGEON_DAIS);
    }

    static DungeonFloor of(DungeonRoom room, DungeonSetting set) {
        DungeonFloor floor = new DungeonFloor(room, set);
        floor.keepWays(room);
        if (floor.shape == DungeonRoomShape.CAVERN) {
            floor.grow(room);
        } else {
            Gallery gallery = Gallery.of(room, floor);
            floor.basin = Basin.of(room, floor, gallery == null ? 0 : gallery.width() + 1);
            floor.gallery = gallery != null && gallery.climb() ? gallery : null;
            floor.tops = RoomCeiling.tops(room, floor, floor.outline);
        }
        floor.pillars(room, set.spread);
        return floor;
    }

    private void grow(DungeonRoom room) {
        List<int[]> ways = ways();
        GrownCave.tidy(open, ways);
        basin = Basin.of(room, this, 0);
        List<int[]> level = new ArrayList<>(ways);
        each((x, z) -> {
            if (isRaised(x, z) || step(x, z) > 0 || basin != null && (basin.isIn(x, z) || basin.isRim(x, z))) {
                level.add(new int[]{x, z});
            }
        });
        ground = GrownCave.ground(open, level, room.height(), seed);
        DungeonCeiling ceiling = room.design().getCeiling();
        if (ceiling != DungeonCeiling.FLAT && ceiling != DungeonCeiling.BEAMS) {
            tops = GrownCave.tops(open, ground, room.height(), ceiling == DungeonCeiling.VAULT || ceiling == DungeonCeiling.DOME, seed);
            int door = room.doorHeight();
            ways.forEach(column -> tops.set(column[0], column[1], Math.max(tops.get(column[0], column[1]), door)));
        }
    }

    /** The columns between the doors and the middle; the middle itself when there are no doors. */
    List<int[]> ways() {
        List<int[]> ways = new ArrayList<>();
        each((x, z) -> {
            if (isWay(x, z)) {
                ways.add(new int[]{x, z});
            }
        });
        if (ways.isEmpty()) {
            ways.add(new int[]{(inside.minX() + inside.maxX()) / 2, (inside.minZ() + inside.maxZ()) / 2});
        }
        return ways;
    }

    /** The straight lines from every way in to the middle, where nothing may stand. */
    private void keepWays(DungeonRoom room) {
        room.ways().forEach((side, spread) -> {
            int x = room.doorX(side, spread);
            int z = room.doorZ(side, spread);
            int reach = switch (shape) {
                case LABYRINTH -> DOOR_REACH + 1;
                case RING -> outline.walk() == 0 ? toMiddle(side, spread) : outline.walk() + 1;
                default -> toMiddle(side, spread);
            };
            for (int step = 1; step <= reach; step++) {
                LayoutBounds row = spread.across(x - side.stepX() * step, z - side.stepZ() * step, side);
                for (int rowX = row.minX(); rowX <= row.maxX(); rowX++) {
                    for (int rowZ = row.minZ(); rowZ <= row.maxZ(); rowZ++) {
                        if (inside.contains(rowX, rowZ)) {
                            open.set(rowX, rowZ, 1);
                            way[index(rowX, rowZ)] = true;
                        }
                    }
                }
            }
        });
    }

    private int toMiddle(BlockFace side, Spread spread) {
        return (side.stepX() == 0 ? inside.depth() : inside.width()) / 2 + 2 + spread.high();
    }

    private void pillars(DungeonRoom room, Spread spread) {
        if (basin != null && hasCore()) {
            if (pillarStep > 1 && (!room.isRough() || room.design().getPillars() != null)) {
                basin.arcade(pillarStep).forEach(column -> pillar[index(column[0], column[1])] = gallery == null || gallery.takesPillar(column[0], column[1]));
            }
            return;
        }
        if (room.design().getPillars() != null) {
            colonnade(spread);
            return;
        }
        if (room.isRough()) {
            return;
        }
        int width = inside.width() + inside.depth() - along(inside);
        int length = along(inside);
        int lateral = switch (shape) {
            case HALL, APSE -> Math.max((spread.width() + 1) / 2 + 1, Math.round(width / 4F));
            case RECTANGLE, ROUND, OCTAGON -> Math.min(width, length) >= PILLARED ? Math.round(width / 4F) : 0;
            case CROSS, RING, CAVERN, LABYRINTH -> 0;
        };
        if (lateral == 0 || 2 * lateral + 4 > width) {
            return;
        }
        int free = length - platform;
        int rows = isHall() ? Math.max(1, (free - 1) / PILLAR_STEP) : 2;
        double step = isHall() ? PILLAR_STEP : length / 2D;
        double first = (free - 1 - (rows - 1) * step) / 2D;
        for (int row = 0; row < rows; row++) {
            int along = (int) Math.round(first + row * step);
            for (int side = -1; side <= 1; side += 2) {
                pillarAt(offMiddle(width, side * lateral), along);
            }
        }
    }

    /** A grid of pillars, set out from the middle of the room so that nobody walks into one. */
    private void colonnade(Spread spread) {
        if (pillarStep == 1 || shape == DungeonRoomShape.LABYRINTH) {
            return;
        }
        int width = inside.width() + inside.depth() - along(inside);
        int free = along(inside) - platform;
        int first = Math.max(Math.ceilDiv(pillarStep, 2), spread.width() / 2 + 1);
        for (int aside = first; aside < width / 2; aside += pillarStep) {
            for (int along = Math.ceilDiv(pillarStep, 2); along < Math.ceilDiv(free, 2); along += pillarStep) {
                for (int corner = 0; corner < 4; corner++) {
                    pillarAt(offMiddle(width, corner % 2 == 0 ? aside : -aside), offMiddle(free, corner < 2 ? along : -along));
                }
            }
        }
    }

    /** The offset that lies as far off the middle of a side to either hand. */
    private static int offMiddle(int side, int off) {
        double at = (side - 1) / 2D + off;
        return (int) (off < 0 ? Math.ceil(at) : Math.floor(at));
    }

    private void pillarAt(int aside, int along) {
        int x = ahead.stepX() == 0 ? inside.minX() + aside : fromEntry(along, true);
        int z = ahead.stepX() == 0 ? fromEntry(along, false) : inside.minZ() + aside;
        if (isOpen(x, z) && !isWay(x, z) && isAwayFromWalls(x, z) && step(x, z) == 0 && (basin == null || basin.takesPillar(x, z)) && (gallery == null || gallery.takesPillar(x, z))) {
            pillar[index(x, z)] = true;
            pillar[index(x, z)] = basin == null || basin.isOpenAtTheBottom((nearX, nearZ) -> !isPillar(nearX, nearZ));
        }
    }

    private boolean isHall() {
        return shape == DungeonRoomShape.HALL || shape == DungeonRoomShape.APSE;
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
        boolean plain = shape == DungeonRoomShape.RING || shape == DungeonRoomShape.CAVERN || shape == DungeonRoomShape.LABYRINTH;
        if (platform > 0 || plain || Math.min(inside.width(), inside.depth()) < PATTERNED) {
            return false;
        }
        int away = (Math.abs(2 * x - inside.minX() - inside.maxX()) + Math.abs(2 * z - inside.minZ() - inside.maxZ())) / 2;
        return away == DIAMOND || away == 0;
    }

    private boolean hasPillarBeside(int x, int z) {
        BlockFace[] sides = isHall() ? new BlockFace[]{ahead, ahead.opposite()} : new BlockFace[0];
        for (BlockFace side : sides) {
            for (int step = 0; step < pillarStep; step++) {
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

    /** Whether nothing about the room is out of the ordinary: a level ceiling the dungeon chose, over an old plan. */
    boolean isPlain() {
        return plain;
    }

    /** Whether no beam could go from one side to the other: rock stands in between, or the walls are uneven. */
    boolean isBroken() {
        return shape == DungeonRoomShape.RING && basin == null || shape == DungeonRoomShape.LABYRINTH || shape == DungeonRoomShape.CAVERN;
    }

    /** How many rows a column lies before or behind the middle of the room. */
    int rowsOffMiddle(int x, int z) {
        return Math.abs(2 * behindEntry(x, z) - along(inside) + 1) / 2;
    }

    /** How many blocks a column lies east of the middle of the room. */
    int offMiddleX(int x) {
        return x - Math.floorDiv(inside.minX() + inside.maxX(), 2);
    }

    /** How many blocks a column lies south of the middle of the room. */
    int offMiddleZ(int z) {
        return z - Math.floorDiv(inside.minZ() + inside.maxZ(), 2);
    }

    /** Whether its walls curve or run at a slant. */
    boolean isRound() {
        return shape != DungeonRoomShape.RECTANGLE && shape != DungeonRoomShape.HALL && shape != DungeonRoomShape.CROSS;
    }

    /** Whether a column lies on the line through the middle of the room one walks in on. */
    boolean isInLine(int x, int z) {
        return (ahead.stepX() == 0 ? outline.offX(x) : outline.offZ(z)) < 1;
    }

    void each(RoomGrid.Column visitor) {
        open.each((x, z) -> {
            if (isOpen(x, z)) {
                visitor.at(x, z);
            }
        });
    }

    /** The columns between the walls. */
    LayoutBounds inside() {
        return inside;
    }

    boolean isOpen(int x, int z) {
        return open.get(x, z, 0) == 1;
    }

    DungeonRoomShape shape() {
        return shape;
    }

    /** Seeds what is uneven about the room. */
    long seed() {
        return seed;
    }

    /** Whether the column belongs to the massive core of a RING. */
    boolean isCore(int x, int z) {
        return inside.contains(x, z) && !isOpen(x, z) && outline.isCore(x, z);
    }

    /** Whether the room is a RING with space for a core. */
    boolean hasCore() {
        return outline.walk() > 0;
    }

    /** Whether the column lies where a RING has its core, massive or not. */
    boolean isInCore(int x, int z) {
        return outline.isCore(x, z);
    }

    /** Null when the floor is level. */
    Basin basin() {
        return basin;
    }

    /** Null when there is none. */
    Gallery gallery() {
        return gallery;
    }

    /** How many blocks something on the floor of a column may be high. */
    int headroom(int x, int z) {
        return isUnderGallery(x, z) ? gallery.up() - 1 : tops.get(x, z);
    }

    /** How many blocks over the floor of the room the highest place to stand in a column is. */
    int standing(int x, int z) {
        return isUnderGallery(x, z) || gallery != null && gallery.isClimb(x, z) ? gallery.up() : Math.ceilDiv(Math.max(0, ground(x, z)), 2);
    }

    boolean isUnderGallery(int x, int z) {
        return gallery != null && gallery.isDeck(x, z);
    }

    boolean isInBasin(int x, int z) {
        return basin != null && basin.isIn(x, z);
    }

    /** How many half blocks the ground lies over the floor of the room. */
    int ground(int x, int z) {
        return ground.get(x, z);
    }

    /** How many blocks are free over the floor of the room; {@code outside} where the column is not open. */
    int top(int x, int z, int outside) {
        return isOpen(x, z) ? tops.get(x, z) : outside;
    }

    /** How high it is in the highest of the columns beside one. */
    int highestBeside(int x, int z) {
        int highest = 0;
        for (BlockFace side : SIDES) {
            highest = Math.max(highest, top(x + side.stepX(), z + side.stepZ(), 0));
        }
        return highest;
    }

    int top(int x, int z) {
        return tops.get(x, z);
    }

    /** How high it is wherever the floor is level, over all the columns. */
    int lowestTop() {
        int[] lowest = {Integer.MAX_VALUE};
        open.each((x, z) -> lowest[0] = isOpen(x, z) && ground(x, z) == 0 ? Math.min(lowest[0], tops.get(x, z)) : lowest[0]);
        return lowest[0];
    }

    boolean isPillar(int x, int z) {
        return inside.contains(x, z) && pillar[index(x, z)];
    }

    /** Whether the column lies between a door and the middle of the room. */
    boolean isWay(int x, int z) {
        return inside.contains(x, z) && way[index(x, z)];
    }

    /** How many blocks the far end lies over the floor; 0 when it is level. */
    int dais() {
        return steps;
    }

    /** Whether the column is on the raised far end. */
    boolean isRaised(int x, int z) {
        return platform > 0 && isOpen(x, z) && behindEntry(x, z) >= along(inside) - platform + steps;
    }

    /** Which of the steps up to the far end the column is, counted from 1; 0 for none. */
    int step(int x, int z) {
        int step = behindEntry(x, z) - (along(inside) - platform) + 1;
        return platform > 0 && isOpen(x, z) && step >= 1 && step <= steps ? step : 0;
    }

    /** Whether the column is the first behind the steps. */
    boolean isRim(int x, int z) {
        return isRaised(x, z) && step(x - ahead.stepX(), z - ahead.stepZ()) == steps;
    }

    boolean isTaken(int x, int z) {
        return inside.contains(x, z) && taken[index(x, z)];
    }

    /** Whether something could still stand on the column, or in a dry basin at its bottom. */
    boolean isFree(int x, int z) {
        return isOpen(x, z) && !isPillar(x, z) && step(x, z) == 0 && ground(x, z) == 0 && !taken[index(x, z)] && (basin == null || basin.takesObject(x, z)) && (gallery == null || gallery.isFree(x, z));
    }

    /** How many blocks over the floor of the room something on the column stands, negative at the bottom of a basin. */
    int level(int x, int z) {
        return isRaised(x, z) ? steps : isInBasin(x, z) ? -basin.depth() : 0;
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

    /** Whether one still gets from any way in to any other with the columns blocked, and in a room of narrow paths or with a basin to all of its floor. */
    boolean staysPassable(DungeonRoom room, LayoutBounds blocked) {
        RoomGrid.Columns free = (x, z) -> !blocked.contains(x, z) && (isInBasin(x, z) ? !isPillar(x, z) && basin.isPassable(x, z)
                : isFree(x, z) || gallery != null && gallery.isFoot(x, z));
        List<int[]> doors = new ArrayList<>();
        for (BlockFace side : SIDES) {
            Spread spread = room.ways().get(side);
            if (spread != null) {
                doors.add(new int[]{room.doorX(side, spread) - 2 * side.stepX(), room.doorZ(side, spread) - 2 * side.stepZ()});
            }
        }
        if (basin != null && !basin.isOpenAtTheBottom((x, z) -> !blocked.contains(x, z) && !isTaken(x, z) && !isPillar(x, z))) {
            return false;
        }
        if (gallery != null) {
            doors.add(gallery.foot());
        }
        if (doors.isEmpty()) {
            return true;
        }
        RoomGrid reached = RoomGrid.reached(inside, doors.subList(0, 1), free);
        if (doors.stream().anyMatch(door -> reached.get(door[0], door[1]) == 0)) {
            return false;
        }
        return basin == null && shape != DungeonRoomShape.RING && shape != DungeonRoomShape.LABYRINTH || missed(reached, free) <= NOOK;
    }

    /** How many of the wanted columns were not reached. */
    static int missed(RoomGrid reached, RoomGrid.Columns wanted) {
        int[] missed = new int[1];
        reached.each((x, z) -> missed[0] += wanted.has(x, z) && reached.get(x, z) == 0 ? 1 : 0);
        return missed[0];
    }

    private int index(int x, int z) {
        return (x - inside.minX()) * inside.depth() + z - inside.minZ();
    }
}
