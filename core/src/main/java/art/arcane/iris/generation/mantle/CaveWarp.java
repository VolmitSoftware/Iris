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
import art.arcane.volmlib.util.noise.program.NoiseProgram;

/**
 * Domain warp for warped cave profiles. Two warp samples are taken on a two-block snapped grid; the first shifts x,
 * the second y, and their difference z. Point lookups go through a per-thread memo; lattice batches reuse the
 * shared grid's warp columns and sample whole missing runs as vertical columns.
 */
final class CaveWarp {
    static final int RESOLUTION = 2;
    private static final double SECOND_SAMPLE_OFFSET_X = 31.37D;
    private static final double SECOND_SAMPLE_OFFSET_Y = 17.21D;
    private static final double SECOND_SAMPLE_OFFSET_Z = 23.91D;

    final NoiseProgram density;
    final double strength;

    CaveWarp(NoiseProgram density, double strength) {
        this.density = density;
        this.strength = strength;
    }

    boolean isActive() {
        return strength > 0D;
    }

    static int snap(int coordinate) {
        return coordinate & -RESOLUTION;
    }

    void warp(CaveWarpCache cache, int x, int y, int z) {
        int slot = cachedSlot(cache, snap(x), snap(y), snap(z));
        double warpA = cache.warpA[slot];
        double warpB = cache.warpB[slot];
        cache.warpedX = x + (warpA * strength);
        cache.warpedY = y + (warpB * strength);
        cache.warpedZ = z + ((warpA - warpB) * 0.5D * strength);
    }

    private int cachedSlot(CaveWarpCache cache, int sx, int sy, int sz) {
        int slot = CaveWarpCache.slot(sx, sy, sz);
        if (cache.holds(slot, sx, sy, sz)) {
            return slot;
        }

        cache.claim(slot, sx, sy, sz);
        cache.warpA[slot] = density.sampleSigned3D(sx, sy, sz);
        cache.warpB[slot] = density.sampleSigned3D(sx + SECOND_SAMPLE_OFFSET_X, sy - SECOND_SAMPLE_OFFSET_Y, sz + SECOND_SAMPLE_OFFSET_Z);
        return slot;
    }

    void warpLattice(CaveLatticeBatch batch, CaveDensityLattice lattice, int x0, int z0) {
        int pending = 0;
        int snapCount = 0;
        for (int corner = 0; corner < CaveDensityLattice.CORNERS; corner++) {
            int first = snapCount;
            batch.snapStart[corner] = first;
            snapCount = collectSnappedRows(batch, corner, first);
            if (snapCount > first) {
                pending = queueMissingRuns(batch, lattice.warpColumns[corner], CaveDensityLattice.cornerX(x0, corner),
                        CaveDensityLattice.cornerZ(z0, corner), first, snapCount, pending);
            }
        }
        batch.snapStart[CaveDensityLattice.CORNERS] = snapCount;
        if (pending > 0) {
            evaluateMissingSamples(batch, lattice, pending);
        }
        if (GenerationCounter.ENABLED) {
            GenerationCounter.CAVE_WARP_SAMPLES.add(countMissing(batch, snapCount));
        }
        writeWarpedPoints(batch, x0, z0);
    }

    private static int collectSnappedRows(CaveLatticeBatch batch, int corner, int first) {
        int snapCount = first;
        for (int index = batch.cornerStart[corner]; index < batch.cornerStart[corner + 1]; index++) {
            int snap = snap(batch.y[index]);
            if (snapCount == first || batch.snapY[snapCount - 1] != snap) {
                batch.snapY[snapCount++] = snap;
            }
        }
        return snapCount;
    }

    private int queueMissingRuns(CaveLatticeBatch batch, CaveDensityGrid.Column warpColumn, int x, int z,
                                 int first, int last, int pending) {
        int queued = pending;
        int runStart = -1;
        for (int snapIndex = first; snapIndex <= last; snapIndex++) {
            boolean missing = snapIndex < last && loadCachedSamples(batch, warpColumn, snapIndex);
            if (runStart >= 0 && (!missing || batch.snapY[snapIndex] != batch.snapY[snapIndex - 1] + RESOLUTION)) {
                queued = queueRun(batch, x, z, runStart, snapIndex, queued);
                runStart = -1;
            }
            if (missing && runStart < 0) {
                runStart = snapIndex;
            }
        }
        return queued;
    }

    private static boolean loadCachedSamples(CaveLatticeBatch batch, CaveDensityGrid.Column warpColumn, int snapIndex) {
        int snap = batch.snapY[snapIndex];
        double cachedA = warpColumn == null ? Double.NaN : warpColumn.get(snap);
        double cachedB = warpColumn == null ? Double.NaN : warpColumn.get(snap + 1);
        boolean missing = Double.isNaN(cachedA) || Double.isNaN(cachedB);
        batch.snapMissing[snapIndex] = missing;
        batch.warpA[snapIndex] = cachedA;
        batch.warpB[snapIndex] = cachedB;
        return missing;
    }

    private int queueRun(CaveLatticeBatch batch, int x, int z, int from, int to, int pending) {
        int[] snapY = batch.snapY;
        int[] target = batch.pointIndex;
        int length = to - from;
        int queued = pending;
        if (length == 1) {
            batch.pointX[queued] = x;
            batch.pointY[queued] = snapY[from];
            batch.pointZ[queued] = z;
            target[queued++] = from << 1;
        } else {
            density.fillColumn3D(batch.noise, x, z, snapY[from], RESOLUTION, length, batch.values);
            System.arraycopy(batch.values, 0, batch.warpA, from, length);
        }
        for (int snapIndex = from; snapIndex < to; snapIndex++) {
            batch.pointX[queued] = x + SECOND_SAMPLE_OFFSET_X;
            batch.pointY[queued] = snapY[snapIndex] - SECOND_SAMPLE_OFFSET_Y;
            batch.pointZ[queued] = z + SECOND_SAMPLE_OFFSET_Z;
            target[queued++] = (snapIndex << 1) | 1;
        }
        return queued;
    }

    private void evaluateMissingSamples(CaveLatticeBatch batch, CaveDensityLattice lattice, int pending) {
        double[] values = batch.values;
        density.fillPoints3D(batch.noise, batch.pointX, batch.pointY, batch.pointZ, pending, values);
        int[] target = batch.pointIndex;
        for (int slot = 0; slot < pending; slot++) {
            int code = target[slot];
            if ((code & 1) == 0) {
                batch.warpA[code >> 1] = values[slot];
            } else {
                batch.warpB[code >> 1] = values[slot];
            }
        }
        for (int corner = 0; corner < CaveDensityLattice.CORNERS; corner++) {
            storeMissingSamples(batch, lattice.warpColumns[corner], corner);
        }
    }

    private static void storeMissingSamples(CaveLatticeBatch batch, CaveDensityGrid.Column warpColumn, int corner) {
        if (warpColumn == null) {
            return;
        }
        for (int snapIndex = batch.snapStart[corner]; snapIndex < batch.snapStart[corner + 1]; snapIndex++) {
            if (batch.snapMissing[snapIndex]) {
                warpColumn.set(batch.snapY[snapIndex], batch.warpA[snapIndex]);
                warpColumn.set(batch.snapY[snapIndex] + 1, batch.warpB[snapIndex]);
            }
        }
    }

    private static long countMissing(CaveLatticeBatch batch, int snapCount) {
        long missing = 0L;
        for (int snapIndex = 0; snapIndex < snapCount; snapIndex++) {
            if (batch.snapMissing[snapIndex]) {
                missing++;
            }
        }
        return missing;
    }

    private void writeWarpedPoints(CaveLatticeBatch batch, int x0, int z0) {
        int[] snapY = batch.snapY;
        for (int corner = 0; corner < CaveDensityLattice.CORNERS; corner++) {
            int x = CaveDensityLattice.cornerX(x0, corner);
            int z = CaveDensityLattice.cornerZ(z0, corner);
            int snapIndex = batch.snapStart[corner];
            for (int index = batch.cornerStart[corner]; index < batch.cornerStart[corner + 1]; index++) {
                int y = batch.y[index];
                int snap = snap(y);
                while (snapY[snapIndex] != snap) {
                    snapIndex++;
                }
                double a = batch.warpA[snapIndex];
                double b = batch.warpB[snapIndex];
                batch.warpedX[index] = x + (a * strength);
                batch.warpedY[index] = y + (b * strength);
                batch.warpedZ[index] = z + ((a - b) * 0.5D * strength);
            }
        }
    }
}
