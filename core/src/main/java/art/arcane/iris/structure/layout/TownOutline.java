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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

/**
 * The line a wall around a town takes: a closed loop on dry land. Where the town lies on both
 * banks of a river the loop crosses it; what lies beyond wider water stays outside.
 *
 * @param corners   where it turns, in order around the town; the last one joins the first
 * @param crossings the roads that lead out through it
 */
record TownOutline(List<WallCorner> corners, List<Crossing> crossings) {
    /** Blocks between two cells the built land is measured in. */
    private static final int CELL = 2;
    private static final int EMPTY_EDGE = 3;
    /** How many cells the ground of a wall and the yard behind it reach to either side of its line. */
    private static final int SPREAD = 2;
    /** Built land no farther apart than twice this is held as one, in blocks. */
    private static final int DENT = 20;
    /** The widest river the wall reaches across to hold houses on both banks, in cells. */
    private static final int WIDEST_RIVER = 20;
    /** How far a straight stretch may leave the built land's edge, in blocks. */
    private static final double STRAIGHT = 11D;
    /** How much of the margin is left where it cuts a corner. */
    private static final double CLOSEST = 0.6D;
    /** What a block of the line costs besides its length: close to a plot, along a bank, in the middle of water, and where the town does not belong. */
    private static final float CLOSE = 0.5F;
    private static final float BANK = 5F;
    private static final float WATER = 2.5F;
    private static final float STRANGE = 30F;
    /** The same on land that falls as far across it as it may, and for every block it falls farther. */
    private static final float UNEVEN = 0.6F;
    private static final float STEEP = 0.7F;
    /** From here on the line is only led there when it has no other way. */
    private static final float BARRED = 1.2F;
    /** Clockwise from the west, seen with north up. */
    private static final int[][] AROUND = {{-1, 0}, {-1, -1}, {0, -1}, {1, -1}, {1, 0}, {1, 1}, {0, 1}, {-1, 1}};

    public TownOutline {
        corners = List.copyOf(corners);
        crossings = List.copyOf(crossings);
    }

    /**
     * A road that leaves the town, or would at its full length.
     *
     * @param first the first of its samples outside
     * @param last  the first of its samples outside where it leaves for the last time
     */
    record Crossing(TownRoad road, int first, int last) {
    }

    /**
     * Draws the line around what was built.
     *
     * @param built  the plots to hold; the first one is the square
     * @param margin how many blocks are kept between them and the line
     * @param drop   how much the land may fall across the line before it is worth a detour, in blocks
     * @param widest how wide a bay the line goes straight across wherever the land lets it, in blocks
     * @param roads  the roads that may cross it
     * @return null when there is no dry land around the square to draw it on
     */
    static TownOutline around(List<LayoutBounds> built, int margin, int drop, int widest, LayoutTerrain terrain, LayoutBounds reach, List<TownRoad> roads) {
        Cells cells = new Cells(built, margin, drop, terrain, reach, roads);
        List<WallCorner> edge = cells.loop();
        if (edge.size() < 4) {
            return null;
        }
        List<WallCorner> rough = new Straightener(new BayFill(edge, widest, cells::bars).filled(), cells).corners();
        if (rough.size() < 3) {
            return null;
        }
        List<WallCorner> corners = WallLoop.straightened(rough, cells::bars);
        TownOutline outline = new TownOutline(corners, List.of());
        return new TownOutline(corners, outline.crossings(roads));
    }

    /** How far the line keeps from water, which leaves room for a tower on the bank. */
    static int shore(int margin) {
        return margin / 2 + 1;
    }

    /** Whether the position lies inside the loop. */
    public boolean contains(double x, double z) {
        boolean inside = false;
        for (int index = 0, before = corners.size() - 1; index < corners.size(); before = index++) {
            WallCorner to = corners.get(index);
            WallCorner from = corners.get(before);
            if (to.z() > z != from.z() > z && x < (double) (from.x() - to.x()) * (z - to.z()) / (from.z() - to.z()) + to.x()) {
                inside = !inside;
            }
        }
        return inside;
    }

    private List<Crossing> crossings(List<TownRoad> roads) {
        List<Crossing> crossings = new ArrayList<>();
        for (TownRoad road : roads) {
            int first = -1;
            int last = -1;
            for (int sample = 1; sample < road.length(); sample++) {
                if (contains(road.x(sample - 1), road.z(sample - 1)) && !contains(road.x(sample), road.z(sample))) {
                    first = first < 0 ? sample : first;
                    last = sample;
                }
            }
            if (first >= 0) {
                crossings.add(new Crossing(road, first, last));
            }
        }
        return crossings;
    }

    /** The land inside the wall, in cells. */
    private static final class Cells {
        private final List<LayoutBounds> built;
        private final int margin;
        private final int west;
        private final int north;
        private final int width;
        private final int depth;
        private boolean[] inside;
        /** The cells in water or too near to it for a wall, or in a biome the town does not belong in. */
        private final boolean[] shores;
        private final boolean[] strange;
        /** The cells the line has to go around, what it costs to run through the others, and those it runs through. */
        private final boolean[] core;
        private final float[] prices;
        private final boolean[] crossed;

        private Cells(List<LayoutBounds> built, int margin, int drop, LayoutTerrain terrain, LayoutBounds reach, List<TownRoad> roads) {
            LayoutBounds around = built.stream().reduce(LayoutBounds::union).orElseThrow().grown(2 * margin + CELL * EMPTY_EDGE);
            this.built = built;
            this.margin = margin;
            this.west = Math.max(around.minX(), reach.minX());
            this.north = Math.max(around.minZ(), reach.minZ());
            this.width = (Math.min(around.maxX(), reach.maxX()) - west) / CELL + 1;
            this.depth = (Math.min(around.maxZ(), reach.maxZ()) - north) / CELL + 1;
            this.inside = new boolean[width * depth];
            this.shores = new boolean[inside.length];
            this.strange = new boolean[inside.length];
            this.core = new boolean[inside.length];
            this.prices = new float[inside.length];
            this.crossed = new boolean[inside.length];
            for (int cell = 0; cell < inside.length; cell++) {
                int x = west + cell / depth * CELL;
                int z = north + cell % depth * CELL;
                inside[cell] = toBuilt(x, z) <= margin;
            }
            inside = closed(inside, DENT / CELL);
            dry(terrain, shore(margin));
            int middle = cell(built.getFirst());
            wade(built.getFirst(), terrain);
            span(middle);
            for (TownRoad road : roads) {
                for (int sample = 0; sample <= road.needed(); sample += CELL) {
                    int x = (int) Math.round(road.x(sample));
                    int z = (int) Math.round(road.z(sample));
                    wade(new LayoutBounds(x, z, x, z), terrain);
                }
            }
            hold(middle, roads);
            price(drop, terrain);
        }

        /** Makes everything that hangs together with the square the core, with the ways between and the roads as far as they are needed. */
        private void hold(int middle, List<TownRoad> roads) {
            int[] toMiddle = ways(middle);
            for (LayoutBounds plot : built) {
                int cell = cell(plot);
                if (cell < 0 || toMiddle[cell] < 0) {
                    continue;
                }
                cells(plot, CLOSEST * margin).forEach(near -> core[near] = true);
                for (int at = cell; at != middle; at = toMiddle[at]) {
                    core[at] = true;
                }
            }
            for (TownRoad road : roads) {
                for (int sample = 0; sample <= road.needed(); sample += CELL) {
                    int x = (int) Math.round(road.x(sample));
                    int z = (int) Math.round(road.z(sample));
                    cells(new LayoutBounds(x, z, x, z), road.width() / 2D + CELL).filter(cell -> toMiddle[cell] >= 0).forEach(cell -> core[cell] = true);
                }
            }
        }

        private void price(int drop, LayoutTerrain terrain) {
            int[] heights = new int[prices.length];
            Arrays.setAll(heights, cell -> terrain.ground(west + cell / depth * CELL, north + cell % depth * CELL));
            for (int cell = 0; cell < prices.length; cell++) {
                int x = west + cell / depth * CELL;
                int z = north + cell % depth * CELL;
                int lowest = Integer.MAX_VALUE;
                int highest = Integer.MIN_VALUE;
                int wet = 0;
                for (int aside = -SPREAD; aside <= SPREAD; aside++) {
                    for (int along = -SPREAD; along <= SPREAD; along++) {
                        int near = index(cell / depth + aside, cell % depth + along);
                        if (near >= 0) {
                            lowest = Math.min(lowest, heights[near]);
                            highest = Math.max(highest, heights[near]);
                        }
                        wet += terrain.isWater(x + aside * CELL, z + along * CELL) ? 1 : 0;
                    }
                }
                double away = toBuilt(x, z);
                float uneven = wet > 0 ? 0 : UNEVEN * (highest - lowest) / drop + STEEP * Math.max(0, highest - lowest - drop);
                prices[cell] = 1 + (away >= margin ? 0 : away >= CLOSEST * margin ? CLOSE : STRANGE) + uneven
                        + (strange[cell] ? STRANGE : !shores[cell] ? 0 : wet == (2 * SPREAD + 1) * (2 * SPREAD + 1) ? WATER : BANK);
            }
        }

        private int cell(LayoutBounds plot) {
            return index(((plot.minX() + plot.maxX()) / 2 - west) / CELL, ((plot.minZ() + plot.maxZ()) / 2 - north) / CELL);
        }

        /** Whether a wall there would stand close to a plot, or on a slope or by water it is not meant to cross. */
        private boolean bars(int x, int z) {
            int cell = index(Math.floorDiv(x - west, CELL), Math.floorDiv(z - north, CELL));
            return cell >= 0 && prices[cell] > 1 + BARRED && !crossed[cell] || toBuilt(x, z) < CLOSEST * margin;
        }

        /** Takes in the water between the land around the square and other land the town lies on. */
        private void span(int middle) {
            boolean[] near = joined(middle);
            if (middle < 0 || !near[middle]) {
                return;
            }
            for (LayoutBounds plot : built) {
                int there = cell(plot);
                boolean[] far = there < 0 || near[there] ? near : joined(there);
                if (far == near || !far[there]) {
                    continue;
                }
                int[] toNear = steps(near, true, false);
                int[] toFar = steps(far, true, false);
                int apart = Integer.MAX_VALUE;
                for (int cell = 0; cell < inside.length; cell++) {
                    apart = Math.min(apart, toNear[cell] + toFar[cell]);
                }
                if (apart > WIDEST_RIVER) {
                    continue;
                }
                boolean[] both = near.clone();
                for (int cell = 0; cell < both.length; cell++) {
                    both[cell] |= far[cell];
                }
                boolean[] between = closed(both, apart);
                for (int cell = 0; cell < inside.length; cell++) {
                    if (between[cell] && !inside[cell] && !strange[cell] && toNear[cell] <= apart + 2 && toFar[cell] <= apart + 2) {
                        inside[cell] = true;
                    }
                }
                near = joined(middle);
            }
        }

        /** How far the nearest plot is. */
        private double toBuilt(int x, int z) {
            double nearest = Double.MAX_VALUE;
            for (LayoutBounds plot : built) {
                nearest = Math.min(nearest, distance(plot, x, z));
            }
            return nearest;
        }

        private static double distance(LayoutBounds plot, int x, int z) {
            return Distance.of(Math.max(0, Math.max(plot.minX() - x, x - plot.maxX())), Math.max(0, Math.max(plot.minZ() - z, z - plot.maxZ())));
        }

        private int index(int cellX, int cellZ) {
            return cellX < 0 || cellZ < 0 || cellX >= width || cellZ >= depth ? -1 : cellX * depth + cellZ;
        }

        private int beside(int cell, int way) {
            return index(cell / depth + AROUND[way][0], cell % depth + AROUND[way][1]);
        }

        /** The land without its dents and gaps: grown, and as much taken away again. */
        private boolean[] closed(boolean[] land, int cells) {
            int[] toLand = steps(land, true, false);
            boolean[] grown = new boolean[land.length];
            for (int cell = 0; cell < grown.length; cell++) {
                grown[cell] = toLand[cell] <= cells;
            }
            int[] toOutside = steps(grown, false, true);
            boolean[] closed = land.clone();
            for (int cell = 0; cell < closed.length; cell++) {
                closed[cell] |= toOutside[cell] > cells;
            }
            return closed;
        }

        /** How many cells every cell is from the nearest one that is {@code value}. */
        private int[] steps(boolean[] land, boolean value, boolean edge) {
            int[] steps = new int[land.length];
            Arrays.fill(steps, Integer.MAX_VALUE);
            ArrayDeque<Integer> open = new ArrayDeque<>();
            for (int cell = 0; cell < land.length; cell++) {
                boolean border = edge && (cell / depth == 0 || cell % depth == 0 || cell / depth == width - 1 || cell % depth == depth - 1);
                if (land[cell] == value || border) {
                    steps[cell] = 0;
                    open.add(cell);
                }
            }
            while (!open.isEmpty()) {
                int cell = open.remove();
                for (int way = 0; way < AROUND.length; way++) {
                    int beside = beside(cell, way);
                    if (beside >= 0 && steps[beside] == Integer.MAX_VALUE) {
                        steps[beside] = steps[cell] + 1;
                        open.add(beside);
                    }
                }
            }
            return steps;
        }

        /** Gives up every cell with water near it, so that the wall stands dry on the line between any two that are left. */
        private void dry(LayoutTerrain terrain, int shore) {
            for (int cell = 0; cell < inside.length; cell++) {
                int x = west + cell / depth * CELL;
                int z = north + cell % depth * CELL;
                shores[cell] = strange[cell] = !terrain.suits(new LayoutBounds(x, z, x, z).grown(shore));
                for (int nearX = x - shore; nearX <= x + shore + 1 && !shores[cell]; nearX++) {
                    for (int nearZ = z - shore; nearZ <= z + shore + 1 && !shores[cell]; nearZ++) {
                        shores[cell] = terrain.isWater(nearX, nearZ);
                    }
                }
                inside[cell] &= !shores[cell];
            }
        }

        /**
         * Takes in the shore beside a place that has no room for a wall before it, and enough of the water that the line
         * runs through that and not along its edge.
         */
        private void wade(LayoutBounds place, LayoutTerrain terrain) {
            if (cells(place, CLOSEST * margin).noneMatch(cell -> shores[cell] && !strange[cell])) {
                return;
            }
            double away = Double.MAX_VALUE;
            LayoutBounds near = place.grown(2 * margin);
            for (int x = near.minX(); x <= near.maxX(); x++) {
                for (int z = near.minZ(); z <= near.maxZ(); z++) {
                    away = terrain.isWater(x, z) ? Math.min(away, distance(place, x, z)) : away;
                }
            }
            cells(place, Math.clamp(away + shore(margin), margin, 2 * margin)).filter(cell -> !inside[cell] && !strange[cell]).forEach(cell -> inside[cell] = true);
        }

        /** The cells within a distance of a place. */
        private IntStream cells(LayoutBounds place, double reach) {
            LayoutBounds around = place.grown((int) Math.ceil(reach));
            return IntStream.rangeClosed(Math.max(0, (around.minX() - west) / CELL), Math.min(width - 1, (around.maxX() - west) / CELL)).flatMap(cellX ->
                    IntStream.rangeClosed(Math.max(0, (around.minZ() - north) / CELL), Math.min(depth - 1, (around.maxZ() - north) / CELL)).map(cellZ -> index(cellX, cellZ))
            ).filter(cell -> distance(place, west + cell / depth * CELL, north + cell % depth * CELL) <= reach);
        }

        /** The land that joins on to a cell, without spits only a cell wide. */
        private boolean[] joined(int start) {
            boolean[] solid = new boolean[inside.length];
            for (int cell = 0; cell < solid.length; cell++) {
                int east = beside(cell, 4);
                int south = beside(cell, 6);
                int across = beside(cell, 5);
                if (inside[cell] && east >= 0 && south >= 0 && inside[east] && inside[south] && inside[across]) {
                    solid[cell] = solid[east] = solid[south] = solid[across] = true;
                }
            }
            boolean[] kept = new boolean[inside.length];
            ArrayDeque<Integer> open = new ArrayDeque<>();
            if (start >= 0 && solid[start]) {
                kept[start] = true;
                open.add(start);
            }
            while (!open.isEmpty()) {
                int cell = open.remove();
                for (int way = 0; way < AROUND.length; way += 2) {
                    int beside = beside(cell, way);
                    if (beside >= 0 && solid[beside] && !kept[beside]) {
                        kept[beside] = true;
                        open.add(beside);
                    }
                }
            }
            return kept;
        }

        /** The next cell on the way back to a cell from all land that joins on to it; -1 for the rest. */
        private int[] ways(int start) {
            boolean[] land = joined(start);
            int[] back = new int[land.length];
            Arrays.fill(back, -1);
            ArrayDeque<Integer> open = new ArrayDeque<>();
            if (start >= 0 && land[start]) {
                back[start] = start;
                open.add(start);
            }
            while (!open.isEmpty()) {
                int cell = open.remove();
                for (int way = 0; way < AROUND.length; way += 2) {
                    int beside = beside(cell, way);
                    if (beside >= 0 && land[beside] && back[beside] < 0) {
                        back[beside] = cell;
                        open.add(beside);
                    }
                }
            }
            return back;
        }

        /** The cheapest way around the core. */
        private List<WallCorner> loop() {
            int middle = cell(built.getFirst());
            if (middle < 0 || !core[middle]) {
                return List.of();
            }
            List<WallCorner> loop = new ArrayList<>();
            for (int cell : new LoopSearch(width, depth, prices, core).around(middle)) {
                loop.add(new WallCorner(west + cell / depth * CELL, north + cell % depth * CELL));
                crossed[cell] = true;
                for (int way = 0; way < AROUND.length; way++) {
                    int beside = beside(cell, way);
                    crossed[beside < 0 ? cell : beside] = true;
                }
            }
            return loop;
        }
    }

    /** Leaves out every corner a straight stretch can do without, as long as it stays dry and off the plots. */
    private record Straightener(List<WallCorner> edge, Cells cells) {
        private List<WallCorner> corners() {
            int far = 0;
            for (int index = 1; index < edge.size(); index++) {
                if (distance(edge.getFirst(), edge.get(index)) > distance(edge.getFirst(), edge.get(far))) {
                    far = index;
                }
            }
            List<WallCorner> loop = new ArrayList<>(edge);
            loop.add(edge.getFirst());
            List<WallCorner> corners = new ArrayList<>();
            straighten(loop, 0, far, corners);
            straighten(loop, far, loop.size() - 1, corners);
            return corners;
        }

        /** Adds the corners from {@code from} up to but not including {@code to}. */
        private void straighten(List<WallCorner> loop, int from, int to, List<WallCorner> corners) {
            WallCorner start = loop.get(from);
            WallCorner end = loop.get(to);
            int farthest = -1;
            double most = 0;
            for (int index = from + 1; index < to; index++) {
                double away = away(loop.get(index), start, end);
                if (away >= most) {
                    farthest = index;
                    most = away;
                }
            }
            if (farthest < 0 || most <= STRAIGHT && isClear(start, end)) {
                corners.add(start);
                return;
            }
            straighten(loop, from, farthest, corners);
            straighten(loop, farthest, to, corners);
        }

        private boolean isClear(WallCorner from, WallCorner to) {
            int steps = Math.max(1, (int) Math.ceil(distance(from, to)));
            for (int step = 0; step <= steps; step++) {
                int x = (int) Math.round(from.x() + (double) (to.x() - from.x()) * step / steps);
                int z = (int) Math.round(from.z() + (double) (to.z() - from.z()) * step / steps);
                if (cells.bars(x, z)) {
                    return false;
                }
            }
            return true;
        }

        private static double distance(WallCorner from, WallCorner to) {
            return Distance.of(to.x() - from.x(), to.z() - from.z());
        }

        private static double away(WallCorner corner, WallCorner from, WallCorner to) {
            double length = distance(from, to);
            return length == 0 ? distance(corner, from)
                    : Math.abs((double) (to.x() - from.x()) * (corner.z() - from.z()) - (double) (to.z() - from.z()) * (corner.x() - from.x())) / length;
        }
    }
}
