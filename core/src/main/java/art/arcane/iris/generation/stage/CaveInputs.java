package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.runtime.DimensionStackContext;
import art.arcane.iris.generation.runtime.DimensionStackLayout;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.SubterrainChunkCells;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.stream.ProceduralStream;

/**
 * What a cave pass reads from its engine for one chunk: the complex, dimension and pack runtime, the chunk's subterrain
 * cells, and the cave biome at a block, sampled from captured columns when the pass runs under the chunk's own route.
 */
final class CaveInputs {
    final Engine engine;
    final IrisComplex complex;
    final IrisDimension dimension;
    private final IrisData data;
    final PackRuntime runtime;
    final int height;
    private final IrisDimensionCarvingResolver.State state = new IrisDimensionCarvingResolver.State();
    private final IrisDimensionCarvingResolver.Snapshot snapshot;
    final SubterrainChunkCells cells;
    private final boolean subterrainFirst;
    private final int minimumY;
    private final DimensionStackContext stack;
    private final ProceduralStream<IrisBiome> surfaceBiomes;
    private final ProceduralStream<IrisBiome> caveBiomes;
    private final ProceduralStream<Double> heights;
    private final CaveColumn[] columns;
    private final boolean chunkLimited;
    final int chunkX;
    final int chunkZ;

    CaveInputs(Engine engine) {
        this(engine, false, 0, 0);
    }

    static CaveInputs forTerrainChunk(Engine engine, int chunkX, int chunkZ) {
        return new CaveInputs(engine, false, chunkX, chunkZ);
    }

    /**
     * Inputs for the content stage of one chunk. A coordinate inside that chunk resolves under the chunk's
     * own generation route, exactly the binding the natural terrain stage samples with, so it takes the
     * captured column path; any other coordinate keeps the per-coordinate history dispatch.
     */
    static CaveInputs forContentChunk(Engine engine, int chunkX, int chunkZ) {
        return new CaveInputs(engine, true, chunkX, chunkZ);
    }

    private CaveInputs(Engine engine, boolean contentChunk, int chunkX, int chunkZ) {
        this.engine = engine;
        complex = engine.getComplex();
        dimension = engine.getDimension();
        data = engine.getData();
        runtime = PackRuntime.of(engine, data);
        height = engine.getHeight();
        cells = SubterrainChunkCells.of(engine, chunkX, chunkZ);
        IrisContext context = IrisContext.get();
        IrisEngine irisEngine = engine instanceof IrisEngine candidate ? candidate : null;
        boolean bound = irisEngine != null && irisEngine.hasGenerationRuntimeScope();
        boolean worker = irisEngine != null && !engine.getPlatformHooks().isMainThread();
        boolean generating = bound && worker
                && context != null && context.getChunkContext() != null
                && context.getChunkContext().getComplex() == complex;
        boolean natural = generating && context.getChunkContext().isNaturalTerrain();
        boolean unrouted = !bound && worker && !irisEngine.hasGenerationHistoryRouting();
        boolean scoped = natural || generating && contentChunk || unrouted;
        this.subterrainFirst = unrouted;
        this.chunkLimited = !natural && !unrouted;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        snapshot = scoped ? IrisDimensionCarvingResolver.snapshot(engine) : null;
        minimumY = scoped ? engine.getWorld().minHeight() : 0;
        stack = scoped ? engine.getDimensionStackContext() : null;
        surfaceBiomes = scoped ? complex.getTrueBiomeStream() : null;
        caveBiomes = scoped ? complex.getCaveBiomeStream() : null;
        heights = scoped ? complex.getHeightStream() : null;
        columns = scoped ? new CaveColumn[1024] : null;
    }

    boolean captures(int x, int z) {
        return snapshot != null && (!chunkLimited || (x >> 4) == chunkX && (z >> 4) == chunkZ);
    }

    IrisBiome resolve(int x, int y, int z) {
        if (!captures(x, z)) {
            return engine.getCaveBiome(x, y, z, state);
        }
        if (subterrainFirst) {
            IrisBiome feature = cells.biome(x, y, z);
            if (feature != null) {
                return feature;
            }
        }
        IrisBiome configured = snapshot.resolveBiome(x, y + minimumY, z);
        if (configured != null) {
            return configured;
        }
        CaveColumn column = column(x, z);
        int depth = column.surfaceY - y;
        return column.cave == null || depth <= 0 || depth < column.minimumDepth
                ? column.surface : column.cave;
    }

    private CaveColumn column(int x, int z) {
        long key = ((long) x << 32) | (z & 0xffffffffL);
        int index = (x * 31 + z) & (columns.length - 1);
        CaveColumn column = columns[index];
        if (column != null && column.key == key) {
            return column;
        }
        IrisBiome surface = surfaceBiomes.get(x, z);
        IrisBiome cave = caveBiomes.get(x, z);
        int surfaceY = heights.get(x, z).intValue();
        if (cave == null || cave.getLoadKey() == null) {
            cave = surface;
            if (stack != null) {
                DimensionStackLayout.Layer layer = stack.getLayout(x, z).surfaceLayer();
                if (layer != null && layer.biome() != null) {
                    cave = layer.biome();
                }
            }
        }
        column = new CaveColumn(key, surface, cave, surfaceY,
                cave == null ? 0 : Math.max(0, cave.getCaveMinDepthBelowSurface()));
        columns[index] = column;
        return column;
    }

    private record CaveColumn(long key, IrisBiome surface, IrisBiome cave, int surfaceY, int minimumDepth) {
    }
}
