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
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.objects.Reference2BooleanOpenHashMap;

import java.util.ArrayList;
import java.util.List;

/**
 * Joins the blocks of joined parts by their sides: where one meets another block only at an edge or corner, it adds the
 * block between them that lies nearer the middle of the part.
 */
final class EdgeJoiner {
    /** Distances closer than this count as the same, so rounding does not pick the block. */
    private static final double SAME = 1.0E-6;
    /** The neighbours at an edge, then those at a corner. */
    static final List<Step> STEPS = steps();

    private final PartCanvas canvas;
    private final Long2ObjectMap<NativeBlockState> painted;
    /** Every painted block that has to be held by its sides, and those added. */
    private final BlockBits firm;
    private final LongArrayFIFOQueue open;
    private final LongArrayList added = new LongArrayList();

    private EdgeJoiner(PartCanvas canvas, Long2ObjectMap<NativeBlockState> painted) {
        this.canvas = canvas;
        this.painted = painted;
        this.firm = new BlockBits(painted.keySet());
        Reference2BooleanOpenHashMap<NativeBlockState> firmStates = new Reference2BooleanOpenHashMap<>();
        for (Long2ObjectMap.Entry<NativeBlockState> block : painted.long2ObjectEntrySet()) {
            NativeBlockState state = block.getValue();
            if (!firmStates.containsKey(state)) {
                firmStates.put(state, LooseBlocks.isFirm(state));
            }
            if (firmStates.getBoolean(state)) {
                long key = block.getLongKey();
                firm.add(PartCanvas.x(key), PartCanvas.y(key), PartCanvas.z(key));
            }
        }
        LongArrayList first = new LongArrayList();
        for (LongIterator keys = canvas.joined().keySet().iterator(); keys.hasNext(); ) {
            long key = keys.nextLong();
            if (!isHeldAround(PartCanvas.x(key), PartCanvas.y(key), PartCanvas.z(key))) {
                first.add(key);
            }
        }
        first.sort(null);
        this.open = new LongArrayFIFOQueue(first.size() + 1);
        first.forEach((long key) -> open.enqueue(key));
    }

    /** Whether a firm block has firm blocks to both sides along two of the three axes, which hold whatever else is around it. */
    private boolean isHeldAround(int x, int y, int z) {
        if (!firm.has(x, y, z)) {
            return false;
        }
        int axes = firm.has(x - 1, y, z) && firm.has(x + 1, y, z) ? 1 : 0;
        axes += firm.has(x, y - 1, z) && firm.has(x, y + 1, z) ? 1 : 0;
        return axes == 2 || axes == 1 && firm.has(x, y, z - 1) && firm.has(x, y, z + 1);
    }

    /** Adds blocks to the canvas and returns where; they are not in {@code painted} yet. */
    static LongList join(PartCanvas canvas, Long2ObjectMap<NativeBlockState> painted) {
        if (canvas.joined().isEmpty()) {
            return LongList.of();
        }
        EdgeJoiner joiner = new EdgeJoiner(canvas, painted);
        joiner.run();
        return joiner.added;
    }

    private void run() {
        while (!open.isEmpty()) {
            long key = open.dequeueLong();
            int x = PartCanvas.x(key);
            int y = PartCanvas.y(key);
            int z = PartCanvas.z(key);
            if (!firm.has(x, y, z)) {
                continue;
            }
            int around = around(x, y, z);
            for (Step step : STEPS) {
                if ((around & step.end()) != 0 && !step.isHeld(around)) {
                    add(new int[]{x, y, z}, step.offset());
                    around = around(x, y, z);
                }
            }
        }
    }

    /** Which of the 27 blocks around and at a position are firm, as {@link #bit} numbers them. */
    private int around(int x, int y, int z) {
        int around = 0;
        for (int stepX = -1; stepX <= 1; stepX++) {
            for (int stepY = -1; stepY <= 1; stepY++) {
                for (int stepZ = -1; stepZ <= 1; stepZ++) {
                    if (firm.has(x + stepX, y + stepY, z + stepZ)) {
                        around |= bit(stepX, stepY, stepZ);
                    }
                }
            }
        }
        return around;
    }

    static int bit(int stepX, int stepY, int stepZ) {
        return 1 << ((stepX + 1) * 9 + (stepY + 1) * 3 + stepZ + 1);
    }

    /**
     * The step to a neighbour that shares no side with the block.
     *
     * @param end     the neighbour
     * @param between any of these holds the two together
     * @param besides rows beside the two that lead from one to the other
     */
    record Step(int[] offset, int end, int between, List<Row> besides) {
        static Step of(int x, int y, int z) {
            int end = bit(x, y, z);
            if (x != 0 && y != 0 && z != 0) {
                // Any block between the two meets both, by a side or at an edge that is joined on its own.
                return new Step(new int[]{x, y, z}, end, bit(x, 0, 0) | bit(0, y, 0) | bit(0, 0, z) | bit(0, y, z) | bit(x, 0, z) | bit(x, y, 0), List.of());
            }
            List<Row> besides = new ArrayList<>();
            for (int side = -1; side <= 1; side += 2) {
                int besideX = x == 0 ? side : 0;
                int besideY = y == 0 ? side : 0;
                int besideZ = z == 0 ? side : 0;
                besides.add(new Row(bit(besideX, besideY, besideZ) | bit(besideX + x, besideY + y, besideZ + z), over(besideX, besideY, besideZ, x, y, z)));
            }
            return new Step(new int[]{x, y, z}, end, over(0, 0, 0, x, y, z), List.copyOf(besides));
        }

        /** The two blocks that share a side with both a position and the one an edge step away from it. */
        private static int over(int fromX, int fromY, int fromZ, int x, int y, int z) {
            return (x == 0 ? 0 : bit(fromX + x, fromY, fromZ)) | (y == 0 ? 0 : bit(fromX, fromY + y, fromZ)) | (z == 0 ? 0 : bit(fromX, fromY, fromZ + z));
        }

        boolean isHeld(int around) {
            if ((around & between) != 0) {
                return true;
            }
            for (Row row : besides) {
                if ((around & row.ends()) == row.ends() && (around & row.between()) != 0) {
                    return true;
                }
            }
            return false;
        }
    }

    /** Leads over when both of its ends are there and any of those between them. */
    private record Row(int ends, int between) {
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

    private void add(int[] from, int[] step) {
        int[] to = moved(from, step);
        double[] start = canvas.joined().get(key(from));
        double[] end = canvas.joined().getOrDefault(key(to), start);
        List<int[]> nearest = null;
        double least = Double.MAX_VALUE;
        for (List<int[]> way : waysOver(from, step)) {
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
            firm.add(block[0], block[1], block[2]);
            added.add(key(block));
            open.enqueue(key(block));
        }
    }

    /** Whether a block may go there: not where a building or a placed object has one or keeps the space open, or a rule left it out. */
    private boolean isFree(int[] at) {
        long key = key(at);
        return canvas.kept(key) == null && canvas.built(key) == null && !canvas.cleared().contains(key)
                && (canvas.get(key) == null || painted.containsKey(key));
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

    private static List<Step> steps() {
        List<Step> steps = new ArrayList<>();
        for (int axes = 2; axes <= 3; axes++) {
            for (int y = -1; y <= 1; y++) {
                for (int x = -1; x <= 1; x++) {
                    for (int z = -1; z <= 1; z++) {
                        if (Math.abs(x) + Math.abs(y) + Math.abs(z) == axes) {
                            steps.add(Step.of(x, y, z));
                        }
                    }
                }
            }
        }
        return List.copyOf(steps);
    }
}
