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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Leads a wall through its gates and corners in runs along an axis. Where it has to go aslant it does so in steps several blocks deep,
 * which show whole faces of masonry where a slanting line of blocks shows a stripe for every block.
 */
final class WallSteps {
    private static final int LEAST = 3;
    private static final double BEND = 0.5D;
    /** A corner that far off a stop beside it is laid level with it. */
    private static final int NEARLY = 2;
    private static final double SHALLOW = 12D;
    private static final double CRAMPED = 6D;
    private static final double UNEVEN = 0.5D;
    private static final double ASIDE = 0.5D;
    private static final double BARRED = 20D;
    /** For a way that leads back on itself. */
    private static final double BACK = 100_000D;

    private final List<Stop> stops;
    private final WallLoop.Ground ground;
    private final int beside;
    private final int deep;
    private final int corner;

    /**
     * A place the wall leads through.
     *
     * @param room  how far it runs straight on from there to either side, or 0 for a corner
     * @param along the way it runs there, or null where either axis will do
     */
    record Stop(int x, int z, int room, BlockFace along) {
    }

    /** The corners of a way, without the one it starts at. */
    private record Way(List<WallCorner> corners, double cost) {
    }

    private WallSteps(List<Stop> stops, int beside, int deep, int corner, WallLoop.Ground ground) {
        this.stops = stops;
        this.beside = beside;
        this.deep = deep;
        this.corner = corner;
        this.ground = ground;
    }

    /**
     * @param stops  at least three, in the order the wall runs through them
     * @param beside how far the wall reaches to either side
     * @param deep   how deep the steps of an aslant stretch had better be
     * @param corner how deep a step may be to turn one square corner instead of several; 0 for none that is deeper than others
     * @param ground the columns it had better keep off
     */
    static List<WallCorner> through(List<Stop> stops, int beside, int deep, int corner, WallLoop.Ground ground) {
        return WallLoop.merged(new WallSteps(aligned(stops), beside, deep, corner, ground).corners());
    }

    /** Lays corners level with a stop they are nearly level with, which saves a scrap of a step. */
    private static List<Stop> aligned(List<Stop> stops) {
        List<Stop> aligned = new ArrayList<>(stops);
        for (int turn = 0; turn < 2 * aligned.size(); turn++) {
            int index = turn % aligned.size();
            for (int way = -1; way <= 1 && aligned.get(index).room() == 0; way += 2) {
                Stop here = aligned.get(index);
                Stop other = aligned.get(Math.floorMod(index + way, aligned.size()));
                int alongX = Math.abs(here.x() - other.x());
                int alongZ = Math.abs(here.z() - other.z());
                if (Math.min(alongX, alongZ) <= NEARLY && Math.max(alongX, alongZ) > NEARLY) {
                    aligned.set(index, alongX < alongZ ? new Stop(other.x(), here.z(), 0, null) : new Stop(here.x(), other.z(), 0, null));
                }
            }
        }
        return aligned;
    }

    /** The cheapest way around over all the axes the wall may come in and go on along at every stop. */
    private List<WallCorner> corners() {
        Way[][][] between = new Way[stops.size()][2][2];
        for (int index = 0; index < stops.size(); index++) {
            for (int leave = 0; leave < 2; leave++) {
                for (int next = 0; next < 2; next++) {
                    between[index][leave][next] = way(index, leave, next);
                }
            }
        }
        List<WallCorner> best = List.of();
        double least = Double.MAX_VALUE;
        for (int first = 0; first < 2; first++) {
            double[] costs = {Double.MAX_VALUE, Double.MAX_VALUE};
            costs[first] = 0;
            List<List<WallCorner>> ways = List.of(List.of(), List.of());
            for (int index = 0; index < stops.size(); index++) {
                double[] further = {Double.MAX_VALUE, Double.MAX_VALUE};
                List<List<WallCorner>> longer = new ArrayList<>(ways);
                for (int leave = 0; leave < 2; leave++) {
                    for (int next = 0; next < 2; next++) {
                        Way way = between[index][leave][next];
                        for (int arrive = 0; arrive < 2; arrive++) {
                            double cost = costs[arrive] == Double.MAX_VALUE ? Double.MAX_VALUE : costs[arrive] + turning(index, arrive, leave) + way.cost();
                            if (cost < further[next]) {
                                further[next] = cost;
                                List<WallCorner> corners = new ArrayList<>(ways.get(arrive));
                                corners.addAll(way.corners());
                                longer.set(next, corners);
                            }
                        }
                    }
                }
                costs = further;
                ways = longer;
            }
            if (costs[first] < least) {
                least = costs[first];
                best = ways.get(first);
            }
        }
        return best;
    }

    private Stop stop(int index) {
        return stops.get(Math.floorMod(index, stops.size()));
    }

    /** Which way along an axis the next stop lies, 0 for neither. */
    private int sign(int index, int axis) {
        Stop from = stop(index);
        Stop to = stop(index + 1);
        return Integer.signum(axis == 0 ? to.x() - from.x() : to.z() - from.z());
    }

    /** What it costs to come into a stop along one axis and to go on along another. */
    private double turning(int index, int arrive, int leave) {
        int in = sign(index - 1, arrive);
        int out = sign(index, leave);
        BlockFace along = stop(index).along();
        if (along == null) {
            return arrive != leave ? BEND : in == -out ? BACK : 0;
        }
        int axis = along.stepX() == 0 ? 1 : 0;
        int way = along.stepX() + along.stepZ();
        return (arrive == axis && in == way ? 0 : BACK) + (leave == axis && out == way ? 0 : BACK);
    }

    /** The best way from a stop to the next one that starts along one axis and ends along another. */
    private Way way(int index, int leave, int arrive) {
        Stop from = stop(index);
        Stop to = stop(index + 1);
        int along = Math.abs(leave == 0 ? to.x() - from.x() : to.z() - from.z());
        int across = Math.abs(leave == 0 ? to.z() - from.z() : to.x() - from.x());
        boolean ends = leave == arrive;
        if (along == 0 || !ends && across == 0) {
            return new Way(List.of(new WallCorner(to.x(), to.z())), BACK);
        }
        if (ends && across == 0) {
            return weighed(index, leave, new int[]{along}, new int[0]);
        }
        Way best = null;
        for (int count = 1; count <= Math.max(1, (ends ? across : Math.min(along, across)) / LEAST); count++) {
            double[] runs = new double[ends ? count + 1 : count];
            double[] steps = new double[count];
            Arrays.fill(runs, LEAST);
            Arrays.fill(steps, LEAST);
            runs[0] = Math.max(1, from.room());
            (ends ? runs : steps)[ends ? count : count - 1] = Math.max(1, to.room());
            Way way = weighed(index, leave, shares(along, runs, ends), shares(across, steps, false));
            best = best == null || way.cost() < best.cost() ? way : best;
        }
        return best;
    }

    /**
     * Splits a length evenly.
     *
     * @param least the least every part should have
     * @param ends  whether the first and the last one count half
     */
    private static int[] shares(int length, double[] least, boolean ends) {
        double[] parts = least.clone();
        double wanted = Arrays.stream(least).sum();
        if (wanted >= length) {
            Arrays.setAll(parts, index -> least[index] * length / wanted);
        } else {
            boolean[] fixed = new boolean[parts.length];
            boolean settled = false;
            while (!settled) {
                double left = length;
                double weights = 0;
                for (int index = 0; index < parts.length; index++) {
                    left -= fixed[index] ? least[index] : 0;
                    weights += fixed[index] ? 0 : weight(index, parts.length, ends);
                }
                settled = true;
                for (int index = 0; index < parts.length; index++) {
                    if (!fixed[index]) {
                        parts[index] = left * weight(index, parts.length, ends) / weights;
                        if (parts[index] < least[index]) {
                            parts[index] = least[index];
                            fixed[index] = true;
                            settled = false;
                        }
                    }
                }
            }
        }
        int[] shares = new int[parts.length];
        double at = 0;
        int done = 0;
        for (int index = 0; index < parts.length; index++) {
            at += parts[index];
            shares[index] = (int) Math.round(at) - done;
            done += shares[index];
        }
        return shares;
    }

    private static double weight(int index, int parts, boolean ends) {
        return ends && (index == 0 || index == parts - 1) ? 0.5D : 1;
    }

    /** Lays the runs along an axis and the steps across it one after the other, and tells how good that looks. */
    private Way weighed(int index, int axis, int[] runs, int[] steps) {
        Stop from = stop(index);
        Stop to = stop(index + 1);
        int alongX = axis == 0 ? sign(index, 0) : 0;
        int alongZ = axis == 0 ? 0 : sign(index, 1);
        int acrossX = axis == 0 ? 0 : sign(index, 0);
        int acrossZ = axis == 0 ? sign(index, 1) : 0;
        double length = Math.hypot(to.x() - from.x(), to.z() - from.z());
        List<WallCorner> corners = new ArrayList<>();
        double cost = CRAMPED * (Math.max(0, from.room() - runs[0]) + Math.max(0, to.room() - (runs.length > steps.length ? runs[runs.length - 1] : steps[steps.length - 1])));
        double aside = 0;
        int x = from.x();
        int z = from.z();
        for (int part = 0; part < runs.length + steps.length; part++) {
            boolean isRun = part % 2 == 0;
            int blocks = isRun ? runs[part / 2] : steps[part / 2];
            int nextX = x + blocks * (isRun ? alongX : acrossX);
            int nextZ = z + blocks * (isRun ? alongZ : acrossZ);
            cost += BARRED * barred(x, z, nextX, nextZ);
            x = nextX;
            z = nextZ;
            aside = Math.max(aside, Math.abs((x - from.x()) * (double) (to.z() - from.z()) - (z - from.z()) * (double) (to.x() - from.x())) / length);
            corners.add(new WallCorner(x, z));
        }
        boolean isCorner = runs.length == 1 && steps.length == 1;
        return new Way(corners, cost + (isCorner ? ASIDE / 2 : ASIDE) * aside + BEND * (runs.length + steps.length - 1) + unevenness(runs) + unevenness(steps) + depth(runs, steps));
    }

    /** What it costs that the parts between the first and the last one differ. */
    private static double unevenness(int[] parts) {
        int[] inner = parts.length < 3 ? parts : Arrays.copyOfRange(parts, 1, parts.length - 1);
        return parts.length < 3 ? 0 : UNEVEN * (Arrays.stream(inner).max().orElse(0) - Arrays.stream(inner).min().orElse(0));
    }

    /** What it costs that the steps are deeper or shallower than they should be. */
    private double depth(int[] runs, int[] steps) {
        if (steps.length == 0) {
            return 0;
        }
        double depth = Math.min(Arrays.stream(runs).max().orElse(0), Arrays.stream(steps).max().orElse(0));
        long shallow = Arrays.stream(steps).filter(step -> step < LEAST).count() + Arrays.stream(runs).filter(run -> run < LEAST).count();
        boolean isCorner = corner > 0 && runs.length == 1 && steps.length == 1 && depth >= 2 * deep;
        return (isCorner ? Math.max(0, depth - corner) : depth > deep ? steps.length * (depth - deep) : deep - depth) + SHALLOW * shallow;
    }

    /** How many columns the wall would take on a run, with the corner at its end, that it had better not. */
    private int barred(int fromX, int fromZ, int toX, int toZ) {
        int barred = 0;
        int alongX = Integer.signum(toX - fromX);
        int alongZ = Integer.signum(toZ - fromZ);
        int length = Math.abs(toX - fromX) + Math.abs(toZ - fromZ);
        for (int step = 0; length > 0 && step <= length + beside; step++) {
            for (int aside = -beside; aside <= beside; aside += Math.max(1, beside)) {
                barred += ground.bars(fromX + step * alongX + aside * alongZ, fromZ + step * alongZ + aside * alongX) ? 1 : 0;
            }
        }
        return barred;
    }
}
