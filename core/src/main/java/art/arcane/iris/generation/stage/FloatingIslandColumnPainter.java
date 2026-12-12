package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.biome.FloatingBottomPaletteMode;
import art.arcane.iris.generation.biome.FloatingIslandSample;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomePaletteLayer;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisSlopeClip;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.util.IdentityHashMap;

/**
 * Chooses the blocks of one floating island column: the palette layers of every solid cell and the
 * island's local fluid. The terrain stage writes them into the chunk, and object placement reads
 * them as the ground an island object stands on.
 */
public final class FloatingIslandColumnPainter {
    private final Engine engine;
    private final RNG rng;

    public FloatingIslandColumnPainter(Engine engine) {
        this.engine = engine;
        this.rng = new RNG(engine.getSeedManager().getTerrain() ^ 0x7EB0A73F1DCE514DL);
    }

    /** Hands every block the island places in this column to {@code sink}; cells it leaves alone are not reported. */
    public void paint(IrisBiome parent, FloatingIslandSample sample, int wx, int wz, int chunkHeight,
                      PackRuntime runtime, ColumnSink sink) {
        IrisDimension dimension = engine.getDimension();
        IrisComplex complex = engine.getComplex();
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
            if (y < 0 || y >= chunkHeight || y <= waterTop || featureOwns(engine, wx, y, wz)) {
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
                sink.set(y, block);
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
                if (y < 0 || y >= chunkHeight || y <= waterTop || featureOwns(engine, wx, y, wz)) {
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
                    sink.set(y, fluid);
                }
            }
        }
    }

    static int hydrologyWaterTop(ProceduralStream<WaterRole> roles, ProceduralStream<Double> heads, int x, int z) {
        return roles.get(x, z).wet() ? (int) Math.round(heads.getDouble(x, z)) : Integer.MIN_VALUE;
    }

    static boolean featureOwns(Engine engine, int x, int y, int z) {
        SubterrainCell cell = engine.getSubterrainCell(x, y, z);
        return cell != null && cell.owned();
    }

    static RNG paletteRng(RNG worldRng, IrisFloatingChildBiomes entry) {
        int entrySeed = entry == null || entry.getBiome() == null ? 0 : entry.getBiome().hashCode();
        return worldRng.nextParallelRNG(0x7A4E ^ entrySeed);
    }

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
                } catch (Throwable e) {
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

    @FunctionalInterface
    public interface ColumnSink {
        void set(int y, NativeBlockState block);
    }

    private record PaletteContext(KList<NativeBlockState> topBlocks, KList<NativeBlockState> bottomBlocks,
                                  NativeBlockState fallbackSolid, int surfaceY, boolean physicalDepth) {
    }
}
