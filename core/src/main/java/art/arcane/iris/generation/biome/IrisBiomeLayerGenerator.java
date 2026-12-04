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

package art.arcane.iris.generation.biome;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisSlopeClip;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.BlockStates;
import art.arcane.iris.generation.block.BoundBlockState;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;

/**
 * Layer (block palette) generation for {@link IrisBiome}. IrisBiome is Gson deserialized from pack
 * JSON, so its fields stay put and only the behavior lives here.
 */
final class IrisBiomeLayerGenerator {
    private static final BoundBlockState BARRIER = BoundBlockState.of("BARRIER");

    private IrisBiomeLayerGenerator() {
    }

    static KList<NativeBlockState> generateLayers(IrisBiome biome, IrisDimension dim, double wx, double wz, RNG random, int maxDepth, int height, PackRuntime runtime, IrisComplex complex) {
        return generateLayers(biome, dim, wx, wz, random, maxDepth, height, runtime, complex, null);
    }

    static KList<NativeBlockState> generateLayers(IrisBiome biome, IrisDimension dim, double wx, double wz, RNG random, int maxDepth, int height, PackRuntime runtime, ProceduralStream<Double> slopeStream) {
        return generateLayers(biome, dim, wx, wz, random, maxDepth, height, runtime, null, slopeStream);
    }

    private static KList<NativeBlockState> generateLayers(IrisBiome biome, IrisDimension dim, double wx, double wz, RNG random, int maxDepth, int height, PackRuntime runtime, IrisComplex complex, ProceduralStream<Double> slopeStream) {
        if (biome.isLockLayers()) {
            KList<NativeBlockState> data = generateLockedLayers(biome, wx, wz, random, maxDepth, height, runtime, complex, slopeStream);
            appendSurfaceFallback(data, biome, dim, wx, wz, random, Math.min(maxDepth, biome.getLockLayersMax()), runtime);
            return data;
        }

        KList<NativeBlockState> data = new KList<>();

        if (maxDepth <= 0) {
            return data;
        }

        KList<IrisBiomePaletteLayer> layers = biome.getLayers();
        int layerCount = layers.size();

        if (layerCount <= 0) {
            return data;
        }

        BiomeRuntime biomeRuntime = runtime.biome(biome);
        KList<CNG> heightGenerators = biomeRuntime.layerHeights(random.getSeed());
        double surfaceSlope = 0D;
        boolean sampledSlope = false;

        for (int i = 0; i < layerCount; i++) {
            IrisBiomePaletteLayer layer = layers.get(i);
            IrisSlopeClip sc = layer.getSlopeCondition();

            if (!sc.isDefault()) {
                if (!sampledSlope) {
                    surfaceSlope = resolveSurfaceSlope(complex, slopeStream, wx, height, wz);
                    sampledSlope = true;
                }
                if (!sc.isValid(surfaceSlope)) {
                    continue;
                }
            }

            double zoom = layer.getZoom();
            CNG hgen = heightGenerators.get(i);
            int d = hgen.fit(layer.getMinHeight(), layer.getMaxHeight(), wx / zoom, wz / zoom);
            if (d <= 0) {
                continue;
            }

            appendLayer(data, layer, biomeRuntime.surfaceLayer(i), i, d, wx, wz, random, maxDepth);

            if (data.size() >= maxDepth) {
                break;
            }

            if (dim.isExplodeBiomePalettes()) {
                for (int j = 0; j < dim.getExplodeBiomePaletteSize(); j++) {
                    data.add(BARRIER.get());

                    if (data.size() >= maxDepth) {
                        break;
                    }
                }
            }
        }

        appendSurfaceFallback(data, biome, dim, wx, wz, random, maxDepth, runtime);
        return data;
    }

    private static void appendSurfaceFallback(KList<NativeBlockState> data, IrisBiome biome, IrisDimension dim,
                                              double wx, double wz, RNG random, int maxDepth, PackRuntime runtime) {
        if (!data.isEmpty() || maxDepth <= 0 || biome.getLayers().isEmpty()) {
            return;
        }
        IrisSurfaceLayerFallback fallback = biome.getSurfaceLayerFallback();
        if (fallback == null) {
            fallback = dim.getSurfaceLayerFallback();
        }
        if (fallback == IrisSurfaceLayerFallback.TOP_LAYER) {
            appendLayer(data, biome.getLayers().get(0), runtime.biome(biome).surfaceLayer(0), 0, 1, wx, wz, random, maxDepth);
        }
    }

    static KList<NativeBlockState> generateCeilingLayers(IrisBiome biome, IrisDimension dim, double wx, double wz, RNG random, int maxDepth, int height, PackRuntime runtime, IrisComplex complex) {
        KList<NativeBlockState> data = new KList<>();

        if (maxDepth <= 0) {
            return data;
        }

        KList<IrisBiomePaletteLayer> ceilingLayers = biome.getCaveCeilingLayers();
        int layerCount = ceilingLayers.size();

        if (layerCount <= 0) {
            return data;
        }

        BiomeRuntime biomeRuntime = runtime.biome(biome);
        KList<CNG> heightGenerators = biomeRuntime.ceilingLayerHeights(random.getSeed());

        for (int i = 0; i < layerCount; i++) {
            IrisBiomePaletteLayer layer = ceilingLayers.get(i);
            double zoom = layer.getZoom();
            CNG hgen = heightGenerators.get(i);
            int d = hgen.fit(layer.getMinHeight(), layer.getMaxHeight(), wx / zoom, wz / zoom);

            if (d <= 0) {
                continue;
            }

            appendLayer(data, layer, biomeRuntime.ceilingLayer(i), i, d, wx, wz, random, maxDepth);

            if (data.size() >= maxDepth) {
                break;
            }

            if (dim.isExplodeBiomePalettes()) {
                for (int j = 0; j < dim.getExplodeBiomePaletteSize(); j++) {
                    data.add(BARRIER.get());

                    if (data.size() >= maxDepth) {
                        break;
                    }
                }
            }
        }

        return data;
    }

    static KList<NativeBlockState> generateLockedLayers(IrisBiome biome, double wx, double wz, RNG random, int maxDepthf, int height, PackRuntime runtime, IrisComplex complex) {
        return generateLockedLayers(biome, wx, wz, random, maxDepthf, height, runtime, complex, null);
    }

    private static KList<NativeBlockState> generateLockedLayers(IrisBiome biome, double wx, double wz, RNG random, int maxDepthf, int height, PackRuntime runtime, IrisComplex complex, ProceduralStream<Double> slopeStream) {
        KList<NativeBlockState> data = new KList<>();
        int maxDepth = Math.min(maxDepthf, biome.getLockLayersMax());
        KList<IrisBiomePaletteLayer> layers = biome.getLayers();
        int layerCount = layers.size();
        if (maxDepth <= 0 || layerCount == 0) {
            return data;
        }

        BiomeRuntime biomeRuntime = runtime.biome(biome);
        KList<CNG> heightGenerators = biomeRuntime.layerHeights(random.getSeed());
        int[] boundaries = new int[layerCount + 1];
        double surfaceSlope = 0D;
        boolean sampledSlope = false;
        for (int i = 0; i < layerCount; i++) {
            IrisBiomePaletteLayer layer = layers.get(i);
            IrisSlopeClip sc = layer.getSlopeCondition();
            boundaries[i + 1] = boundaries[i];
            if (!sc.isDefault()) {
                if (!sampledSlope) {
                    surfaceSlope = resolveSurfaceSlope(complex, slopeStream, wx, height, wz);
                    sampledSlope = true;
                }
                if (!sc.isValid(surfaceSlope)) {
                    continue;
                }
            }

            double zoom = layer.getZoom();
            CNG hgen = heightGenerators.get(i);
            int thickness = hgen.fit(layer.getMinHeight(), layer.getMaxHeight(), wx / zoom, wz / zoom);
            boundaries[i + 1] += Math.max(0, thickness);
        }

        int cycleLength = boundaries[layerCount];
        if (cycleLength == 0) {
            return data;
        }

        int sampledDepth = Math.min(maxDepth, cycleLength);
        for (int depth = 0; depth < sampledDepth; depth++) {
            int position = Math.floorMod(512L - height + depth, cycleLength);
            int layerIndex = findLayer(boundaries, position);
            IrisBiomePaletteLayer layer = layers.get(layerIndex);
            int offset = position - boundaries[layerIndex];
            double blocksPerSample = layer.blocksPerSample();
            try {
                data.add(layer.get(random, layerIndex + offset,
                        (wx + offset) / blocksPerSample, offset, (wz - offset) / blocksPerSample, biomeRuntime.surfaceLayer(layerIndex)));
            } catch (Exception error) {
                GenerationFailures.skipPlacement(error, "surface layer", "block", (int) wx, height - depth, (int) wz, biome.getLoadKey());
            }
        }

        if (sampledDepth == cycleLength && !data.isEmpty()) {
            int resolvedCycleLength = data.size();
            for (int depth = resolvedCycleLength; depth < maxDepth; depth++) {
                data.add(data.get(depth % resolvedCycleLength));
            }
        }
        return data;
    }

    private static int findLayer(int[] boundaries, int position) {
        int low = 0;
        int high = boundaries.length - 1;
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (boundaries[middle + 1] <= position) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    private static double resolveSurfaceSlope(
            IrisComplex complex,
            ProceduralStream<Double> slopeStream,
            double x,
            int height,
            double z
    ) {
        if (slopeStream != null) {
            return slopeStream.getDouble(x, z);
        }
        return complex.hasTerrain3D()
                ? complex.terrainSurfaceSlope((int) Math.floor(x), height, (int) Math.floor(z))
                : complex.getSlopeStream().getDouble(x, z);
    }

    static KList<NativeBlockState> generateSeaLayers(IrisBiome biome, double wx, double wz, RNG random, int maxDepth, PackRuntime runtime) {
        KList<NativeBlockState> data = new KList<>();

        KList<IrisBiomePaletteLayer> seaLayers = biome.getSeaLayers();
        int layerCount = seaLayers.size();

        if (layerCount <= 0) {
            return data;
        }

        BiomeRuntime biomeRuntime = runtime.biome(biome);
        KList<CNG> heightGenerators = biomeRuntime.seaLayerHeights(random.getSeed());

        for (int i = 0; i < layerCount; i++) {
            IrisBiomePaletteLayer layer = seaLayers.get(i);
            double zoom = layer.getZoom();
            CNG hgen = heightGenerators.get(i);
            int d = hgen.fit(layer.getMinHeight(), layer.getMaxHeight(), wx / zoom, wz / zoom);

            if (d < 0) {
                continue;
            }

            appendLayer(data, layer, biomeRuntime.seaLayer(i), i, d, wx, wz, random, maxDepth);

            if (data.size() >= maxDepth) {
                break;
            }
        }

        return data;
    }

    static KList<CNG> getLayerHeightGenerators(IrisBiome biome, RNG rng, PackRuntime runtime) {
        return runtime.biome(biome).layerHeights(rng.getSeed());
    }

    static KList<CNG> getLayerSeaHeightGenerators(IrisBiome biome, RNG rng, PackRuntime runtime) {
        return runtime.biome(biome).seaLayerHeights(rng.getSeed());
    }

    static KList<CNG> getCaveCeilingLayerHeightGenerators(IrisBiome biome, RNG rng, PackRuntime runtime) {
        return runtime.biome(biome).ceilingLayerHeights(rng.getSeed());
    }

    static KList<CNG> createHeightGenerators(KList<IrisBiomePaletteLayer> layers, int seedOffset, long seed,
                                             PackRuntime runtime) {
        RNG rng = new RNG(seed);
        KList<CNG> result = new KList<>();
        int offset = seedOffset;
        for (IrisBiomePaletteLayer layer : layers) {
            result.add(layer.getHeightGenerator(rng.nextParallelRNG((offset++) * offset * offset * offset), runtime));
        }
        return result;
    }

    private static void appendLayer(KList<NativeBlockState> blocks, IrisBiomePaletteLayer layer,
                                    PaletteLayerRuntime layerRuntime, int layerIndex, int thickness, double x, double z,
                                    RNG random, int maxDepth) {
        double blocksPerSample = layer.blocksPerSample();
        for (int offset = 0; offset < thickness && blocks.size() < maxDepth; offset++) {
            try {
                blocks.add(layer.get(random, layerIndex + offset,
                        (x + offset) / blocksPerSample, offset, (z - offset) / blocksPerSample, layerRuntime));
            } catch (Exception error) {
                GenerationFailures.skipPlacement(error, "surface layer", "block", (int) x, -1, (int) z, "none");
            }
        }
    }

    static NativeBlockState getSurfaceBlock(IrisBiome biome, int x, int z, RNG rng, PackRuntime runtime) {
        KList<IrisBiomePaletteLayer> layers = biome.getLayers();

        if (layers.isEmpty()) {
            return BlockStates.getState("AIR");
        }

        return layers.get(0).get(rng, x, 0, z, runtime);
    }

    static int getMaxHeight(IrisBiome biome, Engine engine) {
        return biome.getMaxHeight().aquire(() ->
        {
            int maxHeight = 0;

            for (IrisBiomeGeneratorLink i : biome.getGenerators()) {
                maxHeight += i.getMax();
            }

            return maxHeight;
        });
    }

    static int getMaxWithObjectHeight(IrisBiome biome, IrisData data, Engine engine) {
        return biome.getMaxWithObjectHeight().aquire(() ->
        {
            int maxHeight = 0;

            for (IrisBiomeGeneratorLink i : biome.getGenerators()) {
                maxHeight += i.getMax();
            }

            int gg = 0;

            for (IrisObjectPlacement i : biome.getObjects()) {
                for (IrisObject j : data.getObjectLoader().loadAll(i.getPlace())) {
                    gg = Math.max(gg, j.getH());
                }
            }

            return maxHeight + gg + 3;
        });
    }
}
