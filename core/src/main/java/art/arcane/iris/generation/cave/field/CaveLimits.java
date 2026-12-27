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

package art.arcane.iris.generation.cave.field;

import art.arcane.iris.generation.hydrology.underground.WaterCaveCorridor;

import java.util.Arrays;

/**
 * Where one cave may carve in one chunk, and how freely: fully inside its depth range and well under the surface,
 * narrowing to nothing towards the ends of the range, towards the rock it keeps under the surface and towards columns
 * that do not list it. Columns are indexed as {@code (localX << 4) | localZ}; heights count from the dimension's bottom.
 */
final class CaveLimits {
    static final int CHUNK_COLUMNS = 256;
    private static final int CELL_COLUMNS = ChunkLattice.CELLS_PER_CHUNK_AXIS * ChunkLattice.CELLS_PER_CHUNK_AXIS;

    private final int[] depthMinYs;
    private final int[] depthMaxYs;
    private final double[] fadeBlocks;
    private final double[] ceilingFadeBlocks;
    private final int[] topY;
    private final boolean[] opensToSurface;
    private final double[] weight;
    private final CaveWallRelief wallRelief;
    private final WaterCaveCorridor corridor;
    private final int originX;
    private final int originZ;
    /** Per column, the heights between which nothing narrows the cave, so its openness there is the column's weight. */
    private final int[] fullFromY = new int[CHUNK_COLUMNS];
    private final int[] fullToY = new int[CHUNK_COLUMNS];
    private final int lowestY;
    private final int highestY;
    private final int[] cellTopY = new int[CELL_COLUMNS];
    private final boolean[] cellHasWeight = new boolean[CELL_COLUMNS];
    /** Per cell column, the heights between which no column of it is narrowed at all. */
    private final int[] cellFreeFromY = new int[CELL_COLUMNS];
    private final int[] cellFreeToY = new int[CELL_COLUMNS];

    /**
     * What the cave allows in each column of the chunk.
     *
     * @param depthMinY         lowest height of the cave's depth range
     * @param depthMaxY         highest height of the cave's depth range
     * @param fadeBlocks        blocks over which the cave narrows at both ends of the range
     * @param topY              highest height the cave may carve
     * @param opensToSurface    whether the cave reaches its top at full width, instead of closing under it
     * @param ceilingFadeBlocks blocks over which a cave that does not open to the surface closes under its top
     * @param weight            how much the column lists the cave, from 0 to 1
     */
    record Columns(int[] depthMinY, int[] depthMaxY, double[] fadeBlocks, int[] topY, boolean[] opensToSurface,
                   double[] ceilingFadeBlocks, double[] weight) {
        static Columns of(double[] weight) {
            return new Columns(new int[CHUNK_COLUMNS], new int[CHUNK_COLUMNS], new double[CHUNK_COLUMNS], new int[CHUNK_COLUMNS],
                    new boolean[CHUNK_COLUMNS], new double[CHUNK_COLUMNS], weight);
        }
    }

    CaveLimits(Columns columns, HeightBand band, CaveWallRelief wallRelief, WaterCaveCorridor corridor, int originX, int originZ) {
        this.wallRelief = wallRelief;
        this.corridor = corridor;
        this.originX = originX;
        this.originZ = originZ;
        this.depthMinYs = columns.depthMinY();
        this.depthMaxYs = columns.depthMaxY();
        this.fadeBlocks = columns.fadeBlocks();
        this.ceilingFadeBlocks = columns.ceilingFadeBlocks();
        this.topY = columns.topY();
        this.opensToSurface = columns.opensToSurface();
        this.weight = columns.weight();
        Arrays.fill(cellTopY, Integer.MIN_VALUE);
        Arrays.fill(fullToY, Integer.MIN_VALUE);
        Arrays.fill(cellFreeFromY, Integer.MIN_VALUE);
        Arrays.fill(cellFreeToY, Integer.MAX_VALUE);
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        for (int column = 0; column < CHUNK_COLUMNS; column++) {
            int cell = cellOf(column >> 4, column & 15);
            if (weight[column] <= 0D) {
                cellFreeToY[cell] = Integer.MIN_VALUE;
                continue;
            }
            if (wallRelief == null || weight[column] >= 1D) {
                int endBlocks = blocksToFull(fadeBlocks[column]);
                int ceilingBlocks = opensToSurface[column] ? 0 : blocksToFull(ceilingFadeBlocks[column]);
                fullFromY[column] = depthMinYs[column] + endBlocks;
                fullToY[column] = Math.min(depthMaxYs[column] - endBlocks, topY[column] - ceilingBlocks);
            }
            cellFreeFromY[cell] = Math.max(cellFreeFromY[cell], fullFromY[column]);
            cellFreeToY[cell] = weight[column] == 1D ? Math.min(cellFreeToY[cell], fullToY[column]) : Integer.MIN_VALUE;
            cellHasWeight[cell] = true;
            cellTopY[cell] = Math.max(cellTopY[cell], topY[column]);
            lowest = Math.min(lowest, depthMinYs[column]);
            highest = Math.max(highest, Math.min(depthMaxYs[column], topY[column]));
        }
        this.lowestY = Math.max(lowest, band.lowestY());
        this.highestY = Math.min(highest, band.highestY());
    }

    private static int cellOf(int localX, int localZ) {
        return ((localX / ChunkLattice.CELL_BLOCKS) * ChunkLattice.CELLS_PER_CHUNK_AXIS) + (localZ / ChunkLattice.CELL_BLOCKS);
    }

    int lowestY() {
        return lowestY;
    }

    int highestY() {
        return highestY;
    }

    /** Whether the cave carves nothing in this chunk. */
    boolean carvesNothing() {
        return highestY < lowestY;
    }

    /** Whether no column of the cell lets the cave carve at or above {@code bottomY}. */
    boolean cellIsClosed(int cellX, int cellZ, int bottomY) {
        int cell = (cellX * ChunkLattice.CELLS_PER_CHUNK_AXIS) + cellZ;
        return !cellHasWeight[cell] || cellTopY[cell] < bottomY;
    }

    /** Whether nothing narrows the cave in any block of the cell, the water caves nearby included. */
    boolean cellIsFree(int cellX, int cellZ, int bottomY) {
        int cell = (cellX * ChunkLattice.CELLS_PER_CHUNK_AXIS) + cellZ;
        int topY = bottomY + ChunkLattice.CELL_BLOCKS - 1;
        if (bottomY < cellFreeFromY[cell] || topY > cellFreeToY[cell]) {
            return false;
        }
        for (int y = bottomY; y <= topY; y++) {
            if (corridor.closesAt(y)) {
                return false;
            }
        }
        return true;
    }

    /** The part of {@link #openness(int, int)} that the water caves nearby leave to the block, from 0 to 1. */
    double shareLeftByWater(int column, int y) {
        return corridor.openness(column >> 4, y, column & 15);
    }

    /** How freely the cave carves the block, from 0 (not at all) to 1 (at its full size). */
    double openness(int column, int y) {
        if (y >= fullFromY[column] && y <= fullToY[column]) {
            return weight[column];
        }
        return narrowedOpenness(column, y, depthMinYs[column], depthMaxYs[column]);
    }

    private double narrowedOpenness(int column, int y, int depthMinY, int depthMaxY) {
        double columnWeight = weight[column];
        if (columnWeight <= 0D || y < depthMinY || y > depthMaxY) {
            return 0D;
        }
        int belowTop = topY[column] - y;
        if (belowTop < 0) {
            return 0D;
        }
        if (wallRelief != null && columnWeight < 1D) {
            double relief = wallRelief.sample(originX + (column >> 4), y, originZ + (column & 15));
            // A shared design stays continuous. Only move the wall inside its existing taper.
            columnWeight += relief * Math.min(columnWeight, 1D - columnWeight);
        }
        double openness = columnWeight * easeIn(Math.min(y - depthMinY, depthMaxY - y), fadeBlocks[column]);
        if (!opensToSurface[column]) {
            openness *= easeIn(belowTop, ceilingFadeBlocks[column]);
        }
        return openness;
    }

    /** The least distance at which {@link #easeIn} no longer narrows anything. */
    private static int blocksToFull(double fadeBlocks) {
        return (int) Math.ceil(Math.max(0D, fadeBlocks));
    }

    static double easeIn(int distance, double fadeBlocks) {
        if (fadeBlocks <= 0D || distance >= fadeBlocks) {
            return 1D;
        }
        double share = distance / fadeBlocks;
        return share * share * (3D - (2D * share));
    }
}
