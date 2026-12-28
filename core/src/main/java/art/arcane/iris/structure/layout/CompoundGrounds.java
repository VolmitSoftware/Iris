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
import art.arcane.volmlib.util.math.RNG;
import it.unimi.dsi.fastutil.longs.LongArrayList;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Finds the ground a compound stands on, draws its outline there, and puts the gate where the land outside is easiest to walk. */
final class CompoundGrounds {
    private static final long SHAPE_SALT = 601L;
    private static final int SAMPLES = 11;
    private static final int MOVES = 3;
    private static final int UNEVEN = 2;
    private static final int CANDIDATES = 12;
    private static final double MAX_WATER = 0.02D;
    private static final double MAX_HOLLOW = 0.03D;
    /** A cliff rises or falls more than this many blocks over the few columns beside it. */
    private static final int CLIFF = 12;
    private static final int CLIFF_WIDTH = 4;
    private static final double MAX_CLIFFS = 0.015D;
    private static final double WATER_COST = 40D;
    private static final double MOVE_COST = 0.012D;
    /** What a block of height over the land around is worth, against a site that is one block out of level per block. */
    private static final double HILL_WORTH = 0.05D;
    private static final double LONGEST = 1.35D;

    private static final int SPOKES = 32;
    /** Slopes a wall climbs without going around them, in blocks up per block. */
    private static final double GENTLE = 0.12D;
    private static final double STEEP_COST = 5D;
    private static final double SHORTEST_SPOKE = 0.55D;
    private static final int SLOPE_REACH = 3;
    private static final int SIDE_LENGTH = 30;
    private static final int LEAST_CORNERS = 6;
    private static final int MOST_CORNERS = 14;
    /** A side that runs less aslant than this, in blocks sideways per block along, is laid straight. */
    private static final double NEARLY_STRAIGHT = 0.34D;
    private static final double ROUND_SIDE = 17D;

    private static final int ROAD_AHEAD = 18;
    private static final double SQUARE_ENOUGH = 0.8D;
    private static final double FAVOURED = 7D;

    private final IrisCompoundLayout settings;
    private final LayoutContext context;
    private final LayoutTerrain terrain;
    private final int limit;
    private final Set<List<WallCorner>> steep;
    private final double longer;
    private final boolean wide;

    /**
     * @param limit how far from the middle of the site a corner may be, along either axis
     * @param steep outlines whose wall would stand too tall; the ones found here are added
     */
    CompoundGrounds(IrisCompoundLayout settings, LayoutContext context, int limit, Set<List<WallCorner>> steep) {
        this.settings = settings;
        this.context = context;
        this.terrain = context.terrain();
        this.limit = limit;
        this.steep = steep;
        RNG rng = new RNG(context.seed() + SHAPE_SALT);
        this.longer = 1 + rng.nextDouble() * (LONGEST - 1);
        this.wide = rng.nextBoolean();
    }

    /** The corners of a loop around {@code area} columns of the best ground in reach; null when none will do. */
    List<WallCorner> settle(double area) {
        boolean fitted = settings.getOutline() == CompoundOutline.FITTED;
        double half = Math.sqrt(area) / 2 * (settings.getOutline() == CompoundOutline.ROUNDED ? 2 / Math.sqrt(Math.PI) : 1);
        double reachX = fitted ? half : wide ? half * Math.sqrt(longer) : half / Math.sqrt(longer);
        double reachZ = fitted ? half : half * half / reachX;
        double room = limit - Math.max(reachX, reachZ);
        if (room < 0) {
            return context.refuse(LayoutRefusal.NO_ROOM);
        }
        List<Spot> spots = new ArrayList<>();
        for (int away = 0; away <= MOVES; away++) {
            for (int side = 0; side < (away == 0 ? 1 : 8); side++) {
                double angle = side * Math.PI / 4;
                int x = context.x() + (int) Math.round(Math.sin(angle) * room * away / MOVES);
                int z = context.z() + (int) Math.round(Math.cos(angle) * room * away / MOVES);
                if (!isSuited(x, z, reachX, reachZ)) {
                    context.objections().add(LayoutRefusal.WRONG_BIOME);
                    continue;
                }
                double cost = cost(x, z, reachX, reachZ, fitted);
                if (cost < Double.MAX_VALUE) {
                    spots.add(new Spot(x, z, cost + MOVE_COST * Math.hypot(x - context.x(), z - context.z())));
                } else {
                    context.objections().add(LayoutRefusal.WATER);
                }
            }
        }
        spots.sort(Comparator.comparingDouble(Spot::cost));
        for (Spot spot : spots.subList(0, Math.min(CANDIDATES, spots.size()))) {
            List<WallCorner> loop = switch (settings.getOutline()) {
                case RECTANGLE -> rectangle(spot, (int) Math.round(reachX), (int) Math.round(reachZ));
                case ROUNDED -> rounded(spot, reachX, reachZ);
                case FITTED -> fitted(spot, area);
            };
            List<WallCorner> straightened = loop == null ? null : WallLoop.straightened(loop, this::floods);
            LayoutRefusal objection = straightened == null ? LayoutRefusal.NO_ROOM : steep.contains(straightened) ? LayoutRefusal.TOO_STEEP : objection(straightened);
            if (objection == null) {
                return straightened;
            }
            context.objections().add(objection);
        }
        return null;
    }

    /** Whether the land in the middle and toward the edges of a spot is where the compound belongs. */
    private boolean isSuited(int x, int z, double reachX, double reachZ) {
        int asideX = (int) Math.round(0.7D * reachX);
        int asideZ = (int) Math.round(0.7D * reachZ);
        return belongs(x, z) && belongs(x - asideX, z - asideZ) && belongs(x + asideX, z - asideZ)
                && belongs(x - asideX, z + asideZ) && belongs(x + asideX, z + asideZ);
    }

    private boolean belongs(int x, int z) {
        return terrain.suits(x, z) && (terrain.isWater(x, z) || terrain.allows(terrain.ground(x, z)));
    }

    private record Spot(int x, int z, double cost) {
    }

    /** How much is wrong with the ground around a spot; MAX_VALUE where water keeps a compound from standing. */
    private double cost(int x, int z, double reachX, double reachZ, boolean fitted) {
        int[] heights = new int[SAMPLES * SAMPLES];
        int wet = 0;
        double inner = 0;
        double outer = 0;
        for (int row = 0; row < SAMPLES; row++) {
            for (int column = 0; column < SAMPLES; column++) {
                double sideX = 2D * column / (SAMPLES - 1) - 1;
                double sideZ = 2D * row / (SAMPLES - 1) - 1;
                int sampleX = x + (int) Math.round(sideX * reachX);
                int sampleZ = z + (int) Math.round(sideZ * reachZ);
                int height = terrain.ground(sampleX, sampleZ);
                heights[row * SAMPLES + column] = height;
                wet += terrain.isWater(sampleX, sampleZ) ? 1 : 0;
                double away = Math.hypot(sideX, sideZ);
                inner += away < 0.5D ? height : 0;
                outer += away > 0.9D && away < 1.15D ? height : 0;
            }
        }
        int samples = heights.length;
        if (!context.entersWater() && (terrain.isWater(x, z) || !fitted && wet > samples * MAX_WATER)) {
            return Double.MAX_VALUE;
        }
        double water = context.entersWater() ? 0 : WATER_COST * wet / samples;
        double hill = inner / count(0, 0.5D) - outer / count(0.9D, 1.15D);
        if (fitted) {
            return water - HILL_WORTH * hill;
        }
        Arrays.sort(heights);
        return water + (heights[samples - 1 - samples / 20] - heights[samples / 20]) / (2 * Math.max(reachX, reachZ)) - HILL_WORTH / 4 * hill;
    }

    private static int count(double from, double to) {
        int count = 0;
        for (int index = 0; index < SAMPLES * SAMPLES; index++) {
            double away = Math.hypot(2D * (index % SAMPLES) / (SAMPLES - 1) - 1, 2D * (index / SAMPLES) / (SAMPLES - 1) - 1);
            count += from == 0 ? away < to ? 1 : 0 : away > from && away < to ? 1 : 0;
        }
        return count;
    }

    /** What is wrong with the land inside a loop; null when nothing is. */
    private LayoutRefusal objection(List<WallCorner> loop) {
        WallLine line = new WallLine(loop);
        LayoutBounds bounds = bounds(loop);
        int step = Math.max(2, Math.min(bounds.width(), bounds.depth()) / SAMPLES);
        int[] heights = new int[(bounds.width() / step + 1) * (bounds.depth() / step + 1)];
        int columns = 0;
        int wet = 0;
        for (int x = bounds.minX(); x <= bounds.maxX(); x += step) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z += step) {
                if (line.contains(x, z)) {
                    if (!terrain.suits(x, z)) {
                        return LayoutRefusal.WRONG_BIOME;
                    }
                    if (!belongs(x, z)) {
                        return LayoutRefusal.OUTSIDE_WORLD;
                    }
                    heights[columns++] = terrain.ground(x, z);
                    wet += terrain.isWater(x, z) ? 1 : 0;
                }
            }
        }
        if (columns == 0) {
            return LayoutRefusal.NO_ROOM;
        }
        if (!context.entersWater() && wet > columns * MAX_WATER) {
            return LayoutRefusal.WATER;
        }
        for (int along = 0; along < line.length(); along++) {
            if (floods(line.x(along), line.z(along))) {
                return LayoutRefusal.WATER;
            }
            if (!terrain.suits(new LayoutBounds(line.x(along), line.z(along), line.x(along), line.z(along)).grown(settings.getWall().getThickness() / 2 + 1))) {
                return LayoutRefusal.WRONG_BIOME;
            }
        }
        Arrays.sort(heights, 0, columns);
        int rise = heights[columns - 1 - columns / 20] - heights[columns / 20];
        boolean level = settings.getGround() == SiteGround.LEVEL;
        int length = level ? Math.min(bounds.width(), bounds.depth()) : Math.max(bounds.width(), bounds.depth());
        if (rise > UNEVEN + settings.getMaxSlope() * length) {
            return LayoutRefusal.TOO_STEEP;
        }
        if (!level && isBroken(line, bounds)) {
            return LayoutRefusal.TOO_STEEP;
        }
        if (!new WallPlanner(context, new LayoutDraft(context), settings.getWall(), loop, List.of(), (x, z) -> false).settle()) {
            steep.add(loop);
            return LayoutRefusal.TOO_STEEP;
        }
        return isFirm(line, bounds, step, columns) ? null : LayoutRefusal.HOLLOW_GROUND;
    }

    /** Whether a wall would climb a cliff or have one at its inner foot, or more than a few columns inside it lie beside one. */
    private boolean isBroken(WallLine line, LayoutBounds bounds) {
        int foot = settings.getWall().getThickness() / 2 + CLIFF_WIDTH;
        for (int along = 0; along < line.length(); along += CLIFF_WIDTH / 2) {
            int x = line.x(along);
            int z = line.z(along);
            int ahead = (along + 2 * CLIFF_WIDTH) % line.length();
            if (isCliff(x, z, line.x(ahead), line.z(ahead))) {
                return true;
            }
            for (int[] side : WallDrawing.SIDES) {
                int footX = x + side[0] * foot;
                int footZ = z + side[1] * foot;
                if (line.contains(footX, footZ) && isCliff(x, z, footX, footZ)) {
                    return true;
                }
            }
        }
        int columns = 0;
        int cliffs = 0;
        for (int x = bounds.minX(); x <= bounds.maxX(); x += CLIFF_WIDTH) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z += CLIFF_WIDTH) {
                if (line.contains(x, z)) {
                    columns++;
                    cliffs += isCliff(x, z, x + CLIFF_WIDTH, z) || isCliff(x, z, x, z + CLIFF_WIDTH) ? 1 : 0;
                }
            }
        }
        return cliffs > columns * MAX_CLIFFS;
    }

    private boolean isCliff(int x, int z, int besideX, int besideZ) {
        return Math.abs(terrain.ground(x, z) - terrain.ground(besideX, besideZ)) > CLIFF;
    }

    /** Whether next to nothing of the land inside a wall lies right over a cave too deep to fill. */
    private boolean isFirm(WallLine line, LayoutBounds bounds, int step, int columns) {
        LongArrayList inside = new LongArrayList();
        for (int x = bounds.minX(); x <= bounds.maxX(); x += step) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z += step) {
                if (line.contains(x, z)) {
                    inside.add(GroundWorks.key(x, z));
                }
            }
        }
        terrain.expectCaves(inside);
        int hollow = 0;
        for (int index = 0; index < inside.size(); index++) {
            int x = GroundWorks.x(inside.getLong(index));
            int z = GroundWorks.z(inside.getLong(index));
            hollow += terrain.hole(x, terrain.ground(x, z), z) > LayoutTerrain.MAX_HOLE ? 1 : 0;
        }
        return hollow <= columns * MAX_HOLLOW;
    }

    /** Whether a wall there would stand in water, which would leave a gap in it. */
    private boolean floods(int x, int z) {
        int reach = settings.getWall().getThickness() / 2 + 1;
        for (int besideX = -reach; besideX <= reach && !context.entersWater(); besideX += reach) {
            for (int besideZ = -reach; besideZ <= reach; besideZ += reach) {
                if (terrain.isWater(x + besideX, z + besideZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    static LayoutBounds bounds(List<WallCorner> loop) {
        LayoutBounds bounds = null;
        for (WallCorner corner : loop) {
            LayoutBounds here = new LayoutBounds(corner.x(), corner.z(), corner.x(), corner.z());
            bounds = bounds == null ? here : bounds.union(here);
        }
        return bounds;
    }

    private static List<WallCorner> rectangle(Spot spot, int reachX, int reachZ) {
        return List.of(new WallCorner(spot.x() - reachX, spot.z() - reachZ), new WallCorner(spot.x() + reachX, spot.z() - reachZ),
                new WallCorner(spot.x() + reachX, spot.z() + reachZ), new WallCorner(spot.x() - reachX, spot.z() + reachZ));
    }

    /** An oval of straight sides, one of them across each axis. */
    private static List<WallCorner> rounded(Spot spot, double reachX, double reachZ) {
        int corners = Math.clamp(Math.round(Math.PI * (reachX + reachZ) / ROUND_SIDE / 4) * 4, 8, 16);
        List<WallCorner> loop = new ArrayList<>();
        double out = 1 / Math.cos(Math.PI / corners);
        for (int corner = 0; corner < corners; corner++) {
            double angle = 2 * Math.PI * (corner + 0.5D) / corners;
            loop.add(new WallCorner(spot.x() + (int) Math.round(Math.sin(angle) * reachX * out), spot.z() - (int) Math.round(Math.cos(angle) * reachZ * out)));
        }
        return loop;
    }

    /** A loop of which every point is about as hard to reach from the middle, so it keeps to a hilltop and runs along slopes. */
    private List<WallCorner> fitted(Spot spot, double area) {
        double half = Math.sqrt(area / Math.PI);
        int longest = (int) Math.ceil(2.2D * half);
        double[][] effort = new double[SPOKES][longest + 1];
        for (int spoke = 0; spoke < SPOKES; spoke++) {
            double stepX = Math.sin(2 * Math.PI * spoke / SPOKES);
            double stepZ = -Math.cos(2 * Math.PI * spoke / SPOKES);
            for (int away = 1; away <= longest; away++) {
                int x = spot.x() + (int) Math.round(stepX * away);
                int z = spot.z() + (int) Math.round(stepZ * away);
                if (Math.abs(x - context.x()) > limit || Math.abs(z - context.z()) > limit || !context.entersWater() && terrain.isWater(x, z)) {
                    Arrays.fill(effort[spoke], away, longest + 1, Double.MAX_VALUE);
                    break;
                }
                int ahead = terrain.ground(x + (int) Math.round(stepX * SLOPE_REACH), z + (int) Math.round(stepZ * SLOPE_REACH));
                int behind = terrain.ground(x - (int) Math.round(stepX * SLOPE_REACH), z - (int) Math.round(stepZ * SLOPE_REACH));
                double slope = Math.abs(ahead - behind) / (2D * SLOPE_REACH);
                effort[spoke][away] = effort[spoke][away - 1] + 1 + STEEP_COST * Math.max(0, slope - GENTLE);
            }
        }
        double low = 0;
        double high = longest * (1 + STEEP_COST);
        for (int round = 0; round < 24; round++) {
            double middle = (low + high) / 2;
            if (area(spokes(effort, middle, half)) < area) {
                low = middle;
            } else {
                high = middle;
            }
        }
        double[] spokes = spokes(effort, high, half);
        if (area(spokes) < area * 0.9D) {
            return null;
        }
        List<WallCorner> loop = new ArrayList<>();
        for (int spoke = 0; spoke < SPOKES; spoke++) {
            loop.add(new WallCorner(spot.x() + (int) Math.round(Math.sin(2 * Math.PI * spoke / SPOKES) * spokes[spoke]),
                    spot.z() - (int) Math.round(Math.cos(2 * Math.PI * spoke / SPOKES) * spokes[spoke])));
        }
        return straightened(loop);
    }

    private static double[] spokes(double[][] effort, double budget, double half) {
        double[] spokes = new double[SPOKES];
        for (int spoke = 0; spoke < SPOKES; spoke++) {
            int away = 0;
            while (away + 1 < effort[spoke].length && effort[spoke][away + 1] <= budget) {
                away++;
            }
            boolean blocked = away + 1 < effort[spoke].length && effort[spoke][away + 1] == Double.MAX_VALUE;
            spokes[spoke] = blocked ? away : Math.max(away, SHORTEST_SPOKE * half);
        }
        for (int pass = 0; pass < 3; pass++) {
            double[] smooth = new double[SPOKES];
            for (int spoke = 0; spoke < SPOKES; spoke++) {
                double even = (spokes[Math.floorMod(spoke - 1, SPOKES)] + 2 * spokes[spoke] + spokes[(spoke + 1) % SPOKES]) / 4;
                smooth[spoke] = Math.min(even, spokes[spoke] + 1);
            }
            spokes = smooth;
        }
        return spokes;
    }

    private static double area(double[] spokes) {
        double sum = 0;
        for (int spoke = 0; spoke < SPOKES; spoke++) {
            sum += spokes[spoke] * spokes[(spoke + 1) % SPOKES];
        }
        return sum * Math.sin(2 * Math.PI / SPOKES) / 2;
    }

    /** The loop with the corners that matter least taken out, until it has long straight sides. */
    private static List<WallCorner> straightened(List<WallCorner> loop) {
        double around = 0;
        for (int index = 0; index < loop.size(); index++) {
            WallCorner next = loop.get((index + 1) % loop.size());
            around += Math.hypot(next.x() - loop.get(index).x(), next.z() - loop.get(index).z());
        }
        int wanted = Math.clamp(Math.round(around / SIDE_LENGTH), LEAST_CORNERS, MOST_CORNERS);
        List<WallCorner> left = new ArrayList<>(loop);
        while (left.size() > wanted) {
            int least = 0;
            double leastArea = Double.MAX_VALUE;
            for (int index = 0; index < left.size(); index++) {
                WallCorner before = left.get(Math.floorMod(index - 1, left.size()));
                WallCorner here = left.get(index);
                WallCorner after = left.get((index + 1) % left.size());
                double area = Math.abs((double) (here.x() - before.x()) * (after.z() - before.z()) - (double) (after.x() - before.x()) * (here.z() - before.z()));
                if (area < leastArea) {
                    leastArea = area;
                    least = index;
                }
            }
            left.remove(least);
        }
        return squared(left);
    }

    /** The loop with the sides that run nearly along an axis laid along it, for a wall without small steps. */
    private static List<WallCorner> squared(List<WallCorner> loop) {
        double[] cornersX = loop.stream().mapToDouble(WallCorner::x).toArray();
        double[] cornersZ = loop.stream().mapToDouble(WallCorner::z).toArray();
        for (int pass = 0; pass < 24; pass++) {
            for (int index = 0; index < loop.size(); index++) {
                int next = (index + 1) % loop.size();
                double alongX = Math.abs(cornersX[next] - cornersX[index]);
                double alongZ = Math.abs(cornersZ[next] - cornersZ[index]);
                double[] across = alongZ < alongX * NEARLY_STRAIGHT ? cornersZ : alongX < alongZ * NEARLY_STRAIGHT ? cornersX : null;
                if (across != null) {
                    across[index] = across[next] = (across[index] + across[next]) / 2;
                }
            }
        }
        List<WallCorner> squared = new ArrayList<>();
        for (int index = 0; index < loop.size(); index++) {
            squared.add(new WallCorner((int) Math.round(cornersX[index]), (int) Math.round(cornersZ[index])));
        }
        return squared;
    }

    /**
     * The best place on a loop for a gate; null when every side runs aslant or into water.
     *
     * @param room     how far a gate has to stay from the corners where it can, in blocks
     * @param favoured the side it had better be on; null for none
     */
    WallGate gate(List<WallCorner> loop, int room, BlockFace favoured, RNG rng) {
        WallLine line = new WallLine(loop);
        LayoutBounds bounds = bounds(loop);
        int middle = terrain.ground((bounds.minX() + bounds.maxX()) / 2, (bounds.minZ() + bounds.maxZ()) / 2);
        WallGate best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int side = 0; side < line.corners().size(); side++) {
            double taste = rng.nextDouble() * 5;
            double wantedAlong = 0.3D + 0.4D * rng.nextDouble();
            double square = Math.max(Math.abs(line.outX(side)), Math.abs(line.outZ(side)));
            if (square < SQUARE_ENOUGH) {
                continue;
            }
            BlockFace out = WallDrawing.face(line.outX(side), line.outZ(side));
            WallCorner from = line.corners().get(side);
            WallCorner to = line.corners().get((side + 1) % line.corners().size());
            int length = Math.max(Math.abs(to.x() - from.x()), Math.abs(to.z() - from.z()));
            int margin = Math.min(room, length / 2);
            for (int along = margin; along <= length - margin; along += 3) {
                WallGate gate = new WallGate((int) Math.round(from.x() + (double) (to.x() - from.x()) * along / Math.max(1, length)),
                        (int) Math.round(from.z() + (double) (to.z() - from.z()) * along / Math.max(1, length)), out);
                double score = taste - 15 * (1 - square) - 0.12D * Math.abs(along - wantedAlong * length) - 0.6D * Math.max(0, room - margin)
                        + (out == favoured ? FAVOURED : favoured != null && out == favoured.opposite() ? -FAVOURED : 0) + approach(gate, middle);
                if (score > bestScore) {
                    best = gate;
                    bestScore = score;
                }
            }
        }
        return best;
    }

    /** What the land outside a gate is worth: level, dry and rather below the yard than above it. */
    private double approach(WallGate gate, int middle) {
        int at = terrain.ground(gate.x(), gate.z());
        int lowest = at;
        int highest = at;
        int wet = 0;
        for (int ahead = 1; ahead <= ROAD_AHEAD; ahead++) {
            int x = gate.columnX(ahead, 0);
            int z = gate.columnZ(ahead, 0);
            wet += terrain.isWater(x, z) ? 1 : 0;
            lowest = Math.min(lowest, terrain.ground(x, z));
            highest = Math.max(highest, terrain.ground(x, z));
        }
        if (terrain.isWater(gate.x(), gate.z())) {
            return Double.NEGATIVE_INFINITY;
        }
        return Math.clamp(middle - at, 0, 5) * 0.7D - 3D * wet - 1.2D * Math.max(0, highest - lowest - 3);
    }

    /** A dry way out of a gate that stays in reach: the direction with the least climbing, as blocks sideways per block ahead. */
    double easiestWay(WallCorner start, WallGate gate, int length, LayoutNoise noise) {
        double best = 0;
        double bestCost = Double.MAX_VALUE;
        for (int turn = -4; turn <= 4; turn++) {
            double aside = turn * 0.2D;
            int before = terrain.ground(start.x(), start.z());
            double cost = Math.abs(turn) * 0.8D + noise.grain(turn, 17) * 4;
            for (int ahead = 3; ahead <= length; ahead += 3) {
                int sideways = (int) Math.round(aside * ahead);
                int x = start.x() + gate.out().stepX() * ahead + gate.out().turned(1).stepX() * sideways;
                int z = start.z() + gate.out().stepZ() * ahead + gate.out().turned(1).stepZ() * sideways;
                int here = terrain.ground(x, z);
                cost += Math.abs(here - before) + (terrain.isWater(x, z) ? 6 : 0) + (context.reach().contains(x, z) ? 0 : 2);
                before = here;
            }
            if (cost < bestCost) {
                bestCost = cost;
                best = aside;
            }
        }
        return best;
    }
}
