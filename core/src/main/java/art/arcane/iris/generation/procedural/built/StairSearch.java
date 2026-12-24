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
import java.util.Comparator;
import java.util.List;

/** Finds where stairs fit between two floors: along the walls of a wing, turning corners when a wall is too short. */
final class StairSearch {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    private static final double STACKED = 5;
    /** More than anything against a spot adds up to. */
    private static final double IN_THE_TURRET = 100;
    private static final double IN_FRONT_OF_WINDOW = 1;
    private static final double AT_THE_DOOR = 3;
    private static final double TURN = 0.4;
    private static final double SPREAD = 1.5;
    /** How many of the best flights are looked at for one that cuts nothing off, once one is good enough. */
    private static final int COMPARED = 24;

    private record Scored(StairFlight flight, double score) {
    }

    private final StoreyPlan lower;
    private final StoreyPlan upper;
    private final StairFlight below;
    private final boolean crooked;

    private StairSearch(StoreyPlan lower, StoreyPlan upper, StairFlight below, boolean crooked) {
        this.lower = lower;
        this.upper = upper;
        this.below = below;
        this.crooked = crooked;
    }

    /**
     * The best flight between the floors; null when not even a ladder fits.
     *
     * @param below   the flight that leads up to {@code lower}, which this one may continue; null for none
     * @param crooked whether the walls move as they rise, which leaves little room and lets a ladder come up behind a wall
     */
    static StairFlight find(StoreyPlan lower, StoreyPlan upper, StairFlight below, List<BuildingWing> wings, boolean crooked, RNG rng) {
        StairSearch search = new StairSearch(lower, upper, below, crooked);
        List<Scored> flights = new ArrayList<>();
        for (int wing = 0; wing < wings.size(); wing++) {
            List<int[]> ring = search.ring(wings.get(wing));
            double wingScore = wings.get(wing).kind() == BuildingWing.Kind.TURRET ? IN_THE_TURRET : wing == 0 ? 0 : -0.5;
            for (int start = 0; start < ring.size(); start++) {
                for (int way = -1; way <= 1; way += 2) {
                    StairFlight flight = search.along(ring, start, way);
                    if (flight != null) {
                        flights.add(new Scored(flight, search.score(flight) + wingScore + rng.nextDouble() * SPREAD));
                    }
                }
            }
        }
        flights.sort(Comparator.comparingDouble(Scored::score).reversed());
        StairFlight best = null;
        int fewest = StoreyPlan.NOOK + 1;
        for (int index = 0; index < flights.size() && (best == null || index < COMPARED); index++) {
            StairFlight flight = flights.get(index).flight();
            int cutOff = search.cutOff(flight);
            if (cutOff == 0) {
                return flight;
            }
            if (cutOff < fewest) {
                fewest = cutOff;
                best = flight;
            }
        }
        return best == null ? search.ladder(rng) : best;
    }

    /** The blocks along the inside of a wing's walls, in order; empty when they do not go around. */
    private List<int[]> ring(BuildingWing wing) {
        return wing.isSquare() ? ring(wing.minX() + 1, wing.minZ() + 1, wing.maxX() - 1, wing.maxZ() - 1) : angledRing(wing);
    }

    private List<int[]> angledRing(BuildingWing wing) {
        double middleX = (wing.minX() + wing.maxX()) / 2D;
        double middleZ = (wing.minZ() + wing.maxZ()) / 2D;
        List<int[]> ring = new ArrayList<>();
        lower.shell().each((x, z, value) -> {
            if (wing.contains(x, z) && !wing.isEdge(x, z) && touchesEdge(wing, x, z)) {
                ring.add(new int[]{x, z});
            }
        });
        ring.sort(Comparator.comparingDouble(block -> Math.atan2(block[1] - middleZ, block[0] - middleX)));
        for (int index = 0; index < ring.size(); index++) {
            int[] block = ring.get(index);
            int[] next = ring.get((index + 1) % ring.size());
            if (Math.abs(block[0] - next[0]) + Math.abs(block[1] - next[1]) != 1) {
                return List.of();
            }
        }
        return ring;
    }

    private static boolean touchesEdge(BuildingWing wing, int x, int z) {
        for (int stepX = -1; stepX <= 1; stepX++) {
            for (int stepZ = -1; stepZ <= 1; stepZ++) {
                if (wing.isEdge(x + stepX, z + stepZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    private List<int[]> ring(int minX, int minZ, int maxX, int maxZ) {
        List<int[]> ring = new ArrayList<>();
        int least = crooked ? 1 : 2;
        if (maxX - minX < least || maxZ - minZ < least) {
            return ring;
        }
        for (int x = minX; x < maxX; x++) {
            ring.add(new int[]{x, minZ});
        }
        for (int z = minZ; z < maxZ; z++) {
            ring.add(new int[]{maxX, z});
        }
        for (int x = maxX; x > minX; x--) {
            ring.add(new int[]{x, maxZ});
        }
        for (int z = maxZ; z > minZ; z--) {
            ring.add(new int[]{minX, z});
        }
        return ring;
    }

    private StairFlight along(List<int[]> ring, int start, int way) {
        int climb = lower.height();
        if (climb + 2 > ring.size()) {
            return null;
        }
        int[] entry = ring.get(start);
        List<StairFlight.Step> steps = new ArrayList<>();
        int[] from = entry;
        for (int step = 1; step <= climb; step++) {
            int[] to = ring.get(Math.floorMod(start + step * way, ring.size()));
            steps.add(new StairFlight.Step(to[0], to[1], toward(from, to)));
            from = to;
        }
        int[] landing = landing(steps, ring.get(Math.floorMod(start + (climb + 1) * way, ring.size())));
        if (landing == null) {
            return null;
        }
        StairFlight flight = new StairFlight(lower.floorY(), climb, false, List.copyOf(steps), entry[0], entry[1], landing[0], landing[1]);
        return fits(flight) ? flight : null;
    }

    private int[] landing(List<StairFlight.Step> steps, int[] onward) {
        if (canStand(onward[0], onward[1], steps)) {
            return onward;
        }
        StairFlight.Step last = steps.getLast();
        for (BlockFace side : SIDES) {
            int x = last.x() + side.stepX();
            int z = last.z() + side.stepZ();
            if (canStand(x, z, steps)) {
                return new int[]{x, z};
            }
        }
        return null;
    }

    private boolean canStand(int x, int z, List<StairFlight.Step> steps) {
        return upper.isInside(x, z) && !upper.isHole(x, z) && !upper.isStairs(x, z) && !upper.isSeam(x, z)
                && steps.stream().noneMatch(step -> step.x() == x && step.z() == z);
    }

    private boolean fits(StairFlight flight) {
        boolean stacked = flight.sameWay(below);
        if (!lower.isInside(flight.entryX(), flight.entryZ()) || lower.isSeam(flight.entryX(), flight.entryZ()) || lower.isHole(flight.entryX(), flight.entryZ())
                || lower.isStairs(flight.entryX(), flight.entryZ())) {
            return false;
        }
        for (int index = 0; index < flight.steps().size(); index++) {
            StairFlight.Step step = flight.steps().get(index);
            if (!lower.isInside(step.x(), step.z()) || lower.isSeam(step.x(), step.z()) || lower.isKeptClear(step.x(), step.z()) || lower.isStairs(step.x(), step.z())
                    || lower.isHole(step.x(), step.z()) && !stacked) {
                return false;
            }
            if (flight.opens(index) && (!upper.isInside(step.x(), step.z()) || upper.isSeam(step.x(), step.z()) || upper.isOverWall(step.x(), step.z()) || upper.isKeptClear(step.x(), step.z()))) {
                return false;
            }
        }
        return true;
    }

    private double score(StairFlight flight) {
        double score = flight.sameWay(below) ? STACKED : 0;
        BlockFace way = flight.steps().getFirst().up();
        for (StairFlight.Step step : flight.steps()) {
            if (step.up() != way) {
                score -= TURN;
                way = step.up();
            }
            for (BlockFace side : SIDES) {
                int x = step.x() + side.stepX();
                int z = step.z() + side.stepZ();
                if (lower.isOpening(x, z)) {
                    score -= IN_FRONT_OF_WINDOW;
                }
                if (lower.isKeptClear(x, z)) {
                    score -= AT_THE_DOOR / 3;
                }
            }
        }
        return lower.isKeptClear(flight.entryX(), flight.entryZ()) ? score - AT_THE_DOOR : score;
    }

    /** The blocks of the worse of the two floors nobody can walk to any more, from the first step or from the last. */
    private int cutOff(StairFlight flight) {
        FloorGrid blocked = FloorGrid.over(lower.shell(), 0);
        FloorGrid open = FloorGrid.over(upper.shell(), 0);
        for (int index = 0; index < flight.steps().size(); index++) {
            StairFlight.Step step = flight.steps().get(index);
            blocked.set(step.x(), step.z(), 1);
            open.set(step.x(), step.z(), flight.opens(index) ? 1 : 0);
        }
        return Math.max(lower.outOfReachAround(flight.entryX(), flight.entryZ(), blocked), upper.outOfReachAround(flight.landingX(), flight.landingZ(), open));
    }

    private StairFlight ladder(RNG rng) {
        List<StairFlight> ladders = new ArrayList<>();
        lower.shell().each((x, z, value) -> {
            if (value != StoreyPlan.INSIDE || !upper.isInside(x, z) || lower.isSeam(x, z) || upper.isSeam(x, z) || upper.isOverWall(x, z) || lower.isKeptClear(x, z) || upper.isKeptClear(x, z)
                    || lower.isStairs(x, z) || lower.isHole(x, z)) {
                return;
            }
            for (BlockFace side : SIDES) {
                int wallX = x + side.stepX();
                int wallZ = z + side.stepZ();
                int standX = x - side.stepX();
                int standZ = z - side.stepZ();
                boolean carried = lower.isWall(wallX, wallZ) && (upper.isWall(wallX, wallZ) || crooked && upper.isInside(wallX, wallZ) && !upper.isHole(wallX, wallZ));
                if (carried && !lower.isOpening(wallX, wallZ) && !upper.isOpening(wallX, wallZ)
                        && lower.isInside(standX, standZ) && !lower.isSeam(standX, standZ) && !lower.isHole(standX, standZ) && !lower.isStairs(standX, standZ)
                        && canStand(standX, standZ, List.of())) {
                    StairFlight ladder = new StairFlight(lower.floorY(), lower.height(), true, List.of(new StairFlight.Step(x, z, side)),
                            standX, standZ, standX, standZ);
                    if (cutOff(ladder) <= StoreyPlan.NOOK) {
                        ladders.add(ladder);
                    }
                }
            }
        });
        return ladders.isEmpty() ? null : ladders.get(rng.i(ladders.size()));
    }

    private static BlockFace toward(int[] from, int[] to) {
        for (BlockFace side : SIDES) {
            if (from[0] + side.stepX() == to[0] && from[1] + side.stepZ() == to[1]) {
                return side;
            }
        }
        throw new IllegalArgumentException("Blocks are not beside each other");
    }
}
