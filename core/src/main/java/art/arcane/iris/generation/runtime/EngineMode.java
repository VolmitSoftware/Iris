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

import art.arcane.iris.generation.land.LandPainter;
import art.arcane.iris.generation.concurrent.BurstExecutor;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.mantle.ObjectContinuationPersistence;
import art.arcane.iris.generation.stage.IrisDimensionStackActuator;
import art.arcane.iris.generation.stage.IrisTransitionGeometryActuator;
import art.arcane.iris.world.history.FloatingBiomeOverlay;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.world.history.SavedTerrainChunk;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.matter.Matter;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.List;
import java.util.function.BooleanSupplier;

public interface EngineMode extends Staged {
    KList<EngineStage> getTerrainStages();

    void registerTerrainStage(EngineStage stage);

    EngineStage getTransitionStage();

    default void generateTerrain(int x, int z, Hunk<NativeBlockState> blocks, Hunk<NativeBiome> biomes,
                                 boolean multicore, ChunkContext context) {
        context.setTerrainBiomeOutput(biomes);
        if (context.isAllLand()) {
            generateLandMatter(x, z, multicore, context);
        } else {
            for (EngineStage stage : getTerrainStages()) {
                stage.generate(x, z, blocks, biomes, multicore, context);
            }
        }
        if (context.landColumns() != null) {
            LandPainter.paint(getEngine(), x >> 4, z >> 4, blocks, biomes);
        }
        getTransitionStage().generate(x, z, blocks, biomes, multicore, context);
    }

    /** Prepares what the content stages need in a chunk that Iris makes no terrain in. */
    default void generateLandMatter(int x, int z, boolean multicore, ChunkContext context) {
    }

    /**
     * Paints one natural terrain column into a 1 x height x 1 hunk, from its top down to {@code floorY}.
     */
    void paintTerrainColumn(int x, int z, int floorY, Hunk<NativeBlockState> column);

    void close();

    Engine getEngine();

    default MultiBurst burst() {
        return getEngine().burst();
    }

    default EngineStage burst(EngineStage... stages) {
        return (x, z, blocks, biomes, multicore, ctx) -> {
            IrisEngine generationEngine = getEngine() instanceof IrisEngine irisEngine ? irisEngine : null;
            IrisEngine.GenerationRuntimeBinding generationRuntime = generationEngine == null
                    ? null
                    : generationEngine.captureGenerationRuntimeBinding();
            BurstExecutor e = burst().burst(stages.length);
            e.setMulticore(multicore);
            // BurstExecutor.complete() logs-and-swallows stage failures; without re-propagation
            // a multicore run would commit a half-written chunk that the inline (production)
            // path correctly aborts.
            java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();

            for (EngineStage i : stages) {
                e.queue(() -> {
                    if (failure.get() != null) {
                        return;
                    }
                    try (IrisEngine.GenerationRuntimeScope runtimeScope = generationEngine == null
                            ? null
                            : generationEngine.openGenerationRuntimeScope(generationRuntime);
                         IrisContext.Scope stageScope = IrisContext.open(getEngine(), ctx.getGenerationSessionId(), ctx)) {
                        i.generate(x, z, blocks, biomes, multicore, ctx);
                    } catch (Throwable t) {
                        failure.compareAndSet(null, t);
                        // Rethrow so the inline (multicore=false) path still aborts out of
                        // queue() on the first failure, exactly as before.
                        if (t instanceof Error error) {
                            throw error;
                        }
                        if (t instanceof RuntimeException runtimeException) {
                            throw runtimeException;
                        }
                        throw new IllegalStateException(t);
                    }
                });
            }

            e.complete();

            Throwable t = failure.get();
            if (t != null) {
                if (t instanceof Error error) {
                    throw error;
                }
                if (t instanceof RuntimeException runtimeException) {
                    throw runtimeException;
                }
                throw new IllegalStateException("Burst stage failure during chunk generation", t);
            }
        };
    }

    /**
     * Runs {@code parallel} on the burst pool while {@code inline} runs on the calling thread, then
     * waits for all of them, running the parallel stages here if no worker has picked them up. Matter generation is the inline stage: on the calling thread its
     * mantle window fans out across the pool, and biome and terrain overlap with it instead of
     * following it. Without multicore every stage simply runs here, parallel stages first.
     */
    default EngineStage burstAround(EngineStage inline, EngineStage... parallel) {
        EngineStage fanOut = burst(parallel);
        return (x, z, blocks, biomes, multicore, ctx) -> {
            if (!multicore) {
                fanOut.generate(x, z, blocks, biomes, false, ctx);
                inline.generate(x, z, blocks, biomes, false, ctx);
                return;
            }
            if (burst().ownsCurrentThread()) {
                // A pool worker that queued the parallel stages and then waited on them could wait on work no free
                // worker is left to run, since the pool does not grow past its parallelism.
                fanOut.generate(x, z, blocks, biomes, true, ctx);
                inline.generate(x, z, blocks, biomes, true, ctx);
                return;
            }
            IrisEngine generationEngine = getEngine() instanceof IrisEngine irisEngine ? irisEngine : null;
            IrisEngine.GenerationRuntimeBinding generationRuntime = generationEngine == null
                    ? null
                    : generationEngine.captureGenerationRuntimeBinding();
            MultiBurst.Claim background = burst().claim(() -> {
                try (IrisEngine.GenerationRuntimeScope runtimeScope = generationEngine == null
                        ? null
                        : generationEngine.openGenerationRuntimeScope(generationRuntime)) {
                    fanOut.generate(x, z, blocks, biomes, true, ctx);
                }
            });
            Throwable inlineFailure = null;
            try {
                inline.generate(x, z, blocks, biomes, true, ctx);
            } catch (Throwable t) {
                inlineFailure = t;
            }
            try {
                background.join();
            } catch (java.util.concurrent.CompletionException e) {
                if (inlineFailure == null) {
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    if (cause instanceof Error error) {
                        throw error;
                    }
                    if (cause instanceof RuntimeException runtimeException) {
                        throw runtimeException;
                    }
                    throw new IllegalStateException("Burst stage failure during chunk generation", cause);
                }
                inlineFailure.addSuppressed(e);
            }
            if (inlineFailure != null) {
                if (inlineFailure instanceof Error error) {
                    throw error;
                }
                if (inlineFailure instanceof RuntimeException runtimeException) {
                    throw runtimeException;
                }
                throw new IllegalStateException("Inline stage failure during chunk generation", inlineFailure);
            }
        };
    }

    default IrisComplex getComplex() {
        return getEngine().getComplex();
    }

    default EngineMantle getMantle() {
        return getEngine().getMantle();
    }

    default void generateTerrainMatter(int x, int z, boolean multicore, ChunkContext context) {
        getMantle().generateTerrainMatter(x, z, multicore, context);
    }

    default void generateContentMatter(int x, int z, boolean multicore, ChunkContext context) {
        getMantle().generateContentMatter(x, z, multicore, context);
    }

    @BlockCoordinates
    default void generate(int x, int z, Hunk<NativeBlockState> blocks, Hunk<NativeBiome> biomes, boolean multicore, long generationSessionId) {
        generateContent(x, z, blocks, biomes, multicore, generateLand(x, z, blocks, biomes, multicore, generationSessionId, null));
    }

    /**
     * Generates a chunk up to its natural terrain. {@link #generateContent} needs the context and the same blocks.
     *
     * @param stopped null when the chunk is wanted in any case
     */
    @BlockCoordinates
    default ChunkContext generateLand(int x, int z, Hunk<NativeBlockState> blocks, Hunk<NativeBiome> biomes, boolean multicore, long generationSessionId,
                                      @Nullable BooleanSupplier stopped) {
        getComplex().prepareGenerationWater(x >> 4, z >> 4);
        boolean cacheContext = !getEngine().getPlatformHooks().shouldDisableChunkContextCache(getEngine());
        ChunkContext.PrefillPlan prefillPlan = cacheContext ? ChunkContext.PrefillPlan.NO_CAVE : ChunkContext.PrefillPlan.NONE;
        ChunkContext ctx = new ChunkContext(
                x,
                z,
                getComplex(),
                generationSessionId,
                cacheContext,
                prefillPlan,
                getEngine().getMetrics(),
                getEngine().getDimensionStackContext()
        );
        ctx.stopWhen(stopped);

        try (IrisContext.Scope chunkScope = IrisContext.open(getEngine(), generationSessionId, ctx)) {
            if (getComplex().getTerrainTransform() == null) {
                generateTerrain(x, z, blocks, biomes, multicore, ctx);
            } else {
                getComplex().getTerrainTransform().generate(x, z, blocks, biomes, multicore, ctx);
            }
            recordNaturalTerrain(x, z, blocks, biomes, ctx);
            IrisDimensionStackActuator.clearHostNaturalMetadata(getEngine(), x, z, biomes.getHeight(), ctx);
        }
        return ctx;
    }

    @BlockCoordinates
    default void generateContent(int x, int z, Hunk<NativeBlockState> blocks, Hunk<NativeBiome> biomes, boolean multicore, ChunkContext ctx) {
        EngineStage[] stages = getStages().toArray(new EngineStage[0]);
        try (IrisContext.Scope chunkScope = IrisContext.open(getEngine(), ctx.getGenerationSessionId(), ctx)) {
            ctx.beginContent();
            List<Matter> continuations = restoreObjectContinuations(x, z, blocks);
            if (!continuations.isEmpty()) {
                ctx.setCaveTerrain(null);
            }
            for (EngineStage i : stages) {
                i.generate(x, z, blocks, biomes, multicore, ctx);
            }
            for (Matter continuation : continuations) {
                ObjectContinuationPersistence.restore(getMantle().getMantle(), x >> 4, z >> 4,
                        continuation, blocks, true);
            }
        }
    }

    private List<Matter> restoreObjectContinuations(int x, int z, Hunk<NativeBlockState> blocks) {
        if (!(getEngine() instanceof IrisEngine irisEngine)) {
            return List.of();
        }
        GenerationHistoryRuntimeRouter router = irisEngine.getGenerationHistoryRuntimeRouter().orElse(null);
        if (router == null) {
            return List.of();
        }
        List<GenerationHistoryRuntimeRouter.ObjectContinuation> fragments = router.objectContinuations(
                getComplex().getTransitionGenerationPlan(), x >> 4, z >> 4);
        if (fragments.isEmpty()) {
            return List.of();
        }
        try {
            List<Matter> continuations = router.decodeObjectContinuations(fragments);
            for (Matter continuation : continuations) {
                if (continuation.getHeight() != getEngine().getHeight()) {
                    throw new IOException("Object continuation height does not match the world");
                }
                ObjectContinuationPersistence.restore(getMantle().getMantle(), x >> 4, z >> 4,
                        continuation, blocks, false);
            }
            return continuations;
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to restore object continuation at " + (x >> 4) + "," + (z >> 4), failure);
        }
    }

    private void recordNaturalTerrain(int x, int z, Hunk<NativeBlockState> blocks,
                                      Hunk<NativeBiome> biomes, ChunkContext context) {
        if (!(getEngine() instanceof IrisEngine irisEngine)) {
            return;
        }
        GenerationHistoryRuntimeRouter router = irisEngine.getGenerationHistoryRuntimeRouter().orElse(null);
        if (router == null) {
            return;
        }
        FloatingBiomeOverlay floating = context.getFloatingBiomes();
        if (floating != null) {
            floating.retainHighestSurfaces((localX, localZ) -> {
                for (int y = blocks.getHeight() - 1; y >= 0; y--) {
                    NativeBlockState state = blocks.getRaw(localX, y, localZ);
                    if (state != null && !state.isAir() && !state.isFluid()) {
                        return y;
                    }
                }
                return -1;
            });
        }
        try {
            SavedTerrainChunk terrain = IrisTransitionGeometryActuator.capture(
                    x, z, blocks, biomes, getEngine().getMinHeight(), context, true);
            router.recordNaturalTerrain(terrain);
            router.recordFloatingBiomes(x >> 4, z >> 4, floating);
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to capture natural terrain at " + (x >> 4) + "," + (z >> 4), failure);
        }
    }

    static boolean shouldDisableContextCacheForMaintenance(boolean maintenanceActive, boolean pregeneratorTargetsWorld) {
        return maintenanceActive && !pregeneratorTargetsWorld;
    }
}
