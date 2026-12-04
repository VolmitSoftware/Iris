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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.volmlib.util.interpolation.NoiseBounds;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.util.Arrays;

/**
 * Samples each generator group's noise bounds, interpolated between the corners of the biome bounds sampling grid.
 * A per-thread table catches the walk through one chunk; a shared table catches the same corner reached by another
 * thread or by hydrology planning earlier.
 */
final class NoiseBoundsGrid {
    private static final int GRID_BOUNDS_CACHE_SIZE = 8192;
    /** One million corners: about 20 MB, roughly a 4000 by 4000 block area at the 4-block grid. */
    private static final int SHARED_CORNER_BOUNDS_CAPACITY = 1 << 20;

    private final TerrainGenerators generators;
    private final TerrainBiomes biomes;
    private final RegionBounds regionBounds;
    private final int step;
    private final boolean buffetActive;
    private final ThreadSlots<GridBoundsCache> caches = new ThreadSlots<>(GridBoundsCache::new);
    private volatile SharedCornerBounds sharedCorners;
    private volatile SharedBoundsBiomes sharedBiomes;

    NoiseBoundsGrid(TerrainGenerators generators, TerrainBiomes biomes, RegionBounds regionBounds, int step, boolean buffetActive) {
        this.generators = generators;
        this.biomes = biomes;
        this.regionBounds = regionBounds;
        this.step = step;
        this.buffetActive = buffetActive;
    }

    /** The height one generator group contributes to a column once its noise bounds there are known. */
    @FunctionalInterface
    interface GroupHeight {
        double between(int group, double low, double high, double x, double z, long heightSeed);
    }

    /** The columns of one batch and the bounds sampled for them. */
    record Columns(double[] xs, double[] zs, int count, double[] lows, double[] highs) {
        void set(int index, double low, double high) {
            lows[index] = low;
            highs[index] = high;
        }
    }

    TerrainGenerators generators() {
        return generators;
    }

    TerrainBiomes biomes() {
        return biomes;
    }

    RegionBounds regionBounds() {
        return regionBounds;
    }

    NoiseBounds sampleBounds(int group, double x, double z) {
        if (buffetActive) {
            return generators.biomeBounds(generators.interpolator(group), biomes.focusedBiome(x, z));
        }
        GridBoundsCache cache = caches.get();
        if (step <= 1) {
            return sampleBoundsRaw(cache, group, x, z);
        }

        int gx = ((int) Math.floor(x)) & ~(step - 1);
        int gz = ((int) Math.floor(z)) & ~(step - 1);
        double fx = (x - gx) / step;
        double fz = (z - gz) / step;
        long b00 = cornerBounds(cache, group, gx, gz);
        long b10 = fx == 0D ? 0L : cornerBounds(cache, group, gx + step, gz);
        long b01 = fz == 0D ? 0L : cornerBounds(cache, group, gx, gz + step);
        long b11 = fx == 0D || fz == 0D ? 0L : cornerBounds(cache, group, gx + step, gz + step);
        return new NoiseBounds(cellLow(b00, b10, b01, b11, fx, fz), cellHigh(b00, b10, b01, b11, fx, fz));
    }

    void columnBounds(int group, Columns columns) {
        for (int index = 0; index < columns.count(); index++) {
            NoiseBounds bounds = sampleBounds(group, columns.xs()[index], columns.zs()[index]);
            columns.set(index, bounds.min(), bounds.max());
        }
    }

    /**
     * Fills the bounds of the columns of one chunk, interpolating the chunk's grid corners when the grid supports it.
     * Answers false when every corner of the chunk is silent, so the group adds nothing there.
     */
    boolean chunkColumnBounds(int group, int originX, int originZ, Columns columns) {
        if (!ChunkCorners.supports(step)) {
            columnBounds(group, columns);
            return true;
        }
        int stride = 16 / step + 1;
        long[] packed = new long[stride * stride];
        if (!chunkCorners(caches.get(), group, originX, originZ, packed)) {
            return false;
        }
        for (int index = 0; index < columns.count(); index++) {
            double x = columns.xs()[index];
            double z = columns.zs()[index];
            int gx = ((int) Math.floor(x)) & ~(step - 1);
            int gz = ((int) Math.floor(z)) & ~(step - 1);
            double fx = (x - gx) / step;
            double fz = (z - gz) / step;
            int cornerIndex = ((gz - originZ) / step) * stride + (gx - originX) / step;
            long b00 = packed[cornerIndex];
            long b10 = fx == 0D ? 0L : packed[cornerIndex + 1];
            long b01 = fz == 0D ? 0L : packed[cornerIndex + stride];
            long b11 = fx == 0D || fz == 0D ? 0L : packed[cornerIndex + stride + 1];
            columns.set(index, cellLow(b00, b10, b01, b11, fx, fz), cellHigh(b00, b10, b01, b11, fx, fz));
        }
        return true;
    }

    /**
     * Sums every group's height at a column. Inside one chunk the corners of each grid cell are fetched once and a
     * cell whose corners are all silent is skipped; a nested call on the same thread takes the per-group path.
     */
    double sumGroupHeights(double x, double z, long heightSeed, GroupHeight height) {
        GridBoundsCache cache = caches.get();
        if (!ChunkCorners.supports(step) || cache.cornersInUse) {
            double h = 0;
            for (int group = 0; group < generators.groupCount(); group++) {
                h += groupHeight(group, x, z, heightSeed, height);
            }
            return h;
        }

        cache.cornersInUse = true;
        try {
            return cornerCellHeight(cache, x, z, heightSeed, height);
        } finally {
            cache.cornersInUse = false;
        }
    }

    double groupHeight(int group, double x, double z, long heightSeed, GroupHeight height) {
        if (generators.silent(group)) {
            return 0;
        }
        NoiseBounds bounds = sampleBounds(group, x, z);
        return height.between(group, bounds.min(), bounds.max(), x, z, heightSeed);
    }

    private double cornerCellHeight(GridBoundsCache cache, double x, double z, long heightSeed, GroupHeight height) {
        double h = 0;
        int xi = (int) Math.floor(x);
        int zi = (int) Math.floor(z);
        int gx = xi & ~(step - 1);
        int gz = zi & ~(step - 1);
        double fx = (x - gx) / step;
        double fz = (z - gz) / step;
        ChunkCorners corners = cache.chunkCorners(xi >> 4, zi >> 4, generators.groupCount(), step);
        int cornerX = (gx - corners.originX) / step;
        int cornerZ = (gz - corners.originZ) / step;
        int cell = cornerZ * corners.cellsPerAxis + cornerX;
        for (int group = 0; group < generators.groupCount(); group++) {
            int state = corners.cellState(group, cell);
            if (generators.silent(group) || state == ChunkCorners.SILENT) {
                continue;
            }
            long b00 = cornerAt(cache, corners, group, cornerX, cornerZ);
            long b10 = fx == 0D ? 0L : cornerAt(cache, corners, group, cornerX + 1, cornerZ);
            long b01 = fz == 0D ? 0L : cornerAt(cache, corners, group, cornerX, cornerZ + 1);
            long b11 = fx == 0D || fz == 0D ? 0L : cornerAt(cache, corners, group, cornerX + 1, cornerZ + 1);
            if (state == ChunkCorners.UNKNOWN) {
                corners.classify(group, cornerX, cornerZ, cell);
                if (silentBounds(b00) && silentBounds(b10) && silentBounds(b01) && silentBounds(b11)) {
                    continue;
                }
            }
            h += height.between(group, cellLow(b00, b10, b01, b11, fx, fz), cellHigh(b00, b10, b01, b11, fx, fz), x, z, heightSeed);
        }

        return h;
    }

    private boolean chunkCorners(GridBoundsCache cache, int group, int originX, int originZ, long[] packed) {
        int stride = 16 / step + 1;
        boolean silent = true;
        for (int row = 0; row < stride; row++) {
            for (int column = 0; column < stride; column++) {
                long corner = cornerBounds(cache, group, originX + column * step, originZ + row * step);
                packed[row * stride + column] = corner;
                silent &= silentBounds(corner);
            }
        }
        return !silent;
    }

    private long cornerAt(GridBoundsCache cache, ChunkCorners corners, int group, int column, int row) {
        if (corners.known(group, column, row)) {
            return corners.corner(group, column, row);
        }
        long packed = cornerBounds(cache, group, corners.originX + column * corners.grid, corners.originZ + row * corners.grid);
        if (Double.isFinite(boundsLow(packed)) && Double.isFinite(boundsHigh(packed))) {
            corners.remember(group, column, row, packed);
        }
        return packed;
    }

    private long cornerBounds(GridBoundsCache cache, int group, int gx, int gz) {
        int slot = cache.slot(gx, gz, group);
        if (cache.valid[slot] && cache.gx[slot] == gx && cache.gz[slot] == gz && cache.idx[slot] == group) {
            return cache.packed[slot];
        }

        SharedCornerBounds shared = sharedCornerBounds();
        long sharedKey = SharedCornerBounds.key(gx, gz);
        long packed = shared.get(sharedKey, group);
        if (packed == Long.MIN_VALUE) {
            if (GenerationCounter.ENABLED) {
                GenerationCounter.CORNER_STARCASTS.increment();
            }
            packed = pack(sampleBoundsRaw(cache, group, gx, gz));
            if (!Double.isFinite(boundsLow(packed)) || !Double.isFinite(boundsHigh(packed))) {
                // A non-finite corner is a transient sampling fault, not a fact about the terrain:
                // hand it back uncached so the next sample recomputes it instead of pinning it.
                return packed;
            }
            shared.put(sharedKey, group, packed);
        }
        cache.gx[slot] = gx;
        cache.gz[slot] = gz;
        cache.idx[slot] = group;
        cache.packed[slot] = packed;
        cache.valid[slot] = true;
        return packed;
    }

    private NoiseBounds sampleBoundsRaw(GridBoundsCache cache, int group, double x, double z) {
        BoundsSampler sampler = cache.sampler.isInUse() ? new BoundsSampler() : cache.sampler;
        sampler.bind(this, group);

        try {
            return generators.interpolator(group).interpolateBounds(x, z, sampler);
        } finally {
            sampler.release();
        }
    }

    /** Coarse bounds allocate their shared table on the first corner sample. */
    SharedCornerBounds sharedCornerBounds() {
        SharedCornerBounds shared = sharedCorners;
        if (shared == null) {
            synchronized (this) {
                shared = sharedCorners;
                if (shared == null) {
                    shared = new SharedCornerBounds(SHARED_CORNER_BOUNDS_CAPACITY);
                    sharedCorners = shared;
                }
            }
        }
        return shared;
    }

    SharedCornerBounds allocatedSharedCorners() {
        return sharedCorners;
    }

    SharedBoundsBiomes sharedBoundsBiomes(ProceduralStream<IrisBiome> source) {
        SharedBoundsBiomes shared = sharedBiomes;
        if (shared != null && shared.source() == source) {
            return shared;
        }
        synchronized (this) {
            shared = sharedBiomes;
            if (shared == null || shared.source() != source) {
                shared = new SharedBoundsBiomes(source, SharedBoundsBiomes.capacityFor(Runtime.getRuntime().maxMemory()));
                sharedBiomes = shared;
            }
            return shared;
        }
    }

    private static long pack(NoiseBounds bounds) {
        return (((long) Float.floatToRawIntBits((float) bounds.min())) << 32) | (Float.floatToRawIntBits((float) bounds.max()) & 0xFFFFFFFFL);
    }

    private static double boundsLow(long packed) {
        return Float.intBitsToFloat((int) (packed >>> 32));
    }

    private static double boundsHigh(long packed) {
        return Float.intBitsToFloat((int) (packed & 0xFFFFFFFFL));
    }

    private static boolean silentBounds(long packed) {
        return (packed & 0x7FFFFFFF7FFFFFFFL) == 0L;
    }

    private static double cellLow(long b00, long b10, long b01, long b11, double fx, double fz) {
        return cellValue(boundsLow(b00), boundsLow(b10), boundsLow(b01), boundsLow(b11), fx, fz);
    }

    private static double cellHigh(long b00, long b10, long b01, long b11, double fx, double fz) {
        return cellValue(boundsHigh(b00), boundsHigh(b10), boundsHigh(b01), boundsHigh(b11), fx, fz);
    }

    /** Interpolates only along the axes the column is off the grid, so an aligned column keeps its corner bits. */
    private static double cellValue(double v00, double v10, double v01, double v11, double fx, double fz) {
        if (fx == 0D && fz == 0D) {
            return v00;
        }
        if (fz == 0D) {
            return biLerp(v00, v10, v00, v10, fx, fz);
        }
        if (fx == 0D) {
            return biLerp(v00, v00, v01, v01, fx, fz);
        }
        return biLerp(v00, v10, v01, v11, fx, fz);
    }

    private static double biLerp(double v00, double v10, double v01, double v11, double fx, double fz) {
        double a = v00 + ((v10 - v00) * fx);
        double b = v01 + ((v11 - v01) * fx);
        return a + ((b - a) * fz);
    }

    private static final class GridBoundsCache {
        private final int[] gx = new int[GRID_BOUNDS_CACHE_SIZE];
        private final int[] gz = new int[GRID_BOUNDS_CACHE_SIZE];
        private final int[] idx = new int[GRID_BOUNDS_CACHE_SIZE];
        private final long[] packed = new long[GRID_BOUNDS_CACHE_SIZE];
        private final boolean[] valid = new boolean[GRID_BOUNDS_CACHE_SIZE];
        private final BoundsSampler sampler = new BoundsSampler();
        private ChunkCorners recentCorners;
        private ChunkCorners previousCorners;
        private boolean cornersInUse;

        private ChunkCorners chunkCorners(int chunkX, int chunkZ, int groups, int grid) {
            ChunkCorners recent = recentCorners;
            if (recent != null && recent.matches(chunkX, chunkZ, groups, grid)) {
                return recent;
            }
            ChunkCorners previous = previousCorners;
            if (previous != null && previous.matches(chunkX, chunkZ, groups, grid)) {
                previousCorners = recent;
                recentCorners = previous;
                return previous;
            }
            ChunkCorners reused = previous != null && previous.fits(groups, grid) ? previous : new ChunkCorners(groups, grid);
            reused.reset(chunkX, chunkZ);
            previousCorners = recent;
            recentCorners = reused;
            return reused;
        }

        private int slot(int cornerX, int cornerZ, int interpolatorIndex) {
            long h = (cornerX * 0x9E3779B97F4A7C15L) ^ (cornerZ * 0xC2B2AE3D27D4EB4FL) ^ (interpolatorIndex * 0x165667B19E3779F9L);
            h ^= (h >>> 32);
            return (int) (h & (GRID_BOUNDS_CACHE_SIZE - 1));
        }
    }

    private static final class ChunkCorners {
        private static final int UNKNOWN = 0;
        private static final int SILENT = 1;
        private static final int ACTIVE = 2;

        private final int groups;
        private final int grid;
        private final int cornersPerAxis;
        private final int cellsPerAxis;
        private final long[] packed;
        private final boolean[] known;
        private final byte[] cellStates;
        private int chunkX;
        private int chunkZ;
        private int originX;
        private int originZ;

        private ChunkCorners(int groups, int grid) {
            this.groups = groups;
            this.grid = grid;
            cellsPerAxis = 16 / grid;
            cornersPerAxis = cellsPerAxis + 1;
            packed = new long[groups * cornersPerAxis * cornersPerAxis];
            known = new boolean[packed.length];
            cellStates = new byte[groups * cellsPerAxis * cellsPerAxis];
        }

        private static boolean supports(int grid) {
            return grid >= 2 && grid <= 16 && Integer.bitCount(grid) == 1;
        }

        private boolean fits(int groups, int grid) {
            return this.groups == groups && this.grid == grid;
        }

        private boolean matches(int chunkX, int chunkZ, int groups, int grid) {
            return this.chunkX == chunkX && this.chunkZ == chunkZ && fits(groups, grid);
        }

        private void reset(int chunkX, int chunkZ) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            originX = chunkX << 4;
            originZ = chunkZ << 4;
            Arrays.fill(known, false);
            Arrays.fill(cellStates, (byte) UNKNOWN);
        }

        private int cellState(int group, int cell) {
            return cellStates[group * cellsPerAxis * cellsPerAxis + cell];
        }

        private void setCellState(int group, int cell, int state) {
            cellStates[group * cellsPerAxis * cellsPerAxis + cell] = (byte) state;
        }

        private boolean known(int group, int column, int row) {
            return known[index(group, column, row)];
        }

        private long corner(int group, int column, int row) {
            return packed[index(group, column, row)];
        }

        private void remember(int group, int column, int row, long value) {
            int index = index(group, column, row);
            packed[index] = value;
            known[index] = true;
        }

        private void classify(int group, int column, int row, int cell) {
            int first = index(group, column, row);
            int second = first + cornersPerAxis;
            if (!known[first] || !known[first + 1] || !known[second] || !known[second + 1]) {
                return;
            }
            boolean silent = silentBounds(packed[first]) && silentBounds(packed[first + 1])
                    && silentBounds(packed[second]) && silentBounds(packed[second + 1]);
            setCellState(group, cell, silent ? SILENT : ACTIVE);
        }

        private int index(int group, int column, int row) {
            return (group * cornersPerAxis + row) * cornersPerAxis + column;
        }
    }
}
