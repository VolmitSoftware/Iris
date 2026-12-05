package art.arcane.iris.generation.runtime;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.runtime.EngineRuntimeBuilder.RuntimeAssembly;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.platform.protocol.IrisProtocolServer;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.nativegen.NativeStructureOwnershipStore;
import art.arcane.iris.structure.nativegen.NativeStructureVolumeIndex;
import art.arcane.iris.structure.placement.IrisStructureLocator;
import art.arcane.iris.structure.placement.StructurePlacementScope;
import art.arcane.iris.structure.placement.StructureReachability;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.generation.kernel.GenerationKernelRegistry;
import art.arcane.iris.world.history.IrisBoundarySignatureSampler;

import java.io.IOException;
import art.arcane.iris.generation.transition.EpochTransition;
import art.arcane.iris.generation.cache.PreservationRegistry;

/**
 * One engine's touch points outside itself: the platform hooks and services of its environment and the
 * process-wide registries keyed by the engine. Every call is bound to that engine, so the runtime builder,
 * hotloaders and shutdown sequence reach the host without holding the engine.
 */
final class EngineHost {
    private final IrisEngine engine;
    private final EngineEnvironment environment;
    private final EnginePlatformHooks hooks;
    private final boolean studio;

    EngineHost(IrisEngine engine, EngineEnvironment environment, EnginePlatformHooks hooks, boolean studio) {
        this.engine = engine;
        this.environment = environment;
        this.hooks = hooks;
        this.studio = studio;
    }

    IrisSettings currentSettings() {
        return environment.currentSettings();
    }

    EngineEffects createEffects() {
        return environment.services().effectsProvider().create(engine);
    }

    EngineWorldManager createWorldManager() {
        return environment.services().worldManagerProvider().create(engine);
    }

    PreparedHydrologyCacheIdentity hydrologyCacheIdentity(
            EngineTarget target,
            GenerationKernelRegistry.RuntimeKernel kernel,
            EpochTransition transitionPlan
    ) {
        return PreparedHydrologyCacheIdentity.capture(target, environment.platform(), kernel, transitionPlan, studio);
    }

    void enablePreparedCache(RuntimeAssembly assembly, PreparedHydrologyCacheIdentity identity) {
        if (identity != null) {
            identity.enableIfUnchanged(assembly.target, environment.platform(), assembly.runtimeKernel,
                    assembly.transitionPlan, assembly.complex, studio);
        }
    }

    void register(IrisData data) {
        data.registerEngine(engine);
    }

    void unregister(IrisData data) {
        data.unregisterEngine(engine);
    }

    /** Closes the data loader once no engine is registered with it any more. */
    void release(IrisData data) {
        data.unregisterEngine(engine);
        if (data.getEngines().isEmpty()) {
            data.close();
            data.clearLists();
        }
    }

    void unregisterTicking() {
        EngineTickRegistry.unregisterTicking(engine);
    }

    void shutdownPregenerator() {
        hooks.shutdownPregenerator(engine);
    }

    void prepareRuntimeHotload() {
        hooks.prepareRuntimeHotload(engine);
    }

    void validateDimensionHotload(IrisDimension replacement) {
        hooks.validateDimensionHotload(engine, replacement);
    }

    void fireHotloadEvent() {
        hooks.fireHotloadEvent(engine);
    }

    void refreshWorkspace() {
        hooks.refreshWorkspace(engine);
        hooks.reloadDatapacks(engine);
    }

    void refreshDatapackWorkspace() {
        hooks.refreshDatapackWorkspace(engine);
    }

    void applyWorldBoundary() {
        hooks.applyWorldBoundary(engine);
    }

    StudioGenerationUpdate prepareStudioUpdate(GenerationHistory history) throws IOException {
        return StudioGenerationUpdate.prepare(engine, history);
    }

    void checkpointBoundarySignatures() throws IOException {
        IrisBoundarySignatureSampler.checkpoint(engine);
    }

    void invalidateStructureSearch() {
        IrisStructureLocator.invalidate(engine);
        StructureReachability.invalidate(engine);
    }

    void closeStructureOwnership() {
        NativeStructureOwnershipStore.close(engine);
    }

    /** Engine-keyed structure registries hold only live engines, so a closed engine removes itself from each one. */
    void releaseStructureRegistries() {
        NativeStructureOwnershipStore.release(engine);
        IrisStructureLocator.invalidate(engine);
        StructurePlacementScope.invalidate(engine);
        StructureReachability.invalidate(engine);
        NativeStructureVolumeIndex.uninstall(engine);
    }

    void releasePreservation() {
        PreservationRegistry registry = environment.services().preservationOrNull();
        if (registry != null) {
            registry.dereference();
        }
    }

    /**
     * Never throws. It is called from the hotload failure handler, where a frame-cap
     * {@code IllegalStateException} out of the codec (a long pack key or exception message overruns
     * MAX_FRAME_BYTES) would otherwise propagate in place of the real hotload error and lose it.
     */
    void broadcastStudioHotload(boolean failed, String message) {
        try {
            IrisProtocolServer protocolServer = environment.services().protocolServerOrNull();
            if (protocolServer == null) {
                return;
            }
            String packKey = engine.getPackSource().getFileName().toString();
            protocolServer.broadcastStudioHotload(packKey, 0, failed, message);
        } catch (Exception broadcastFailure) {
            IrisLogging.error("Iris studio hotload broadcast failed: " + broadcastFailure.getClass().getSimpleName()
                    + ": " + broadcastFailure.getMessage());
        }
    }
}
