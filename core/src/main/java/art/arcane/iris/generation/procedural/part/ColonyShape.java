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
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Branches grown by space colonization: spots spread through the crown each pull on the nearest branch, branches grow
 * a block at a time toward what pulls on them, and a spot a branch has reached is done. Thickness follows from how much
 * of the colony hangs on each branch.
 */
final class ColonyShape implements PartShape {
    private static final double THIN_RADIUS_BLOCKS = 0.5;
    private static final double SAMPLE_SPACING_BLOCKS = 0.25;

    private final PartSpot base;
    private final CrownSpace crown;
    private final BranchGraph graph;
    private final int[] mainBranch;

    private ColonyShape(PartSpot base, CrownSpace crown, BranchGraph graph) {
        this.base = base;
        this.crown = crown;
        this.graph = graph;
        this.mainBranch = graph.heaviestPath();
    }

    /** Grows the branches from {@code spot} and places their blocks. */
    static ColonyShape grow(PartColony colony, PartSpot spot, PartFill fill, RNG rng) {
        CrownSpace crown = CrownSpace.of(colony, spot, rng);
        BranchGraph graph = ColonyGrowth.grow(colony, crown, spot, fill.canvas(), rng);
        ColonyShape shape = new ColonyShape(spot, crown, graph);
        shape.draw(fill, colony.trunkRadius().sample(rng, spot.parentT()), colony.taper().sample(rng, spot.parentT()));
        return shape;
    }

    /** The end of every branch, from where it forked off to its tip, for the parts that grow there. */
    List<PartShape> twigs() {
        List<PartShape> twigs = new ArrayList<>();
        for (int node = 0; node < graph.size(); node++) {
            if (graph.isTip(node)) {
                twigs.add(new Twig(graph.twig(node)));
            }
        }
        return twigs;
    }

    /** The stretch of branch between a fork and a tip, one node after the other. */
    private final class Twig implements PartShape {
        private final int[] nodes;

        private Twig(int[] nodes) {
            this.nodes = nodes;
        }

        @Override
        public PartSpot spotAt(double t) {
            int node = nodes[(int) Math.round(Math.max(0, Math.min(1, t)) * (nodes.length - 1))];
            double[] position = graph.position(node);
            double[] block = {Math.round(position[0]), Math.round(position[1]), Math.round(position[2])};
            return new PartSpot(block, graph.heading(node, crown.axis()), crown.along(position), ColonyShape.this.length(),
                    crown.outward(position, base.outward()));
        }

        @Override
        public double length() {
            return graph.distance(nodes[nodes.length - 1]) - graph.distance(nodes[0]);
        }

        @Override
        public double defaultAt() {
            return TIP;
        }
    }

    // Thin branches first, so a thick one keeps its own grain where they join.
    private void draw(PartFill fill, double trunkRadius, double taper) {
        double exponent = 1 / Math.max(PackLimits.MIN_PROCEDURAL_COLONY_TAPER, Math.min(PackLimits.MAX_PROCEDURAL_COLONY_TAPER, taper));
        double[] radii = new double[graph.size()];
        for (int node = 0; node < radii.length; node++) {
            radii[node] = trunkRadius * Math.pow(graph.load(node) / (double) graph.load(0), exponent);
        }
        double farthest = Math.max(1, IntStream.range(0, graph.size()).mapToDouble(graph::distance).max().orElse(1));
        List<Integer> thinFirst = new ArrayList<>(IntStream.range(1, graph.size()).boxed().toList());
        thinFirst.sort(Comparator.comparingDouble((Integer node) -> radii[node]).thenComparingInt(node -> node));
        for (int node : thinFirst) {
            drawBranch(fill, node, radii[node], farthest);
        }
        for (int node = 0; node < graph.size(); node++) {
            if (graph.isTip(node)) {
                double[] tip = graph.position(node);
                fill.canvas().addTip(new PartCanvas.Tip(round(tip[0]), round(tip[1]), round(tip[2]), graph.heading(node, crown.axis()), fill.role()));
            }
        }
    }

    private void drawBranch(PartFill fill, int node, double radius, double farthest) {
        double[] from = graph.position(graph.parent(node));
        double[] to = graph.position(node);
        PartCanvas.Axis axis = PartCanvas.Axis.along(graph.heading(node, crown.axis()));
        double span = Vectors.length(Vectors.subtract(to, from));
        double start = graph.distance(node) - span;
        if (radius > THIN_RADIUS_BLOCKS) {
            int steps = Math.max(1, (int) Math.ceil(span / SAMPLE_SPACING_BLOCKS));
            for (int step = 0; step <= steps; step++) {
                double t = step / (double) steps;
                drawBall(fill, Vectors.addScaled(from, Vectors.subtract(to, from), t), radius, Math.min(1, (start + span * t) / farthest), axis);
            }
        }
        // A ball no wider than a block can miss every block, so the middle line is always drawn.
        drawLine(fill, from, to, Math.min(1, start / farthest), Math.min(1, graph.distance(node) / farthest), axis);
    }

    /** Every block the line passes through, so each shares a side with the one before it. */
    private static void drawLine(PartFill fill, double[] from, double[] to, double alongFrom, double alongTo, PartCanvas.Axis axis) {
        int[] block = {round(from[0]), round(from[1]), round(from[2])};
        int[] last = {round(to[0]), round(to[1]), round(to[2])};
        fill.place(block[0], block[1], block[2], 0, alongFrom, axis, from);
        while (!Arrays.equals(block, last)) {
            int next = -1;
            double nearest = Double.MAX_VALUE;
            for (int side = 0; side < block.length; side++) {
                if (block[side] != last[side]) {
                    double crossing = (block[side] + 0.5 * Integer.signum(last[side] - block[side]) - from[side]) / (to[side] - from[side]);
                    if (crossing < nearest) {
                        nearest = crossing;
                        next = side;
                    }
                }
            }
            block[next] += Integer.signum(last[next] - block[next]);
            fill.place(block[0], block[1], block[2], 0, alongFrom + (alongTo - alongFrom) * nearest, axis,
                    Vectors.addScaled(from, Vectors.subtract(to, from), nearest));
        }
    }

    private void drawBall(PartFill fill, double[] center, double radius, double along, PartCanvas.Axis axis) {
        int reach = (int) Math.ceil(radius);
        if (reach > PackLimits.MAX_PROCEDURAL_REACH) {
            throw new IllegalArgumentException("Colony trunk radius too large");
        }
        long side = 2L * reach + 3;
        fill.canvas().sample(side * side * side);
        if (fill.measures()) {
            fill.reach(center[0] - radius, center[1] - radius, center[2] - radius, center[0] + radius, center[1] + radius, center[2] + radius);
            return;
        }
        for (int x = round(center[0]) - reach; x <= round(center[0]) + reach; x++) {
            for (int y = round(center[1]) - reach; y <= round(center[1]) + reach; y++) {
                for (int z = round(center[2]) - reach; z <= round(center[2]) + reach; z++) {
                    double[] fromCenter = {x - center[0], y - center[1], z - center[2]};
                    double[] fromBase = {x - base.origin()[0], y - base.origin()[1], z - base.origin()[2]};
                    double edge = Vectors.length(fromCenter);
                    if (edge <= radius && Vectors.dot(fromBase, crown.axis()) >= -0.5) {
                        fill.place(x, y, z, edge / (radius + 1), along, axis, center);
                    }
                }
            }
        }
    }

    /** {@code t} of the way along the thickest branch, from the base to its tip. */
    @Override
    public PartSpot spotAt(double t) {
        double position = Math.max(0, Math.min(1, t)) * (mainBranch.length - 1);
        int index = (int) Math.floor(position);
        int next = Math.min(mainBranch.length - 1, index + 1);
        double[] from = graph.position(mainBranch[index]);
        double[] center = Vectors.addScaled(from, Vectors.subtract(graph.position(mainBranch[next]), from), position - index);
        double[] heading = graph.heading(mainBranch[next], crown.axis());
        return new PartSpot(center, heading, t, length(), crown.outward(center, base.outward()));
    }

    @Override
    public double length() {
        return graph.distance(mainBranch[mainBranch.length - 1]);
    }

    @Override
    public double defaultAt() {
        return TIP;
    }

    private static int round(double value) {
        return (int) Math.round(value);
    }
}
