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

import art.arcane.iris.generation.bake.ChunkBakeCache;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.stream.BakedStream;
import art.arcane.iris.generation.stream.CachedStream2D;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.interpolation.NoiseBounds;
import art.arcane.volmlib.util.interpolation.NoiseBoundsProvider;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.lang.ref.WeakReference;
import java.util.IdentityHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Reusable per-thread bounds provider. Holds the biome memo and the lazily computed generator
 * bounds for one bounds sampling pass so the pass allocates nothing; {@link #bind}
 * resets generator bounds while retaining bounded coordinate samples for the same biome stream.
 * <p>
 * Single threaded and non reentrant by contract, matching the thread local sample caches in
 * IrisInterpolation that this provider is invoked through. If a nested pass ever does appear,
 * {@link #isInUse()} makes the caller fall back to a freshly allocated sampler.
 */
final class BoundsSampler implements NoiseBoundsProvider {
    private static final NoiseBounds ZERO_NOISE_BOUNDS = new NoiseBounds(0D, 0D);
    private static final int SAMPLE_CACHE_CAPACITY = 4096;
    private static final long FAILURE_LOG_INTERVAL_MS = 5000L;
    private static final AtomicLong lastFailureLog = new AtomicLong(0L);
    private final CoordinateBiomeCache sampleCache = new CoordinateBiomeCache(SAMPLE_CACHE_CAPACITY);
    private WeakReference<ProceduralStream<IrisBiome>> sampleSource = new WeakReference<>(null);
    private final IdentityHashMap<IrisBiome, GeneratorBounds> localBounds = new IdentityHashMap<>(8);
    private TerrainBiomes biomes;
    private ProceduralStream<IrisBiome> baseBiomes;
    private int group;
    private IrisGenerator[] generators;
    private IdentityHashMap<IrisBiome, GeneratorBounds> cachedBounds;
    private SharedBoundsBiomes sharedBiomes;
    private BakedStream<IrisBiome> bakedBiomes;
    private RegionBounds regional;
    private boolean integerCoordinates;
    private boolean inUse;

    boolean isInUse() {
        return inUse;
    }

    void bind(NoiseBoundsGrid grid, int group) {
        TerrainGenerators terrainGenerators = grid.generators();
        this.biomes = grid.biomes();
        this.baseBiomes = biomes.baseBiomes();
        this.group = group;
        this.generators = terrainGenerators.generators(group);
        this.cachedBounds = terrainGenerators.precomputedBounds(group);
        this.integerCoordinates = baseBiomes instanceof BakedStream<?> || baseBiomes instanceof CachedStream2D<?>;
        this.sharedBiomes = integerCoordinates ? grid.sharedBoundsBiomes(baseBiomes) : null;
        this.bakedBiomes = grid.regionBounds() != null && baseBiomes instanceof BakedStream<IrisBiome> baked ? baked : null;
        this.regional = bakedBiomes == null ? null : grid.regionBounds();
        this.inUse = true;
        if (sampleSource.get() != baseBiomes) {
            sampleCache.clear();
            sampleSource = new WeakReference<>(baseBiomes);
        }

        if (!localBounds.isEmpty()) {
            localBounds.clear();
        }
    }

    void release() {
        biomes = null;
        baseBiomes = null;
        generators = null;
        cachedBounds = null;
        sharedBiomes = null;
        bakedBiomes = null;
        regional = null;
        inUse = false;
    }

    @Override
    public NoiseBounds noise(double xx, double zz) {
        try {
            double sampleX = integerCoordinates ? (int) xx : xx;
            double sampleZ = integerCoordinates ? (int) zz : zz;
            Object known = sampleCache.get(sampleX, sampleZ);
            if (known == null && sharedBiomes != null) {
                known = sharedBiomes.get((int) sampleX, (int) sampleZ);
                if (known != null) {
                    sampleCache.put(sampleX, sampleZ, known);
                }
            }
            if (known instanceof IrisBiome biome) {
                return bounds(biome);
            }
            ChunkBakeCache.enterSparse();
            try {
                return regional == null ? bounds(remember(sampleX, sampleZ, baseBiomes.get(xx, zz)))
                        : regionalBounds(known, sampleX, sampleZ);
            } finally {
                ChunkBakeCache.exitSparse();
            }
        } catch (Exception e) {
            GenerationFailures.rethrowEngineFailure(e);
            reportFailure(e, xx, zz);
        }

        return ZERO_NOISE_BOUNDS;
    }

    // The interval gate keeps this off the hot path; the once key keeps it out of a log
    // scan for the rest of the generation, where the same cause repeats for every column.
    private static void reportFailure(Throwable e, double x, double z) {
        long now = System.currentTimeMillis();
        long last = lastFailureLog.get();
        if (now - last >= FAILURE_LOG_INTERVAL_MS && lastFailureLog.compareAndSet(last, now)
                && IrisLogging.warnOnce("biome-bounds:" + e.getClass().getName() + ":" + e.getMessage(),
                "Failed to sample interpolated biome bounds at " + x + " " + z + ", flattening height to zero: " + e.getClass().getSimpleName() + ": " + e.getMessage())) {
            IrisLogging.reportError(e);
        }
    }

    private NoiseBounds regionalBounds(Object known, double x, double z) {
        RegionBounds.Pick pick = known instanceof RegionBounds.Pick picked ? picked : null;
        IrisRegion region = pick != null ? pick.region() : known instanceof IrisRegion cached ? cached : null;
        if (region == null) {
            IrisBiome baked = bakedBiomes.baked((int) x, (int) z);
            if (baked != null) {
                return bounds(remember(x, z, baked));
            }
            region = remember(x, z, biomes.region(x, z));
        }
        RegionBounds.Constants constants = regional.of(region);
        NoiseBounds constant = constants == null ? null : constants.any(group);
        if (constant != null) {
            return constant;
        }
        InferredType type = pick != null ? pick.type() : biomes.baseType(region, x, z);
        constant = constants == null ? null : constants.typed(type, group);
        if (constant != null) {
            return constant;
        }
        IrisBiome picked = pick != null ? pick.biome() : biomes.pickedBiome(region, type, x, z);
        constant = regional.pick(picked, group);
        if (constant != null) {
            if (pick == null) {
                remember(x, z, new RegionBounds.Pick(region, type, picked));
            }
            return constant;
        }
        return bounds(remember(x, z, biomes.implode(picked, x, z)));
    }

    private NoiseBounds bounds(IrisBiome biome) {
        return GeneratorBounds.resolve(generators, biome, cachedBounds, localBounds).noiseBounds();
    }

    private <T> T remember(double x, double z, T sample) {
        if (sharedBiomes != null) {
            sharedBiomes.put((int) x, (int) z, sample);
        }
        sampleCache.put(x, z, sample);
        return sample;
    }
}
