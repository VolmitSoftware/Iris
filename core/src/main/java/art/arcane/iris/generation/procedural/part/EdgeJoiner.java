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

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Joins the blocks of joined parts by their sides: where one meets another block only at an edge or corner, it adds the
 * block between them that lies nearer the middle of the part.
 */
final class EdgeJoiner {
    /** Distances closer than this count as the same, so rounding does not pick the block. */
    private static final double SAME = 1.0E-6;
    private static final List<int[]> EDGES = steps(2);
    private static final List<int[]> CORNERS = steps(3);

    private final PartCanvas canvas;
    private final Map<Long, NativeBlockState> painted;
    private final Map<NativeBlockState, Boolean> firm = new HashMap<>();
    private final Set<Long> added = new HashSet<>();
    private final Deque<Long> open;

    private EdgeJoiner(PartCanvas canvas, Map<Long, NativeBlockState> painted) {
        this.canvas = canvas;
        this.painted = painted;
        this.open = new ArrayDeque<>(new TreeSet<>(canvas.joined().keySet()));
    }

    /** Whether it added any block to the canvas; {@code painted} has to be painted again then. */
    static boolean join(PartCanvas canvas, Map<Long, NativeBlockState> painted) {
        if (canvas.joined().isEmpty()) {
            return false;
        }
        EdgeJoiner joiner = new EdgeJoiner(canvas, painted);
        joiner.run();
        return !joiner.added.isEmpty();
    }

    private void run() {
        while (!open.isEmpty()) {
            long key = open.poll();
            int[] at = {PartCanvas.x(key), PartCanvas.y(key), PartCanvas.z(key)};
            if (!holds(at)) {
                continue;
            }
            for (int[] step : EDGES) {
                if (holds(moved(at, step)) && !isHeldAtEdge(at, step)) {
                    add(at, moved(at, step), waysOver(at, step));
                }
            }
            for (int[] step : CORNERS) {
                if (holds(moved(at, step)) && !isHeldAtCorner(at, step)) {
                    add(at, moved(at, step), waysOver(at, step));
                }
            }
        }
    }

    /** Whether the blocks beside both of the two lead from one to the other. */
    private boolean isHeldAtEdge(int[] at, int[] step) {
        if (leadsOver(at, step)) {
            return true;
        }
        int level = step[0] == 0 ? 0 : step[1] == 0 ? 1 : 2;
        for (int side = -1; side <= 1; side += 2) {
            int[] beside = at.clone();
            beside[level] += side;
            if (holds(beside) && holds(moved(beside, step)) && leadsOver(beside, step)) {
                return true;
            }
        }
        return false;
    }

    private boolean leadsOver(int[] at, int[] step) {
        for (int axis = 0; axis < 3; axis++) {
            if (step[axis] != 0 && holds(moved(at, axis, step))) {
                return true;
            }
        }
        return false;
    }

    /** Any block between the two meets both, by a side or at an edge that is joined on its own. */
    private boolean isHeldAtCorner(int[] at, int[] step) {
        int[] end = moved(at, step);
        for (int axis = 0; axis < 3; axis++) {
            int[] back = {-step[0], -step[1], -step[2]};
            if (holds(moved(at, axis, step)) || holds(moved(end, axis, back))) {
                return true;
            }
        }
        return false;
    }

    /** Every shortest row of blocks from one to the other, without the two, those that start lower first. */
    private static List<List<int[]>> waysOver(int[] at, int[] step) {
        List<List<int[]>> ways = new ArrayList<>();
        int[] upFirst = step[1] > 0 ? new int[]{0, 2, 1} : new int[]{1, 0, 2};
        for (int first : upFirst) {
            for (int second : upFirst) {
                if (first == second || step[first] == 0 || step[second] == 0) {
                    continue;
                }
                int[] next = moved(at, first, step);
                int[] last = moved(next, second, step);
                ways.add(isAt(last, moved(at, step)) ? List.of(next) : List.of(next, last));
            }
        }
        return ways;
    }

    private void add(int[] from, int[] to, List<List<int[]>> ways) {
        double[] start = canvas.joined().get(key(from));
        double[] end = canvas.joined().getOrDefault(key(to), start);
        List<int[]> nearest = null;
        double least = Double.MAX_VALUE;
        for (List<int[]> way : ways) {
            if (!way.stream().allMatch(this::isFree)) {
                continue;
            }
            double distance = way.stream().mapToDouble(block -> distance(block, start, end)).sum();
            if (distance < least - SAME) {
                least = distance;
                nearest = way;
            }
        }
        if (nearest == null) {
            return;
        }
        for (int[] block : nearest) {
            int[] source = distance(block, end, end) < distance(block, start, start) - SAME ? to : from;
            PartCanvas.Cell cell = canvas.get(key(source));
            double[] middle = canvas.joined().getOrDefault(key(source), start);
            canvas.place(block[0], block[1], block[2], PartMode.ADD, cell);
            canvas.join(key(block), middle);
            added.add(key(block));
            open.add(key(block));
        }
    }

    /** Whether a block may go there: not where a building or a placed object has one or keeps the space open, or a rule left it out. */
    private boolean isFree(int[] at) {
        long key = key(at);
        return canvas.kept(key) == null && canvas.built(key) == null && !canvas.cleared().contains(key)
                && (canvas.get(key) == null || painted.containsKey(key));
    }

    private boolean holds(int[] at) {
        long key = key(at);
        if (added.contains(key)) {
            return true;
        }
        NativeBlockState state = painted.get(key);
        return state != null && firm.computeIfAbsent(state, LooseBlocks::isFirm);
    }

    /** How far a block is from the line between two points. */
    private static double distance(int[] block, double[] start, double[] end) {
        double[] line = Vectors.subtract(end, start);
        double[] offset = Vectors.subtract(new double[]{block[0], block[1], block[2]}, start);
        double length = Vectors.dot(line, line);
        double along = length == 0 ? 0 : Math.max(0, Math.min(1, Vectors.dot(offset, line) / length));
        return Vectors.length(Vectors.subtract(offset, Vectors.scale(line, along)));
    }

    private static long key(int[] at) {
        return PartCanvas.key(at[0], at[1], at[2]);
    }

    private static int[] moved(int[] at, int[] step) {
        return new int[]{at[0] + step[0], at[1] + step[1], at[2] + step[2]};
    }

    private static int[] moved(int[] at, int axis, int[] step) {
        int[] moved = at.clone();
        moved[axis] += step[axis];
        return moved;
    }

    private static boolean isAt(int[] at, int[] other) {
        return key(at) == key(other);
    }

    /** The steps to every neighbour that differs along so many axes. */
    private static List<int[]> steps(int axes) {
        List<int[]> steps = new ArrayList<>();
        for (int y = -1; y <= 1; y++) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    if (Math.abs(x) + Math.abs(y) + Math.abs(z) == axes) {
                        steps.add(new int[]{x, y, z});
                    }
                }
            }
        }
        return List.copyOf(steps);
    }
}
