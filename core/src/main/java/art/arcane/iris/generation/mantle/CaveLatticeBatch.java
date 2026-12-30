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

import art.arcane.iris.generation.runtime.ScratchPool;
import art.arcane.volmlib.util.noise.program.NoiseScratch;

final class CaveLatticeBatch {
    private static final ScratchPool<CaveLatticeBatch> POOL = new ScratchPool<>(CaveLatticeBatch::new);

    final NoiseScratch noise = new NoiseScratch();
    final int[] cornerStart = new int[CaveDensityLattice.CORNERS + 1];
    final int[] snapStart = new int[CaveDensityLattice.CORNERS + 1];
    int[] y = new int[0];
    int[] snapY = new int[0];
    double[] warpA = new double[0];
    double[] warpB = new double[0];
    double[] warpedX = new double[0];
    double[] warpedY = new double[0];
    double[] warpedZ = new double[0];
    double[] density = new double[0];
    double[] values = new double[0];
    double[] pointX = new double[0];
    double[] pointY = new double[0];
    double[] pointZ = new double[0];
    int[] pointIndex = new int[0];

    static CaveLatticeBatch acquire() {
        return POOL.borrow();
    }

    void release() {
        POOL.release(this);
    }

    void ensure(int size) {
        if (y.length >= size) {
            return;
        }
        y = new int[size];
        density = new double[size];
    }

    // Only cache misses need this workspace, often a fraction of the band.
    void ensureScalar(int count) {
        if (snapY.length >= count) {
            return;
        }
        int size = Math.max(count, Math.min(y.length, 2 * snapY.length));
        snapY = new int[size];
        warpA = new double[size];
        warpB = new double[size];
        warpedX = new double[size];
        warpedY = new double[size];
        warpedZ = new double[size];
        values = new double[size * 2];
        pointX = new double[size * 2];
        pointY = new double[size * 2];
        pointZ = new double[size * 2];
        pointIndex = new int[size * 2];
    }
}
