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

package art.arcane.iris.probe.browser;


import java.util.Arrays;
import java.util.function.IntToDoubleFunction;

/** One row of a map. Cells smaller than a block share it, and are asked for once. */
final class RowOfBlocks {
    private final int[] blockOf;
    private final double[] cells;
    private final double[] xs;
    private final double[] zs;
    private final double[] values;
    private final double[] heights;
    private int heightsAt;
    private boolean hasHeights;

    RowOfBlocks(Grid grid) {
        blockOf = new int[grid.width()];
        cells = new double[blockOf.length];
        double[] blocks = new double[blockOf.length];
        int count = 0;
        for (int index = 0; index < blockOf.length; index++) {
            double block = Math.floor(grid.xOf(index));
            if (count == 0 || blocks[count - 1] != block) {
                blocks[count++] = block;
            }
            blockOf[index] = count - 1;
        }
        xs = Arrays.copyOf(blocks, count);
        zs = new double[count];
        values = new double[count];
        heights = new double[count];
    }

    double[] each(IntToDoubleFunction block) {
        for (int index = 0; index < xs.length; index++) {
            values[index] = block.applyAsDouble((int) xs[index]);
        }
        return spread(values, 0D);
    }

    double[] heights(Heights ground, int blockZ, int bottom) {
        sampleHeights(ground, blockZ);
        return spread(heights, bottom);
    }

    /** Asks for each block together with its height above the bottom of the dimension. */
    double[] each(Heights ground, int blockZ, Column column) {
        sampleHeights(ground, blockZ);
        for (int index = 0; index < xs.length; index++) {
            values[index] = column.value((int) xs[index], heights[index]);
        }
        return spread(values, 0D);
    }

    private void sampleHeights(Heights ground, int blockZ) {
        if (!hasHeights || heightsAt != blockZ) {
            Arrays.fill(zs, blockZ);
            ground.fill(xs, zs, xs.length, heights);
            heightsAt = blockZ;
            hasHeights = true;
        }
    }

    private double[] spread(double[] byBlock, double offset) {
        for (int index = 0; index < cells.length; index++) {
            cells[index] = byBlock[blockOf[index]] + offset;
        }
        return cells;
    }

    /** Fills in the height of every listed column above the bottom of the dimension. */
    @FunctionalInterface
    interface Heights {
        void fill(double[] xs, double[] zs, int size, double[] out);
    }

    @FunctionalInterface
    interface Column {
        double value(int x, double height);
    }
}
