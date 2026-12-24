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

import java.util.Arrays;

/**
 * A cave shape that reads smooth fields on a chunk's lattice and decides block by block from their interpolated
 * values. The fields are interpolated, never the decision, so a passage thinner than a lattice cell survives: its
 * fields still cross zero between the points.
 *
 * <p>Fields are read only at the corners of cells the shape may carve in, and a shape's gate fields first: a cell the
 * gate rules out never reads the rest. Every field is a pure function of its point, so reading fewer points changes
 * nothing that is carved.
 */
abstract class LatticeShape {
    private static final ThreadLocal<Pass> PASS = ThreadLocal.withInitial(Pass::new);
    private static final double CELL_SHARE = 1D / ChunkLattice.CELL_BLOCKS;
    private static final int[] NO_FIELDS = new int[0];

    /** How many fields the shape reads. {@link Pass#cell} numbers them from 0. */
    protected abstract int fieldCount();

    /** The fields {@link #gateAllows} decides from, which {@link #readGateFields} reads. */
    protected int[] gateFields() {
        return NO_FIELDS;
    }

    /** Reads the gate fields of the shape at one block into {@code values}, at their field numbers. */
    protected void readGateFields(int x, int y, int z, double[] values) {
    }

    /** Whether the gate fields of the loaded cell leave the shape any room to carve in it. */
    protected boolean gateAllows(Pass pass) {
        return true;
    }

    /** Reads every field of the shape that is not a gate field at one block into {@code values}, at their field numbers. */
    protected abstract void readFields(int x, int y, int z, double[] values);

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

    /** Whether the shape can carve anywhere in the cell the pass has loaded, whatever the limits allow. */
    protected abstract boolean mayCarveIn(Pass pass);

    /** Whether the shape can carve the block at all, looked at before the limits there are worked out. */
    protected boolean mayCarveAt(Pass pass, int stepX, int stepZ, double shareY) {
        return true;
    }

    /**
     * What the shape makes of the block {@code stepX}, {@code stepZ} blocks into the loaded cell, {@code shareY} of the way up it.
     * {@code openness} leaves out what water caves take; {@link Pass#ownOpenness} is the cave's own.
     */
    protected abstract Cut cutAt(Pass pass, int stepX, int stepZ, double shareY, double openness, int column);

    final void carve(ChunkLattice lattice, CaveLimits limits, CarveSink sink) {
        Pass pass = PASS.get();
        pass.begin(lattice, this);
        prepare(pass);
        int firstY = limits.lowestY() - readsBelow();
        boolean readsGround = readsBelow() > 0;
        for (int cellY = 0; cellY < lattice.cellsY(); cellY++) {
            int bottomY = lattice.baseY() + (cellY * ChunkLattice.CELL_BLOCKS);
            if (bottomY > limits.highestY() || bottomY + ChunkLattice.CELL_BLOCKS <= firstY) {
                continue;
            }
            for (int cellX = 0; cellX < ChunkLattice.CELLS_PER_CHUNK_AXIS; cellX++) {
                for (int cellZ = 0; cellZ < ChunkLattice.CELLS_PER_CHUNK_AXIS; cellZ++) {
                    if (limits.cellIsClosed(cellX, cellZ, bottomY)) {
                        continue;
                    }
                    if (pass.loadGate(this, cellX, cellY, cellZ) && pass.loadFields(this, cellX, cellY, cellZ) && mayCarveIn(pass)) {
                        carveCell(pass, limits, sink, readsGround, firstY, cellX, bottomY, cellZ);
                    }
                }
            }
        }
    }

    private void carveCell(Pass pass, CaveLimits limits, CarveSink sink, boolean readsGround, int firstY, int cellX, int bottomY, int cellZ) {
        for (int stepY = 0; stepY < ChunkLattice.CELL_BLOCKS; stepY++) {
            int y = bottomY + stepY;
            if (y < firstY || y > limits.highestY()) {
                continue;
            }
            pass.y = y;
            boolean hasGround = pass.loadGround(this, y < limits.lowestY() ? y : groundUnder(y), cellX, cellZ);
            for (int stepX = 0; stepX < ChunkLattice.CELL_BLOCKS; stepX++) {
                int localX = (cellX * ChunkLattice.CELL_BLOCKS) + stepX;
                for (int stepZ = 0; stepZ < ChunkLattice.CELL_BLOCKS; stepZ++) {
                    if (!mayCarveAt(pass, stepX, stepZ, stepY * CELL_SHARE)) {
                        continue;
                    }
                    int localZ = (cellZ * ChunkLattice.CELL_BLOCKS) + stepZ;
                    int column = (localX << 4) | localZ;
                    double ownOpenness = limits.openness(column, y);
                    if (ownOpenness <= 0D) {
                        continue;
                    }
                    double openness = ownOpenness * limits.shareLeftByWater(column, y);
                    // A terrace over the water still has to find its ground down here.
                    if (openness <= 0D && !readsGround) {
                        continue;
                    }
                    pass.ownOpenness = ownOpenness;
                    if (hasGround) {
                        double low = limits.openness(column, pass.groundY);
                        double high = limits.openness(column, pass.groundY + 1);
                        pass.groundOpenness = low + ((high - low) * pass.intoGroundY);
                    }
                    Cut cut = cutAt(pass, stepX, stepZ, stepY * CELL_SHARE, openness, column);
                    if (y < limits.lowestY() || openness <= 0D) {
                        continue;
                    }
                    switch (cut) {
                        case ROCK -> {
                        }
                        case OPEN -> sink.carve(localX, y, localZ);
                        case OPEN_BY_PILLAR -> sink.carveByPillar(localX, y, localZ);
                        case PILLAR -> sink.stand(localX, y, localZ, true);
                        case PILLAR_FOOT -> sink.stand(localX, y, localZ, false);
                    }
                }
            }
        }
    }

    /** What a shape makes of one block. A pillar is rock inside a room, which other caves may not carve away either. */
    enum Cut {
        ROCK,
        OPEN,
        OPEN_BY_PILLAR,
        PILLAR,
        PILLAR_FOOT;

        static Cut openIf(boolean open) {
            return open ? OPEN : ROCK;
        }
    }

    /** One chunk's carving by one shape on one thread: the sampled fields, the cell being decided and a value per column. */
    static final class Pass {
        private static final int CHUNK_COLUMNS = 256;
        private static final int CELL_VALUES = 15;
        private static final int BLOCK_VALUES = 12;
        private static final int CORNERS_PER_AXIS = 2;

        private ChunkLattice lattice;
        private double[] pointValues = new double[0];
        private double[][] values = new double[0][];
        private LatticeCell[] cells = new LatticeCell[0];
        private int fieldCount;
        private int[] gateFields = NO_FIELDS;
        private int[] otherFields = NO_FIELDS;
        private final PointsRead gateRead = new PointsRead();
        private final PointsRead fieldsRead = new PointsRead();
        private final ChunkPillars pillars = new ChunkPillars();
        private int y;
        private LatticeCell[] groundCells = new LatticeCell[0];
        private boolean hasGround;
        private int groundY;
        private double intoGroundY;
        private double groundShareY;
        private final int[] openFrom = new int[CHUNK_COLUMNS];
        private final int[] openTo = new int[CHUNK_COLUMNS];
        private double groundOpenness;
        private double ownOpenness;
        private final double[] columnValues = new double[CHUNK_COLUMNS];
        private final double[] cellValues = new double[CELL_VALUES];
        private final double[] blockValues = new double[BLOCK_VALUES];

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
            gateFields = shape.gateFields();
            otherFields = fieldsOutside(gateFields, fieldCount);
            gateRead.forget(points);
            fieldsRead.forget(points);
            Arrays.fill(columnValues, Double.NaN);
            Arrays.fill(openTo, Integer.MIN_VALUE);
        }

        private static int[] fieldsOutside(int[] gate, int fieldCount) {
            if (gate.length == 0) {
                return allFields(fieldCount);
            }
            int[] others = new int[fieldCount - gate.length];
            int next = 0;
            for (int field = 0; field < fieldCount; field++) {
                if (!contains(gate, field)) {
                    others[next++] = field;
                }
            }
            return others;
        }

        private static int[] allFields(int fieldCount) {
            int[] fields = new int[fieldCount];
            Arrays.setAll(fields, field -> field);
            return fields;
        }

        private static boolean contains(int[] fields, int field) {
            for (int candidate : fields) {
                if (candidate == field) {
                    return true;
                }
            }
            return false;
        }

        /** Reads the gate fields at the cell's corners and loads them; whether the gate lets the shape carve in it. */
        private boolean loadGate(LatticeShape shape, int cellX, int cellY, int cellZ) {
            if (gateFields.length == 0) {
                return true;
            }
            readCorners(shape, cellX, cellY, cellZ, gateRead, gateFields, true);
            loadCells(gateFields, cellX, cellY, cellZ);
            return shape.gateAllows(this);
        }

        /** Loads the gate fields around {@code ground} for the block at {@link #y}; whether it lies under the block at all. */
        private boolean loadGround(LatticeShape shape, double ground, int cellX, int cellZ) {
            hasGround = ground < y;
            if (!hasGround) {
                return false;
            }
            groundY = (int) Math.floor(ground);
            intoGroundY = ground - groundY;
            int cellY = Math.floorDiv(groundY - lattice.baseY(), ChunkLattice.CELL_BLOCKS);
            groundShareY = (ground - lattice.pointY(cellY)) * CELL_SHARE;
            readCorners(shape, cellX, cellY, cellZ, gateRead, gateFields, true);
            for (int field : gateFields) {
                groundCells[field].load(values[field], lattice, cellX, cellY, cellZ);
            }
            return true;
        }

        /** Reads the other fields at the cell's corners and loads them. Always true, so it chains after {@link #loadGate}. */
        private boolean loadFields(LatticeShape shape, int cellX, int cellY, int cellZ) {
            readCorners(shape, cellX, cellY, cellZ, fieldsRead, otherFields, false);
            loadCells(otherFields, cellX, cellY, cellZ);
            return true;
        }

        private void readCorners(LatticeShape shape, int cellX, int cellY, int cellZ, PointsRead read, int[] fields, boolean gate) {
            for (int layer = cellY; layer < cellY + CORNERS_PER_AXIS; layer++) {
                for (int pointX = cellX; pointX < cellX + CORNERS_PER_AXIS; pointX++) {
                    for (int pointZ = cellZ; pointZ < cellZ + CORNERS_PER_AXIS; pointZ++) {
                        int index = lattice.pointIndex(pointX, layer, pointZ);
                        if (read.markRead(index)) {
                            readPoint(shape, index, lattice.pointX(pointX), lattice.pointY(layer), lattice.pointZ(pointZ), fields, gate);
                        }
                    }
                }
            }
        }

        private void readPoint(LatticeShape shape, int index, int x, int y, int z, int[] fields, boolean gate) {
            if (gate) {
                shape.readGateFields(x, y, z, pointValues);
            } else {
                shape.readFields(x, y, z, pointValues);
            }
            for (int field : fields) {
                values[field][index] = pointValues[field];
            }
        }

        private void loadCells(int[] fields, int cellX, int cellY, int cellZ) {
            for (int field : fields) {
                cells[field].load(values[field], lattice, cellX, cellY, cellZ);
            }
        }

        LatticeCell cell(int field) {
            return cells[field];
        }

        /** Whether {@link LatticeShape#groundUnder} names a lower height for the block being decided. */
        boolean hasGround() {
            return hasGround;
        }

        /** Notes the block being decided as open; whether the column is open all the way down to its ground. */
        boolean opensDownToGround(int column) {
            if (openTo[column] != y - 1) {
                openFrom[column] = y;
            }
            openTo[column] = y;
            return !hasGround || openFrom[column] <= (intoGroundY > 0D ? groundY + 1 : groundY);
        }

        /** A gate field at the height {@link LatticeShape#groundUnder} names, in the column of the block being decided. */
        double ground(int field, int stepX, int stepZ) {
            return groundCells[field].at(stepX, stepZ, groundShareY);
        }

        /** How freely the cave would carve the block being decided if no water cave were near. */
        double ownOpenness() {
            return ownOpenness;
        }

        /** How freely the cave carves at that height. */
        double groundOpenness() {
            return groundOpenness;
        }

        ChunkLattice lattice() {
            return lattice;
        }

        /** The height of the block being decided, from the dimension's bottom. */
        int y() {
            return y;
        }

        ChunkPillars pillars() {
            return pillars;
        }

        /** A value the shape keeps per column of the chunk for the length of the pass; NaN until the shape sets it. */
        double[] columnValues() {
            return columnValues;
        }

        /** Values the shape works out in {@link LatticeShape#mayCarveIn} for the blocks of the loaded cell. */
        double[] cellValues() {
            return cellValues;
        }

        /** Scratch values the shape may overwrite at every block. */
        double[] blockValues() {
            return blockValues;
        }
    }

    /** Which lattice points of the current pass have been read, without clearing a flag per point between passes. */
    private static final class PointsRead {
        private int[] readInPass = new int[0];
        private int pass;

        void forget(int points) {
            if (readInPass.length < points) {
                readInPass = new int[points];
                pass = 0;
            }
            pass++;
            if (pass == Integer.MAX_VALUE) {
                Arrays.fill(readInPass, 0);
                pass = 1;
            }
        }

        /** Marks the point read; whether it was not read before in this pass. */
        boolean markRead(int index) {
            if (readInPass[index] == pass) {
                return false;
            }
            readInPass[index] = pass;
            return true;
        }
    }
}
