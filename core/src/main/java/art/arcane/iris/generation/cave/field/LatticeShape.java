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
import art.arcane.iris.generation.runtime.GenerationCounter;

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

    protected boolean emitFreeCell(Pass pass, long blocks, CarveSink sink) {
        for (; blocks != 0; blocks &= blocks - 1) {
            int bit = Long.numberOfTrailingZeros(blocks);
            int column = pass.columnOf(bit);
            sink.carve(column >> 4, pass.heightOf(bit), column & 15);
        }
        return true;
    }

    protected TunnelProgram tunnelProgram() {
        return null;
    }

    final void carve(ChunkLattice lattice, CaveLimits limits, CarveSink sink) {
        carve(lattice, limits, sink, tunnelProgram(), null);
    }

    final void carveOnCpu(ChunkLattice lattice, CaveLimits limits, CarveSink sink) {
        carve(lattice, limits, sink, null, null);
    }

    /** Submit all the bands this shape can reach before the density pass starts.
     * Already available masks are immutable and stay usable even if the cache evicts them. */
    final TunnelProgram.Masks[] prepareBands(ChunkLattice lattice, CaveLimits limits) {
        TunnelProgram program = tunnelProgram();
        int x = lattice.originX(), z = lattice.originZ();
        if (program == null || ((x | z) & 15) != 0 || !GridCompute.hasTunnels()) return null;
        int first = Math.floorDiv(limits.lowestY() - readsBelow(), TunnelProgram.BLOCKS);
        int last = Math.floorDiv(limits.highestY(), TunnelProgram.BLOCKS);
        var bands = new TunnelProgram.Masks[last - first + 1];
        if (GenerationCounter.ENABLED) GenerationCounter.GPU_CAVE_BANDS_PLANNED.add(bands.length);
        for (int i = 0; i < bands.length; i++) {
            bands[i] = GridCompute.tunnels(program, x, (first + i) * TunnelProgram.BLOCKS, z);
            if (GenerationCounter.ENABLED && bands[i] != null) GenerationCounter.GPU_CAVE_BANDS_READY.increment();
        }
        return bands;
    }

    final void carvePrepared(ChunkLattice lattice, CaveLimits limits, CarveSink sink, TunnelProgram.Masks[] bands) {
        carve(lattice, limits, sink, tunnelProgram(), bands);
    }

    private void carve(ChunkLattice lattice, CaveLimits limits, CarveSink sink, TunnelProgram program, TunnelProgram.Masks[] bands) {
        Pass pass = PASS.get();
        pass.begin(lattice, this);
        prepare(pass);
        int firstY = limits.lowestY() - readsBelow();
        // Only chunk-aligned passes can use masks from a tile anchored to the world lattice.
        int x = lattice.originX();
        int z = lattice.originZ();
        boolean tiled = program != null && ((x | z) & 15) == 0 && GridCompute.hasTunnels();
        TunnelProgram.Masks masks = null;
        int band = 0;
        int tileX = x >> 2;
        int tileZ = z >> 2;
        // Another shape can extend the shared lattice below this pass. Fetch the first
        // active band even if that puts us partway through a tile.
        int firstCell = Math.max(0, Math.floorDiv(firstY - lattice.baseY(), ChunkLattice.CELL_BLOCKS));
        for (int cellY = firstCell; cellY < lattice.cellsY(); cellY++) {
            int bottomY = lattice.baseY() + (cellY * ChunkLattice.CELL_BLOCKS);
            if (bottomY > limits.highestY()) {
                break;
            }
            int tileY = (bottomY & (TunnelProgram.BLOCKS - 1)) / ChunkLattice.CELL_BLOCKS;
            if (tiled && (cellY == firstCell || tileY == 0)) {
                masks = bands == null ? null : bands[band++];
                if (masks == null) {
                    masks = GridCompute.tunnels(program, x, bottomY, z);
                    if (GenerationCounter.ENABLED && bands != null && masks != null) {
                        GenerationCounter.GPU_CAVE_BANDS_OVERLAPPED.increment();
                    }
                }
            }
            long layers = LatticeCell.layers(firstY - bottomY, limits.highestY() - bottomY);
            for (int cellX = 0; cellX < ChunkLattice.CELLS_PER_CHUNK_AXIS; cellX++) {
                for (int cellZ = 0; cellZ < ChunkLattice.CELLS_PER_CHUNK_AXIS; cellZ++) {
                    if (limits.cellIsClosed(cellX, cellZ, bottomY)) {
                        continue;
                    }
                    // Depth, water and biome limits can only shrink a tunnel. The
                    // full-width mask bounds the possible cuts even at a boundary.
                    int index = masks == null ? 0 : masks.index(tileX + cellX, tileY, tileZ + cellZ);
                    if (masks != null && !masks.possible(index)) {
                        if (GenerationCounter.ENABLED) GenerationCounter.GPU_TUNNEL_REJECTIONS.increment();
                        // Same gate and maximum radii as blocksWithin, independent of local limits.
                        continue;
                    }
                    long candidates = layers;
                    if (masks != null && masks.decided(index)) {
                        candidates &= masks.mask(index);
                        if (candidates != 0 && limits.cellIsFree(cellX, cellZ, bottomY)) {
                            pass.enter(cellX, bottomY, cellZ);
                            if (emitFreeCell(pass, candidates, sink)) candidates = 0;
                        }
                        if (candidates == 0) {
                            if (GenerationCounter.ENABLED) {
                                GenerationCounter.GPU_TUNNEL_MASKS.increment();
                                GenerationCounter.GPU_TUNNEL_BLOCKS.add(Long.bitCount(layers & masks.mask(index)));
                            }
                            continue;
                        }
                    }
                    pass.load(this, Stage.GATE, cellX, cellY, cellZ);
                    if (!gateAllows(pass)) {
                        continue;
                    }
                    pass.load(this, Stage.BODY, cellX, cellY, cellZ);
                    long blocks = blocksWithin(pass) & candidates;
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
