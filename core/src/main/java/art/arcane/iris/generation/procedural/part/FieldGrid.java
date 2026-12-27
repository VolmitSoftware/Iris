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

import java.util.Arrays;
import java.util.BitSet;

/** The blocks a field may fill, {@code reach} to each side of its middle line and as many layers up from its base. */
final class FieldGrid {
    private static final int[][] STEPS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
    private static final int SETTLE_PASSES = 2;
    private static final int NEAR = 2;

    private final int reach;
    private final int side;
    private final int layers;
    private BitSet solid;

    @FunctionalInterface
    interface Test {
        boolean at(int x, int y, int z);
    }

    @FunctionalInterface
    interface Visit {
        void at(int x, int y, int z);
    }

    FieldGrid(int reach, int layers) {
        this.reach = reach;
        this.side = 2 * reach + 1;
        this.layers = layers;
        this.solid = new BitSet();
    }

    static long volume(int reach, int layers) {
        long side = 2L * reach + 1;
        return side * side * layers;
    }

    private int index(int x, int y, int z) {
        return (y * side + z + reach) * side + x + reach;
    }

    private boolean isInside(int x, int y, int z) {
        return y >= 0 && y < layers && Math.abs(x) <= reach && Math.abs(z) <= reach;
    }

    private boolean isSolid(int x, int y, int z) {
        return isInside(x, y, z) && solid.get(index(x, y, z));
    }

    void solidify(Test test) {
        for (int y = 0; y < layers; y++) {
            for (int z = -reach; z <= reach; z++) {
                for (int x = -reach; x <= reach; x++) {
                    if (test.at(x, y, z)) {
                        solid.set(index(x, y, z));
                    }
                }
            }
        }
    }

    void carve(Test test) {
        BitSet kept = (BitSet) solid.clone();
        forEachSolid((x, y, z) -> {
            if (test.at(x, y, z)) {
                kept.clear(index(x, y, z));
            }
        });
        solid = kept;
    }

    /** Takes away the solid blocks within {@code reach} of {@code center} that pass the test, and returns how many places it looked at. */
    long carveWithin(double[] center, double reach, Test test) {
        int minX = Math.max(-this.reach, (int) Math.floor(center[0] - reach));
        int maxX = Math.min(this.reach, (int) Math.ceil(center[0] + reach));
        int minY = Math.max(0, (int) Math.floor(center[1] - reach));
        int maxY = Math.min(layers - 1, (int) Math.ceil(center[1] + reach));
        int minZ = Math.max(-this.reach, (int) Math.floor(center[2] - reach));
        int maxZ = Math.min(this.reach, (int) Math.ceil(center[2] + reach));
        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    int at = index(x, y, z);
                    if (solid.get(at) && test.at(x, y, z)) {
                        solid.clear(at);
                    }
                }
            }
        }
        return (long) Math.max(0, maxX - minX + 1) * Math.max(0, maxY - minY + 1) * Math.max(0, maxZ - minZ + 1);
    }

    /** Which way is out of the solid at a block, from the open space around it; null where nothing near is open. */
    double[] outward(int x, int y, int z) {
        double[] out = new double[3];
        for (int stepX = -NEAR; stepX <= NEAR; stepX++) {
            for (int stepY = -NEAR; stepY <= NEAR; stepY++) {
                for (int stepZ = -NEAR; stepZ <= NEAR; stepZ++) {
                    if (y + stepY >= 0 && !isSolid(x + stepX, y + stepY, z + stepZ)) {
                        out[0] += stepX;
                        out[1] += stepY;
                        out[2] += stepZ;
                    }
                }
            }
        }
        return Vectors.length(out) < 0.5 ? null : Vectors.normalize(out, Vectors.UP);
    }

    boolean isOpenSided(int x, int y, int z) {
        for (int[] step : STEPS) {
            if (y + step[1] >= 0 && !isSolid(x + step[0], y + step[1], z + step[2])) {
                return true;
            }
        }
        return false;
    }

    /** Leaves a skin {@code thickness} blocks deep. The base counts as closed, so the hollow stays hidden there. */
    void hollow(int thickness) {
        BitSet inner = (BitSet) solid.clone();
        for (int step = 0; step < thickness; step++) {
            BitSet shrunk = (BitSet) inner.clone();
            forEach(inner, (x, y, z) -> {
                for (int[] side : STEPS) {
                    int nextY = y + side[1];
                    if (nextY >= 0 && (!isInside(x + side[0], nextY, z + side[2]) || !inner.get(index(x + side[0], nextY, z + side[2])))) {
                        shrunk.clear(index(x, y, z));
                        return;
                    }
                }
            });
            inner.and(shrunk);
        }
        solid.andNot(inner);
    }

    /** Takes off single blocks that stick out and fills single pits, which read as noise rather than form. */
    void settle() {
        for (int pass = 0; pass < SETTLE_PASSES; pass++) {
            BitSet settled = (BitSet) solid.clone();
            int at = 0;
            for (int y = 0; y < layers; y++) {
                for (int z = -reach; z <= reach; z++) {
                    for (int x = -reach; x <= reach; x++, at++) {
                        int neighbors = neighbors(at, x, y, z);
                        if (neighbors <= 1) {
                            settled.clear(at);
                        } else if (neighbors >= 5) {
                            settled.set(at);
                        }
                    }
                }
            }
            solid = settled;
        }
    }

    /** @param at the {@link #index} of the block */
    private int neighbors(int at, int x, int y, int z) {
        int layer = side * side;
        // The ground carries the lowest layer.
        int count = y == 0 || solid.get(at - layer) ? 1 : 0;
        count += y < layers - 1 && solid.get(at + layer) ? 1 : 0;
        count += z > -reach && solid.get(at - side) ? 1 : 0;
        count += z < reach && solid.get(at + side) ? 1 : 0;
        count += x > -reach && solid.get(at - 1) ? 1 : 0;
        count += x < reach && solid.get(at + 1) ? 1 : 0;
        return count;
    }

    /** Keeps the largest mass, let down onto the base when it would hang above it, and whatever else stands there. */
    void dropLoose() {
        BitSet left = (BitSet) solid.clone();
        BitSet kept = new BitSet();
        BitSet largest = new BitSet();
        for (int start = left.nextSetBit(0); start >= 0; start = left.nextSetBit(start)) {
            BitSet mass = massFrom(start, left);
            left.andNot(mass);
            if (start < side * side) {
                kept.or(mass);
            }
            if (mass.cardinality() > largest.cardinality()) {
                largest = mass;
            }
        }
        int lowest = Math.max(0, largest.nextSetBit(0)) / (side * side);
        kept.or(largest.get(lowest * side * side, largest.length()));
        solid = kept;
    }

    private BitSet massFrom(int start, BitSet within) {
        BitSet mass = new BitSet();
        int[] queue = new int[64];
        int size = 0;
        queue[size++] = start;
        mass.set(start);
        while (size > 0) {
            int at = queue[--size];
            int x = at % side - reach;
            int z = at / side % side - reach;
            int y = at / (side * side);
            for (int[] step : STEPS) {
                if (!isInside(x + step[0], y + step[1], z + step[2])) {
                    continue;
                }
                int next = index(x + step[0], y + step[1], z + step[2]);
                if (within.get(next) && !mass.get(next)) {
                    mass.set(next);
                    if (size == queue.length) {
                        queue = Arrays.copyOf(queue, size * 2);
                    }
                    queue[size++] = next;
                }
            }
        }
        return mass;
    }

    void forEachSolid(Visit visit) {
        forEach(solid, visit);
    }

    private void forEach(BitSet blocks, Visit visit) {
        for (int at = blocks.nextSetBit(0); at >= 0; at = blocks.nextSetBit(at + 1)) {
            visit.at(at % side - reach, at / (side * side), at / side % side - reach);
        }
    }

    /** The highest solid block, the one nearest the middle when several are; null when there is none. */
    int[] summit() {
        int last = solid.length() - 1;
        if (last < 0) {
            return null;
        }
        int[] best = null;
        int top = last / (side * side);
        for (int z = -reach; z <= reach; z++) {
            for (int x = -reach; x <= reach; x++) {
                if (isSolid(x, top, z) && (best == null || x * x + z * z < best[0] * best[0] + best[2] * best[2])) {
                    best = new int[]{x, top, z};
                }
            }
        }
        return best;
    }
}
