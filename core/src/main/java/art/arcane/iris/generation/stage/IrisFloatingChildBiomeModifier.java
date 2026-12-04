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

package art.arcane.iris.generation.stage;


import art.arcane.iris.generation.decoration.DecorationColumn;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.DimensionStackLayout;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.decoration.FloatingDecorator;
import art.arcane.iris.generation.decoration.IrisSeaSurfaceDecorator;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.runtime.EngineAssignedModifier;
import art.arcane.iris.generation.runtime.EngineDecorator;
import art.arcane.iris.generation.biome.FloatingBottomPaletteMode;
import art.arcane.iris.generation.biome.FloatingIslandBoundarySampler;
import art.arcane.iris.generation.biome.FloatingIslandSample;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomePaletteLayer;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.generation.terrain.IrisSlopeClip;
import art.arcane.iris.generation.block.BlockStates;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.spi.PlatformSource;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.iris.world.history.TransitionGenerationPlan;
import art.arcane.iris.world.history.FloatingBiomeOverlay;
import java.util.Optional;

import java.util.IdentityHashMap;

public class IrisFloatingChildBiomeModifier extends EngineAssignedModifier<NativeBlockState> {
    public static final long FLOATING_BASE_SEED_SALT = 0x5EED_F107_00F1B10CL;
    private final RNG rng;
    private final PlatformSource platform;
    private final EngineDecorator seaSurfaceDecorator;

    private static KList<NativeBlockState> generateBottomPaletteLayers(IrisFloatingChildBiomes entry, IrisDimension dimension, double worldX, double worldZ, RNG random, int paletteDepth, PackRuntime runtime, IrisComplex complex) {
        if (entry == null || entry.getBottomPaletteMode() != FloatingBottomPaletteMode.CUSTOM || entry.getBottomPalette() == null || entry.getBottomPalette().isEmpty()) {
            return null;
        }
        return generatePaletteLayers(dimension, entry.getBottomPalette(), worldX, worldZ, random.nextParallelRNG(0xB0770B), paletteDepth, runtime, complex);
    }

    private static KList<NativeBlockState> generatePaletteLayers(IrisDimension dimension, KList<IrisBiomePaletteLayer> layers, double worldX, double worldZ, RNG random, int maxDepth, PackRuntime runtime, IrisComplex complex) {
        KList<NativeBlockState> generated = new KList<>();
        if (layers == null || layers.isEmpty() || maxDepth <= 0) {
            return generated;
        }

        int generatorSeed = 7235;
        for (int i = 0; i < layers.size(); i++) {
            IrisBiomePaletteLayer layer = layers.get(i);
            CNG heightGenerator = layer.getHeightGenerator(random.nextParallelRNG((generatorSeed++) * generatorSeed * generatorSeed * generatorSeed), runtime);
            if (heightGenerator == null) {
                continue;
            }
            double layerDepth = heightGenerator.fit(layer.getMinHeight(), layer.getMaxHeight(), worldX / layer.getZoom(), worldZ / layer.getZoom());
            IrisSlopeClip slopeClip = layer.getSlopeCondition();

            if (slopeClip != null && !slopeClip.isDefault() && complex != null && !slopeClip.isValid(complex.getSlopeStream().get(worldX, worldZ))) {
                layerDepth = 0;
            }

            if (layerDepth <= 0) {
                continue;
            }

            for (int j = 0; j < layerDepth; j++) {
                if (generated.size() >= maxDepth) {
                    break;
                }

                try {
                    generated.add(layer.get(random.nextParallelRNG(i + j), (worldX + j) / layer.blocksPerSample(), j, (worldZ - j) / layer.blocksPerSample(), runtime));
                } catch (Exception e) {
                    GenerationFailures.skipPlacement(e, "surface layer", "block", (int) worldX, -1, (int) worldZ, "floating");
                }
            }

            if (generated.size() >= maxDepth) {
                break;
            }

            if (dimension != null && dimension.isExplodeBiomePalettes()) {
                NativeBlockState barrier = BlockStates.getState("minecraft:barrier");
                for (int j = 0; j < dimension.getExplodeBiomePaletteSize(); j++) {
                    generated.add(barrier);

                    if (generated.size() >= maxDepth) {
                        break;
                    }
                }
            }
        }

        return generated;
    }

    private static boolean usesBottomPalette(IrisFloatingChildBiomes entry) {
        FloatingBottomPaletteMode mode = entry == null || entry.getBottomPaletteMode() == null ? FloatingBottomPaletteMode.DEPTH : entry.getBottomPaletteMode();
        return mode != FloatingBottomPaletteMode.DEPTH;
    }

    private static int[] bottomDepths(FloatingIslandSample sample, int chunkHeight) {
        int[] bottomDepths = new int[sample.solidMask.length];
        for (int i = 0; i < bottomDepths.length; i++) {
            bottomDepths[i] = -1;
        }

        IdentityHashMap<IrisFloatingChildBiomes, Integer> depthByEntry = new IdentityHashMap<>();
        int max = Math.min(sample.topIdx, sample.solidMask.length - 1);
        for (int k = 0; k <= max; k++) {
            if (!sample.solidMask[k]) {
                continue;
            }
            int y = sample.islandBaseY + k;
            if (y < 0 || y >= chunkHeight) {
                continue;
            }
            IrisFloatingChildBiomes entry = sample.entryAt(k);
            int depth = depthByEntry.getOrDefault(entry, 0);
            bottomDepths[k] = depth;
            depthByEntry.put(entry, depth + 1);
        }

        return bottomDepths;
    }

    private static NativeBlockState selectPaletteBlock(IrisFloatingChildBiomes entry, KList<NativeBlockState> topBlocks, KList<NativeBlockState> bottomBlocks, int topDepth, int bottomDepth, NativeBlockState fallbackSolid) {
        FloatingBottomPaletteMode mode = entry == null || entry.getBottomPaletteMode() == null ? FloatingBottomPaletteMode.DEPTH : entry.getBottomPaletteMode();
        if (mode == FloatingBottomPaletteMode.MIRROR_TOP) {
            return paletteBlock(topBlocks, Math.min(topDepth, bottomDepth), fallbackSolid);
        }
        if (mode == FloatingBottomPaletteMode.CUSTOM && bottomDepth < topDepth) {
            if (bottomBlocks != null && !bottomBlocks.isEmpty()) {
                return paletteBlock(bottomBlocks, bottomDepth, fallbackSolid);
            }
            return paletteBlock(topBlocks, bottomDepth, fallbackSolid);
        }
        return paletteBlock(topBlocks, topDepth, fallbackSolid);
    }

    private static NativeBlockState paletteBlock(KList<NativeBlockState> blocks, int depth, NativeBlockState fallbackSolid) {
        if (blocks == null || blocks.isEmpty()) {
            return fallbackSolid;
        }
        NativeBlockState block = blocks.hasIndex(depth) ? blocks.get(depth) : blocks.getLast();
        return block == null ? fallbackSolid : block;
    }

    private PaletteContext createPaletteContext(IrisBiome parent, IrisFloatingChildBiomes entry, IrisDimension dimension, int worldX, int worldZ, int paletteDepth, int surfaceY, int baseY, PackRuntime runtime, IrisComplex complex) {
        IrisBiome target = entry == null ? parent : entry.getRealBiome(parent, runtime.data());
        RNG layerRng = paletteRng(rng, entry);
        boolean physicalDepth = usesPhysicalDepth(target, entry);
        int topPaletteDepth = physicalDepth ? Math.max(paletteDepth, surfaceY - baseY + 1) : paletteDepth;
        KList<NativeBlockState> topBlocks = target == null ? null : target.generateLayers(dimension, worldX, worldZ, layerRng, topPaletteDepth, surfaceY, runtime, complex);
        if (topBlocks == null || topBlocks.isEmpty()) {
            physicalDepth = usesPhysicalDepth(parent, entry);
            topPaletteDepth = physicalDepth ? Math.max(paletteDepth, surfaceY - baseY + 1) : paletteDepth;
            topBlocks = parent.generateLayers(dimension, worldX, worldZ, layerRng, topPaletteDepth, surfaceY, runtime, complex);
        }
        KList<NativeBlockState> bottomBlocks = generateBottomPaletteLayers(entry, dimension, worldX, worldZ, layerRng, paletteDepth, runtime, complex);
        return new PaletteContext(topBlocks, bottomBlocks, BlockStates.getState("minecraft:stone"), surfaceY, physicalDepth);
    }

    private static boolean usesPhysicalDepth(IrisBiome biome, IrisFloatingChildBiomes entry) {
        return biome != null && biome.isLockLayers() && (entry == null || entry.getBottomPaletteMode() == null
                || entry.getBottomPaletteMode() == FloatingBottomPaletteMode.DEPTH);
    }

    static RNG paletteRng(RNG worldRng, IrisFloatingChildBiomes entry) {
        int entrySeed = entry == null || entry.getBiome() == null ? 0 : entry.getBiome().hashCode();
        return worldRng.nextParallelRNG(0x7A4E ^ entrySeed);
    }

    private static final class PaletteContext {
        private final KList<NativeBlockState> topBlocks;
        private final KList<NativeBlockState> bottomBlocks;
        private final NativeBlockState fallbackSolid;
        private final int surfaceY;
        private final boolean physicalDepth;

        private PaletteContext(KList<NativeBlockState> topBlocks, KList<NativeBlockState> bottomBlocks, NativeBlockState fallbackSolid, int surfaceY, boolean physicalDepth) {
            this.topBlocks = topBlocks;
            this.bottomBlocks = bottomBlocks;
            this.fallbackSolid = fallbackSolid;
            this.surfaceY = surfaceY;
            this.physicalDepth = physicalDepth;
        }
    }

    public IrisFloatingChildBiomeModifier(Engine engine) {
        super(engine, "FloatingChildBiomes");
        platform = engine.getEnvironment().platform();
        rng = new RNG(engine.getSeedManager().getTerrain() ^ 0x7EB0A73F1DCE514DL);
        seaSurfaceDecorator = new IrisSeaSurfaceDecorator(engine);
    }

    @Override
    public void onModify(int x, int z, Hunk<NativeBlockState> output, boolean multicore, ChunkContext context) {
        PrecisionStopwatch stopwatch = PrecisionStopwatch.start();
        int chunkHeight = output.getHeight();
        IrisData data = getData();
        PackRuntime runtime = PackRuntime.of(getEngine(), data);
        IrisDimension dimension = getDimension();
        IrisComplex complex = getComplex();
        long baseSeed = getEngine().getSeedManager().getTerrain() ^ FLOATING_BASE_SEED_SALT;
        FloatingIslandBoundarySampler boundarySampler = context.getFloatingIslandBoundarySampler();
        FloatingIslandSample.clearChunkMemo(runtime);

        for (int localX = 0; localX < 16; localX++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                int worldX = x + localX;
                int worldZ = z + localZ;
                IrisBiome parent = boundarySampler.parent(worldX, worldZ);
                if (parent == null || parent.getFloatingChildBiomes() == null || parent.getFloatingChildBiomes().isEmpty()) {
                    continue;
                }
                FloatingIslandSample sample = FloatingIslandSample.sampleMemoized(parent, worldX, worldZ, chunkHeight, baseSeed, runtime, boundarySampler);
                if (sample == null) {
                    continue;
                }

                int waterTop = hydrologyWaterTop(complex.getWaterRoleStream(), complex.getWaterHeadStream(), worldX, worldZ);
                int paletteDepth = Math.max(4, sample.solidCount + 4);
                IdentityHashMap<IrisFloatingChildBiomes, PaletteContext> paletteContexts = new IdentityHashMap<>();
                IdentityHashMap<IrisFloatingChildBiomes, Integer> topDepthByEntry = new IdentityHashMap<>();
                int[] bottomDepths = bottomDepths(sample, chunkHeight);
                for (int k = sample.topIdx; k >= 0; k--) {
                    if (!sample.solidMask[k]) {
                        continue;
                    }
                    int y = sample.islandBaseY + k;
                    if (y < 0 || y >= chunkHeight || y <= waterTop || featureOwns(worldX, y, worldZ)) {
                        continue;
                    }
                    IrisFloatingChildBiomes entry = sample.entryAt(k);
                    PaletteContext paletteContext = paletteContexts.get(entry);
                    if (paletteContext == null) {
                        paletteContext = createPaletteContext(parent, entry, dimension, worldX, worldZ, paletteDepth, y, sample.islandBaseY, runtime, complex);
                        paletteContexts.put(entry, paletteContext);
                    }
                    int depth = topDepthByEntry.getOrDefault(entry, 0);
                    int bottomDepth = bottomDepths == null || bottomDepths[k] < 0 ? depth : bottomDepths[k];
                    NativeBlockState block = selectPaletteBlock(entry, paletteContext.topBlocks, paletteContext.bottomBlocks, paletteContext.physicalDepth ? paletteContext.surfaceY - y : depth, bottomDepth, paletteContext.fallbackSolid);
                    if (block != null) {
                        output.set(localX, y, localZ, block);
                    }
                    topDepthByEntry.put(entry, depth + 1);
                }

                IrisFloatingChildBiomes entry = sample.entry;
                Integer localFluidHeight = entry.getLocalFluidHeight();
                if (localFluidHeight != null && localFluidHeight > 0) {
                    NativeBlockState fluid = BlockStates.getStateOrNull(entry.getFluidBlock());
                    if (fluid == null) {
                        fluid = BlockStates.getState("minecraft:water");
                    }
                    int fluidCap = Math.min(sample.thickness - 1, localFluidHeight);
                    for (int k = 1; k <= fluidCap; k++) {
                        if (sample.solidMask[k]) {
                            continue;
                        }
                        int y = sample.islandBaseY + k;
                        if (y < 0 || y >= chunkHeight || y <= waterTop || featureOwns(worldX, y, worldZ)) {
                            continue;
                        }
                        boolean hasSolidBelow = false;
                        for (int below = k - 1; below >= 0; below--) {
                            if (sample.solidMask[below]) {
                                hasSolidBelow = true;
                                break;
                            }
                        }
                        if (hasSolidBelow) {
                            output.set(localX, y, localZ, fluid);
                        }
                    }
                }

                if (complex.allowsNewDiscreteContentAt(worldX, worldZ)) {
                    writeIslandSkyBiomes(
                            parent,
                            worldX,
                            worldZ,
                            sample,
                            chunkHeight,
                            data,
                            context.getDimensionStackLayout(localX, localZ),
                            context
                    );
                }
            }
        }

        getEngine().getMetrics().getTerrain().put(stopwatch.getMilliseconds());
    }

    public void decorateColumns(int x, int z, Hunk<NativeBlockState> output, boolean multicore, ChunkContext context) {
        int chunkHeight = output.getHeight();
        IrisData data = getData();
        PackRuntime runtime = PackRuntime.of(getEngine(), data);
        IrisComplex complex = getComplex();
        long baseSeed = getEngine().getSeedManager().getTerrain() ^ FLOATING_BASE_SEED_SALT;
        FloatingIslandBoundarySampler boundarySampler = context.getFloatingIslandBoundarySampler();
        DecorationColumn column = new DecorationColumn(output);

        for (int localX = 0; localX < 16; localX++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                int worldX = x + localX;
                int worldZ = z + localZ;
                if (!complex.allowsNewDiscreteContentAt(worldX, worldZ)) {
                    continue;
                }
                column.moveTo(localX, localZ, worldX, worldZ);
                IrisBiome parent = boundarySampler.parent(worldX, worldZ);
                if (parent == null || parent.getFloatingChildBiomes() == null || parent.getFloatingChildBiomes().isEmpty()) {
                    continue;
                }
                FloatingIslandSample sample = FloatingIslandSample.sampleMemoized(parent, worldX, worldZ, chunkHeight, baseSeed, runtime, boundarySampler);
                if (sample == null) {
                    continue;
                }
                IrisFloatingChildBiomes entry = sample.entry;
                IrisBiome target = entry.getRealBiome(parent, data);

                if (!entry.isInheritDecorators() || target == null) {
                    continue;
                }

                int topY = sample.topY();
                int max = Math.max(1, chunkHeight - topY);
                if (topY + 1 < chunkHeight && !featureOwns(worldX, topY, worldZ) && !featureOwns(worldX, topY + 1, worldZ)) {
                    NativeBlockState above = output.get(localX, topY + 1, localZ);
                    if (above == null || above.isAir()) {
                        try {
                            RNG colRng = rng.nextParallelRNG((int) FloatingIslandSample.columnSeed(baseSeed, worldX, worldZ));
                            FloatingDecorator.decorateColumn(getEngine(), target, column, topY, max, colRng);
                        } catch (Exception e) {
                            GenerationFailures.skipPlacement(e, "floating decoration", "column", worldX, topY, worldZ, target.getLoadKey());
                        }
                    }
                }

                Integer localFluidHeight = entry.getLocalFluidHeight();
                if (localFluidHeight != null && localFluidHeight > 0) {
                    int fluidCap = Math.min(sample.thickness - 1, localFluidHeight);
                    int fluidTopY = -1;
                    for (int k = 1; k <= fluidCap; k++) {
                        if (sample.solidMask[k]) {
                            continue;
                        }
                        int y = sample.islandBaseY + k;
                        if (y < 0 || y >= chunkHeight || featureOwns(worldX, y, worldZ)) {
                            continue;
                        }
                        boolean hasSolidBelow = false;
                        for (int below = k - 1; below >= 0; below--) {
                            if (sample.solidMask[below]) {
                                hasSolidBelow = true;
                                break;
                            }
                        }
                        if (hasSolidBelow && y > fluidTopY) {
                            fluidTopY = y;
                        }
                    }
                    if (fluidTopY > 0 && fluidTopY + 1 < chunkHeight
                            && !featureOwns(worldX, fluidTopY, worldZ) && !featureOwns(worldX, fluidTopY + 1, worldZ)
                            && BlockStates.isAir(output.get(localX, fluidTopY + 1, localZ))) {
                        try {
                            seaSurfaceDecorator.decorate(column, target, fluidTopY, chunkHeight);
                        } catch (Exception e) {
                            GenerationFailures.skipPlacement(e, "floating decoration", "sea surface", worldX, fluidTopY, worldZ, target.getLoadKey());
                        }
                    }
                }
            }
        }
    }

    static int hydrologyWaterTop(ProceduralStream<WaterRole> roles, ProceduralStream<Double> heads, int x, int z) {
        return roles.get(x, z).wet() ? (int) Math.round(heads.getDouble(x, z)) : Integer.MIN_VALUE;
    }

    private boolean featureOwns(int x, int y, int z) {
        SubterrainCell cell = getEngine().getSubterrainCell(x, y, z);
        return cell != null && cell.owned();
    }

    private void writeIslandSkyBiomes(
            IrisBiome parent,
            int worldX,
            int worldZ,
            FloatingIslandSample sample,
            int chunkHeight,
            IrisData data,
            DimensionStackLayout stackLayout,
            ChunkContext context
    ) {
        try {
            IdentityHashMap<IrisFloatingChildBiomes, FloatingBiome> matterByEntry = new IdentityHashMap<>();
            for (int k = 0; k <= sample.topIdx; k++) {
                if (!sample.solidMask[k]) {
                    continue;
                }
                int y = sample.islandBaseY + k;
                if (y < 0 || y >= chunkHeight || featureOwns(worldX, y, worldZ)) {
                    continue;
                }
                if (!shouldWriteHostBiomeMarker(stackLayout, y)) {
                    continue;
                }
                IrisFloatingChildBiomes entry = sample.entryAt(k);
                FloatingBiome matter = matterByEntry.get(entry);
                if (matter == null) {
                    IrisBiome target = entry == null ? parent : entry.getRealBiome(parent, data);
                    if (target == null) {
                        continue;
                    }
                    matter = new FloatingBiome(createSkyBiome(target, worldX, worldZ),
                            new FloatingBiomeOverlay.Identity(target.getLoadKey(),
                                    context.getRegion().get(worldX & 15, worldZ & 15).getLoadKey()));
                    matterByEntry.put(entry, matter);
                }
                NativeBiome selected = matter.physical();
                TransitionGenerationPlan transition = context.getComplex().getTransitionGenerationPlan();
                if (transition != null) {
                    Optional<String> historical = transition.historicalPhysicalBiomeKeyAt(worldX, y + getEngine().getMinHeight(), worldZ);
                    if (historical.isPresent()) {
                        selected = platform.get().registries().biome(historical.get());
                    }
                }
                context.setNaturalBiome(worldX & 15, y, worldZ & 15, selected);
                context.floatingBiomes(chunkHeight).record(worldX & 15, y, worldZ & 15, matter.identity());
            }
        } catch (Exception e) {
            GenerationFailures.skipPlacement(e, "floating sky biome", "column", worldX, sample.topY(), worldZ, parent.getLoadKey());
        }
    }

    static boolean shouldWriteHostBiomeMarker(DimensionStackLayout stackLayout, int y) {
        return stackLayout == null || !stackLayout.isHostFeatureProtectedY(y);
    }

    private NativeBiome createSkyBiome(IrisBiome target, int worldX, int worldZ) {
        if (target.isCustom()) {
            IrisBiomeCustom custom = target.getCustomBiome(rng, getEngine(), worldX, 0, worldZ);
            String resourceKey = getEngine().getData().customBiomeResourceKey(
                    getEngine().getDimension(),
                    custom
            );
            return platform.get().registries().biome(resourceKey);
        }

        return platform.get().registries().biome(target.getSkyBiomeKey(rng, getEngine(), worldX, 0, worldZ));
    }

    private record FloatingBiome(NativeBiome physical, FloatingBiomeOverlay.Identity identity) {
    }

}
