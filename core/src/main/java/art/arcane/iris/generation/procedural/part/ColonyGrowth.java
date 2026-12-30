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

package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.pack.PackLimits;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Grows a {@link BranchGraph} through a crown, one round of a block per branch at a time. */
final class ColonyGrowth {
    private static final double STEP_BLOCKS = 1;
    private static final double STIFFNESS = 0.35;
    private static final double TRUNK_SWAY_FREQUENCY = 0.4;
    /** Rounds a spot may pull without anything getting nearer to it before it gives up. */
    private static final int PATIENCE = 5;

    private final BranchGraph graph = new BranchGraph();
    private final List<double[]> headings = new ArrayList<>();
    private final CrownSpace crown;
    private final PartCanvas canvas;
    private final double spacing;
    private final double reach;
    private final double gnarl;
    private final ProceduralValue droop;
    private final long seed;
    private double avoidance;

    private ColonyGrowth(CrownSpace crown, PartCanvas canvas, double spacing, double reach, double gnarl, ProceduralValue droop, long seed) {
        this.crown = crown;
        this.canvas = canvas;
        this.spacing = spacing;
        this.reach = reach;
        this.gnarl = gnarl;
        this.droop = droop;
        this.seed = seed;
    }

    static BranchGraph grow(PartColony colony, CrownSpace crown, PartSpot spot, PartCanvas canvas, RNG rng) {
        double t = spot.parentT();
        int count = (int) Math.round(Math.max(1, Math.min(PackLimits.MAX_PROCEDURAL_COLONY_POINTS, colony.points().sample(rng, t))));
        double spacing = Math.max(STEP_BLOCKS, colony.spacing().sample(rng, t));
        double reach = colony.reach() == null ? Double.MAX_VALUE : Math.max(spacing, colony.reach().sample(rng, t));
        double gnarl = Math.max(0, Math.min(1, colony.gnarl().sample(rng, t)));
        ProceduralValue droop = colony.droop().fix(rng);
        ColonyGrowth growth = new ColonyGrowth(crown, canvas, spacing, reach, gnarl, droop, rng.nextLong());
        growth.trunk();
        growth.avoidance = Math.clamp(colony.avoidance().sample(rng, t), 0, 1);
        double sunlight = Math.clamp(colony.sunlight().sample(rng, t), 0, 1);
        List<double[]> targets = crown.scatter(count, rng);
        if (growth.avoidance > 0) targets.removeIf(growth::occupied);
        if (sunlight > 0) {
            SkyColumns sky = new SkyColumns(canvas);
            targets.removeIf(p -> !sky.lit(round(p[0]), round(p[1]), round(p[2])) && rng.nextDouble() < sunlight);
        }
        growth.branches(targets);
        growth.graph.finish();
        return growth.graph;
    }

    private static int round(double value) { return (int) Math.round(value); }

    private boolean occupied(double[] p) {
        return canvas.has(round(p[0]), round(p[1]), round(p[2]));
    }

    private boolean obstacle(double[] p, int axis, int step) {
        return canvas.has(round(p[0]) + (axis == 0 ? step : 0), round(p[1]) + (axis == 1 ? step : 0),
                round(p[2]) + (axis == 2 ? step : 0));
    }

    private void trunk() {
        int steps = (int) Math.round(crown.trunk() / STEP_BLOCKS);
        add(crown.trunkAt(0), -1, crown.axis());
        for (int step = 1; step <= steps; step++) {
            double sway = gnarl * Math.min(1, step / 3.0) * 1.5;
            double[] position = crown.trunkAt(step * STEP_BLOCKS);
            position = Vectors.addScaled(position, crown.across(), sway * (PartNoise.line(step * TRUNK_SWAY_FREQUENCY, seed) * 2 - 1));
            position = Vectors.addScaled(position, crown.beside(), sway * (PartNoise.line(step * TRUNK_SWAY_FREQUENCY, seed + 1) * 2 - 1));
            double[] last = graph.position(graph.size() - 1);
            add(position, graph.size() - 1, Vectors.normalize(Vectors.subtract(position, last), crown.axis()));
        }
    }

    private int add(double[] position, int parent, double[] heading) {
        headings.add(heading);
        return graph.add(position, parent);
    }

    private void branches(List<double[]> spots) {
        List<Pull> pulls = new ArrayList<>(spots.size());
        for (double[] spot : spots) {
            pulls.add(new Pull(spot));
        }
        // Only the end of the trunk splits, or every spot in a low crown would sprout from the bark beside it.
        int measured = Math.max(0, graph.size() - 1);
        while (!pulls.isEmpty()) {
            canvas.sample((long) pulls.size() * (graph.size() - measured));
            for (Pull pull : pulls) {
                pull.measure(graph, measured);
            }
            measured = graph.size();
            pulls.removeIf(pull -> pull.distance <= spacing || pull.patience <= 0);
            if (!sprout(pulls)) {
                return;
            }
        }
    }

    /** Every branch something pulls on grows a block; false when none did. */
    private boolean sprout(List<Pull> pulls) {
        double noticed = Math.max(reach, pulls.stream().mapToDouble(pull -> pull.distance).min().orElse(0));
        Map<Integer, double[]> towardByNode = new TreeMap<>();
        for (Pull pull : pulls) {
            if (pull.distance <= noticed) {
                double[] toward = Vectors.normalize(Vectors.subtract(pull.spot, graph.position(pull.nearest)), crown.axis());
                towardByNode.merge(pull.nearest, toward, Vectors::add);
            }
            pull.patience--;
        }
        boolean grew = false;
        for (Map.Entry<Integer, double[]> pulled : towardByNode.entrySet()) {
            int node = pulled.getKey();
            double[] heading = bent(node, Vectors.normalize(pulled.getValue(), headings.get(node)));
            double[] next = Vectors.addScaled(graph.position(node), heading, STEP_BLOCKS);
            if (!crown.influence().excludes(next[0], next[1], next[2]) && (avoidance <= 0 || !occupied(next)) && !isTaken(node, next)) {
                add(next, node, heading);
                grew = true;
            }
        }
        return grew || pulls.stream().anyMatch(pull -> pull.patience > 0) && !towardByNode.isEmpty();
    }

    private double[] bent(int node, double[] toward) {
        double[] heading = Vectors.addScaled(toward, headings.get(node), STIFFNESS);
        heading[1] -= droop.at(crown.outness(graph.position(node)));
        double[] at = graph.position(node);
        for (int axis = 0; axis < heading.length; axis++) {
            if (avoidance > 0) {
                heading[axis] += FormRules.steer(avoidance, obstacle(at, axis, -1), obstacle(at, axis, 1),
                        obstacle(at, axis, -2), obstacle(at, axis, 2));
            }
            heading[axis] += crown.influence().force(axis, at[0], at[1], at[2]);
            heading[axis] += gnarl * 1.6 * (PartNoise.hash(node, axis, 0, seed) - 0.5);
        }
        return Vectors.normalize(heading, toward);
    }

    private boolean isTaken(int node, double[] next) {
        for (int other = node + 1; other < graph.size(); other++) {
            if (graph.parent(other) == node && Vectors.length(Vectors.subtract(graph.position(other), next)) < STEP_BLOCKS * 0.5) {
                return true;
            }
        }
        return false;
    }

    /** One spot of free space, and the branch nearest to it. */
    private static final class Pull {
        private final double[] spot;
        private int nearest;
        private double distance = Double.MAX_VALUE;
        private int patience = PATIENCE;

        Pull(double[] spot) {
            this.spot = spot;
        }

        void measure(BranchGraph graph, int from) {
            for (int node = from; node < graph.size(); node++) {
                double[] position = graph.position(node);
                double x = position[0] - spot[0];
                double y = position[1] - spot[1];
                double z = position[2] - spot[2];
                double measured = Math.sqrt(x * x + y * y + z * z);
                if (measured < distance) {
                    distance = measured;
                    nearest = node;
                    patience = PATIENCE;
                }
            }
        }
    }
}
