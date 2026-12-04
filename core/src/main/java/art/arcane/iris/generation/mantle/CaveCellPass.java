/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.runtime.GenerationCounter;
import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;

/**
 * The adaptive pass at the deep sample step: the chunk's 3x3 lattice of corner densities is filled once from the
 * shared grid, then every height is classified cell by cell with {@link CaveCellClassifier}.
 */
final class CaveCellPass {
    private final CaveCellClassifier classifier;
    private final CaveDensitySampler sampler;
    private final CaveLatticeCache latticeCache;
    private final CaveParallelDensity parallel;
    private final CaveMatterResolver matter;
    private final boolean warped;

    CaveCellPass(CaveCellClassifier classifier, CaveDensitySampler sampler, CaveLatticeCache latticeCache,
                 CaveParallelDensity parallel, CaveMatterResolver matter, boolean warped) {
        this.classifier = classifier;
        this.sampler = sampler;
        this.latticeCache = latticeCache;
        this.parallel = parallel;
        this.matter = matter;
        this.warped = warped;
    }

    int carve(CaveCarveScratch scratch) {
        CaveColumnPlan columns = scratch.columns;
        int passMaxY = columns.passMaxY();
        prepare(scratch, passMaxY);
        byte[] classified = parallel.classifyRows(columns, passMaxY,
                (fromY, toY, rows) -> classifyRows(scratch, fromY, toY, rows));
        if (classified == null) {
            fillLattice(scratch, columns.minY, passMaxY);
        }
        int carved = 0;
        int minSection = PowerOfTwoCoordinates.floorDivPow2(columns.minY, 4);
        int maxSection = PowerOfTwoCoordinates.floorDivPow2(passMaxY, 4);
        for (int section = minSection; section <= maxSection; section++) {
            MatterSlice<MatterCavern> slice = columns.slice(section);
            int fromY = Math.max(columns.minY, PowerOfTwoCoordinates.chunkToBlock(section));
            int toY = Math.min(passMaxY, PowerOfTwoCoordinates.chunkToBlock(section) + 15);
            for (int y = fromY; y <= toY; y++) {
                if (scratch.cells.activeColumnsAt(y) == 0) {
                    continue;
                }
                carved += classified == null
                        ? carveRow(scratch, slice, y)
                        : matter.writeClassifiedRow(columns, slice, classified, y);
            }
        }
        CaveCellCounters.flush(scratch);
        return carved;
    }

    private void prepare(CaveCarveScratch scratch, int passMaxY) {
        CaveCellPlan cells = scratch.cells;
        cells.prepare(passMaxY);
        scratch.geometry.prepare(CavePlaneClassifier.DEEP_SAMPLE_STEP, 2, 3);
        CaveColumnPlan columns = scratch.columns;
        cells.lattice.reset(columns.minY, passMaxY - columns.minY + 1);
        attachGridColumns(cells.lattice, columns, cells.usedCorners());
        cells.markLatticeRows(passMaxY);
    }

    private void attachGridColumns(CaveDensityLattice lattice, CaveColumnPlan columns, int usedCorners) {
        int latticeX = columns.x0 >> CaveDensityGrid.LATTICE_SHIFT;
        int latticeZ = columns.z0 >> CaveDensityGrid.LATTICE_SHIFT;
        for (int corner = 0; corner < CaveDensityLattice.CORNERS; corner++) {
            boolean used = (usedCorners & (1 << corner)) != 0;
            int cornerX = latticeX + CaveDensityLattice.cornerOffsetX(corner);
            int cornerZ = latticeZ + CaveDensityLattice.cornerOffsetZ(corner);
            lattice.densityColumns[corner] = used ? latticeCache.densityColumn(cornerX, cornerZ) : null;
            lattice.warpColumns[corner] = used && warped ? latticeCache.warpColumn(cornerX, cornerZ) : null;
        }
    }

    private int carveRow(CaveCarveScratch scratch, MatterSlice<MatterCavern> slice, int y) {
        CaveColumnPlan columns = scratch.columns;
        long[] rowBits = scratch.rowCarveBits;
        classifier.classifyRow(scratch, scratch, y, rowBits);
        int carved = 0;
        for (int word = 0; word < rowBits.length; word++) {
            long bits = rowBits[word];
            while (bits != 0L) {
                int column = (word << 6) | Long.numberOfTrailingZeros(bits);
                bits &= bits - 1L;
                matter.write(columns, slice, column, y, resolve(scratch, scratch, column, y));
                carved++;
            }
        }
        return carved;
    }

    private MatterCavern resolve(CaveCarveScratch scratch, CaveCarveScratch plan, int column, int y) {
        CaveColumnPlan columns = plan.columns;
        if (!matter.mayHoldFluid(columns, column, y)) {
            return columns.verticalMatter(y);
        }
        return matter.resolve(scratch, columns, column, y, classifier.threshold(columns, column, y));
    }

    /** Runs on a worker: fills the plan's lattice for heights {@code fromY..toY}, then classifies them. */
    private void classifyRows(CaveCarveScratch plan, int fromY, int toY, byte[] classified) {
        CaveCarveScratch scratch = new CaveCarveScratch();
        fillLattice(plan, fromY, toY);
        long[] rowBits = scratch.rowCarveBits;
        for (int y = fromY; y <= toY; y++) {
            if (plan.cells.activeColumnsAt(y) == 0) {
                continue;
            }
            classifier.classifyRow(scratch, plan, y, rowBits);
            int offset = (y - plan.columns.minY) * 256;
            for (int word = 0; word < rowBits.length; word++) {
                long bits = rowBits[word];
                while (bits != 0L) {
                    int column = (word << 6) | Long.numberOfTrailingZeros(bits);
                    bits &= bits - 1L;
                    classified[offset + column] = matter.classifiedFlags(resolve(scratch, plan, column, y));
                }
            }
        }
        CaveCellCounters.flush(scratch);
    }

    private void fillLattice(CaveCarveScratch plan, int fromY, int toY) {
        CaveLatticeBatch batch = CaveLatticeBatch.acquire();
        try {
            fillLattice(batch, plan.cells.lattice, plan.columns, fromY, toY);
        } finally {
            batch.release();
        }
    }

    private void fillLattice(CaveLatticeBatch batch, CaveDensityLattice lattice, CaveColumnPlan columns, int fromY, int toY) {
        batch.ensure((toY - fromY + 1) * CaveDensityLattice.CORNERS);
        long reads = 0L;
        int count = 0;
        for (int corner = 0; corner < CaveDensityLattice.CORNERS; corner++) {
            batch.cornerStart[corner] = count;
            CaveDensityGrid.Column column = lattice.densityColumns[corner];
            for (int y = fromY; y <= toY; y++) {
                if (!lattice.needs(corner, y)) {
                    continue;
                }
                reads++;
                double cached = column == null ? Double.NaN : column.get(y);
                if (Double.isNaN(cached)) {
                    batch.y[count++] = y;
                } else {
                    lattice.store(corner, y, cached);
                }
            }
        }
        batch.cornerStart[CaveDensityLattice.CORNERS] = count;
        if (count > 0) {
            sampler.samplePlaneLattice(batch, lattice, columns.x0, columns.z0, count);
            storeSampled(batch, lattice);
        }
        if (GenerationCounter.ENABLED) {
            GenerationCounter.CAVE_LATTICE_READS.add(reads);
            GenerationCounter.CAVE_LATTICE_SAMPLES.add(count);
        }
    }

    private static void storeSampled(CaveLatticeBatch batch, CaveDensityLattice lattice) {
        for (int corner = 0; corner < CaveDensityLattice.CORNERS; corner++) {
            CaveDensityGrid.Column column = lattice.densityColumns[corner];
            for (int index = batch.cornerStart[corner]; index < batch.cornerStart[corner + 1]; index++) {
                lattice.store(corner, batch.y[index], batch.density[index]);
                if (column != null) {
                    column.set(batch.y[index], batch.density[index]);
                }
            }
        }
    }
}
