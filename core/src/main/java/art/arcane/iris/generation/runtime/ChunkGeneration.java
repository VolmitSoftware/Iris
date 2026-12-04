package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.block.BlockStates;
import art.arcane.iris.generation.chunk.ColumnExtentListeningHunk;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.mantle.ObjectContinuationBundle;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

/**
 * One chunk's terrain pass through the runtime the calling thread sees, and the bookkeeping that marks the chunk
 * generated. The caller has already admitted the chunk and opened its generation session.
 */
final class ChunkGeneration {
    private static final long MAINTENANCE_REFUSAL_WARNING_MILLIS = 5000L;
    private static final int PREFETCH_SAVE_CHUNK_COUNT = 661;
    private static final int CHUNK_WIDTH_BLOCKS = 16;
    private static final AtomicLong lastMaintenanceRefusalWarning = new AtomicLong();

    private final EngineRuntimeView runtimeView;
    private final EngineGenerationStats stats;
    private final EngineDataStore engineData;
    private final EngineBackgroundTasks backgroundTasks;
    private final BlockUpdater blockUpdater;
    private final BooleanSupplier pregeneratorActive;

    ChunkGeneration(
            EngineRuntimeView runtimeView,
            EngineGenerationStats stats,
            EngineDataStore engineData,
            EngineBackgroundTasks backgroundTasks,
            BlockUpdater blockUpdater,
            BooleanSupplier pregeneratorActive
    ) {
        this.runtimeView = runtimeView;
        this.stats = stats;
        this.engineData = engineData;
        this.backgroundTasks = backgroundTasks;
        this.blockUpdater = blockUpdater;
        this.pregeneratorActive = pregeneratorActive;
    }

    void generate(int x, int z, Hunk<NativeBlockState> vblocks, Hunk<NativeBiome> vbiomes, boolean multicore, long sessionId) {
        engineData.getEngineData().getStatistics().generatedChunk();
        PrecisionStopwatch stopwatch = PrecisionStopwatch.start();
        Hunk<NativeBlockState> blocks = new ColumnExtentListeningHunk<>(vblocks, new ChunkBlockUpdateListener(blockUpdater, x, z));
        if (isDebugCrossSectionChunk(runtimeView.dimension(), x, z)) {
            paintDebugCrossSection(blocks);
        } else {
            runtimeView.mode().generate(x, z, blocks, vbiomes, multicore, sessionId);
        }
        markMantleChunkGenerated(x >> 4, z >> 4);
        int generatedChunks = stats.recordGeneratedChunk(stopwatch.getMilliseconds());
        if (generatedChunks == PREFETCH_SAVE_CHUNK_COUNT && !pregeneratorActive.getAsBoolean()) {
            backgroundTasks.scheduleTrackedTask(engineData::savePrefetchOnce);
        }
    }

    static void requireMatterContextOf(ChunkContext context, IrisComplex activeComplex, long sessionId) {
        if (context == null || context.getComplex() != activeComplex) {
            throw new IllegalStateException("Matter generation context does not belong to the active Iris runtime.");
        }
        if (context.getGenerationSessionId() != 0L && context.getGenerationSessionId() != sessionId) {
            throw new IllegalStateException("Matter generation context belongs to Iris session "
                    + context.getGenerationSessionId() + " instead of " + sessionId + ".");
        }
    }

    /** The refusal of a chunk during world maintenance, warned about at most once per warning interval. */
    static GenerationSessionException maintenanceRefusal(String worldName, int chunkX, int chunkZ) {
        long now = System.currentTimeMillis();
        long last = lastMaintenanceRefusalWarning.get();
        if (now - last >= MAINTENANCE_REFUSAL_WARNING_MILLIS && lastMaintenanceRefusalWarning.compareAndSet(last, now)) {
            IrisLogging.warn("Iris refused chunk " + chunkX + "," + chunkZ + " in " + worldName
                    + ": world maintenance forbids mantle generation, the chunk stays ungenerated");
        }
        return new GenerationSessionException("Iris refused chunk " + chunkX + "," + chunkZ + " in "
                + worldName + " during world maintenance.", true);
    }

    private static boolean isDebugCrossSectionChunk(IrisDimension dimension, int x, int z) {
        return dimension.isDebugChunkCrossSections()
                && ((x >> 4) % dimension.getDebugCrossSectionsMod() == 0
                || (z >> 4) % dimension.getDebugCrossSectionsMod() == 0);
    }

    private static void paintDebugCrossSection(Hunk<NativeBlockState> blocks) {
        NativeBlockState crossSection = BlockStates.getState("CRYING_OBSIDIAN");
        for (int i = 0; i < CHUNK_WIDTH_BLOCKS; i++) {
            for (int j = 0; j < CHUNK_WIDTH_BLOCKS; j++) {
                blocks.set(i, 0, j, crossSection);
            }
        }
    }

    private void markMantleChunkGenerated(int chunkX, int chunkZ) {
        MantleChunk<Matter> chunk = runtimeView.mantle().getMantle().useChunk(chunkX, chunkZ);
        try {
            synchronized (chunk) {
                Matter section = chunk.get(0);
                if (section != null) {
                    section.deleteSlice(ObjectContinuationBundle.class);
                }
                chunk.flag(MantleFlag.REAL, true);
            }
        } finally {
            chunk.release();
        }
    }
}
