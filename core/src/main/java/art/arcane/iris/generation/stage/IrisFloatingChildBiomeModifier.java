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
import art.arcane.iris.generation.decoration.IrisDecorationPart;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.generation.terrain.IrisSlopeClip;
import art.arcane.iris.generation.block.B;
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
    private static final Runnable NOOP_DECORATION_MISS = () -> {
    };
    private final RNG rng;
    private final PlatformSource platform;
    private final EngineDecorator seaSurfaceDecorator;

    private static KList<NativeBlockState> generateBottomPaletteLayers(IrisFloatingChildBiomes entry, IrisDimension dimension, double wx, double wz, RNG random, int paletteDepth, PackRuntime runtime, IrisComplex complex) {
        if (entry == null || entry.getBottomPaletteMode() != FloatingBottomPaletteMode.CUSTOM || entry.getBottomPalette() == null || entry.getBottomPalette().isEmpty()) {
            return null;
        }
        return generatePaletteLayers(dimension, entry.getBottomPalette(), wx, wz, random.nextParallelRNG(0xB0770B), paletteDepth, runtime, complex);
    }

    private static KList<NativeBlockState> generatePaletteLayers(IrisDimension dimension, KList<IrisBiomePaletteLayer> layers, double wx, double wz, RNG random, int maxDepth, PackRuntime runtime, IrisComplex complex) {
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
            double layerDepth = heightGenerator.fit(layer.getMinHeight(), layer.getMaxHeight(), wx / layer.getZoom(), wz / layer.getZoom());
            IrisSlopeClip slopeClip = layer.getSlopeCondition();

            if (slopeClip != null && !slopeClip.isDefault() && complex != null && !slopeClip.isValid(complex.getSlopeStream().get(wx, wz))) {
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
                    generated.add(layer.get(random.nextParallelRNG(i + j), (wx + j) / layer.blocksPerSample(), j, (wz - j) / layer.blocksPerSample(), runtime));
                } catch (Exception e) {
                    GenerationFailures.skipPlacement(e, "surface layer", "block", (int) wx, -1, (int) wz, "floating");
                }
            }

            if (generated.size() >= maxDepth) {
                break;
            }

            if (dimension != null && dimension.isExplodeBiomePalettes()) {
                NativeBlockState barrier = B.getState("minecraft:barrier");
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

    private PaletteContext createPaletteContext(IrisBiome parent, IrisFloatingChildBiomes entry, IrisDimension dimension, int wx, int wz, int paletteDepth, int surfaceY, int baseY, PackRuntime runtime, IrisComplex complex) {
        IrisBiome target = entry == null ? parent : entry.getRealBiome(parent, runtime.data());
        RNG layerRng = paletteRng(rng, entry);
        boolean physicalDepth = usesPhysicalDepth(target, entry);
        int topPaletteDepth = physicalDepth ? Math.max(paletteDepth, surfaceY - baseY + 1) : paletteDepth;
        KList<NativeBlockState> topBlocks = target == null ? null : target.generateLayers(dimension, wx, wz, layerRng, topPaletteDepth, surfaceY, runtime, complex);
        if (topBlocks == null || topBlocks.isEmpty()) {
            physicalDepth = usesPhysicalDepth(parent, entry);
            topPaletteDepth = physicalDepth ? Math.max(paletteDepth, surfaceY - baseY + 1) : paletteDepth;
            topBlocks = parent.generateLayers(dimension, wx, wz, layerRng, topPaletteDepth, surfaceY, runtime, complex);
        }
        KList<NativeBlockState> bottomBlocks = generateBottomPaletteLayers(entry, dimension, wx, wz, layerRng, paletteDepth, runtime, complex);
        return new PaletteContext(topBlocks, bottomBlocks, B.getState("minecraft:stone"), surfaceY, physicalDepth);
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
        PrecisionStopwatch p = PrecisionStopwatch.start();
        int chunkHeight = output.getHeight();
        IrisData data = getData();
        PackRuntime runtime = PackRuntime.of(getEngine(), data);
        IrisDimension dimension = getDimension();
        IrisComplex complex = getComplex();
        long baseSeed = getEngine().getSeedManager().getTerrain() ^ FLOATING_BASE_SEED_SALT;
        FloatingIslandBoundarySampler boundarySampler = context.getFloatingIslandBoundarySampler();
        FloatingIslandSample.clearChunkMemo(runtime);

        for (int xf = 0; xf < 16; xf++) {
            for (int zf = 0; zf < 16; zf++) {
                int wx = x + xf;
                int wz = z + zf;
                IrisBiome parent = boundarySampler.parent(wx, wz);
                if (parent == null || parent.getFloatingChildBiomes() == null || parent.getFloatingChildBiomes().isEmpty()) {
                    continue;
                }
                FloatingIslandSample sample = FloatingIslandSample.sampleMemoized(parent, wx, wz, chunkHeight, baseSeed, runtime, boundarySampler);
                if (sample == null) {
                    continue;
                }

                int waterTop = hydrologyWaterTop(complex.getWaterRoleStream(), complex.getWaterHeadStream(), wx, wz);
                int paletteDepth = Math.max(4, sample.solidCount + 4);
                IdentityHashMap<IrisFloatingChildBiomes, PaletteContext> paletteContexts = new IdentityHashMap<>();
                IdentityHashMap<IrisFloatingChildBiomes, Integer> topDepthByEntry = new IdentityHashMap<>();
                int[] bottomDepths = bottomDepths(sample, chunkHeight);
                for (int k = sample.topIdx; k >= 0; k--) {
                    if (!sample.solidMask[k]) {
                        continue;
                    }
                    int y = sample.islandBaseY + k;
                    if (y < 0 || y >= chunkHeight || y <= waterTop || featureOwns(wx, y, wz)) {
                        continue;
                    }
                    IrisFloatingChildBiomes entry = sample.entryAt(k);
                    PaletteContext paletteContext = paletteContexts.get(entry);
                    if (paletteContext == null) {
                        paletteContext = createPaletteContext(parent, entry, dimension, wx, wz, paletteDepth, y, sample.islandBaseY, runtime, complex);
                        paletteContexts.put(entry, paletteContext);
                    }
                    int depth = topDepthByEntry.getOrDefault(entry, 0);
                    int bottomDepth = bottomDepths == null || bottomDepths[k] < 0 ? depth : bottomDepths[k];
                    NativeBlockState block = selectPaletteBlock(entry, paletteContext.topBlocks, paletteContext.bottomBlocks, paletteContext.physicalDepth ? paletteContext.surfaceY - y : depth, bottomDepth, paletteContext.fallbackSolid);
                    if (block != null) {
                        output.set(xf, y, zf, block);
                    }
                    topDepthByEntry.put(entry, depth + 1);
                }

                IrisFloatingChildBiomes entry = sample.entry;
                Integer localFluidHeight = entry.getLocalFluidHeight();
                if (localFluidHeight != null && localFluidHeight > 0) {
                    NativeBlockState fluid = B.getStateOrNull(entry.getFluidBlock());
                    if (fluid == null) {
                        fluid = B.getState("minecraft:water");
                    }
                    int fluidCap = Math.min(sample.thickness - 1, localFluidHeight);
                    for (int k = 1; k <= fluidCap; k++) {
                        if (sample.solidMask[k]) {
                            continue;
                        }
                        int y = sample.islandBaseY + k;
                        if (y < 0 || y >= chunkHeight || y <= waterTop || featureOwns(wx, y, wz)) {
                            continue;
                        }
                        boolean hasSolidBelow = false;
                        for (int kb = k - 1; kb >= 0; kb--) {
                            if (sample.solidMask[kb]) {
                                hasSolidBelow = true;
                                break;
                            }
                        }
                        if (hasSolidBelow) {
                            output.set(xf, y, zf, fluid);
                        }
                    }
                }

                if (complex.allowsNewDiscreteContentAt(wx, wz)) {
                    writeIslandSkyBiomes(
                            parent,
                            wx,
                            wz,
                            sample,
                            chunkHeight,
                            data,
                            context.getDimensionStackLayout(xf, zf),
                            context
                    );
                }
            }
        }

        getEngine().getMetrics().getTerrain().put(p.getMilliseconds());
    }

    public void decorateColumns(int x, int z, Hunk<NativeBlockState> output, boolean multicore, ChunkContext context) {
        int chunkHeight = output.getHeight();
        IrisData data = getData();
        PackRuntime runtime = PackRuntime.of(getEngine(), data);
        IrisComplex complex = getComplex();
        long baseSeed = getEngine().getSeedManager().getTerrain() ^ FLOATING_BASE_SEED_SALT;
        FloatingIslandBoundarySampler boundarySampler = context.getFloatingIslandBoundarySampler();

        for (int xf = 0; xf < 16; xf++) {
            for (int zf = 0; zf < 16; zf++) {
                int wx = x + xf;
                int wz = z + zf;
                if (!complex.allowsNewDiscreteContentAt(wx, wz)) {
                    continue;
                }
                IrisBiome parent = boundarySampler.parent(wx, wz);
                if (parent == null || parent.getFloatingChildBiomes() == null || parent.getFloatingChildBiomes().isEmpty()) {
                    continue;
                }
                FloatingIslandSample sample = FloatingIslandSample.sampleMemoized(parent, wx, wz, chunkHeight, baseSeed, runtime, boundarySampler);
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
                if (topY + 1 < chunkHeight && !featureOwns(wx, topY, wz) && !featureOwns(wx, topY + 1, wz)) {
                    NativeBlockState above = output.get(xf, topY + 1, zf);
                    if (above == null || above.isAir()) {
                        try {
                            RNG colRng = rng.nextParallelRNG((int) FloatingIslandSample.columnSeed(baseSeed, wx, wz));
                            FloatingDecorator.decorateColumn(getEngine(), target, IrisDecorationPart.NONE, xf, zf, wx, wz, topY, max, output, colRng, NOOP_DECORATION_MISS);
                        } catch (Exception e) {
                            GenerationFailures.skipPlacement(e, "floating decoration", "column", wx, topY, wz, target.getLoadKey());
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
                        if (y < 0 || y >= chunkHeight || featureOwns(wx, y, wz)) {
                            continue;
                        }
                        boolean hasSolidBelow = false;
                        for (int kb = k - 1; kb >= 0; kb--) {
                            if (sample.solidMask[kb]) {
                                hasSolidBelow = true;
                                break;
                            }
                        }
                        if (hasSolidBelow && y > fluidTopY) {
                            fluidTopY = y;
                        }
                    }
                    if (fluidTopY > 0 && fluidTopY + 1 < chunkHeight
                            && !featureOwns(wx, fluidTopY, wz) && !featureOwns(wx, fluidTopY + 1, wz)
                            && B.isAir(output.get(xf, fluidTopY + 1, zf))) {
                        try {
                            seaSurfaceDecorator.decorate(xf, zf, wx, wx + 1, wx - 1, wz, wz + 1, wz - 1, output, target, fluidTopY, chunkHeight);
                        } catch (Exception e) {
                            GenerationFailures.skipPlacement(e, "floating decoration", "sea surface", wx, fluidTopY, wz, target.getLoadKey());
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
            int wx,
            int wz,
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
                if (y < 0 || y >= chunkHeight || featureOwns(wx, y, wz)) {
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
                    matter = new FloatingBiome(createSkyBiome(target, wx, wz),
                            new FloatingBiomeOverlay.Identity(target.getLoadKey(),
                                    context.getRegion().get(wx & 15, wz & 15).getLoadKey()));
                    matterByEntry.put(entry, matter);
                }
                NativeBiome selected = matter.physical();
                TransitionGenerationPlan transition = context.getComplex().getTransitionGenerationPlan();
                if (transition != null) {
                    Optional<String> historical = transition.historicalPhysicalBiomeKeyAt(wx, y + getEngine().getMinHeight(), wz);
                    if (historical.isPresent()) {
                        selected = platform.get().registries().biome(historical.get());
                    }
                }
                context.setNaturalBiome(wx & 15, y, wz & 15, selected);
                context.floatingBiomes(chunkHeight).record(wx & 15, y, wz & 15, matter.identity());
            }
        } catch (Exception e) {
            GenerationFailures.skipPlacement(e, "floating sky biome", "column", wx, sample.topY(), wz, parent.getLoadKey());
        }
    }

    static boolean shouldWriteHostBiomeMarker(DimensionStackLayout stackLayout, int y) {
        return stackLayout == null || !stackLayout.isHostFeatureProtectedY(y);
    }

    private NativeBiome createSkyBiome(IrisBiome target, int wx, int wz) {
        if (target.isCustom()) {
            IrisBiomeCustom custom = target.getCustomBiome(rng, getEngine(), wx, 0, wz);
            String resourceKey = getEngine().getData().customBiomeResourceKey(
                    getEngine().getDimension(),
                    custom
            );
            return platform.get().registries().biome(resourceKey);
        }

        return platform.get().registries().biome(target.getSkyBiomeKey(rng, getEngine(), wx, 0, wz));
    }

    private record FloatingBiome(NativeBiome physical, FloatingBiomeOverlay.Identity identity) {
    }

}
