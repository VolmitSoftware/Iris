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

import art.arcane.iris.generation.hydrology.grid.GridCompute;

import java.util.Arrays;

/**
 * A cave shape that reads smooth fields on a chunk's lattice and decides block by block from their interpolated
 * values. The fields are interpolated, never the decision, so a passage thinner than a lattice cell survives: its
 * fields still cross zero between the points.
 *
 * <p>Fields are read only at the corners of cells the shape may carve in, one {@link Stage} after the other: a cell an
 * earlier stage rules out never reads the rest. Every field is a pure function of its point, so reading fewer points
 * changes nothing that is carved.
 */
abstract class LatticeShape {
    private static final ThreadLocal<Pass> PASS = ThreadLocal.withInitial(Pass::new);
    private static final double CELL_SHARE = 1D / ChunkLattice.CELL_BLOCKS;
    private static final Stage[] STAGES = Stage.values();

    /** When the fields of a cell are read. */
    enum Stage {
        /** Read first; {@link LatticeShape#gateAllows} decides from them. */
        GATE,
        /** Read in the cells the gate allows; {@link LatticeShape#blocksWithin} decides from them. */
        BODY,
        /** Read in the cells with blocks left to decide. */
        DETAIL
    }

    /** How many fields the shape reads. {@link Pass#cell} numbers them from 0. */
    protected abstract int fieldCount();

    /** The numbers of the fields read at a stage. */
    protected abstract int[] fieldsOf(Stage stage);

    /** Reads the fields of a stage at one block into {@code values}, at their field numbers. */
    protected abstract void readFields(Stage stage, int x, int y, int z, double[] values);

    /** Whether the gate fields of the loaded cell leave the shape any room to carve in it. */
    protected abstract boolean gateAllows(Pass pass);

    /**
     * The blocks of the loaded cell that the shape can carve if the limits allow it, a bit for each by its number in
     * {@link LatticeCell}. It may name a block too many, never one too few.
     */
    protected abstract long blocksWithin(Pass pass);

    /** How far under a block the shape may read its gate fields to decide it. */
    protected int readsBelow() {
        return 0;
    }

    /** The height, at most {@link #readsBelow} under {@code y}, whose gate fields decide the block at {@code y} as well. */
    protected double groundUnder(int y) {
        return y;
    }

    /** Called once before the cells of a chunk are read. */
    protected void prepare(Pass pass) {
    }

    /**
     * Decides the blocks of the loaded cell.
     *
     * @param blocks the blocks to decide, a bit for each by its number in {@link LatticeCell}
     */
    protected abstract void carveCell(Pass pass, long blocks, CaveLimits limits, CarveSink sink);

    protected TunnelProgram tunnelProgram() {
        return null;
    }

    final void carve(ChunkLattice lattice, CaveLimits limits, CarveSink sink) {
        carve(lattice, limits, sink, tunnelProgram());
    }

    final void carveOnCpu(ChunkLattice lattice, CaveLimits limits, CarveSink sink) {
        carve(lattice, limits, sink, null);
    }

    private void carve(ChunkLattice lattice, CaveLimits limits, CarveSink sink, TunnelProgram program) {
        Pass pass = PASS.get();
        pass.begin(lattice, this);
        prepare(pass);
        int firstY = limits.lowestY() - readsBelow();
        // Only chunk-aligned passes can use masks from a tile anchored to the world lattice.
        int x = lattice.originX();
        int z = lattice.originZ();
        boolean tiled = program != null && ((x | z) & 15) == 0 && GridCompute.hasTunnels();
        TunnelProgram.Masks masks = null;
        int tileX = x >> 2;
        int tileZ = z >> 2;
        for (int cellY = 0; cellY < lattice.cellsY(); cellY++) {
            int bottomY = lattice.baseY() + (cellY * ChunkLattice.CELL_BLOCKS);
            if (bottomY > limits.highestY() || bottomY + ChunkLattice.CELL_BLOCKS <= firstY) {
                continue;
            }
            int tileY = (bottomY & (TunnelProgram.BLOCKS - 1)) / ChunkLattice.CELL_BLOCKS;
            if (tiled && (cellY == 0 || tileY == 0)) {
                masks = GridCompute.tunnels(program, x, bottomY, z);
            }
            long layers = LatticeCell.layers(firstY - bottomY, limits.highestY() - bottomY);
            for (int cellX = 0; cellX < ChunkLattice.CELLS_PER_CHUNK_AXIS; cellX++) {
                for (int cellZ = 0; cellZ < ChunkLattice.CELLS_PER_CHUNK_AXIS; cellZ++) {
                    if (limits.cellIsClosed(cellX, cellZ, bottomY)) {
                        continue;
                    }
                    // A taper, biome boundary or nearby water changes the radius per block.
                    // Only unrestricted cells can take the complete device decision.
                    int index = masks == null ? 0 : masks.index(tileX + cellX, tileY, tileZ + cellZ);
                    if (masks != null && !masks.possible(index)) {
                        // Same gate and maximum radii as blocksWithin, independent of local limits.
                        continue;
                    }
                    if (masks != null && masks.exact() && limits.cellIsFree(cellX, cellZ, bottomY)) {
                        long mask = masks.mask(index) & layers;
                        for (; mask != 0; mask &= mask - 1) {
                            int bit = Long.numberOfTrailingZeros(mask);
                            sink.carve(cellX * 4 + LatticeCell.stepXOf(bit), bottomY + LatticeCell.layerOf(bit),
                                    cellZ * 4 + LatticeCell.stepZOf(bit));
                        }
                        continue;
                    }
                    pass.load(this, Stage.GATE, cellX, cellY, cellZ);
                    if (!gateAllows(pass)) {
                        continue;
                    }
                    pass.load(this, Stage.BODY, cellX, cellY, cellZ);
                    long blocks = blocksWithin(pass) & layers;
                    if (blocks != 0L) {
                        pass.load(this, Stage.DETAIL, cellX, cellY, cellZ);
                        pass.enter(cellX, bottomY, cellZ);
                        carveCell(pass, blocks, limits, sink);
                    }
                }
            }
        }
    }

    /** One chunk's carving by one shape on one thread: the sampled fields, the cell being decided and a value per column. */
    static final class Pass {
        private static final int CHUNK_COLUMNS = 256;

        private ChunkLattice lattice;
        private double[] pointValues = new double[0];
        private double[][] values = new double[0][];
        private LatticeCell[] cells = new LatticeCell[0];
        private int fieldCount;
        /** Per stage and lattice layer, the points of the layer read so far, a bit for each. */
        private final int[][] read = new int[STAGES.length][0];
        private final ChunkPillars pillars = new ChunkPillars();
        private final TunnelCell tunnel = new TunnelCell();
        private int cellX;
        private int bottomY;
        private int cellZ;
        private LatticeCell[] groundCells = new LatticeCell[0];
        private int groundY;
        private double intoGroundY;
        private double groundShareY;
        private final int[] openFrom = new int[CHUNK_COLUMNS];
        private final int[] openTo = new int[CHUNK_COLUMNS];
        private final double[] columnValues = new double[CHUNK_COLUMNS];

        private Pass() {
        }

        private void begin(ChunkLattice lattice, LatticeShape shape) {
            this.lattice = lattice;
            this.fieldCount = shape.fieldCount();
            if (values.length < fieldCount) {
                values = Arrays.copyOf(values, fieldCount);
                cells = Arrays.copyOf(cells, fieldCount);
                groundCells = Arrays.copyOf(groundCells, fieldCount);
                pointValues = new double[fieldCount];
            }
            int points = lattice.pointCount();
            for (int field = 0; field < fieldCount; field++) {
                if (values[field] == null || values[field].length < points) {
                    values[field] = new double[points];
                }
                if (cells[field] == null) {
                    cells[field] = new LatticeCell();
                    groundCells[field] = new LatticeCell();
                }
            }
            int layers = lattice.cellsY() + 1;
            for (int stage = 0; stage < read.length; stage++) {
                if (read[stage].length < layers) {
                    read[stage] = new int[layers];
                } else {
                    Arrays.fill(read[stage], 0, layers, 0);
                }
            }
            Arrays.fill(columnValues, Double.NaN);
            Arrays.fill(openTo, Integer.MIN_VALUE);
        }

        /** Reads the fields of a stage at the cell's corners and loads them. */
        private void load(LatticeShape shape, Stage stage, int cellX, int cellY, int cellZ) {
            int[] fields = shape.fieldsOf(stage);
            if (fields.length > 0) {
                readCorners(shape, stage, fields, cellX, cellY, cellZ);
                for (int field : fields) {
                    cells[field].load(values[field], lattice, cellX, cellY, cellZ);
                }
            }
        }

        private void enter(int cellX, int bottomY, int cellZ) {
            this.cellX = cellX;
            this.bottomY = bottomY;
            this.cellZ = cellZ;
        }

        /** Loads the gate fields around {@code ground} for the blocks of the loaded cell at {@code y}; whether it lies under them at all. */
        boolean loadGround(LatticeShape shape, int y, double ground) {
            groundY = (int) Math.floor(ground);
            intoGroundY = ground - groundY;
            if (ground >= y) {
                return false;
            }
            int cellY = Math.floorDiv(groundY - lattice.baseY(), ChunkLattice.CELL_BLOCKS);
            groundShareY = (ground - lattice.pointY(cellY)) * CELL_SHARE;
            int[] fields = shape.fieldsOf(Stage.GATE);
            readCorners(shape, Stage.GATE, fields, cellX, cellY, cellZ);
            for (int field : fields) {
                groundCells[field].load(values[field], lattice, cellX, cellY, cellZ);
            }
            return true;
        }

        private void readCorners(LatticeShape shape, Stage stage, int[] fields, int cellX, int cellY, int cellZ) {
            int[] readInLayer = read[stage.ordinal()];
            int corners = ChunkLattice.corners(cellX, cellZ);
            for (int layer = cellY; layer <= cellY + 1; layer++) {
                int unread = corners & ~readInLayer[layer];
                readInLayer[layer] |= unread;
                for (; unread != 0; unread &= unread - 1) {
                    int point = Integer.numberOfTrailingZeros(unread);
                    shape.readFields(stage, lattice.pointX(point), lattice.pointY(layer), lattice.pointZ(point), pointValues);
                    int index = lattice.pointIndex(layer, point);
                    for (int field : fields) {
                        values[field][index] = pointValues[field];
                    }
                }
            }
        }

        LatticeCell cell(int field) {
            return cells[field];
        }

        /** The column of the chunk that a block of the loaded cell lies in. */
        int columnOf(int block) {
            int localX = (cellX * ChunkLattice.CELL_BLOCKS) + LatticeCell.stepXOf(block);
            return (localX << 4) | ((cellZ * ChunkLattice.CELL_BLOCKS) + LatticeCell.stepZOf(block));
        }

        /** The height of a block of the loaded cell, from the dimension's bottom. */
        int heightOf(int block) {
            return bottomY + LatticeCell.layerOf(block);
        }

        /** Whether nothing narrows the cave in the loaded cell. */
        boolean isFree(CaveLimits limits) {
            return limits.cellIsFree(cellX, cellZ, bottomY);
        }

        /** Notes a block as open; whether its column is open all the way down to the ground loaded for its height. */
        boolean opensDownToGround(int column, int y) {
            if (openTo[column] != y - 1) {
                openFrom[column] = y;
            }
            openTo[column] = y;
            return openFrom[column] <= (intoGroundY > 0D ? groundY + 1 : groundY);
        }

        /** A gate field at the height {@link LatticeShape#groundUnder} names, under the block numbered {@code block} in the cell. */
        double ground(int field, int block) {
            return groundCells[field].at(LatticeCell.columnOf(block), groundShareY);
        }

        /** How freely the cave carves at that height. */
        double groundOpenness(CaveLimits limits, int column) {
            double low = limits.openness(column, groundY);
            double high = limits.openness(column, groundY + 1);
            return low + ((high - low) * intoGroundY);
        }

        ChunkLattice lattice() {
            return lattice;
        }

        ChunkPillars pillars() {
            return pillars;
        }

        /** A value the shape keeps per column of the chunk for the length of the pass; NaN until the shape sets it. */
        double[] columnValues() {
            return columnValues;
        }

        /** What a tunnel works out in {@link LatticeShape#blocksWithin} for the blocks of the loaded cell. */
        TunnelCell tunnel() {
            return tunnel;
        }
    }
}
