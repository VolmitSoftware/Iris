package art.arcane.iris.probe.cave;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.mantle.CaveShapeCells;
import art.arcane.iris.generation.mantle.MantleSliceRetention;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationSessionLease;
import art.arcane.iris.generation.runtime.SubterrainChunkCells;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.probe.RealPackProbeSupport;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/** Generates chunks and records the blocks, the biome and the carver of every cell. */
public final class CaveGenerator {
    /** Cells a noise profile, a pool or a grotto carved, rather than a named shape or an authored room. */
    public static final String NOISE = "noise";
    public static final String ROOM = "room ";

    private final Engine engine;
    private final CaveShapeCells shapes;
    private final Predicate<IrisCave> traced;
    private final CaveBlocks blocks = new CaveBlocks();
    private final CaveKeys biomes = new CaveKeys();
    private final CaveKeys sources = new CaveKeys();

    /** @param traced the shapes to tell apart from noise; each costs another carving pass in every chunk it reaches */
    public CaveGenerator(Engine engine, CaveShapeCells shapes, Predicate<IrisCave> traced) {
        this.engine = engine;
        this.shapes = shapes;
        this.traced = traced;
        MantleSliceRetention.retain(MatterCavern.class.getCanonicalName());
    }

    public CaveBlocks blocks() {
        return blocks;
    }

    public CaveKeys biomes() {
        return biomes;
    }

    public CaveKeys sources() {
        return sources;
    }

    /** Plans the rivers and lakes of every site at once. Generation alone would plan them a few at a time. */
    public void planWater(List<CaveSite> sites, int radius, CaveWorkers workers) throws Exception {
        HydrologyRuntime hydrology = engine.getComplex().getHydrologyRuntime();
        if (hydrology == null || !hydrology.enabled()) {
            return;
        }
        MultiBurst.hydrology.raiseParallelism(workers.threads());
        // Unbounded, every plan prefetches the 24 around it for a player who never comes.
        sites.stream().map(CaveSite::window).distinct().forEach((WindowKey window) ->
                hydrology.openPregeneration().bound(window.wx(), window.wz(), window.wx(), window.wz()));
        workers.each(engine, sites.size() * 4, (int index) -> {
            CaveSite site = sites.get(index / 4);
            hydrology.raster(site.chunkX() + ((index & 1) == 0 ? -radius : radius), site.chunkZ() + ((index & 2) == 0 ? -radius : radius));
        });
    }

    /** Generates the square around a site on the workers. The volume completes once its last chunk is in. */
    public CompletableFuture<CaveVolume> generate(CaveSite site, int radius, CaveWorkers workers) {
        CaveVolume volume = new CaveVolume(site.chunkX(), site.chunkZ(), radius, engine.getTarget().getHeight(), engine.getMinHeight());
        List<CompletableFuture<Void>> chunks = new ArrayList<>();
        for (int chunkZ = site.chunkZ() - radius; chunkZ <= site.chunkZ() + radius; chunkZ++) {
            for (int chunkX = site.chunkX() - radius; chunkX <= site.chunkX() + radius; chunkX++) {
                int x = chunkX;
                int z = chunkZ;
                chunks.add(CompletableFuture.runAsync(() -> volume.put(chunk(x, z)), workers.executor()));
            }
        }
        return CompletableFuture.allOf(chunks.toArray(CompletableFuture[]::new)).thenApply((Void ignored) -> volume);
    }

    private CaveVolume.Chunk chunk(int chunkX, int chunkZ) {
        RealPackProbeSupport.GeneratedChunk generated = RealPackProbeSupport.generateChunk(engine, chunkX, chunkZ);
        int height = generated.height();
        CaveVolume.Chunk chunk = new CaveVolume.Chunk(chunkX, chunkZ, new int[height << 8], new short[height << 8], new short[height << 8],
                new int[256]);
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    NativeBlockState state = generated.blocks().get(x, y, z);
                    chunk.blocks()[(y << 8) | (z << 4) | x] = blocks.of(state).id();
                }
            }
        }
        try (GenerationSessionLease lease = engine.acquireGenerationLease("cave_census");
             IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
            fillSources(chunk, height, lease.sessionId());
            fillBiomes(chunk, height);
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to read chunk " + chunkX + "," + chunkZ, failure);
        }
        return chunk;
    }

    private void fillSources(CaveVolume.Chunk chunk, int height, long session) {
        int chunkX = chunk.chunkX();
        int chunkZ = chunk.chunkZ();
        short noise = (short) sources.id(NOISE);
        BitSet carved = new BitSet(height << 8);
        MantleChunk<Matter> mantle = engine.getMantle().getMantle().useChunk(chunkX, chunkZ);
        try {
            mantle.iterate(MatterCavern.class, (Integer x, Integer y, Integer z, MatterCavern cavern) -> {
                if (cavern != null && cavern.isCavern()) {
                    carved.set((y << 8) | ((z & 15) << 4) | (x & 15));
                }
            });
        } finally {
            mantle.release();
        }
        for (int index = carved.nextSetBit(0); index >= 0; index = carved.nextSetBit(index + 1)) {
            chunk.sources()[index] = noise;
        }
        for (IrisCave cave : shapes.reaching(chunkX, chunkZ)) {
            if (!traced.test(cave)) {
                continue;
            }
            short source = (short) sources.id(cave.getLoadKey());
            BitSet cells = shapes.carvedBy(cave, session, chunkX, chunkZ);
            for (int cell = cells.nextSetBit(0); cell >= 0; cell = cells.nextSetBit(cell + 1)) {
                int index = (cell & ~255) | ((cell & 15) << 4) | ((cell >> 4) & 15);
                if (chunk.sources()[index] != 0) {
                    chunk.sources()[index] = source;
                }
            }
        }
        if (engine.subterrainAbsentInChunk(chunkX, chunkZ)) {
            return;
        }
        SubterrainChunkCells rooms = SubterrainChunkCells.of(engine, chunkX, chunkZ);
        for (int index = carved.nextSetBit(0); index >= 0; index = carved.nextSetBit(index + 1)) {
            SubterrainCell cell = rooms.cell((chunkX << 4) + (index & 15), index >> 8, (chunkZ << 4) + ((index >> 4) & 15));
            if (cell.occupied()) {
                String id = cell.room().featureId();
                chunk.sources()[index] = (short) sources.id(ROOM + id.substring(0, id.lastIndexOf(':')));
            }
        }
    }

    private void fillBiomes(CaveVolume.Chunk chunk, int height) {
        IrisBiome[] column = new IrisBiome[height];
        IrisRegion[] regions = new IrisRegion[height];
        SubterrainChunkCells rooms = SubterrainChunkCells.of(engine, chunk.chunkX(), chunk.chunkZ());
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int blockX = (chunk.chunkX() << 4) + x;
                int blockZ = (chunk.chunkZ() << 4) + z;
                chunk.surface()[(z << 4) | x] = engine.getHeight(blockX, blockZ);
                engine.getBiomeOrMantleColumn(blockX, blockZ, 1, rooms, column, regions);
                IrisBiome previous = null;
                short id = 0;
                for (int y = 0; y < height; y++) {
                    if (column[y] != previous) {
                        previous = column[y];
                        id = previous == null ? 0 : (short) biomes.id(previous.getLoadKey());
                    }
                    chunk.biomes()[(y << 8) | (z << 4) | x] = id;
                }
            }
        }
    }
}
