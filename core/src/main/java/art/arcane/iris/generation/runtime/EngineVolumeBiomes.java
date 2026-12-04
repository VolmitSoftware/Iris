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
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;

/**
 * Biome resolution at a 3D position of an {@link Engine}. A position takes the biome of the subterrain room it sits
 * in, then its dimension stack layer, then a cave biome when it lies below the terrain surface, and otherwise the
 * surface biome. A cave position takes a mantle cavern override (when asked for), then a configured carving biome,
 * and otherwise the region cave biome once it lies deep enough below the column surface. Every query goes back
 * through the engine so routed engines answer it their way.
 */
final class EngineVolumeBiomes {
    private static final int CAVE_CEILING_BELOW_SURFACE = 2;

    private EngineVolumeBiomes() {
    }

    /** Which cave biome a position below the terrain surface takes. */
    enum CaveBiomeSource {
        CARVING {
            @Override
            IrisBiome resolve(Engine engine, int x, int y, int z) {
                return engine.getCaveBiome(x, y, z);
            }
        },
        CARVING_OR_MANTLE {
            @Override
            IrisBiome resolve(Engine engine, int x, int y, int z) {
                return engine.getCaveOrMantleBiome(x, y, z);
            }
        };

        abstract IrisBiome resolve(Engine engine, int x, int y, int z);
    }

    static IrisBiome biomeAt(Engine engine, int x, int y, int z, CaveBiomeSource caves) {
        IrisBiome featureBiome = engine.getSubterrainBiome(x, y, z);
        if (featureBiome != null) {
            return featureBiome;
        }
        DimensionStackContext dimensionStackContext = engine.getDimensionStackContext();
        if (dimensionStackContext != null) {
            return stackedBiomeAt(engine, dimensionStackContext.getLayout(x, z), x, y, z, caves);
        }
        if (y <= engine.getHeight(x, z) - CAVE_CEILING_BELOW_SURFACE && !engine.getComplex().isTerrain3DSurface(x, y, z)) {
            return caves.resolve(engine, x, y, z);
        }

        return engine.getSurfaceBiome(x, z);
    }

    private static IrisBiome stackedBiomeAt(
            Engine engine,
            DimensionStackLayout layout,
            int x,
            int y,
            int z,
            CaveBiomeSource caves
    ) {
        IrisBiome stackedBiome = dimensionStackBiome(layout, y);
        if (stackedBiome != null) {
            return stackedBiome;
        }
        DimensionStackLayout.Layer bottomLayer = layout.layersBottomToTop().get(0);
        if (y > bottomLayer.renderMaxY()) {
            return bottomLayer.biome();
        }
        if (y <= bottomLayer.clippedSurfaceY() - CAVE_CEILING_BELOW_SURFACE && !engine.getComplex().isTerrain3DSurface(x, y, z)) {
            return caves.resolve(engine, x, y, z);
        }
        return bottomLayer.biome();
    }

    private static IrisBiome dimensionStackBiome(DimensionStackLayout layout, int y) {
        DimensionStackLayout.Layer bottom = layout.layersBottomToTop().get(0);
        DimensionStackLayout.Layer owner = layout.layerAt(y);
        return owner == bottom ? null : owner.biome();
    }

    static IrisBiome caveOrMantleBiome(Engine engine, int x, int y, int z) {
        IrisBiome featureBiome = engine.getSubterrainBiome(x, y, z);
        if (featureBiome != null) {
            return featureBiome;
        }
        IrisBiome mantleBiome = customCaveBiome(engine, engine.getMantle().getMantle().get(x, y, z, MatterCavern.class));
        return mantleBiome != null ? mantleBiome : engine.getCaveBiome(x, y, z);
    }

    /**
     * Fills {@code biomes[i]} with {@link Engine#getBiomeOrMantle(int, int, int)} and {@code regions[i]} with
     * {@link Engine#getRegion(int, int, int)} at y = i * step of one column, resolving what does not vary along it once.
     */
    static void biomeOrMantleColumn(Engine engine, int x, int z, int step, IrisBiome[] biomes, IrisRegion[] regions) {
        if (engine.getDimensionStackContext() != null) {
            fillStackedColumn(engine, x, z, step, biomes, regions);
            return;
        }
        IrisComplex complex = engine.getComplex();
        boolean subterrain = !engine.subterrainAbsentInChunk(x >> 4, z >> 4);
        int caveTop = engine.getHeight(x, z) - CAVE_CEILING_BELOW_SURFACE;
        IrisRegion region = engine.getRegion(x, 0, z);
        try (CaveColumn column = new CaveColumn(engine, x, z)) {
            for (int index = 0; index < biomes.length; index++) {
                int y = index * step;
                regions[index] = region;
                IrisBiome featureBiome = subterrain ? engine.getSubterrainBiome(x, y, z) : null;
                if (featureBiome != null) {
                    biomes[index] = featureBiome;
                } else if (y > caveTop || complex.isTerrain3DSurface(x, y, z)) {
                    biomes[index] = column.surfaceBiome();
                } else {
                    biomes[index] = column.caveBiome(y);
                }
            }
        }
    }

    private static void fillStackedColumn(Engine engine, int x, int z, int step, IrisBiome[] biomes, IrisRegion[] regions) {
        for (int index = 0; index < biomes.length; index++) {
            biomes[index] = engine.getBiomeOrMantle(x, index * step, z);
            regions[index] = engine.getRegion(x, index * step, z);
        }
    }

    static IrisBiome caveBiome(Engine engine, int x, int z) {
        IrisBiome biome = regionCaveBiome(engine, x, z);
        return biome == null ? engine.getSurfaceBiome(x, z) : biome;
    }

    static IrisBiome caveBiome(Engine engine, int x, int y, int z, IrisDimensionCarvingResolver.State state) {
        IrisBiome placedBiome = placedCaveBiome(engine, x, y, z, state);
        if (placedBiome != null) {
            return placedBiome;
        }
        boolean naturalFallback = engine.answersFromNaturalTerrain(x, z);
        IrisBiome surfaceBiome = caveDepthSurfaceBiome(engine, x, z, naturalFallback);
        int surfaceY = caveDepthSurfaceY(engine, x, z, naturalFallback);
        return resolveDepthCaveBiome(engine, x, y, z, surfaceBiome, surfaceY);
    }

    static IrisBiome caveBiome(
            Engine engine,
            int x,
            int y,
            int z,
            IrisDimensionCarvingResolver.State state,
            IrisBiome surfaceBiome,
            int surfaceY
    ) {
        IrisBiome placedBiome = placedCaveBiome(engine, x, y, z, state);
        return placedBiome != null ? placedBiome : resolveDepthCaveBiome(engine, x, y, z, surfaceBiome, surfaceY);
    }

    static IrisBiome caveBiomeBelowSurface(Engine engine, int x, int y, int z) {
        IrisBiome placedBiome = placedCaveBiome(engine, x, y, z, null);
        if (placedBiome != null) {
            return placedBiome;
        }
        IrisBiome caveBiome = regionCaveBiome(engine, x, z);
        return caveBiome == null ? null
                : depthCaveBiome(caveBiome, y, null, caveDepthSurfaceY(engine, x, z, engine.answersFromNaturalTerrain(x, z)));
    }

    private static IrisBiome customCaveBiome(Engine engine, MatterCavern cavern) {
        if (cavern != null && cavern.getCustomBiome() != null && !cavern.getCustomBiome().isEmpty()) {
            return engine.getData().getBiomeLoader().load(cavern.getCustomBiome());
        }
        return null;
    }

    private static MantleChunk<Matter> useCavernChunk(Engine engine, int x, int z) {
        Mantle<Matter> mantle = engine.getMantle().getMantle();
        int chunkX = x >> 4;
        int chunkZ = z >> 4;
        return mantle.hasTectonicPlate(chunkX >> 5, chunkZ >> 5) ? mantle.useChunk(chunkX, chunkZ) : null;
    }

    private static IrisBiome regionCaveBiome(Engine engine, int x, int z) {
        IrisBiome biome = engine.getComplex().getCaveBiomeStream().get(x, z);
        return biome == null || biome.getLoadKey() == null ? null : biome;
    }

    private static IrisBiome placedCaveBiome(Engine engine, int x, int y, int z, IrisDimensionCarvingResolver.State state) {
        IrisBiome featureBiome = engine.getSubterrainBiome(x, y, z);
        return featureBiome != null ? featureBiome : resolveConfiguredCaveBiome(engine, x, y, z, state);
    }

    private static IrisBiome caveDepthSurfaceBiome(Engine engine, int x, int z, boolean naturalFallback) {
        if (naturalFallback) {
            return engine.getComplex().naturalSurfaceBiome(x, z);
        }
        return engine.getDimensionStackContext() == null
                ? engine.getSurfaceBiome(x, z)
                : engine.getComplex().getTrueBiomeStream().get(x, z);
    }

    private static int caveDepthSurfaceY(Engine engine, int x, int z, boolean naturalFallback) {
        return naturalFallback
                ? engine.getComplex().naturalTrueHeight(x, z)
                : engine.getComplex().getHeightStream().get(x, z).intValue();
    }

    private static IrisBiome resolveConfiguredCaveBiome(
            Engine engine,
            int x,
            int y,
            int z,
            IrisDimensionCarvingResolver.State state
    ) {
        int worldY = y + engine.getWorld().minHeight();
        return IrisDimensionCarvingResolver.resolveBiome(engine, x, worldY, z, state);
    }

    private static IrisBiome resolveDepthCaveBiome(
            Engine engine,
            int x,
            int y,
            int z,
            IrisBiome surfaceBiome,
            int surfaceY
    ) {
        return depthCaveBiome(engine.getCaveBiome(x, z), y, surfaceBiome, surfaceY);
    }

    private static IrisBiome depthCaveBiome(IrisBiome caveBiome, int y, IrisBiome surfaceBiome, int surfaceY) {
        if (caveBiome == null) {
            return surfaceBiome;
        }

        int depthBelowSurface = surfaceY - y;
        if (depthBelowSurface <= 0) {
            return surfaceBiome;
        }

        int minDepth = Math.max(0, caveBiome.getCaveMinDepthBelowSurface());
        if (depthBelowSurface < minDepth) {
            return surfaceBiome;
        }

        return caveBiome;
    }

    /** The per-column state a biome column resolves at most once, released when the column is done. */
    private static final class CaveColumn implements AutoCloseable {
        private final Engine engine;
        private final int x;
        private final int z;
        private IrisBiome surface;
        private boolean cavernChunkResolved;
        private MantleChunk<Matter> cavernChunk;
        private boolean depthResolved;
        private IrisBiome caveBase;
        private IrisBiome caveSurface;
        private int caveSurfaceY;

        private CaveColumn(Engine engine, int x, int z) {
            this.engine = engine;
            this.x = x;
            this.z = z;
        }

        IrisBiome surfaceBiome() {
            if (surface == null) {
                surface = engine.getSurfaceBiome(x, z);
            }
            return surface;
        }

        IrisBiome caveBiome(int y) {
            IrisBiome biome = cavernBiome(y);
            if (biome == null) {
                biome = resolveConfiguredCaveBiome(engine, x, y, z, null);
            }
            return biome != null ? biome : depthBiome(y);
        }

        private IrisBiome cavernBiome(int y) {
            if (!cavernChunkResolved) {
                cavernChunk = useCavernChunk(engine, x, z);
                cavernChunkResolved = true;
            }
            return cavernChunk == null || y < 0 || y >= engine.getMantle().getMantle().getWorldHeight()
                    ? null : customCaveBiome(engine, cavernChunk.get(x & 15, y, z & 15, MatterCavern.class));
        }

        private IrisBiome depthBiome(int y) {
            if (!depthResolved) {
                boolean naturalFallback = engine.answersFromNaturalTerrain(x, z);
                caveSurface = caveDepthSurfaceBiome(engine, x, z, naturalFallback);
                caveSurfaceY = caveDepthSurfaceY(engine, x, z, naturalFallback);
                caveBase = engine.getCaveBiome(x, z);
                depthResolved = true;
            }
            return depthCaveBiome(caveBase, y, caveSurface, caveSurfaceY);
        }

        @Override
        public void close() {
            if (cavernChunk != null) {
                cavernChunk.release();
            }
        }
    }
}
