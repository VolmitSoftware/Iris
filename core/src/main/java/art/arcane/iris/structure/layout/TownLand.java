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

import it.unimi.dsi.fastutil.longs.LongHeapPriorityQueue;

import java.util.Arrays;
import java.util.BitSet;
import java.util.PriorityQueue;
import java.util.function.IntPredicate;

/** The land in reach of a town, sampled every few blocks: where it is level and dry, and which way a road would take over it. */
final class TownLand {
    /** Blocks between two samples. */
    static final int CELL = 3;
    /** The ways to the cells around one, in the order one turns through them. */
    private static final int[][] MOVES = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}};
    /** What a road pays to turn by none, one or two of the moves; it never turns sharper. */
    private static final double[] TURN_COSTS = {0, 3, 10};
    /** How much more a road costs where it does not run along the blocks. Houses only stand where it does. */
    private static final double OFF_GRID = 1.7D;
    private static final double CLIMB_COST = 12D;
    private static final double STEEP_CLIMB = 0.45D;
    private static final double STEEP_COST = 30D;
    /** How much a slope to the side of a road counts. */
    private static final double HILLSIDE_COST = 1.2D;
    /** How far flat land draws a road off the straight way. */
    private static final double WANDER = 3D;
    private static final int WANDER_PATCH = 6;
    private static final int WANDER_BLEND = 5;
    private static final double BRIDGE_START = 24D;
    private static final double BRIDGE_COST = 7D;
    /** The longest bridge reaches this many cells out from the land on both sides. */
    private static final int MAX_BRIDGE = 5;
    private static final double SURROUNDINGS = 14D;
    private static final double WET_SURROUNDINGS = 10D;
    private static final double MOVE_COST = 0.05D;

    private final LayoutContext context;
    private final LayoutTerrain terrain;
    private final int west;
    private final int north;
    private final int side;
    private final int[] heights;
    /** How many cells of water lie between the cell and dry land; 0 on land. Land the town does not belong on is as good as open sea. */
    private final int[] offshore;
    private final BitSet strange;
    private final double[] slopes;
    /** What each move from each cell costs a road; 0 until it is asked for. */
    private final double[] prices;
    private final LayoutNoise noise;

    TownLand(LayoutContext context, int margin) {
        int half = Math.max(1, (context.radius() - margin) / CELL);
        this.context = context;
        this.terrain = context.terrain();
        this.side = 2 * half + 1;
        this.west = context.x() - half * CELL;
        this.north = context.z() - half * CELL;
        this.heights = new int[side * side];
        this.offshore = new int[side * side];
        this.strange = new BitSet(side * side);
        this.slopes = new double[side * side];
        this.prices = new double[side * side * MOVES.length];
        this.noise = new LayoutNoise(context.seed() + 877L);
        for (int cell = 0; cell < heights.length; cell++) {
            boolean wet = terrain.isWater(x(cell), z(cell));
            heights[cell] = wet ? terrain.waterSurface(x(cell), z(cell)) + 1 : terrain.ground(x(cell), z(cell));
            strange.set(cell, isStrange(x(cell), z(cell)));
            offshore[cell] = wet || strange.get(cell) ? Integer.MAX_VALUE : 0;
        }
        measureWater();
        strange.stream().forEach(cell -> offshore[cell] = Integer.MAX_VALUE);
        for (int cell = 0; cell < slopes.length; cell++) {
            for (int move = 0; move < MOVES.length; move++) {
                int beside = moved(cell, move);
                if (beside >= 0) {
                    slopes[cell] = Math.max(slopes[cell], grade(cell, beside, move));
                }
            }
        }
    }

    /** Whether a road there would lead over land with a biome the town does not belong in. */
    private boolean isStrange(int x, int z) {
        return !terrain.suits(x - CELL, z - CELL) || !terrain.suits(x + CELL, z - CELL) || !terrain.suits(x - CELL, z + CELL) || !terrain.suits(x + CELL, z + CELL);
    }

    private void measureWater() {
        for (int out = 1; out <= MAX_BRIDGE + 1; out++) {
            for (int cell = 0; cell < offshore.length; cell++) {
                for (int move = 0; move < MOVES.length && offshore[cell] > out; move++) {
                    int beside = moved(cell, move);
                    if (beside >= 0 && offshore[beside] == out - 1) {
                        offshore[cell] = out;
                    }
                }
            }
        }
    }

    int size() {
        return heights.length;
    }

    int x(int cell) {
        return west + cell / side * CELL;
    }

    int z(int cell) {
        return north + cell % side * CELL;
    }

    /** The cell nearest to a position. */
    int cell(double x, double z) {
        int cellX = (int) Math.clamp(Math.round((x - west) / CELL), 0, side - 1);
        int cellZ = (int) Math.clamp(Math.round((z - north) / CELL), 0, side - 1);
        return cellX * side + cellZ;
    }

    boolean isWet(int cell) {
        return offshore[cell] > 0;
    }

    /** The steepest climb to a neighbouring cell, in blocks up per block along. */
    double slope(int cell) {
        return slopes[cell];
    }

    /** How fast the land rises from one side of the cell to the other over some cells, whatever its bumps; no field lies where it rises by more than one block per block. */
    double rise(int cell, int reach) {
        double[] sides = new double[4];
        for (int aside = -1; aside <= 1; aside++) {
            int[] besides = {beside(cell, -reach, aside), beside(cell, reach, aside), beside(cell, aside, -reach), beside(cell, aside, reach)};
            for (int side = 0; side < sides.length; side++) {
                if (besides[side] < 0) {
                    return 1;
                }
                sides[side] += heights[besides[side]] / 3D;
            }
        }
        return Math.hypot(sides[1] - sides[0], sides[3] - sides[2]) / (2 * reach * CELL);
    }

    /** Whether water lies within {@code blocks} of the cell. */
    boolean isShore(int cell, int blocks) {
        int reach = Math.ceilDiv(blocks, CELL);
        int cellX = cell / side;
        int cellZ = cell % side;
        for (int nearX = Math.max(0, cellX - reach); nearX <= Math.min(side - 1, cellX + reach); nearX++) {
            for (int nearZ = Math.max(0, cellZ - reach); nearZ <= Math.min(side - 1, cellZ + reach); nearZ++) {
                if (isWet(nearX * side + nearZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    private int moved(int cell, int move) {
        return moved(cell / side, cell % side, move);
    }

    private int moved(int x, int z, int move) {
        int cellX = x + MOVES[move][0];
        int cellZ = z + MOVES[move][1];
        return cellX < 0 || cellZ < 0 || cellX >= side || cellZ >= side ? -1 : cellX * side + cellZ;
    }

    private static double length(int move) {
        return CELL * Distance.of(MOVES[move][0], MOVES[move][1]);
    }

    private double grade(int from, int to, int move) {
        return Math.abs(heights[to] - heights[from]) / length(move);
    }

    /**
     * The best place for a square: level, dry and with gentle land around it; -1 when there is none.
     *
     * @param radius how much has to be level, in blocks
     * @param around how far the town will spread
     * @param moves  how far from the middle of the reach it may lie
     * @param uneven the largest difference in height it can level
     */
    int flattest(double radius, double around, double moves, int uneven) {
        int middle = side / 2 * side + side / 2;
        PriorityQueue<Step> candidates = new PriorityQueue<>();
        for (int cell = 0; cell < heights.length; cell++) {
            double away = Distance.of(x(cell) - x(middle), z(cell) - z(middle));
            if (away > moves) {
                continue;
            }
            int rise = isWet(cell) ? Integer.MAX_VALUE : rise(cell, radius);
            if (rise <= uneven) {
                candidates.add(new Step(rise + MOVE_COST * away + surroundings(cell, around), cell));
            } else {
                context.objections().add(rise < Integer.MAX_VALUE ? LayoutRefusal.TOO_STEEP : strange.get(cell) ? terrain.objection(new LayoutBounds(x(cell), z(cell), x(cell), z(cell)).grown(CELL)) : LayoutRefusal.WATER);
            }
        }
        boolean hollow = !candidates.isEmpty();
        while (!candidates.isEmpty()) {
            int cell = candidates.poll().cell();
            if (!isHollow(cell, radius)) {
                return cell;
            }
        }
        if (hollow) {
            context.refuse(LayoutRefusal.HOLLOW_GROUND);
        }
        return -1;
    }

    /** Whether a cave too deep to fill lies right under the ground within the radius. */
    private boolean isHollow(int cell, double radius) {
        int reach = (int) Math.ceil(radius / CELL);
        for (int aside = -reach; aside <= reach; aside++) {
            for (int along = -reach; along <= reach; along++) {
                int beside = beside(cell, aside, along);
                if (beside >= 0 && Distance.of(aside, along) * CELL <= radius
                        && terrain.hole(x(beside), Math.min(heights[beside], heights[cell]), z(beside)) > LayoutTerrain.MAX_HOLE) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The difference in height within the radius; more than any site can level when water is in it. */
    private int rise(int cell, double radius) {
        int reach = (int) Math.ceil(radius / CELL);
        int lowest = heights[cell];
        int highest = heights[cell];
        for (int aside = -reach; aside <= reach; aside++) {
            for (int along = -reach; along <= reach; along++) {
                int beside = beside(cell, aside, along);
                if (beside < 0 || Distance.of(aside, along) * CELL > radius + CELL / 2D) {
                    continue;
                }
                if (isWet(beside)) {
                    return Integer.MAX_VALUE;
                }
                lowest = Math.min(lowest, heights[beside]);
                highest = Math.max(highest, heights[beside]);
            }
        }
        return highest - lowest;
    }

    /** How steep and wet the land is out to a distance. Land out of reach is as bad as water. */
    private double surroundings(int cell, double around) {
        int reach = (int) Math.ceil(around / CELL);
        double steep = 0;
        int wet = 0;
        int count = 0;
        for (int aside = -reach; aside <= reach; aside += 2) {
            for (int along = -reach; along <= reach; along += 2) {
                int beside = beside(cell, aside, along);
                if (aside * aside + along * along <= reach * reach) {
                    count++;
                    steep += beside < 0 ? 0 : slopes[beside];
                    wet += beside < 0 || isWet(beside) ? 1 : 0;
                }
            }
        }
        return (SURROUNDINGS * steep + WET_SURROUNDINGS * wet) / Math.max(1, count);
    }

    private int beside(int cell, int aside, int along) {
        int cellX = cell / side + aside;
        int cellZ = cell % side + along;
        return cellX < 0 || cellZ < 0 || cellX >= side || cellZ >= side ? -1 : cellX * side + cellZ;
    }

    /**
     * The cheapest ways from a cell to every other. They run along the blocks for as long as the land lets them and bend in
     * between, and may cross water.
     *
     * @param toll what a cell costs compared to others, like more beside another road
     */
    Ways ways(int from, double[] toll) {
        return search(from, toll, true, Float.MAX_VALUE, cell -> false);
    }

    /** The cells of the cheapest dry way from a cell to one of the {@code ends}, starting at that end; null when it costs more than {@code most}. */
    int[] wayBack(int from, IntPredicate ends, double most) {
        return wayBack(from, null, ends, most);
    }

    /** The same with tolls, as in {@link #ways}. */
    int[] wayBack(int from, double[] toll, IntPredicate ends, double most) {
        Ways ways = search(from, toll, false, (float) most, ends);
        if (ways.end() < 0) {
            return null;
        }
        int[] way = ways.to(ways.end());
        for (int index = 0; index < way.length / 2; index++) {
            int cell = way[index];
            way[index] = way[way.length - 1 - index];
            way[way.length - 1 - index] = cell;
        }
        return way;
    }

    /** Goes on until all ways up to a cost are found, or the cheapest one to one of the {@code ends}. */
    private Ways search(int from, double[] toll, boolean bridges, float most, IntPredicate ends) {
        float[] costs = new float[heights.length * MOVES.length];
        int[] before = new int[costs.length];
        Arrays.fill(costs, Float.MAX_VALUE);
        Arrays.fill(before, -1);
        LongHeapPriorityQueue open = new LongHeapPriorityQueue();
        for (int move = 0; move < MOVES.length; move++) {
            costs[from * MOVES.length + move] = 0;
            open.enqueue(from * MOVES.length + move);
        }
        while (!open.isEmpty()) {
            long step = open.dequeueLong();
            float passed = Float.intBitsToFloat((int) (step >> 32));
            int at = (int) step;
            int cell = at / MOVES.length;
            if (passed > costs[at]) {
                continue;
            }
            if (ends.test(cell)) {
                return new Ways(costs, before, cell);
            }
            int cellX = cell / side;
            int cellZ = cell % side;
            for (int turn = 1 - TURN_COSTS.length; turn < TURN_COSTS.length; turn++) {
                int move = Math.floorMod(at + turn, MOVES.length);
                int next = moved(cellX, cellZ, move);
                if (next < 0 || isWet(next) && (!bridges || offshore[next] > MAX_BRIDGE)) {
                    continue;
                }
                float cost = (float) (passed + TURN_COSTS[Math.abs(turn)] + cost(cell, next, move) * (toll == null ? 1 : toll[next]));
                int state = next * MOVES.length + move;
                if (cost < costs[state] && cost <= most) {
                    costs[state] = cost;
                    before[state] = at;
                    open.enqueue((long) Float.floatToIntBits(cost) << 32 | state);
                }
            }
        }
        return new Ways(costs, before, -1);
    }

    private double cost(int from, int to, int move) {
        double known = prices[from * MOVES.length + move];
        if (known > 0) {
            return known;
        }
        double length = length(move);
        double grade = grade(from, to, move);
        double wander = noise.patch(Math.floorDiv(x(to), WANDER_PATCH), Math.floorDiv(z(to), WANDER_PATCH), WANDER_BLEND);
        double cost = length * (1 + CLIMB_COST * grade * grade + STEEP_COST * Math.max(0, grade - STEEP_CLIMB) + HILLSIDE_COST * slopes[to] + WANDER * wander)
                * (MOVES[move][0] == 0 || MOVES[move][1] == 0 ? 1 : OFF_GRID);
        double price = !isWet(to) ? cost : cost + BRIDGE_COST * length + (isWet(from) ? 0 : BRIDGE_START);
        prices[from * MOVES.length + move] = price;
        return price;
    }

    /**
     * @param costs  what it costs to get to each cell by each of the moves that lead to it; {@link Float#MAX_VALUE} where no way leads
     * @param before the cell and move before each on its way; -1 where a way starts
     * @param end    the end the search stopped at; -1 when it found none
     */
    record Ways(float[] costs, int[] before, int end) {
        double cost(int cell) {
            return costs[last(cell)];
        }

        boolean reaches(int cell) {
            return cost(cell) < Float.MAX_VALUE;
        }

        /** The cell with the move that its cheapest way ends in. */
        private int last(int cell) {
            int last = cell * MOVES.length;
            for (int at = last + 1; at < (cell + 1) * MOVES.length; at++) {
                last = costs[at] < costs[last] ? at : last;
            }
            return last;
        }

        /** The cells from the start to {@code cell}. */
        int[] to(int cell) {
            int length = 1;
            for (int at = last(cell); before[at] >= 0; at = before[at]) {
                length++;
            }
            int[] way = new int[length];
            int at = last(cell);
            for (int index = length - 1; index >= 0; index--) {
                way[index] = at / MOVES.length;
                at = before[at];
            }
            return way;
        }
    }

    private record Step(double cost, int cell) implements Comparable<Step> {
        @Override
        public int compareTo(Step other) {
            int order = Double.compare(cost, other.cost);
            return order != 0 ? order : Integer.compare(cell, other.cell);
        }
    }
}
