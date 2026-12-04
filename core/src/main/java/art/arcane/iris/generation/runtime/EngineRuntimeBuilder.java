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

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.generation.runtime.GenerationRuntime.BiomeMaxes;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.world.history.TransitionGenerationPlan;
import art.arcane.iris.world.history.GenerationKernelRegistry;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomePaletteLayer;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.volmlib.util.io.IO;
import art.arcane.volmlib.util.math.M;
import art.arcane.iris.spi.CleanupFailures;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static art.arcane.iris.generation.runtime.EngineShutdownSequence.propagate;

/**
 * Assembles and publishes {@link EngineRuntime} snapshots for an {@link IrisEngine}.
 * A runtime is built into a thread-local {@link RuntimeAssembly} so partially constructed state is
 * visible only to the building thread, then frozen and published to the engine's volatile runtime
 * field as a single atomic swap. The engine itself is only handed to the generation kernel's factories,
 * which build their parts for it.
 */
final class EngineRuntimeBuilder {
    private final IrisEngine engine;
    private final EngineHost host;
    private final EngineLifecycle lifecycle;
    private final EngineRuntimeRegistry runtimes;
    private final EngineThreadState threadState;
    private final RuntimeTeardown teardown;

    EngineRuntimeBuilder(
            IrisEngine engine,
            EngineHost host,
            EngineLifecycle lifecycle,
            EngineRuntimeRegistry runtimes,
            EngineThreadState threadState,
            RuntimeTeardown teardown
    ) {
        this.engine = engine;
        this.host = host;
        this.lifecycle = lifecycle;
        this.runtimes = runtimes;
        this.threadState = threadState;
        this.teardown = teardown;
    }

    EngineRuntime buildInitialRuntime(InitialRuntime initialRuntime, PreparedHydrologyCacheIdentity cacheIdentity) {
        return buildRuntime(
                runtimes.publishedTarget(),
                initialRuntime.mantleStorageDirectory(),
                initialRuntime.kernelVersion(),
                initialRuntime.transitionPlan(),
                null,
                cacheIdentity);
    }

    EngineRuntime buildRuntime(EngineTarget runtimeTarget) {
        GenerationRuntime active = requireRuntime("hotload the engine runtime").generation();
        return buildRuntime(
                runtimeTarget,
                active.mantleStorageDirectory(),
                active.kernelVersion(),
                active.transitionPlan(),
                active.mantle(),
                host.hydrologyCacheIdentity(runtimeTarget, selectRuntimeKernel(active.kernelVersion()),
                        active.transitionPlan()));
    }

    private EngineRuntime buildRuntime(
            EngineTarget runtimeTarget,
            Path mantleStorageDirectory,
            GenerationKernelRegistry.Version kernelVersion,
            TransitionGenerationPlan transitionPlan,
            EngineMantle transferredMantle,
            PreparedHydrologyCacheIdentity cacheIdentity
    ) {
        RuntimeAssembly assembly = new RuntimeAssembly(
                engine,
                RuntimeAssembly.nextRuntimeId(),
                runtimeTarget,
                mantleStorageDirectory,
                selectRuntimeKernel(kernelVersion),
                transitionPlan);
        threadState.setAssembly(assembly);
        try (IrisContext.Scope ignored = IrisContext.open(engine, lifecycle.currentSessionId(), null)) {
            IrisLogging.debug("Setup Engine " + assembly.cacheId);
            long started = M.ms();
            if (transferredMantle == null) {
                assembly.mantle = assembly.runtimeKernel.createMantle(engine, assembly.mantleStorageDirectory);
                assembly.ownsMantle = true;
            } else {
                assembly.mantle = transferredMantle;
            }
            IrisLogging.debug("[IrisEngine timing] new IrisEngineMantle=" + (M.ms() - started) + "ms");
            started = M.ms();
            assembly.complex = assembly.runtimeKernel.createComplex(engine, assembly.transitionPlan, false);
            IrisLogging.debug("[IrisEngine timing] complex=" + (M.ms() - started) + "ms");
            started = M.ms();
            assembly.dimensionStackContext = assembly.runtimeKernel.createDimensionStackContext(engine);
            IrisLogging.debug("[IrisEngine timing] buildDimensionStackContext=" + (M.ms() - started) + "ms");
            started = M.ms();
            assembly.upperContext = assembly.runtimeKernel.createUpperContext(engine);
            IrisLogging.debug("[IrisEngine timing] buildUpperContext=" + (M.ms() - started) + "ms");
            started = M.ms();
            assembly.effects = host.createEffects();
            if (assembly.effects == null) {
                throw new IllegalStateException("Engine effects provider returned null");
            }
            IrisLogging.debug("[IrisEngine timing] EngineEffects=" + (M.ms() - started) + "ms");
            assembly.hash32 = new CompletableFuture<>();
            started = M.ms();
            assembly.mantle.hotload();
            IrisLogging.debug("[IrisEngine timing] mantle.hotload=" + (M.ms() - started) + "ms");
            started = M.ms();
            assembly.mode = assembly.runtimeKernel.createMode(engine);
            assembly.runtimeKernel.registerStaticObjects(engine, assembly.mode);
            assembly.runtimeKernel.registerDimensionStack(
                    engine,
                    assembly.mode,
                    assembly.dimensionStackContext
            );
            IrisLogging.debug("[IrisEngine timing] setupMode=" + (M.ms() - started) + "ms");
            started = M.ms();
            assembly.worldManager = host.createWorldManager();
            if (assembly.worldManager == null) {
                throw new IllegalStateException("Engine world manager provider returned null");
            }
            IrisLogging.debug("[IrisEngine timing] IrisWorldManager=" + (M.ms() - started) + "ms");
            BiomeMaxes biomeMaxes = computeBiomeMaxes(assembly.target.getDimension());
            host.enablePreparedCache(assembly, cacheIdentity);
            return assembly.freezeRuntime(biomeMaxes);
        } catch (Throwable e) {
            Throwable cleanupFailure = teardown.closeAssembly(assembly, e);
            if (cleanupFailure != e) {
                e.addSuppressed(cleanupFailure);
            }
            throw new IllegalStateException("Failed to build a complete Iris engine runtime.", e);
        } finally {
            threadState.setAssembly(null);
        }
    }

    GenerationRuntime buildDetachedGenerationRuntime(EngineTarget runtimeTarget, Path mantleStorageDirectory) {
        return buildDetachedGenerationRuntime(
                runtimeTarget,
                mantleStorageDirectory,
                GenerationKernelRegistry.standard().current(),
                null);
    }

    GenerationRuntime buildDetachedGenerationRuntime(
            EngineTarget runtimeTarget,
            Path mantleStorageDirectory,
            GenerationKernelRegistry.Version kernelVersion,
            TransitionGenerationPlan transitionPlan
    ) {
        RuntimeAssembly assembly = new RuntimeAssembly(
                engine,
                RuntimeAssembly.nextRuntimeId(),
                runtimeTarget,
                mantleStorageDirectory,
                selectRuntimeKernel(kernelVersion),
                transitionPlan);
        PreparedHydrologyCacheIdentity cacheIdentity = host.hydrologyCacheIdentity(
                runtimeTarget, assembly.runtimeKernel, transitionPlan);
        threadState.setAssembly(assembly);
        try (IrisContext.Scope ignored = IrisContext.open(engine, lifecycle.currentSessionId(), null)) {
            IrisLogging.debug("Setup Detached Generation Runtime " + assembly.cacheId);
            assembly.mantle = assembly.runtimeKernel.createMantle(engine, assembly.mantleStorageDirectory);
            assembly.ownsMantle = true;
            assembly.complex = assembly.runtimeKernel.createComplex(engine, assembly.transitionPlan, true);
            assembly.dimensionStackContext = assembly.runtimeKernel.createDimensionStackContext(engine);
            assembly.upperContext = assembly.runtimeKernel.createUpperContext(engine);
            assembly.hash32 = CompletableFuture.completedFuture(computePackHash(runtimeTarget.getData()));
            assembly.mantle.hotload();
            assembly.mode = assembly.runtimeKernel.createMode(engine);
            assembly.runtimeKernel.registerStaticObjects(engine, assembly.mode);
            assembly.runtimeKernel.registerDimensionStack(
                    engine,
                    assembly.mode,
                    assembly.dimensionStackContext
            );
            BiomeMaxes biomeMaxes = computeBiomeMaxes(assembly.target.getDimension());
            host.enablePreparedCache(assembly, cacheIdentity);
            return assembly.freezeGeneration(biomeMaxes);
        } catch (Throwable e) {
            Throwable cleanupFailure = teardown.closeAssembly(assembly, e);
            if (cleanupFailure != e) {
                e.addSuppressed(cleanupFailure);
            }
            throw new IllegalStateException("Failed to build a detached Iris generation runtime.", e);
        } finally {
            threadState.setAssembly(null);
        }
    }

    RuntimeAssembly complexAssembly(GenerationRuntime previous) {
        return new RuntimeAssembly(
                engine,
                RuntimeAssembly.nextRuntimeId(),
                previous.target(),
                previous.mantleStorageDirectory(),
                previous.runtimeKernel(),
                previous.transitionPlan());
    }

    /** The previous runtime with a freshly built complex and the contexts derived from it; nothing else is rebuilt. */
    EngineRuntime buildComplexReplacement(RuntimeAssembly assembly, EngineRuntime previous) {
        PreparedHydrologyCacheIdentity cacheIdentity = host.hydrologyCacheIdentity(
                assembly.target, assembly.runtimeKernel, assembly.transitionPlan);
        threadState.setAssembly(assembly);
        try (IrisContext.Scope ignored = IrisContext.open(engine, lifecycle.currentSessionId(), null)) {
            assembly.complex = assembly.runtimeKernel.createComplex(engine, assembly.transitionPlan, false);
            assembly.dimensionStackContext = assembly.runtimeKernel.createDimensionStackContext(engine);
            assembly.upperContext = assembly.runtimeKernel.createUpperContext(engine);
            BiomeMaxes biomeMaxes = computeBiomeMaxes(assembly.target.getDimension());
            host.enablePreparedCache(assembly, cacheIdentity);
            GenerationRuntime nextGeneration = previous.generation().withComplex(
                    assembly.cacheId,
                    assembly.complex,
                    assembly.packRuntime,
                    assembly.upperContext,
                    assembly.dimensionStackContext,
                    biomeMaxes);
            return previous.withGeneration(nextGeneration);
        } finally {
            threadState.setAssembly(null);
        }
    }

    Throwable discardAssembly(RuntimeAssembly assembly, Throwable failure) {
        return teardown.closeAssembly(assembly, failure);
    }

    boolean retainsData(IrisData data) {
        return teardown.retainsData(data);
    }

    void publishRuntime(EngineRuntime next, EngineRuntime previous) {
        Throwable retirementFailure = teardown.closeRuntime(
                previous,
                next.generation().mantle(),
                null);
        if (retirementFailure != null) {
            Throwable cleanupFailure = teardown.closeRuntime(
                    next, previous == null ? null : previous.generation().mantle(), null);
            if (cleanupFailure != null) {
                teardown.retainUnpublishedRuntime(next);
                retirementFailure = CleanupFailures.append(retirementFailure, cleanupFailure);
            }
            lifecycle.fail();
            throw new IllegalStateException("Failed to retire the previous Iris engine runtime.", retirementFailure);
        }

        runtimes.publish(next);
        lifecycle.resume();
        try {
            next.worldManager().start();
        } catch (Throwable e) {
            lifecycle.halt();
            Throwable cleanupFailure = null;
            try {
                lifecycle.sealSessions(
                        "failed world manager start",
                        EngineLifecycle.SESSION_DRAIN_TIMEOUT_MILLIS,
                        true
                );
            } catch (Throwable drainFailure) {
                cleanupFailure = drainFailure;
            }
            if (cleanupFailure == null) {
                cleanupFailure = teardown.closeRuntime(next, null);
            }
            if (cleanupFailure == null) {
                runtimes.clearActiveIf(next);
            } else {
                e.addSuppressed(cleanupFailure);
            }
            throw new IllegalStateException("Failed to start the Iris world manager.", e);
        }
        next.generation().complex().openHydrologyPlanStore();
        scheduleRuntimeTasks(next);
        IrisLogging.debug("Engine Setup Complete " + next.generation().cacheId());
    }

    void refreshStudioRuntimeServices() {
        EngineRuntime previous = requireRuntime("refresh Studio runtime services");
        EngineEffects effects = null;
        EngineWorldManager worldManager = null;
        try {
            effects = Objects.requireNonNull(host.createEffects(), "Studio engine effects");
            worldManager = Objects.requireNonNull(host.createWorldManager(), "Studio world manager");
        } catch (Throwable failure) {
            if (effects != null) {
                EngineEffects createdEffects = effects;
                CleanupFailures.run(failure, createdEffects::close);
            }
            throw propagate(failure);
        }
        EngineRuntime next = new EngineRuntime(previous.generation(), effects, worldManager);
        try {
            worldManager.start();
        } catch (Throwable failure) {
            failure = CleanupFailures.run(failure, worldManager::close);
            failure = CleanupFailures.run(failure, effects::close);
            throw new IllegalStateException("Failed to start the replacement Studio world manager.", failure);
        }
        Throwable retirementFailure = CleanupFailures.run(null, previous.worldManager()::close);
        retirementFailure = CleanupFailures.run(retirementFailure, previous.effects()::close);
        if (retirementFailure != null) {
            retirementFailure = CleanupFailures.run(retirementFailure, worldManager::close);
            retirementFailure = CleanupFailures.run(retirementFailure, effects::close);
            throw new IllegalStateException("Failed to retire Studio runtime services.", retirementFailure);
        }
        runtimes.replaceActive(next);
        lifecycle.resume();
        scheduleRuntimeTasks(next);
    }

    private void scheduleRuntimeTasks(EngineRuntime engineRuntime) {
        schedulePackHash(engineRuntime.generation());
        try {
            if (!lifecycle.scheduleTrackedTask(host::refreshDatapackWorkspace)) {
                throw new IllegalStateException("Iris background task admission closed before datapack workspace refresh.");
            }
        } catch (Exception e) {
            IrisLogging.reportError(e);
        }
    }

    private void schedulePackHash(GenerationRuntime generationRuntime) {
        try {
            if (!lifecycle.scheduleTrackedTask(() -> {
                try {
                    generationRuntime.hash32().complete(computePackHash(generationRuntime.data()));
                } catch (Throwable e) {
                    generationRuntime.hash32().completeExceptionally(e);
                    throw propagate(e);
                }
            })) {
                throw new IllegalStateException("Iris background task admission closed before pack hashing.");
            }
        } catch (Throwable e) {
            generationRuntime.hash32().completeExceptionally(e);
            IrisLogging.reportError(e);
        }
    }

    private long computePackHash(IrisData data) {
        File[] roots = data.getLoaders()
                .values()
                .stream()
                .map(ResourceLoader::getFolderName)
                .map(name -> new File(data.getDataFolder(), name))
                .filter(File::exists)
                .filter(File::isDirectory)
                .toArray(File[]::new);
        return IO.hashRecursiveMeta(roots);
    }

    BiomeMaxes computeBiomeMaxes(IrisDimension dimension) {
        double objectDensity = 0D;
        double layerDensity = 0D;
        double decoratorDensity = 0D;
        for (IrisBiome i : dimension.getReachableBiomes(engine)) {
            double density = 0;

            for (IrisObjectPlacement j : i.getObjects()) {
                density += j.getDensity() * j.getChance();
            }

            objectDensity = Math.max(objectDensity, density);
            density = 0;

            for (IrisDecorator j : i.getDecorators()) {
                density += Math.max(j.getStackMax(), 1) * j.getChance();
            }

            decoratorDensity = Math.max(decoratorDensity, density);
            density = 0;

            for (IrisBiomePaletteLayer j : i.getLayers()) {
                density++;
            }

            layerDensity = Math.max(layerDensity, density);
        }
        return new BiomeMaxes(objectDensity, layerDensity, decoratorDensity);
    }

    void restoreRuntimeAfterFailedTransition(EngineRuntime previous) {
        runtimes.replaceActive(previous);
        lifecycle.recoverFromFailedTransition();
    }

    EngineRuntime requireRuntime(String operation) {
        return runtimes.requireActive(operation);
    }

    static GenerationKernelRegistry.RuntimeKernel selectRuntimeKernel(
            GenerationKernelRegistry.Version version
    ) {
        try {
            return GenerationKernelRegistry.standard().select(version);
        } catch (IOException failure) {
            throw new IllegalArgumentException("Unsupported executable Iris generation kernel "
                    + version + ".", failure);
        }
    }

    record InitialRuntime(
            Path mantleStorageDirectory,
            GenerationKernelRegistry.Version kernelVersion,
            TransitionGenerationPlan transitionPlan
    ) {
    }

    static final class RuntimeAssembly {
        private static final AtomicInteger RUNTIME_IDS = new AtomicInteger();

        final int cacheId;
        final EngineTarget target;
        final Path mantleStorageDirectory;
        final GenerationKernelRegistry.Version kernelVersion;
        final GenerationKernelRegistry.RuntimeKernel runtimeKernel;
        final SeedManager seedManager;
        final TransitionGenerationPlan transitionPlan;
        final PackRuntime packRuntime;

        static int nextRuntimeId() {
            return RUNTIME_IDS.incrementAndGet();
        }
        IrisComplex complex;
        UpperDimensionContext upperContext;
        DimensionStackContext dimensionStackContext;
        EngineEffects effects;
        EngineMode mode;
        EngineMantle mantle;
        EngineWorldManager worldManager;
        CompletableFuture<Long> hash32;
        boolean ownsMantle;

        RuntimeAssembly(Engine engine, int cacheId, EngineTarget target) {
            this(
                    engine,
                    cacheId,
                    target,
                    null,
                    selectRuntimeKernel(GenerationKernelRegistry.standard().current()),
                    null);
        }

        RuntimeAssembly(Engine engine, int cacheId, EngineTarget target, Path mantleStorageDirectory) {
            this(
                    engine,
                    cacheId,
                    target,
                    mantleStorageDirectory,
                    selectRuntimeKernel(GenerationKernelRegistry.standard().current()),
                    null);
        }

        RuntimeAssembly(
                Engine engine,
                int cacheId,
                EngineTarget target,
                Path mantleStorageDirectory,
                GenerationKernelRegistry.RuntimeKernel runtimeKernel,
                TransitionGenerationPlan transitionPlan
        ) {
            this.cacheId = cacheId;
            this.target = target;
            this.mantleStorageDirectory = mantleStorageDirectory == null
                    ? null
                    : IrisEngineMantle.normalizeStorageDirectory(mantleStorageDirectory);
            this.runtimeKernel = Objects.requireNonNull(runtimeKernel, "executable generation kernel");
            this.seedManager = this.runtimeKernel.createSeedManager(target.getWorld().getRawWorldSeed());
            this.kernelVersion = this.runtimeKernel.version();
            this.transitionPlan = transitionPlan;
            this.packRuntime = PackRuntime.forEngine(engine, target.getData());
        }

        GenerationRuntime freezeGeneration(BiomeMaxes biomeMaxes) {
            if (complex == null || mode == null || mantle == null || mantleStorageDirectory == null || hash32 == null) {
                throw new IllegalStateException("Cannot publish an incomplete Iris generation runtime.");
            }
            return new GenerationRuntime(
                    cacheId,
                    target,
                    target.getData(),
                    target.getDimension(),
                    kernelVersion,
                    runtimeKernel,
                    seedManager,
                    transitionPlan,
                    complex,
                    packRuntime,
                    upperContext,
                    dimensionStackContext,
                    mode,
                    mantle,
                    mantleStorageDirectory,
                    hash32,
                    biomeMaxes);
        }

        EngineRuntime freezeRuntime(BiomeMaxes biomeMaxes) {
            if (effects == null || worldManager == null) {
                throw new IllegalStateException("Cannot publish an incomplete Iris engine runtime.");
            }
            return new EngineRuntime(freezeGeneration(biomeMaxes), effects, worldManager);
        }

    }
}
