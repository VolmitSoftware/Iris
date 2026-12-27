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
import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/** What stands on every column inside a compound's walls, where there is still room, and how one walks through it. */
final class CompoundYard {
    static final int OUTER = 0;
    static final int INNER = 1;
    static final int FAR = 1_000;
    /** Free columns kept in front of every door. */
    private static final int APRON = 3;
    private static final int APRON_WIDTH = 5;
    private static final int MAX_CHECKS = 160;
    private static final int[][] AROUND = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    /** What a column is used for. */
    enum Use {
        OUTSIDE, WET, WALL, BUILT, BARRED, OPEN
    }

    private final LayoutBounds area;
    private final int depth;
    private final Use[] uses;
    private final byte[] wards;
    private final boolean[] kept;
    private final boolean[] passage;
    private final boolean[] way;
    private final int[] natural;
    private final int[][] toWall = new int[2][];
    private final int[] roomiest = new int[2];
    private final IntArrayList doors = new IntArrayList();
    private int entrance;
    /** The ways through it as it is; null until they are asked for. */
    private YardWays ways;

    /** An object that found its place. */
    record Stand(PieceDraw.Option option, LayoutBounds plot, int x, int z, BlockFace front, int ward) {
        int columnX(int ahead, int sideways) {
            return x + front.stepX() * (row() + ahead) + front.turned(1).stepX() * sideways;
        }

        int columnZ(int ahead, int sideways) {
            return z + front.stepZ() * (row() + ahead) + front.turned(1).stepZ() * sideways;
        }

        Stand moved(int byX, int byZ) {
            return new Stand(option, new LayoutBounds(plot.minX() + byX, plot.minZ() + byZ, plot.maxX() + byX, plot.maxZ() + byZ), x + byX, z + byZ, front, ward);
        }

        private int row() {
            return switch (front) {
                case NORTH -> z - plot.minZ();
                case EAST -> plot.maxX() - x;
                case WEST -> x - plot.minX();
                default -> plot.maxZ() - z;
            };
        }
    }

    /** Tells how well an object would stand somewhere, lower being better; {@link Double#MAX_VALUE} for not at all. */
    interface Taste {
        double cost(Stand stand);

        /** What an object costs for sure wherever it is moved to from a stand, which takes less to find out. */
        default Least least(Stand stand) {
            return (x, z) -> cost(stand.moved(x, z));
        }

        interface Least {
            double at(int x, int z);
        }
    }

    CompoundYard(LayoutBounds area, LayoutTerrain terrain) {
        this.area = area;
        this.depth = area.depth();
        int columns = area.width() * depth;
        this.uses = new Use[columns];
        this.wards = new byte[columns];
        this.kept = new boolean[columns];
        this.passage = new boolean[columns];
        this.way = new boolean[columns];
        this.natural = new int[columns];
        Arrays.fill(uses, Use.OUTSIDE);
        for (int index = 0; index < columns; index++) {
            natural[index] = terrain.ground(x(index), z(index));
        }
    }

    LayoutBounds area() {
        return area;
    }

    private int index(int x, int z) {
        return (x - area.minX()) * depth + z - area.minZ();
    }

    private int x(int index) {
        return area.minX() + index / depth;
    }

    private int z(int index) {
        return area.minZ() + index % depth;
    }

    Use use(int x, int z) {
        return area.contains(x, z) ? uses[index(x, z)] : Use.OUTSIDE;
    }

    int ward(int x, int z) {
        return wards[index(x, z)];
    }

    int natural(int x, int z) {
        return natural[index(Math.clamp(x, area.minX(), area.maxX()), Math.clamp(z, area.minZ(), area.maxZ()))];
    }

    boolean isWay(int x, int z) {
        return area.contains(x, z) && way[index(x, z)];
    }

    /** How many blocks the column is from the wall of a ward, {@link #FAR} outside of it. */
    int toWall(int ward, int x, int z) {
        return area.contains(x, z) ? toWall[ward][index(x, z)] : FAR;
    }

    /** How far every column is from the nearest one that is a wall's or outside, for {@link #room(int[], int, int)}. */
    int[] awayFromWalls() {
        return distances(index -> uses[index] != Use.WALL && uses[index] != Use.OUTSIDE);
    }

    /** The farthest any column of a ward is from its wall. */
    int widest(int ward) {
        return roomiest[ward];
    }

    /** Puts a wall into the yard: a ward's worth of open columns behind it, and nothing free where it stands. */
    void enclose(WallPlanner wall, int ward, LayoutTerrain terrain, int lane) {
        ways = null;
        for (int index = 0; index < uses.length; index++) {
            int x = x(index);
            int z = z(index);
            if (ward == OUTER && wall.isBehind(x, z) || ward == INNER && uses[index] != Use.OUTSIDE && (wall.isBehind(x, z) || wall.takes(x, z))) {
                uses[index] = terrain.isWater(x, z) ? Use.WET : wall.leavesOpen(x, z) ? Use.OPEN : Use.WALL;
                wards[index] = (byte) ward;
            }
        }
        toWall[ward] = distances(index -> uses[index] == Use.OPEN && wards[index] == ward);
        for (int distance : toWall[ward]) {
            roomiest[ward] = Math.max(roomiest[ward], distance);
        }
        if (ward == INNER) {
            int[] away = distances(index -> wards[index] != INNER);
            for (int index = 0; index < kept.length; index++) {
                kept[index] |= wards[index] == OUTER && away[index] <= lane;
            }
        }
    }

    private interface Columns {
        boolean contains(int index);
    }

    /** How far every one of the columns is from the nearest other one, counting diagonal steps as one; 0 for the others. */
    private int[] distances(Columns columns) {
        int[] distances = new int[uses.length];
        for (int index = 0; index < uses.length; index++) {
            distances[index] = columns.contains(index) ? FAR : 0;
        }
        // A shortest way can take all its steps back in the array before those ahead, so once each way is enough.
        for (int index = 0; index < uses.length; index++) {
            closeIn(distances, index, -1);
        }
        for (int index = uses.length - 1; index >= 0; index--) {
            closeIn(distances, index, 1);
        }
        return distances;
    }

    /** Lets a column be one farther than the nearest of the four beside it that lie {@code ahead} of it in the array. */
    private void closeIn(int[] distances, int index, int ahead) {
        int least = distances[index] - 1;
        if (least <= 0) {
            return;
        }
        int row = index % depth;
        int beside = index + ahead * depth;
        if (row + ahead >= 0 && row + ahead < depth) {
            least = Math.min(least, distances[index + ahead]);
        }
        if (beside >= 0 && beside < distances.length) {
            least = Math.min(least, distances[beside]);
            least = row > 0 ? Math.min(least, distances[beside - 1]) : least;
            least = row < depth - 1 ? Math.min(least, distances[beside + 1]) : least;
        }
        distances[index] = least + 1;
    }

    /** Keeps the way through a gate and the ground before its stairs free of buildings. */
    void openGate(WallPlanner wall, WallGate gate, IrisLayoutWall settings, int straight) {
        ways = null;
        WallCorner inside = wall.inside(gate);
        WallCorner outside = wall.outside(gate);
        int first = GateDrawing.first(settings);
        int last = GateDrawing.last(settings);
        for (int ahead = gate.ahead(inside.x(), inside.z()) - straight; ahead <= gate.ahead(outside.x(), outside.z()) + straight; ahead++) {
            boolean through = ahead >= gate.ahead(inside.x(), inside.z()) && ahead <= gate.ahead(outside.x(), outside.z());
            for (int sideways = first - GateDrawing.JAMB; sideways <= last + GateDrawing.JAMB; sideways++) {
                int x = gate.columnX(ahead, sideways);
                int z = gate.columnZ(ahead, sideways);
                if (!area.contains(x, z) || uses[index(x, z)] == Use.OUTSIDE) {
                    continue;
                }
                kept[index(x, z)] = true;
                if (through && sideways >= first && sideways <= last && uses[index(x, z)] != Use.WET) {
                    uses[index(x, z)] = Use.OPEN;
                    passage[index(x, z)] = true;
                }
            }
        }
        if (settings.isStairs()) {
            int back = gate.ahead(inside.x(), inside.z());
            for (int sideways = -settings.getHeight() - last - 9; sideways <= settings.getHeight() + last + 9; sideways++) {
                for (int ahead = back - 1; ahead <= 0; ahead++) {
                    int x = gate.columnX(ahead, sideways);
                    int z = gate.columnZ(ahead, sideways);
                    if (area.contains(x, z)) {
                        kept[index(x, z)] = true;
                    }
                }
            }
        }
    }

    /** Where people come in. Everything is reached from here. */
    void enterAt(WallCorner corner) {
        entrance = index(corner.x(), corner.z());
        passage[entrance] = true;
    }

    /** Lets nothing be built on the columns, which stay open. */
    void keep(LayoutBounds columns) {
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                if (area.contains(x, z)) {
                    kept[index(x, z)] = true;
                }
            }
        }
    }

    /** Lets nobody walk over the column. */
    void bar(int x, int z) {
        uses[index(x, z)] = Use.BARRED;
        ways = null;
    }

    boolean isOpen(LayoutBounds columns, int ward) {
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                if (use(x, z) != Use.OPEN || kept[index(x, z)] || wards[index(x, z)] != ward) {
                    return false;
                }
            }
        }
        return true;
    }

    /** How far every column of a ward is from the nearest one that is taken or kept. */
    int[] room(int ward) {
        return distances(index -> uses[index] == Use.OPEN && !kept[index] && wards[index] == ward);
    }

    int room(int[] room, int x, int z) {
        return area.contains(x, z) ? room[index(x, z)] : 0;
    }

    /** The best place in a ward for an object that leaves every door within reach; null when there is none. */
    Stand find(PieceDraw.Option option, int ward, int gap, Taste taste) {
        StandQueue stands = stands(option, ward, gap, taste);
        Stand stand = stands.next();
        for (int checks = 1; checks <= MAX_CHECKS && stand != null; checks++) {
            if (leavesWays(stand)) {
                return stand;
            }
            for (int skipped = 0; skipped <= checks / 8 && stand != null; skipped++) {
                stand = stands.next();
            }
        }
        return null;
    }

    /** Whether there is any such place, which nothing that is built or kept free later on makes room for. */
    boolean hasRoom(PieceDraw.Option option, int ward, int gap, Taste taste) {
        StandQueue stands = stands(option, ward, gap, taste);
        for (Stand stand = stands.next(); stand != null; stand = stands.next()) {
            if (leavesWays(stand)) {
                return true;
            }
        }
        return false;
    }

    /** Whether every door is still reached with the object there. */
    private boolean leavesWays(Stand stand) {
        return ways.leavesAll(stand.plot(), index(stand.columnX(1, 0), stand.columnZ(1, 0)), doors);
    }

    /** Every place in a ward that is free for an object; none when some door is not reached even without it. */
    private StandQueue stands(PieceDraw.Option option, int ward, int gap, Taste taste) {
        StandQueue stands = new StandQueue(taste);
        ways = ways == null ? ways() : ways;
        if (!ways.reachesAll(doors)) {
            return stands;
        }
        int[] taken = summed(index -> uses[index] != Use.OPEN || kept[index] || wards[index] != ward);
        int[] closed = summed(index -> uses[index] != Use.OPEN);
        int[] built = gap > 0 ? summed(index -> uses[index] == Use.BUILT) : null;
        for (int turn = 0; turn < 4; turn++) {
            BlockFace front = BlockFace.SOUTH.turned(turn);
            LayoutBounds plot = option.size().footprint(0, 0, front);
            Stand here = new Stand(option, plot, 0, 0, front, ward);
            LayoutBounds apron = apron(here);
            int across = plot.width() * (depth + 1);
            int along = plot.depth();
            stands.turn(here);
            for (int x = area.minX() - plot.minX(); x <= area.maxX() - plot.maxX(); x++) {
                int first = (x + plot.minX() - area.minX()) * (depth + 1) + plot.minZ() - area.minZ();
                for (int z = area.minZ() - plot.minZ(); z <= area.maxZ() - plot.maxZ(); z++) {
                    int corner = first + z;
                    if (taken[corner + across + along] - taken[corner + across] - taken[corner + along] + taken[corner] == 0
                            && count(closed, apron, x, z, 0) == 0 && (gap == 0 || count(built, plot, x, z, gap) == 0)) {
                        stands.add(x, z);
                    }
                }
            }
        }
        return stands;
    }

    private static LayoutBounds apron(Stand stand) {
        int side = Math.min(APRON_WIDTH, stand.front().stepX() == 0 ? stand.plot().width() : stand.plot().depth()) / 2;
        int nearX = stand.columnX(1, -side);
        int nearZ = stand.columnZ(1, -side);
        int farX = stand.columnX(APRON, side);
        int farZ = stand.columnZ(APRON, side);
        return new LayoutBounds(Math.min(nearX, farX), Math.min(nearZ, farZ), Math.max(nearX, farX), Math.max(nearZ, farZ));
    }

    void build(Stand stand, boolean entered) {
        cover(stand.plot(), Use.BUILT);
        if (ways != null) {
            ways.build(stand.plot());
        }
        if (entered) {
            keep(apron(stand));
            doors.add(index(stand.columnX(1, 0), stand.columnZ(1, 0)));
        }
    }

    private void cover(LayoutBounds plot, Use use) {
        for (int x = plot.minX(); x <= plot.maxX(); x++) {
            for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                uses[index(x, z)] = use;
            }
        }
    }

    /** Adds a place that has to stay within reach, like a door. */
    void visit(int x, int z) {
        doors.add(index(x, z));
    }

    private YardWays ways() {
        boolean[] open = new boolean[uses.length];
        for (int index = 0; index < open.length; index++) {
            open[index] = uses[index] == Use.OPEN;
        }
        return new YardWays(area, open, passage, entrance);
    }

    /** Numbers of marked columns in every rectangle that starts at the area's first corner. */
    private int[] summed(Columns columns) {
        int[] sums = new int[(area.width() + 1) * (depth + 1)];
        for (int x = 0; x < area.width(); x++) {
            for (int z = 0; z < depth; z++) {
                sums[(x + 1) * (depth + 1) + z + 1] = sums[x * (depth + 1) + z + 1] + sums[(x + 1) * (depth + 1) + z] - sums[x * (depth + 1) + z]
                        + (columns.contains(x * depth + z) ? 1 : 0);
            }
        }
        return sums;
    }

    private int count(int[] sums, LayoutBounds plot, int x, int z, int grown) {
        int fromX = Math.max(0, plot.minX() + x - grown - area.minX());
        int fromZ = Math.max(0, plot.minZ() + z - grown - area.minZ());
        int toX = Math.min(area.width(), plot.maxX() + x + grown - area.minX() + 1);
        int toZ = Math.min(depth, plot.maxZ() + z + grown - area.minZ() + 1);
        return toX <= fromX || toZ <= fromZ ? 1 : sums[toX * (depth + 1) + toZ] - sums[fromX * (depth + 1) + toZ] - sums[toX * (depth + 1) + fromZ]
                + sums[fromX * (depth + 1) + fromZ];
    }

    /**
     * Leads a path from every door to the entrance. Each joins the paths before it where that is shorter, bends around
     * what is in the way and keeps off walls.
     *
     * @param width how wide the paths are
     */
    void layWays(int width, LayoutNoise noise) {
        int[] clear = distances(index -> uses[index] == Use.OPEN);
        boolean[] trodden = new boolean[uses.length];
        trodden[entrance] = true;
        for (int index = 0; index < doors.size(); index++) {
            for (int at : route(doors.getInt(index), trodden, clear, width, noise)) {
                trodden[at] = true;
            }
        }
        double reach = width / 2D;
        int margin = (int) Math.ceil(reach);
        for (int index = 0; index < uses.length; index++) {
            for (int besideX = -margin; trodden[index] && besideX <= margin; besideX++) {
                for (int besideZ = -margin; besideZ <= margin; besideZ++) {
                    int x = x(index) + besideX;
                    int z = z(index) + besideZ;
                    if (Math.hypot(besideX, besideZ) < reach && use(x, z) == Use.OPEN) {
                        way[index(x, z)] = true;
                    }
                }
            }
        }
    }

    private int[] route(int door, boolean[] trodden, int[] clear, int width, LayoutNoise noise) {
        double[] effort = new double[uses.length];
        int[] from = new int[uses.length];
        Arrays.fill(effort, Double.MAX_VALUE);
        PriorityQueue<Step> next = new PriorityQueue<>(Comparator.comparingDouble(Step::effort).thenComparingInt(Step::index));
        effort[door] = 0;
        from[door] = -1;
        next.add(new Step(door, 0));
        while (!next.isEmpty()) {
            Step step = next.poll();
            if (step.effort() > effort[step.index()]) {
                continue;
            }
            if (trodden[step.index()]) {
                IntArrayList route = new IntArrayList();
                for (int at = step.index(); at >= 0; at = from[at]) {
                    route.add(at);
                }
                return route.toIntArray();
            }
            for (int[] side : AROUND) {
                int x = x(step.index()) + side[0];
                int z = z(step.index()) + side[1];
                if (use(x, z) != Use.OPEN || use(x, z(step.index())) != Use.OPEN || use(x(step.index()), z) != Use.OPEN) {
                    continue;
                }
                int index = index(x, z);
                double narrow = Math.max(0, width / 2 + 1 - clear[index]) * 1.6D;
                double climb = Math.abs(natural[index] - natural[step.index()]) * 0.8D;
                double effortThere = step.effort() + (side[0] != 0 && side[1] != 0 ? Math.sqrt(2) : 1) * (1 + narrow + noise.smooth(x, z, 5) * 0.7D) + climb;
                if (effortThere < effort[index]) {
                    effort[index] = effortThere;
                    from[index] = step.index();
                    next.add(new Step(index, effortThere));
                }
            }
        }
        return new int[0];
    }

    private record Step(int index, double effort) {
    }
}
