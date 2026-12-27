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

/**
 * One field's values at the eight corners of a lattice cell, and the value interpolated between them at any block of
 * the cell. An interpolated value never leaves the range of the corners, so a shape can rule a whole cell out from
 * {@link #lowest()} and {@link #highest()} without looking at its blocks.
 *
 * <p>The blocks of a cell are numbered {@code (stepY << 4) | (stepX << 2) | stepZ}, its columns by the lower four bits.
 */
final class LatticeCell {
    /** A face holds four corners, and opposite faces are one cell apart. */
    private static final double SLOPE_PER_FACE_SUM = 1D / (4D * ChunkLattice.CELL_BLOCKS);
    private static final double STEP_SHARE = 1D / ChunkLattice.CELL_BLOCKS;
    private static final int COLUMNS = ChunkLattice.CELL_BLOCKS * ChunkLattice.CELL_BLOCKS;
    static final int BLOCKS = COLUMNS * ChunkLattice.CELL_BLOCKS;
    private static final long LAYER = (1L << COLUMNS) - 1L;

    private double lowWestNorth;
    private double lowWestSouth;
    private double lowEastNorth;
    private double lowEastSouth;
    private double highWestNorth;
    private double highWestSouth;
    private double highEastNorth;
    private double highEastSouth;
    /** Per column of the cell, the value interpolated across its bottom and top faces. */
    private final double[] lowAtColumn = new double[COLUMNS];
    private final double[] highAtColumn = new double[COLUMNS];
    private boolean columnsWorkedOut;
    private final double[] atBlock = new double[BLOCKS];
    private boolean blocksWorkedOut;

    static int layerOf(int block) {
        return block >> 4;
    }

    static int columnOf(int block) {
        return block & (COLUMNS - 1);
    }

    static int stepXOf(int block) {
        return (block >> 2) & (ChunkLattice.CELL_BLOCKS - 1);
    }

    static int stepZOf(int block) {
        return block & (ChunkLattice.CELL_BLOCKS - 1);
    }

    /** The blocks of the layers from {@code first} to {@code last}, a bit for each by its number, whether the cell has those layers or not. */
    static long layers(int first, int last) {
        long blocks = 0L;
        for (int layer = Math.max(0, first); layer <= Math.min(ChunkLattice.CELL_BLOCKS - 1, last); layer++) {
            blocks |= LAYER << (layer * COLUMNS);
        }
        return blocks;
    }

    void load(double[] values, ChunkLattice lattice, int cellX, int cellY, int cellZ) {
        lowWestNorth = values[lattice.pointIndex(cellX, cellY, cellZ)];
        lowWestSouth = values[lattice.pointIndex(cellX, cellY, cellZ + 1)];
        lowEastNorth = values[lattice.pointIndex(cellX + 1, cellY, cellZ)];
        lowEastSouth = values[lattice.pointIndex(cellX + 1, cellY, cellZ + 1)];
        highWestNorth = values[lattice.pointIndex(cellX, cellY + 1, cellZ)];
        highWestSouth = values[lattice.pointIndex(cellX, cellY + 1, cellZ + 1)];
        highEastNorth = values[lattice.pointIndex(cellX + 1, cellY + 1, cellZ)];
        highEastSouth = values[lattice.pointIndex(cellX + 1, cellY + 1, cellZ + 1)];
        columnsWorkedOut = false;
        blocksWorkedOut = false;
    }

    double lowest() {
        return Math.min(Math.min(Math.min(lowWestNorth, lowWestSouth), Math.min(lowEastNorth, lowEastSouth)),
                Math.min(Math.min(highWestNorth, highWestSouth), Math.min(highEastNorth, highEastSouth)));
    }

    double highest() {
        return Math.max(Math.max(Math.max(lowWestNorth, lowWestSouth), Math.max(lowEastNorth, lowEastSouth)),
                Math.max(Math.max(highWestNorth, highWestSouth), Math.max(highEastNorth, highEastSouth)));
    }

    /** How far every value of the cell stays from zero; 0 when the cell may cross it. */
    double distanceFromZero() {
        double lowest = lowest();
        if (lowest > 0D) {
            return lowest;
        }
        double highest = highest();
        return highest < 0D ? -highest : 0D;
    }

    /** How much the value changes per block towards higher X, averaged over the cell. */
    double slopeX() {
        return ((lowEastNorth + lowEastSouth + highEastNorth + highEastSouth)
                - (lowWestNorth + lowWestSouth + highWestNorth + highWestSouth)) * SLOPE_PER_FACE_SUM;
    }

    /** How much the value changes per block upwards, averaged over the cell. */
    double slopeY() {
        return ((highWestNorth + highWestSouth + highEastNorth + highEastSouth)
                - (lowWestNorth + lowWestSouth + lowEastNorth + lowEastSouth)) * SLOPE_PER_FACE_SUM;
    }

    /** How much the value changes per block towards higher Z, averaged over the cell. */
    double slopeZ() {
        return ((lowWestSouth + lowEastSouth + highWestSouth + highEastSouth)
                - (lowWestNorth + lowEastNorth + highWestNorth + highEastNorth)) * SLOPE_PER_FACE_SUM;
    }

    /** The value in the cell's column {@code column}, {@code shareY} of the way up it. */
    double at(int column, double shareY) {
        if (!columnsWorkedOut) {
            workOutColumns();
        }
        double low = lowAtColumn[column];
        return low + ((highAtColumn[column] - low) * shareY);
    }

    /** The value at every block of the cell. */
    double[] atBlocks() {
        if (!blocksWorkedOut) {
            workOutBlocks();
        }
        return atBlock;
    }

    private void workOutColumns() {
        for (int stepZ = 0; stepZ < ChunkLattice.CELL_BLOCKS; stepZ++) {
            double shareZ = stepZ * STEP_SHARE;
            double lowWest = lowWestNorth + ((lowWestSouth - lowWestNorth) * shareZ);
            double lowRise = (lowEastNorth + ((lowEastSouth - lowEastNorth) * shareZ)) - lowWest;
            double highWest = highWestNorth + ((highWestSouth - highWestNorth) * shareZ);
            double highRise = (highEastNorth + ((highEastSouth - highEastNorth) * shareZ)) - highWest;
            for (int stepX = 0; stepX < ChunkLattice.CELL_BLOCKS; stepX++) {
                double shareX = stepX * STEP_SHARE;
                int column = (stepX * ChunkLattice.CELL_BLOCKS) + stepZ;
                lowAtColumn[column] = lowWest + (lowRise * shareX);
                highAtColumn[column] = highWest + (highRise * shareX);
            }
        }
        columnsWorkedOut = true;
    }

    private void workOutBlocks() {
        if (!columnsWorkedOut) {
            workOutColumns();
        }
        for (int column = 0; column < COLUMNS; column++) {
            double low = lowAtColumn[column];
            double rise = highAtColumn[column] - low;
            atBlock[column] = low;
            atBlock[COLUMNS + column] = low + (rise * STEP_SHARE);
            atBlock[(2 * COLUMNS) + column] = low + (rise * (2D * STEP_SHARE));
            atBlock[(3 * COLUMNS) + column] = low + (rise * (3D * STEP_SHARE));
        }
        blocksWorkedOut = true;
    }
}
