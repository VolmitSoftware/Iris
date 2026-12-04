package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.runtime.EngineRuntimeBuilder.RuntimeAssembly;
import art.arcane.iris.generation.runtime.EngineThreadState.Frame;
import art.arcane.iris.generation.runtime.IrisEngine.BiomeEnvironmentBinding;
import art.arcane.iris.generation.runtime.IrisEngine.GenerationRuntimeBinding;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.world.history.GenerationKernelRegistry;
import art.arcane.iris.world.history.TransitionGenerationPlan;

import java.util.concurrent.CompletableFuture;

/**
 * The runtime one engine shows the calling thread. A runtime being assembled on the thread comes first, then a
 * biome environment the thread opened outside any generation scope, then the live runtime of a generation scope
 * it entered, and finally the published runtime. Each part answers null while nothing is selected.
 */
final class EngineRuntimeView {
    private final EngineThreadState threads;
    private final EngineRuntimeRegistry runtimes;

    EngineRuntimeView(EngineThreadState threads, EngineRuntimeRegistry runtimes) {
        this.threads = threads;
        this.runtimes = runtimes;
    }

    Frame frame() {
        return threads.current();
    }

    GenerationRuntime selected() {
        return selected(threads.current());
    }

    GenerationRuntime selected(Frame frame) {
        GenerationRuntimeBinding scoped = frame == null ? null : frame.binding;
        if (scoped != null && runtimes.isLive(scoped.generationRuntime())) {
            return scoped.generationRuntime();
        }
        return runtimes.activeGeneration();
    }

    GenerationRuntime requireSelected(String operation) {
        GenerationRuntime current = selected();
        if (current == null) {
            throw new IllegalStateException("Cannot " + operation + " without an active Iris runtime for "
                    + runtimes.worldName() + ".");
        }
        return current;
    }

    SeedManager seedManager() {
        Frame frame = threads.current();
        RuntimeAssembly assembly = assemblyIn(frame);
        if (assembly != null) {
            return assembly.seedManager;
        }
        GenerationRuntime current = selected(frame);
        return current == null ? null : current.seedManager();
    }

    IrisComplex complex() {
        return complexIn(threads.current());
    }

    IrisComplex complexIn(Frame frame) {
        RuntimeAssembly assembly = assemblyIn(frame);
        if (assembly != null && assembly.complex != null) {
            return assembly.complex;
        }
        GenerationRuntime current = selected(frame);
        return current == null ? null : current.complex();
    }

    PackRuntime packRuntime() {
        Frame frame = threads.current();
        RuntimeAssembly assembly = assemblyIn(frame);
        if (assembly != null) {
            return assembly.packRuntime;
        }
        GenerationRuntime current = selected(frame);
        return current == null ? null : current.packRuntime();
    }

    EngineTarget target() {
        return targetIn(threads.current());
    }

    EngineTarget targetIn(Frame frame) {
        RuntimeAssembly assembly = assemblyIn(frame);
        if (assembly != null) {
            return assembly.target;
        }
        GenerationRuntime current = selected(frame);
        return current == null ? runtimes.publishedTarget() : current.target();
    }

    IrisData data() {
        Frame frame = threads.current();
        BiomeEnvironment environment = unscopedEnvironmentIn(frame);
        if (environment != null) {
            return environment.data();
        }
        RuntimeAssembly assembly = assemblyIn(frame);
        if (assembly != null) {
            return assembly.target.getData();
        }
        GenerationRuntime current = selected(frame);
        return current == null ? runtimes.publishedTarget().getData() : current.data();
    }

    IrisDimension dimension() {
        return dimensionIn(threads.current());
    }

    IrisDimension dimensionIn(Frame frame) {
        BiomeEnvironment environment = unscopedEnvironmentIn(frame);
        if (environment != null) {
            return environment.dimension();
        }
        RuntimeAssembly assembly = assemblyIn(frame);
        if (assembly != null) {
            return assembly.target.getDimension();
        }
        GenerationRuntime current = selected(frame);
        return current == null ? runtimes.publishedTarget().getDimension() : current.dimension();
    }

    EngineMantle mantle() {
        Frame frame = threads.current();
        RuntimeAssembly assembly = assemblyIn(frame);
        if (assembly != null && assembly.mantle != null) {
            return assembly.mantle;
        }
        GenerationRuntime current = selected(frame);
        return current == null ? null : current.mantle();
    }

    EngineMode mode() {
        RuntimeAssembly assembly = threads.assembly();
        if (assembly != null && assembly.mode != null) {
            return assembly.mode;
        }
        return requireSelected("access the engine mode").mode();
    }

    EngineEffects effects() {
        RuntimeAssembly assembly = threads.assembly();
        if (assembly != null && assembly.effects != null) {
            return assembly.effects;
        }
        EngineRuntime current = runtimes.active();
        return current == null ? null : current.effects();
    }

    EngineWorldManager worldManager() {
        RuntimeAssembly assembly = threads.assembly();
        if (assembly != null && assembly.worldManager != null) {
            return assembly.worldManager;
        }
        EngineRuntime current = runtimes.active();
        return current == null ? null : current.worldManager();
    }

    UpperDimensionContext upperContext() {
        Frame frame = threads.current();
        RuntimeAssembly assembly = assemblyIn(frame);
        if (assembly != null) {
            return assembly.upperContext;
        }
        GenerationRuntime current = selected(frame);
        return current == null ? null : current.upperContext();
    }

    DimensionStackContext dimensionStackContext() {
        Frame frame = threads.current();
        RuntimeAssembly assembly = assemblyIn(frame);
        if (assembly != null) {
            return assembly.dimensionStackContext;
        }
        GenerationRuntime current = selected(frame);
        return current == null ? null : current.dimensionStackContext();
    }

    CompletableFuture<Long> hash32() {
        RuntimeAssembly assembly = threads.assembly();
        if (assembly != null && assembly.hash32 != null) {
            return assembly.hash32;
        }
        return requireSelected("access the pack hash").hash32();
    }

    GenerationRuntime.BiomeMaxes biomeMaxes() {
        GenerationRuntime current = selected();
        GenerationRuntime.BiomeMaxes maxes = current == null ? null : current.biomeMaxes();
        return maxes == null ? GenerationRuntime.BiomeMaxes.NONE : maxes;
    }

    int cacheId() {
        Frame frame = threads.current();
        RuntimeAssembly assembly = assemblyIn(frame);
        if (assembly != null) {
            return assembly.cacheId;
        }
        GenerationRuntime current = selected(frame);
        return current == null ? -1 : current.cacheId();
    }

    GenerationKernelRegistry.Version kernelVersion() {
        RuntimeAssembly assembly = threads.assembly();
        if (assembly != null) {
            return assembly.kernelVersion;
        }
        return requireSelected("resolve the generation kernel version").kernelVersion();
    }

    GenerationKernelRegistry.RuntimeKernel runtimeKernel() {
        RuntimeAssembly assembly = threads.assembly();
        if (assembly != null) {
            return assembly.runtimeKernel;
        }
        return requireSelected("resolve the executable generation kernel").runtimeKernel();
    }

    TransitionGenerationPlan transitionPlan() {
        RuntimeAssembly assembly = threads.assembly();
        if (assembly != null) {
            return assembly.transitionPlan;
        }
        return requireSelected("resolve the generation transition plan").transitionPlan();
    }

    private static RuntimeAssembly assemblyIn(Frame frame) {
        return frame == null ? null : frame.assembly;
    }

    /** A biome environment only stands in for the runtime while the thread is outside every generation scope. */
    private static BiomeEnvironment unscopedEnvironmentIn(Frame frame) {
        if (frame == null || frame.binding != null) {
            return null;
        }
        BiomeEnvironmentBinding binding = frame.environment;
        return binding == null ? null : binding.environment();
    }
}
