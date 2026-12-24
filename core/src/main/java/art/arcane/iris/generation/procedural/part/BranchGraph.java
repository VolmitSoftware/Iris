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

import java.util.ArrayList;
import java.util.List;

/** Branches as nodes about a block apart, each knowing the one it grew from. Node 0 is the base. */
final class BranchGraph {
    private static final int SMOOTHING_PASSES = 2;

    private final List<double[]> positions = new ArrayList<>();
    private final List<Integer> parents = new ArrayList<>();
    private int[] childCounts;
    private int[] loads;
    private double[] distances;

    int add(double[] position, int parent) {
        if (positions.size() >= PackLimits.MAX_PROCEDURAL_COLONY_NODES) {
            throw new IllegalArgumentException("Colony grows too many branches");
        }
        positions.add(position);
        parents.add(parent);
        return positions.size() - 1;
    }

    int size() {
        return positions.size();
    }

    double[] position(int node) {
        return positions.get(node);
    }

    int parent(int node) {
        return parents.get(node);
    }

    /** The way the branch runs into the node; {@code atBase} for the base. */
    double[] heading(int node, double[] atBase) {
        return node == 0 ? atBase.clone() : Vectors.normalize(Vectors.subtract(position(node), position(parent(node))), atBase);
    }

    /** Evens out the steps the branches grew in and works out what hangs on each node. */
    void finish() {
        int size = size();
        childCounts = new int[size];
        for (int node = 1; node < size; node++) {
            childCounts[parent(node)]++;
        }
        for (int pass = 0; pass < SMOOTHING_PASSES; pass++) {
            smooth();
        }
        loads = new int[size];
        distances = new double[size];
        for (int node = size - 1; node >= 0; node--) {
            loads[node]++;
            if (node > 0) {
                loads[parent(node)] += loads[node];
            }
        }
        for (int node = 1; node < size; node++) {
            distances[node] = distances[parent(node)] + Vectors.length(Vectors.subtract(position(node), position(parent(node))));
        }
    }

    private void smooth() {
        double[][] childSums = new double[size()][3];
        for (int node = 1; node < size(); node++) {
            childSums[parent(node)] = Vectors.add(childSums[parent(node)], position(node));
        }
        List<double[]> smoothed = new ArrayList<>(positions);
        for (int node = 1; node < size(); node++) {
            if (childCounts[node] > 0) {
                double[] around = Vectors.add(position(parent(node)), Vectors.scale(childSums[node], 1.0 / childCounts[node]));
                smoothed.set(node, Vectors.add(Vectors.scale(position(node), 0.5), Vectors.scale(around, 0.25)));
            }
        }
        for (int node = 1; node < size(); node++) {
            positions.set(node, smoothed.get(node));
        }
    }

    boolean isTip(int node) {
        return childCounts[node] == 0;
    }

    /** The nodes from the last fork before {@code tip} up to it. */
    int[] twig(int tip) {
        List<Integer> nodes = new ArrayList<>(List.of(tip));
        for (int node = tip; node != 0 && (node == tip || childCounts[node] == 1); node = parent(node)) {
            nodes.add(parent(node));
        }
        return nodes.reversed().stream().mapToInt(Integer::intValue).toArray();
    }

    /** How many nodes grow from this one, itself included. */
    int load(int node) {
        return loads[node];
    }

    /** Blocks from the base, measured along the branches. */
    double distance(int node) {
        return distances[node];
    }

    /** The nodes from the base to a tip that always follow the branch carrying the most. */
    int[] heaviestPath() {
        int[] heaviestChild = new int[size()];
        for (int node = size() - 1; node > 0; node--) {
            int rival = heaviestChild[parent(node)];
            if (rival == 0 || loads[node] >= loads[rival]) {
                heaviestChild[parent(node)] = node;
            }
        }
        List<Integer> path = new ArrayList<>(List.of(0));
        for (int node = heaviestChild[0]; node != 0; node = heaviestChild[node]) {
            path.add(node);
        }
        return path.stream().mapToInt(Integer::intValue).toArray();
    }
}
