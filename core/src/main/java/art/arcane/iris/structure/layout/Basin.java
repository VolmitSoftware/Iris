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
import art.arcane.iris.pack.PackLimits;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The sunken middle of a room: which columns it takes and how deep they are, how one gets over it and out of it again. */
final class Basin {
    /** A dry one down to this depth has steps all around instead of a railing. */
    private static final int SHALLOW = 3;
    private static final int WIDEST_BRIDGE = 3;
    /** Islands take at most this share of a basin. */
    private static final double ISLANDS = 0.55D;
    private static final int ISLAND_SIZE = 3;
    private static final int SHORE = 3;
    private static final double SHORE_LINE = 0.36D;
    /** Whoever climbs the stairs needs this many of them behind before going under a bridge. */
    private static final int HEADROOM = 6;
    private static final int DECK = 1;
    private static final int DECK_SIDE = 2;
    private static final int PLANK = 3;
    private static final long ISLAND_SALT = 81L;
    private static final long SHORE_SALT = 83L;

    /**
     * One step of the stairs along the wall of a pit.
     *
     * @param down   how far under the floor it is, 0 for the first
     * @param uphill the side one climbs to
     */
    record Stair(int x, int z, int down, BlockFace uphill) {
    }

    private final DungeonFloor floor;
    private final LayoutBounds inside;
    private final int depth;
    private final String fluid;
    private final boolean stepped;
    private final boolean railed;
    /** How far a column is into the basin, 0 outside of it. */
    private final RoomGrid rings;
    /** How many blocks a column is dug out under the floor. */
    private final RoomGrid depths;
    private final RoomGrid decks;
    private final RoomGrid rails;
    /** Where the railing is open, for a bridge or the way down. */
    private final RoomGrid gaps;
    private final List<Stair> stairs = new ArrayList<>();
    private Stair ladder;
    /** Where one arrives at the bottom, one block beside the last stair or the ladder. */
    private int[] foot;

    private Basin(DungeonFloor floor, IrisDungeonBasin design, RoomGrid rings, int depth, boolean stepped, boolean railed) {
        this.floor = floor;
        this.inside = floor.inside();
        this.depth = depth;
        this.fluid = design.getFluid();
        this.stepped = stepped;
        this.railed = railed;
        this.rings = rings;
        this.depths = new RoomGrid(inside, 0);
        this.decks = new RoomGrid(inside, 0);
        this.rails = new RoomGrid(inside, 0);
        this.gaps = new RoomGrid(inside, 0);
    }

    /**
     * Null where the room has none, or is too small for one.
     *
     * @param walk how many blocks along the walls have to stay free
     */
    static Basin of(DungeonRoom room, DungeonFloor floor, int walk) {
        IrisDungeonBasin design = room.design().getBasin();
        if (design == null || room.depth() < PackLimits.MIN_DUNGEON_BASIN_DEPTH || floor.shape() == DungeonRoomShape.LABYRINTH) {
            return null;
        }
        boolean dry = design.getFluid() == null;
        boolean stepped = dry && room.depth() <= SHALLOW;
        boolean railed = !stepped && (dry || DungeonMaterials.isHot(design.getFluid()));
        int edge = Math.max(walk, Math.clamp(design.getEdge(), PackLimits.MIN_DUNGEON_BASIN_EDGE, PackLimits.MAX_DUNGEON_BASIN_EDGE)) + (railed ? 1 : 0);
        RoomGrid.Columns level = (x, z) -> floor.isOpen(x, z) && !floor.isRaised(x, z) && floor.step(x, z) == 0;
        RoomGrid walls = RoomGrid.depths(floor.inside(), level);
        boolean grown = floor.shape() == DungeonRoomShape.CAVERN;
        RoomGrid.Columns sunken = (x, z) -> {
            int away = walls.get(x, z, 0);
            if (floor.hasCore()) {
                return level.has(x, z) && floor.isInCore(x, z);
            }
            return away > edge && (!grown || away > edge + SHORE || PartNoise.patches(x, 0, z, SHORE, floor.seed() + SHORE_SALT) > SHORE_LINE);
        };
        RoomGrid shore = RoomGrid.reached(floor.inside(), floor.ways(), (x, z) -> level.has(x, z) && !sunken.has(x, z));
        boolean entered = floor.ways().stream().anyMatch(way -> shore.get(way[0], way[1]) == 1);
        // Ground nobody gets to around it goes down with it.
        RoomGrid rings = RoomGrid.depths(floor.inside(), (x, z) -> sunken.has(x, z) || entered && level.has(x, z) && shore.get(x, z) == 0);
        int[] widest = new int[1];
        rings.each((x, z) -> widest[0] = Math.max(widest[0], rings.get(x, z)));
        int depth = stepped ? Math.min(room.depth(), widest[0] - 1) : room.depth();
        if (widest[0] < 2 || depth < 1) {
            return null;
        }
        Basin basin = new Basin(floor, design, rings, depth, stepped, railed);
        basin.sink(grown && !dry);
        if (!stepped) {
            if (design.isBridge()) {
                basin.bridge(room);
            }
            if (design.getIslands() > 0) {
                basin.islands(Math.clamp(design.getIslands(), 0, 1), design.isBridge());
            }
            if (dry) {
                basin.climb();
                if (basin.foot == null) {
                    return null;
                }
                basin.fillPockets();
            }
        }
        if (railed) {
            basin.rail();
        }
        return basin;
    }

    /** @param sloping whether it gets deeper from the shore to the middle */
    private void sink(boolean sloping) {
        rings.each((x, z) -> {
            int ring = rings.get(x, z);
            double uneven = sloping ? PartNoise.patches(x, 1, z, SHORE, floor.seed() + SHORE_SALT) - 0.5D : 0;
            int deep = stepped ? Math.min(ring, depth) : sloping ? Math.clamp(Math.round(ring * 0.8D + 2 * uneven), 1, depth) : depth;
            depths.set(x, z, ring == 0 ? 0 : deep);
        });
    }

    /** Lays a deck from every door to the middle, and on to the far side where there is only one door. */
    private void bridge(DungeonRoom room) {
        room.ways().forEach((side, way) -> {
            Spread deck = way.width() <= WIDEST_BRIDGE ? way : Spread.of(way.width() % 2 == 0 ? WIDEST_BRIDGE - 1 : WIDEST_BRIDGE, false);
            int length = side.stepX() == 0 ? inside.depth() : inside.width();
            int reach = room.ways().size() == 1 ? length : length / 2 + 1 + deck.high();
            for (int step = 1; step <= reach; step++) {
                LayoutBounds row = deck.across(room.doorX(side, way) - side.stepX() * step, room.doorZ(side, way) - side.stepZ() * step, side);
                each(row, (x, z) -> {
                    if (isIn(x, z)) {
                        decks.set(x, z, DECK);
                    } else if (isRim(x, z)) {
                        gaps.set(x, z, 1);
                    }
                });
            }
        });
        if (railed) {
            rings.each((x, z) -> {
                if (isIn(x, z) && decks.get(x, z) == 0 && isBeside(x, z, (nearX, nearZ) -> decks.get(nearX, nearZ, 0) == DECK)) {
                    decks.set(x, z, DECK_SIDE);
                }
            });
        }
        int[] free = new int[2];
        rings.each((x, z) -> free[decks.get(x, z) == 0 ? 0 : 1] += isIn(x, z) ? 1 : 0);
        if (free[0] < free[1]) {
            decks.each((x, z) -> decks.set(x, z, 0));
            gaps.each((x, z) -> gaps.set(x, z, 0));
        }
    }

    private void islands(double share, boolean joined) {
        List<int[]> open = new ArrayList<>();
        rings.each((x, z) -> {
            if (rings.get(x, z) > 1 && decks.get(x, z) == 0 && !isBeside(x, z, this::isDecked)) {
                open.add(new int[]{x, z});
            }
        });
        open.sort(Comparator.<int[]>comparingDouble(cell -> -PartNoise.patches(cell[0], 0, cell[1], ISLAND_SIZE, floor.seed() + ISLAND_SALT)).thenComparingInt(cell -> cell[0]).thenComparingInt(cell -> cell[1]));
        for (int[] cell : open.subList(0, (int) Math.round(share * ISLANDS * open.size()))) {
            depths.set(cell[0], cell[1], 0);
        }
        if (joined) {
            RoomGrid ashore = ashore();
            for (int[] cell : open) {
                if (isIsland(cell[0], cell[1]) && ashore.get(cell[0], cell[1]) == 0) {
                    plank(cell, ashore);
                    ashore = ashore();
                }
            }
        }
    }

    /** Everything one gets to on foot without going down. */
    private RoomGrid ashore() {
        List<int[]> starts = new ArrayList<>();
        rings.each((x, z) -> {
            if (floor.isOpen(x, z) && !isIn(x, z)) {
                starts.add(new int[]{x, z});
            }
        });
        return RoomGrid.reached(inside, starts, (x, z) -> floor.isOpen(x, z) && (depths.get(x, z) == 0 || isDecked(x, z)));
    }

    /** Lays planks from an island straight to whatever is nearest that one gets to already. */
    private void plank(int[] island, RoomGrid ashore) {
        int nearest = Integer.MAX_VALUE;
        BlockFace way = null;
        for (BlockFace side : DungeonFloor.SIDES) {
            int length = 1;
            while (ashore.get(island[0] + side.stepX() * length, island[1] + side.stepZ() * length, 1) == 0) {
                length++;
            }
            if (length < nearest && inside.contains(island[0] + side.stepX() * length, island[1] + side.stepZ() * length)) {
                nearest = length;
                way = side;
            }
        }
        for (int step = 1; way != null && step < nearest; step++) {
            int x = island[0] + way.stepX() * step;
            int z = island[1] + way.stepZ() * step;
            if (depths.get(x, z) > 0) {
                decks.set(x, z, PLANK);
            }
        }
        if (way != null && isRim(island[0] + way.stepX() * nearest, island[1] + way.stepZ() * nearest)) {
            gaps.set(island[0] + way.stepX() * nearest, island[1] + way.stepZ() * nearest, 1);
        }
    }

    /** Finds a place for stairs down along the wall, or for a ladder where they do not fit. */
    private void climb() {
        List<int[]> starts = new ArrayList<>();
        rings.each((x, z) -> {
            if (rings.get(x, z) == 1 && isPit(x, z)) {
                starts.add(new int[]{x, z});
            }
        });
        starts.sort(Comparator.<int[]>comparingDouble(cell -> PartNoise.hash(cell[0], 0, cell[1], floor.seed())).thenComparingInt(cell -> cell[0]).thenComparingInt(cell -> cell[1]));
        RoomGrid walk = RoomGrid.reached(inside, floor.ways(), (x, z) -> floor.isOpen(x, z) && (isIn(x, z) ? isCrossing(x, z) : !isRim(x, z) || gaps.get(x, z) == 1));
        for (int[] start : starts) {
            for (BlockFace side : DungeonFloor.SIDES) {
                BlockFace out = side.opposite();
                if (!isRim(start[0] + out.stepX(), start[1] + out.stepZ()) || !leadsTo(walk, start, out)) {
                    continue;
                }
                for (int turn = -1; turn <= 1; turn += 2) {
                    List<Stair> flight = flight(start, side, side.turned(turn));
                    if (flight != null) {
                        stairs.addAll(flight);
                        flight.forEach(stair -> depths.set(stair.x, stair.z, stair.down + 1));
                        open(start, out);
                        return;
                    }
                }
                if (ladder == null && isPit(start[0] + side.stepX(), start[1] + side.stepZ())) {
                    ladder = new Stair(start[0], start[1], 0, out);
                    foot = new int[]{start[0] + side.stepX(), start[1] + side.stepZ()};
                }
            }
        }
        if (ladder != null) {
            open(new int[]{ladder.x, ladder.z}, ladder.uphill);
        }
    }

    /** Whether one gets from the edge straight to where people walk. */
    private boolean leadsTo(RoomGrid walk, int[] start, BlockFace out) {
        int x = start[0] + out.stepX();
        int z = start[1] + out.stepZ();
        while (isRim(x, z)) {
            x += out.stepX();
            z += out.stepZ();
        }
        return walk.get(x, z, 0) == 1 && !isIn(x, z) && floor.step(x, z) == 0 && !floor.isRaised(x, z);
    }

    private void open(int[] start, BlockFace out) {
        for (int x = start[0] + out.stepX(), z = start[1] + out.stepZ(); isRim(x, z); x += out.stepX(), z += out.stepZ()) {
            gaps.set(x, z, 1);
        }
    }

    /** Fills what one could fall into but not get out of again. */
    private void fillPockets() {
        RoomGrid reached = RoomGrid.reached(inside, List.of(foot), this::isDeep);
        rings.each((x, z) -> {
            if (isDeep(x, z) && reached.get(x, z) == 0) {
                depths.set(x, z, 0);
                decks.set(x, z, 0);
            }
        });
    }

    /** Whether the column goes down to the bottom, and no stairs or ladder take it. */
    boolean isDeep(int x, int z) {
        return depths.get(x, z, 0) == depth && !isStairs(x, z) && !isLadder(x, z);
    }

    private boolean isLadder(int x, int z) {
        Stair climbed = ladder();
        return climbed != null && climbed.x == x && climbed.z == z;
    }

    /** Stairs from the rim down to the bottom, always along the wall; null when they do not fit. */
    private List<Stair> flight(int[] start, BlockFace in, BlockFace along) {
        List<Stair> flight = new ArrayList<>();
        int x = start[0];
        int z = start[1];
        BlockFace uphill = in.opposite();
        BlockFace ahead = along;
        for (int down = 0; down < depth; down++) {
            int atX = x;
            int atZ = z;
            if (rings.get(x, z, 0) != 1 || depths.get(x, z) != depth || flight.stream().anyMatch(stair -> stair.x == atX && stair.z == atZ) || down < HEADROOM && isDecked(x, z)) {
                return null;
            }
            flight.add(new Stair(x, z, down, uphill));
            BlockFace next = null;
            for (BlockFace side : new BlockFace[]{ahead, ahead.turned(1), ahead.turned(-1)}) {
                int nextX = x + side.stepX();
                int nextZ = z + side.stepZ();
                if (next == null && rings.get(nextX, nextZ, 0) == 1 && flight.stream().noneMatch(stair -> stair.x == nextX && stair.z == nextZ)) {
                    next = side;
                }
            }
            if (next == null) {
                return null;
            }
            x += next.stepX();
            z += next.stepZ();
            uphill = next.opposite();
            ahead = next;
        }
        int footX = x;
        int footZ = z;
        if (depths.get(x, z) != depth || flight.stream().anyMatch(stair -> stair.x == footX && stair.z == footZ)) {
            return null;
        }
        foot = new int[]{x, z};
        return flight;
    }

    /** Fences off everything one could fall down from, except where a bridge or the way down starts. */
    private void rail() {
        rings.each((x, z) -> {
            if (isRim(x, z) && !isGap(x, z)) {
                rails.set(x, z, 1);
            }
        });
    }

    /** Whether one steps from the column onto a bridge or on the way down. */
    boolean isGap(int x, int z) {
        return stepped ? isRim(x, z) && floor.isWay(x, z) : gaps.get(x, z, 0) == 1;
    }

    /** Whether the column is floor right at the edge of the basin. */
    boolean isRim(int x, int z) {
        if (!floor.isOpen(x, z) || isIn(x, z)) {
            return false;
        }
        for (int[] step : RoomGrid.AROUND) {
            if (isIn(x + step[0], z + step[1])) {
                return true;
            }
        }
        return false;
    }

    private static boolean isBeside(int x, int z, RoomGrid.Columns wanted) {
        for (BlockFace side : DungeonFloor.SIDES) {
            if (wanted.has(x + side.stepX(), z + side.stepZ())) {
                return true;
            }
        }
        return false;
    }

    private static void each(LayoutBounds columns, RoomGrid.Column visitor) {
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                visitor.at(x, z);
            }
        }
    }

    /** Whether the column belongs to it, islands and bridges included. */
    boolean isIn(int x, int z) {
        return rings.get(x, z, 0) > 0;
    }

    /** How far into it a column is, counted from 1 at its edge. */
    int ring(int x, int z) {
        return rings.get(x, z, 0);
    }

    /** How many blocks a column is open under the floor of the room. */
    int depth(int x, int z) {
        return depths.get(x, z, 0);
    }

    /** How deep it is where it is deepest. */
    int depth() {
        return depth;
    }

    /** What it is filled with; null for nothing. */
    String fluid() {
        return fluid;
    }

    /** Whether what fills it sets wood on fire. */
    boolean isHot() {
        return DungeonMaterials.isHot(fluid);
    }

    /** Whether steps lead down into it from all sides. */
    boolean isStepped() {
        return stepped;
    }

    boolean isStep(int x, int z) {
        return stepped && isIn(x, z) && ring(x, z) <= depth;
    }

    private boolean isPit(int x, int z) {
        return depths.get(x, z, 0) > 0 && decks.get(x, z) == 0;
    }

    private boolean isIsland(int x, int z) {
        return isIn(x, z) && depths.get(x, z) == 0;
    }

    /** Whether boards lie over the column, the sides of a bridge included. */
    boolean isDecked(int x, int z) {
        return decks.get(x, z, 0) != 0;
    }

    /** Whether one walks over the column without going down. */
    boolean isCrossing(int x, int z) {
        return decks.get(x, z, 0) == DECK;
    }

    /** Whether a single board leads over it to an island. */
    boolean isPlank(int x, int z) {
        return decks.get(x, z, 0) == PLANK;
    }

    boolean isDeckSide(int x, int z) {
        return decks.get(x, z, 0) == DECK_SIDE;
    }

    boolean isRail(int x, int z) {
        return rails.get(x, z, 0) == 1;
    }

    /** The stairs down, from the top. */
    List<Stair> stairs() {
        return stairs;
    }

    /** The place of a ladder instead of stairs; null for none. */
    Stair ladder() {
        return stairs.isEmpty() ? ladder : null;
    }

    /** Whether the column is dry ground at the bottom. */
    boolean isBed(int x, int z) {
        return fluid == null && isIn(x, z) && !isStep(x, z) && isDeep(x, z);
    }

    /** Whether one comes to the bottom on the column. */
    boolean isFoot(int x, int z) {
        return stepped ? ring(x, z) == depth + 1 && floor.isWay(x, z) : foot != null && foot[0] == x && foot[1] == z;
    }

    /** Whether one gets from the foot of the way down to all of the bottom that stays free; always where steps lead down from all sides. */
    boolean isOpenAtTheBottom(RoomGrid.Columns free) {
        if (foot == null) {
            return true;
        }
        RoomGrid.Columns bed = (x, z) -> isBed(x, z) && free.has(x, z);
        return DungeonFloor.missed(RoomGrid.reached(inside, List.of(foot), bed), bed) <= DungeonFloor.NOOK;
    }

    /** Whether one gets across the column, over a bridge or down some steps and up again. */
    boolean isPassable(int x, int z) {
        return stepped || isCrossing(x, z);
    }

    /** Whether an object could stand on the column: beside the basin, or at its bottom with a way around it. */
    boolean takesObject(int x, int z) {
        return isIn(x, z) ? isBed(x, z) && ring(x, z) >= (stepped ? depth + 2 : 2) && !isDecked(x, z) && !isFoot(x, z) : !isRail(x, z) && !isAtGap(x, z);
    }

    /** Whether a pillar could stand on the column, from the bottom up when it is in the basin. */
    boolean takesPillar(int x, int z) {
        boolean open = isIn(x, z) ? depths.get(x, z) > 0 && (stepped || !isStairs(x, z)) : !isRail(x, z);
        return open && !isDecked(x, z) && !isAtGap(x, z) && !isFoot(x, z) && !isLadder(x, z);
    }

    /** Whether one comes by on the way to a bridge or down. */
    private boolean isAtGap(int x, int z) {
        return isGap(x, z) || isBeside(x, z, this::isGap);
    }

    private boolean isStairs(int x, int z) {
        return stairs.stream().anyMatch(stair -> stair.x == x && stair.z == z);
    }

    /** Places for pillars around it, the same number to every side of the middle. */
    List<int[]> arcade(int step) {
        List<int[]> rim = new ArrayList<>();
        rings.each((x, z) -> {
            if (isRim(x, z)) {
                rim.add(new int[]{x, z});
            }
        });
        double middleX = (inside.minX() + inside.maxX()) / 2D;
        double middleZ = (inside.minZ() + inside.maxZ()) / 2D;
        int count = Math.max(1, Math.round(rim.size() / (4F * step))) * 4;
        List<int[]> places = new ArrayList<>();
        for (int index = 0; index < count && !rim.isEmpty(); index++) {
            double angle = 2 * Math.PI * (index + 0.5D) / count;
            int[] nearest = rim.stream().min(Comparator.comparingDouble(cell -> {
                double off = Math.abs(Math.atan2(cell[1] - middleZ, cell[0] - middleX) - angle) % (2 * Math.PI);
                return Math.min(off, 2 * Math.PI - off);
            })).orElseThrow();
            if (!isGap(nearest[0], nearest[1]) && !floor.isWay(nearest[0], nearest[1])) {
                places.add(nearest);
            }
        }
        return places;
    }
}
