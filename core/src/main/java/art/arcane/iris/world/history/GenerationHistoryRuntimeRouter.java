package art.arcane.iris.world.history;

import art.arcane.iris.generation.stage.IrisTransitionGeometryActuator;
import art.arcane.iris.generation.runtime.NaturalTerrainSample;
import art.arcane.iris.generation.runtime.ThreadSlots;
import art.arcane.iris.spi.FailurePropagation;
import art.arcane.volmlib.nativelib.terrain.NativeGenerationRoute;
import art.arcane.volmlib.nativelib.terrain.NativeBlockPositionPredicate;

import art.arcane.volmlib.nativelib.terrain.NativeGenerationScope;

import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.GenerationClosedException;
import art.arcane.iris.generation.runtime.GenerationTransitionGate;
import art.arcane.iris.generation.mantle.ObjectContinuationBundle;
import art.arcane.iris.world.storage.matter.IrisMatterContext;
import art.arcane.iris.spi.CleanupFailures;
import art.arcane.volmlib.util.mantle.MantleRegionFiles;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.runtime.TectonicPlate;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterSlice;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import art.arcane.iris.generation.transition.EpochTransition;
import art.arcane.iris.generation.context.FloatingBiomeOverlay;
import art.arcane.iris.generation.locator.ChunkGenerationSemantics;
import art.arcane.iris.generation.runtime.GenerationHistoryRoute;
import art.arcane.iris.generation.subterrain.SubterrainCell;

public final class GenerationHistoryRuntimeRouter implements GenerationHistoryRoute, AutoCloseable {
    public static final int DEFAULT_TRANSITION_WIDTH_BLOCKS = 256;

    private final IrisEngine engine;
    private final GenerationHistory history;
    private final SavedBiomeRuntime biomes;
    private final HistoricalObjectContinuations objectContinuations;
    private final GenerationBoundarySignatureSampler signatureSampler;
    private final RouterActivity activity;
    private final ActivationRuntimeCache runtimes;
    private final ThreadSlots<RuntimeRoute> scopedRoute;

    private GenerationHistoryRuntimeRouter(
            IrisEngine engine,
            GenerationHistory history,
            GenerationBoundarySignatureSampler signatureSampler,
            ActivationRuntimeFactory runtimeFactory
    ) throws IOException {
        this.engine = Objects.requireNonNull(engine, "Iris engine");
        this.history = Objects.requireNonNull(history, "generation history");
        this.signatureSampler = Objects.requireNonNull(signatureSampler, "boundary signature sampler");
        Objects.requireNonNull(runtimeFactory, "activation runtime factory");
        this.activity = new RouterActivity();
        this.runtimes = new ActivationRuntimeCache(activity, engine, history, runtimeFactory);
        this.scopedRoute = ThreadSlots.bindings();
        this.biomes = new SavedBiomeRuntime(engine, history);
        this.objectContinuations = new HistoricalObjectContinuations(history, this::readObjectContinuationRegion);

        GenerationActivation active = history.activeActivation();
        GenerationEpoch epoch = requireEpoch(active);
        IrisEngine.GenerationRuntimeBinding base = engine.getActiveGenerationRuntimeBinding();
        runtimeFactory.validateBase(engine, history, active, epoch, base);
        if (history.usesCurrentGenerator()) {
            GenerationRuntimeContract.require(history, active, epoch, base);
        }
        runtimes.installDefault(active.activationId(), base);
        try {
            engine.attachGenerationHistoryRuntimeRouter(this);
        } catch (Throwable failure) {
            activity.abandon(runtimes::clearLocked);
            throw HistoryFailures.propagate(failure, "Unable to attach the generation-history runtime router.");
        }
    }

    public SavedBiomeRuntime biomes() {
        return biomes;
    }

    public List<ObjectContinuation> objectContinuations(EpochTransition plan, int chunkX, int chunkZ) {
        return objectContinuations.at(TransitionGenerationPlan.backing(plan), chunkX, chunkZ);
    }

    public List<Matter> decodeObjectContinuations(List<ObjectContinuation> continuations) throws IOException {
        ArrayList<Matter> decoded = new ArrayList<>(continuations.size());
        activity.enterOperation();
        try {
            int index = 0;
            while (index < continuations.size()) {
                long activationId = continuations.get(index).activationId();
                GenerationActivation activation = history.manifest().activation(activationId)
                        .orElseThrow(() -> new IOException("Missing object continuation activation " + activationId));
                ActivationRuntimeCache.SavedMantleAccess access = runtimes.acquireSavedMantle(activation, requireEpoch(activation));
                try (IrisMatterContext.Scope scope = IrisMatterContext.open(access.data())) {
                    do {
                        decoded.add(continuations.get(index++).fragment().decode());
                    } while (index < continuations.size() && continuations.get(index).activationId() == activationId);
                } finally {
                    access.release().run();
                }
            }
            return List.copyOf(decoded);
        } finally {
            activity.leaveOperation();
        }
    }

    @Override
    public List<Matter> decodedObjectContinuations(EpochTransition plan, int chunkX, int chunkZ) throws IOException {
        List<ObjectContinuation> fragments = objectContinuations(plan, chunkX, chunkZ);
        return fragments.isEmpty() ? List.of() : decodeObjectContinuations(fragments);
    }

    @Override
    public Optional<SubterrainCell> savedSubterrainCell(int blockX, int worldY, int blockZ) {
        return biomes.subterrainCell(blockX, worldY, blockZ);
    }

    public record ObjectContinuation(long activationId, ObjectContinuationBundle.Fragment fragment) {
    }

    @Override
    public boolean allowsObjectFootprint(EpochTransition plan, ObjectContinuationBundle.Bounds bounds) {
        return objectContinuations.allowsFootprint(TransitionGenerationPlan.backing(plan), bounds.minimumX(), bounds.minimumZ(), bounds.maximumX(), bounds.maximumZ());
    }

    public static GenerationHistoryRuntimeRouter attach(
            IrisEngine engine,
            GenerationHistory history,
            GenerationBoundarySignatureSampler signatureSampler
    ) throws IOException {
        return attach(engine, history, signatureSampler, new DefaultActivationRuntimeFactory());
    }

    public static GenerationHistoryRuntimeRouter attachAndPromotePending(
            IrisEngine engine,
            GenerationHistory history,
            GenerationBoundarySignatureSampler signatureSampler
    ) throws IOException {
        return attachAndPromotePending(
                engine,
                history,
                signatureSampler,
                DEFAULT_TRANSITION_WIDTH_BLOCKS
        );
    }

    public static GenerationHistoryRuntimeRouter attachPrepared(
            IrisEngine engine,
            GenerationHistory.StartupPreparation preparation,
            GenerationBoundarySignatureSampler signatureSampler
    ) throws IOException {
        return attachPrepared(engine, preparation, signatureSampler, new DefaultActivationRuntimeFactory());
    }

    static GenerationHistoryRuntimeRouter attachPrepared(
            IrisEngine engine,
            GenerationHistory.StartupPreparation preparation,
            GenerationBoundarySignatureSampler signatureSampler,
            ActivationRuntimeFactory runtimeFactory
    ) throws IOException {
        GenerationHistory history = Objects.requireNonNull(preparation, "startup preparation").history();
        synchronized (history) {
            preparation.consume();
            return attach(engine, history, signatureSampler, runtimeFactory);
        }
    }

    public static GenerationHistoryRuntimeRouter attachAndPromotePending(
            IrisEngine engine,
            GenerationHistory history,
            GenerationBoundarySignatureSampler signatureSampler,
            int transitionWidthBlocks
    ) throws IOException {
        return attachAndPromotePending(
                engine,
                history,
                signatureSampler,
                transitionWidthBlocks,
                new DefaultActivationRuntimeFactory()
        );
    }

    static GenerationHistoryRuntimeRouter attachAndPromotePending(
            IrisEngine engine,
            GenerationHistory history,
            GenerationBoundarySignatureSampler signatureSampler,
            int transitionWidthBlocks,
            ActivationRuntimeFactory runtimeFactory
    ) throws IOException {
        GenerationHistoryRuntimeRouter router = attach(
                engine,
                history,
                signatureSampler,
                runtimeFactory
        );
        try {
            router.promotePendingAndReconcileCurrentKernel(transitionWidthBlocks);
            return router;
        } catch (Throwable failure) {
            CleanupFailures.run(failure, router::close);
            throw HistoryFailures.propagate(failure, "Unable to promote the pending generation activation.");
        }
    }

    static GenerationHistoryRuntimeRouter attach(
            IrisEngine engine,
            GenerationHistory history,
            GenerationBoundarySignatureSampler signatureSampler,
            ActivationRuntimeFactory runtimeFactory
    ) throws IOException {
        return new GenerationHistoryRuntimeRouter(
                engine,
                history,
                signatureSampler,
                runtimeFactory
        );
    }

    public IrisEngine engine() {
        return engine;
    }

    public GenerationHistory history() {
        return history;
    }

    public StudioCutover beginStudioCutover(long timeoutMillis) {
        if (!engine.isStudio()) {
            throw new IllegalStateException("Live generation cutovers require a Studio world.");
        }
        if (scopedRoute.get() != null || activity.insideOperation()) {
            throw new IllegalStateException("Cannot begin a Studio cutover inside another generation operation.");
        }
        activity.enterOperation();
        GenerationTransitionGate.Transition transition = null;
        try {
            transition = engine.getGenerationSessions().transitionGate().beginTransition(timeoutMillis);
            return new StudioCutover(history.beginLiveCutover(), transition);
        } catch (Throwable failure) {
            if (transition != null) {
                transition.close();
            }
            activity.leaveOperation();
            throw failure;
        }
    }

    public final class StudioCutover implements AutoCloseable {
        private final GenerationHistory.LiveCutover cutover;
        private final GenerationTransitionGate.Transition transition;
        private final Thread owner = Thread.currentThread();
        private boolean closed;

        private StudioCutover(GenerationHistory.LiveCutover cutover, GenerationTransitionGate.Transition transition) {
            this.cutover = cutover;
            this.transition = transition;
        }

        public GenerationActivation promotePending() throws IOException {
            requireOpen();
            GenerationActivation activated = cutover.promote(GenerationHistoryRuntimeRouter.this::captureBoundarySignatures);
            makeDefaultRuntime(activated, requireEpoch(activated));
            return activated;
        }

        private void requireOpen() {
            if (closed || Thread.currentThread() != owner) {
                throw new IllegalStateException("Studio cutover is closed or belongs to another thread.");
            }
        }

        @Override
        public void close() {
            requireOpen();
            closed = true;
            try {
                cutover.close();
            } finally {
                try {
                    transition.close();
                } finally {
                    activity.leaveOperation();
                }
            }
        }
    }

    public Optional<RuntimeOwnership> currentRuntimeOwnership() {
        RuntimeRoute current = scopedRoute.get();
        return current == null ? Optional.empty() : Optional.of(current.ownership);
    }

    public RuntimeRoute openRoute(int chunkX, int chunkZ) throws IOException {
        GenerationTransitionGate.Participation participation = engine.getGenerationSessions().transitionGate().enter();
        boolean operation = false;
        try {
            activity.enterRouteOperation();
            operation = true;
            GenerationHistory.GenerationStage stage = history.openStage(chunkX, chunkZ);
            return CleanupFailures.undoOnFailure(() -> {
                ActivationRuntimeCache.RuntimeLease lease = runtimes.acquireRuntime(stage.activation(), stage.epoch());
                return new RuntimeRoute(this, stage, lease, participation);
            }, stage::close);
        } catch (Throwable failure) {
            if (operation) {
                activity.leaveRouteOperation();
            }
            participation.close();
            throw HistoryFailures.propagate(failure, "Unable to open an Iris generation-history stage.");
        }
    }

    public SavedChunkMantle openSavedChunkMantle(int chunkX, int chunkZ) throws IOException {
        GenerationTransitionGate.Participation participation = engine.getGenerationSessions().transitionGate().enter();
        boolean operation = false;
        try {
            activity.enterRouteOperation();
            operation = true;
            GenerationHistory.GenerationStage stage = history.openSavedChunkStage(chunkX, chunkZ);
            return CleanupFailures.undoOnFailure(() -> {
                ActivationRuntimeCache.SavedMantleAccess access = runtimes.acquireSavedMantle(stage.activation(), stage.epoch());
                return new SavedChunkMantle(this, new SavedChunkResources(stage, participation, access));
            }, stage::close);
        } catch (Throwable failure) {
            if (operation) {
                activity.leaveRouteOperation();
            }
            participation.close();
            throw HistoryFailures.propagate(failure, "Unable to open saved Iris chunk mantle.");
        }
    }

    public RuntimeStage openStage(int chunkX, int chunkZ) throws IOException {
        RuntimeRoute route = openRoute(chunkX, chunkZ);
        try {
            RuntimeRoute.RuntimeScope runtimeScope = route.openRuntimeScope();
            return new RuntimeStage(route, runtimeScope, Thread.currentThread());
        } catch (Throwable failure) {
            route.close();
            throw HistoryFailures.propagate(failure, "Unable to scope an Iris generation-history stage.");
        }
    }

    public CoordinateScope openCoordinateScope(int blockX, int blockZ) throws IOException {
        int chunkX = Math.floorDiv(blockX, GenerationBoundary.CHUNK_SIZE);
        int chunkZ = Math.floorDiv(blockZ, GenerationBoundary.CHUNK_SIZE);
        RuntimeRoute current = scopedRoute.get();
        if (current != null) {
            if (current.chunkX() == chunkX && current.chunkZ() == chunkZ) {
                return new CoordinateScope(blockX, blockZ, current, null);
            }
            RuntimeStage stage = openStage(chunkX, chunkZ);
            return new CoordinateScope(blockX, blockZ, stage.route, stage);
        }
        if (engine.hasGenerationRuntimeScope()) {
            return new CoordinateScope(blockX, blockZ, null, null);
        }
        RuntimeStage stage = openStage(chunkX, chunkZ);
        return new CoordinateScope(blockX, blockZ, stage.route, stage);
    }

    /**
     * A coordinate scope for engine reads. Inside another chunk's route whose runtime the thread is bound to, it borrows
     * that runtime instead of opening a stage: every generation stage binds the active activation, which cannot change
     * while the route holds its transition participation.
     */
    public CoordinateScope openReadScope(int blockX, int blockZ) throws IOException {
        RuntimeRoute current = scopedRoute.get();
        if (current != null) {
            if (current.chunkX() == Math.floorDiv(blockX, GenerationBoundary.CHUNK_SIZE)
                    && current.chunkZ() == Math.floorDiv(blockZ, GenerationBoundary.CHUNK_SIZE)) {
                return new CoordinateScope(blockX, blockZ, current, null);
            }
            if (current.binding == engine.captureGenerationRuntimeBinding()) {
                return new CoordinateScope(blockX, blockZ, null, null);
            }
        }
        return openCoordinateScope(blockX, blockZ);
    }

    @Override
    public void captureNaturalTerrain(NaturalTerrainSample terrain) throws IOException {
        recordNaturalTerrain(IrisTransitionGeometryActuator.captureBoundary(terrain.x(), terrain.z(), terrain.blocks(),
                terrain.biomes(), terrain.minimumY(), terrain.context(), terrain.platform()));
    }

    public void recordNaturalTerrain(SavedTerrainChunk terrain) {
        SavedTerrainChunk captured = Objects.requireNonNull(terrain, "natural terrain");
        RuntimeRoute route = scopedRoute.get();
        if (route == null || route.chunkX() != captured.chunkX() || route.chunkZ() != captured.chunkZ()) {
            throw new IllegalStateException("Natural terrain must be captured inside its chunk generation route.");
        }
        route.naturalTerrain = captured;
    }

    @Override
    public void recordFloatingBiomes(int chunkX, int chunkZ, FloatingBiomeOverlay overlay) {
        RuntimeRoute route = scopedRoute.get();
        if (route == null || route.chunkX() != chunkX || route.chunkZ() != chunkZ) {
            throw new IllegalStateException("Floating biomes must be captured inside their chunk generation route.");
        }
        route.floatingBiomes = overlay;
    }

    public void preloadActiveRuntimes() throws IOException {
        activity.enterOperation();
        try {
            GenerationActivation active = history.activeActivation();
            try (ActivationRuntimeCache.RuntimeLease ignored = runtimes.acquireRuntime(active, requireEpoch(active))) {
            }
        } finally {
            activity.leaveOperation();
        }
    }

    private GenerationActivation promotePending() throws IOException {
        activity.enterOperation();
        try {
            GenerationActivation activated = history.promotePending(this::captureBoundarySignatures);
            if (!history.usesCurrentGenerator()) {
                return activated;
            }
            makeDefaultRuntime(activated, requireEpoch(activated));
            return activated;
        } finally {
            activity.leaveOperation();
        }
    }

    private void makeDefaultRuntime(GenerationActivation activated, GenerationEpoch epoch) throws IOException {
        try (ActivationRuntimeCache.RuntimeLease lease = runtimes.acquireRuntime(activated, epoch)) {
            engine.setDefaultGenerationRuntime(lease.binding());
            runtimes.makeDefault(lease);
        }
    }

    private GenerationActivation promotePendingAndReconcileCurrentKernel(
            int transitionWidthBlocks
    ) throws IOException {
        if (history.pendingActivation().isEmpty() && !history.usesCurrentGenerator()) {
            history.stageCurrentKernel(transitionWidthBlocks);
        }
        GenerationActivation activated = promotePending();
        if (!history.usesCurrentGenerator()) {
            history.stageCurrentKernel(transitionWidthBlocks);
            activated = promotePending();
        }
        return activated;
    }

    public boolean isClosed() {
        return activity.isClosed();
    }

    @Override
    public void close() {
        if (activity.insideOperation()) {
            throw new IllegalStateException("Cannot close the generation-history router from an active route.");
        }
        Optional<ActivationRuntimeCache.CloseSnapshot> detached = activity.beginClose(runtimes::detachAllLocked);
        if (detached.isEmpty()) {
            return;
        }
        activity.finishClose(releaseClosedResources(detached.get()));
    }

    private Throwable releaseClosedResources(ActivationRuntimeCache.CloseSnapshot detached) {
        Throwable failure = CleanupFailures.run(null, () -> engine.detachGenerationHistoryRuntimeRouter(this));
        failure = CleanupFailures.run(failure, history::sync);
        failure = CleanupFailures.run(failure, biomes::close);
        objectContinuations.clear();
        return runtimes.releaseDetached(detached, failure);
    }

    private TerrainBoundarySignatureStore.SignatureSampler captureBoundarySignatures(
            GenerationBoundary boundary
    ) throws IOException {
        return signatureSampler.open(engine);
    }

    private Map<Long, ObjectContinuationBundle> readObjectContinuationRegion(
            GenerationActivation activation, int regionX, int regionZ
    ) throws IOException {
        Path root = history.paths().activationMantleRoot(activation.activationId());
        if (!MantleRegionFiles.fileForRegion(root.toFile(), Mantle.key(regionX, regionZ), false).isFile()) {
            return Map.of();
        }
        activity.enterOperation();
        try {
            ActivationRuntimeCache.SavedMantleAccess access = runtimes.acquireSavedMantle(activation, requireEpoch(activation));
            try {
                Mantle<Matter> mantle = access.mantle();
                MantleChunk<Matter> anchor = mantle.useChunk(regionX << 5, regionZ << 5);
                try {
                    return continuationBundles(mantle.getLoadedRegion(regionX, regionZ), regionX, regionZ);
                } finally {
                    anchor.release();
                }
            } finally {
                access.release().run();
            }
        } finally {
            activity.leaveOperation();
        }
    }

    private static Map<Long, ObjectContinuationBundle> continuationBundles(
            TectonicPlate<Matter> plate,
            int regionX,
            int regionZ
    ) {
        HashMap<Long, ObjectContinuationBundle> bundles = new HashMap<>();
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 32; z++) {
                ObjectContinuationBundle bundle = continuationBundle(plate.get(x, z));
                if (bundle != null && !bundle.fragments().isEmpty()) {
                    bundles.put(ChunkGenerationOwnership.packChunk((regionX << 5) + x, (regionZ << 5) + z), bundle);
                }
            }
        }
        return Map.copyOf(bundles);
    }

    private static ObjectContinuationBundle continuationBundle(MantleChunk<Matter> chunk) {
        Matter section = chunk == null ? null : chunk.get(0);
        MatterSlice<ObjectContinuationBundle> slice = section == null ? null : section.getSlice(ObjectContinuationBundle.class);
        return slice == null ? null : slice.get(0, 0, 0);
    }

    private GenerationEpoch requireEpoch(GenerationActivation activation) throws IOException {
        return history.manifest().epoch(activation.epochId()).orElseThrow(() -> new IOException(
                "Generation activation " + activation.activationId() + " references missing epoch "
                        + activation.epochId() + "."
        ));
    }

    private RuntimeRoute installScopedRoute(RuntimeRoute route) {
        RuntimeRoute previous = scopedRoute.get();
        scopedRoute.set(route);
        return previous;
    }

    private void restoreScopedRoute(RuntimeRoute route, RuntimeRoute previous) {
        if (scopedRoute.get() != route) {
            throw new IllegalStateException("Generation-history runtime scopes closed out of order.");
        }
        if (previous == null) {
            scopedRoute.remove();
        } else {
            scopedRoute.set(previous);
        }
    }

    private record SavedChunkResources(GenerationHistory.GenerationStage stage,
                                       GenerationTransitionGate.Participation participation,
                                       ActivationRuntimeCache.SavedMantleAccess access) {
    }

    public static final class SavedChunkMantle implements AutoCloseable {
        private final GenerationHistoryRuntimeRouter router;
        private final SavedChunkResources resources;
        private int activeScopes;
        private boolean closed;

        private SavedChunkMantle(GenerationHistoryRuntimeRouter router, SavedChunkResources resources) {
            this.router = router;
            this.resources = resources;
        }

        public Mantle<Matter> mantle() {
            return resources.access().mantle();
        }

        public void detachThread() {
            resources.participation().detachThread();
        }

        public Scope openScope() {
            synchronized (this) {
                if (closed) {
                    throw new GenerationClosedException("Saved chunk mantle is closed.");
                }
                activeScopes++;
            }
            return CleanupFailures.undoOnFailure(() -> {
                GenerationTransitionGate.Participation participation = resources.participation().attach();
                router.activity.enterRuntimeScope();
                return new Scope(this, participation);
            }, this::releaseScope);
        }

        @Override
        public synchronized void close() {
            if (closed) {
                return;
            }
            if (activeScopes > 0) {
                throw new IllegalStateException("Saved chunk mantle still has active scopes.");
            }
            closed = true;
            Throwable failure = CleanupFailures.run(null, () -> resources.access().release().run());
            failure = CleanupFailures.run(failure, () -> resources.stage().close());
            failure = CleanupFailures.run(failure, router.activity::leaveRouteOperation);
            failure = CleanupFailures.run(failure, () -> resources.participation().close());
            if (failure != null) {
                throw new IllegalStateException("Failed to close saved chunk mantle.", failure);
            }
        }

        private synchronized void releaseScope() {
            if (activeScopes <= 0) {
                throw new IllegalStateException("Saved chunk mantle has no active scope.");
            }
            activeScopes--;
        }

        public static final class Scope implements AutoCloseable {
            private final SavedChunkMantle handle;
            private final GenerationTransitionGate.Participation participation;
            private final Thread owner = Thread.currentThread();
            private boolean closed;

            private Scope(SavedChunkMantle handle, GenerationTransitionGate.Participation participation) {
                this.handle = handle;
                this.participation = participation;
            }

            @Override
            public void close() {
                if (closed) {
                    return;
                }
                if (Thread.currentThread() != owner) {
                    throw new IllegalStateException("Saved chunk mantle scope closed from a different thread.");
                }
                closed = true;
                try {
                    handle.router.activity.leaveRuntimeScope();
                } finally {
                    try {
                        handle.releaseScope();
                    } finally {
                        participation.close();
                    }
                }
            }
        }
    }

    public static final class RuntimeRoute implements NativeGenerationRoute {
        private final GenerationHistoryRuntimeRouter router;
        private final GenerationHistory.GenerationStage stage;
        private final ActivationRuntimeCache.RuntimeLease lease;
        private final IrisEngine.GenerationRuntimeBinding binding;
        private final RuntimeOwnership ownership;
        private final GenerationTransitionGate.Participation participation;
        private int activeScopes;
        private volatile SavedTerrainChunk naturalTerrain;
        private volatile FloatingBiomeOverlay floatingBiomes;
        private boolean closed;

        private RuntimeRoute(
                GenerationHistoryRuntimeRouter router,
                GenerationHistory.GenerationStage stage,
                ActivationRuntimeCache.RuntimeLease lease,
                GenerationTransitionGate.Participation participation
        ) {
            this.router = router;
            this.stage = stage;
            this.lease = lease;
            this.participation = participation;
            this.binding = lease.binding();
            this.ownership = new RuntimeOwnership(stage.activation().activationId(), binding);
        }

        public GenerationHistory.GenerationStage generationStage() {
            return stage;
        }

        public Optional<SavedTerrainChunk> naturalTerrain() {
            return Optional.ofNullable(naturalTerrain);
        }

        public int chunkX() {
            return stage.chunkX();
        }

        public int chunkZ() {
            return stage.chunkZ();
        }

        public GenerationActivation activation() {
            return stage.activation();
        }

        public GenerationEpoch epoch() {
            return stage.epoch();
        }

        public EpochTransition transitionPlan() {
            return binding.transitionPlan();
        }

        public void detachThread() {
            participation.detachThread();
        }

        public boolean claimGeneratedSemantics() throws IOException {
            return claimGeneratedSemantics((x, y, z) -> true);
        }

        public boolean claimGeneratedSemantics(NativeBlockPositionPredicate caveSpace) throws IOException {
            if (router.scopedRoute.get() != this) {
                throw new IllegalStateException(
                        "Generation semantics must be captured inside this route's runtime scope."
                );
            }
            Optional<ChunkGenerationSemantics> recorded = router.history.semantics(chunkX(), chunkZ());
            if (recorded.isPresent() && recorded.get().sealed()
                    || router.history.resolveActivation(chunkX(), chunkZ()).activationId() != stage.activation().activationId()) {
                return false;
            }
            ChunkGenerationSemantics semantics = GenerationSemanticCapture.captureScoped(
                    router.engine,
                    stage,
                    caveSpace
            );
            router.biomes.capture(SavedBiomeCapture.capture(router.engine, stage, router.biomes, floatingBiomes));
            return router.history.claimGeneratedSemantics(stage, semantics);
        }

        public RuntimeScope openRuntimeScope() {
            synchronized (this) {
                if (closed) {
                    throw new GenerationClosedException("Generation-history runtime route is closed.");
                }
                activeScopes++;
            }
            router.activity.enterRuntimeScope();
            RuntimeRoute previousRoute = router.installScopedRoute(this);
            GenerationTransitionGate.Participation scopedParticipation = participation.attach();
            try {
                IrisEngine.GenerationRuntimeScope opened = router.engine.openGenerationRuntimeScope(binding);
                return new RuntimeScope(this, opened, Thread.currentThread(), previousRoute, scopedParticipation);
            } catch (Throwable failure) {
                scopedParticipation.close();
                CleanupFailures.run(failure, () -> router.restoreScopedRoute(this, previousRoute));
                CleanupFailures.run(failure, router.activity::leaveRuntimeScope);
                CleanupFailures.run(failure, this::releaseRuntimeScope);
                throw failure;
            }
        }

        @Override
        public synchronized void close() {
            if (closed) {
                return;
            }
            if (activeScopes > 0) {
                throw new IllegalStateException("Generation-history runtime route still has active scopes.");
            }
            closed = true;
            Throwable failure = CleanupFailures.run(null, stage::close);
            failure = CleanupFailures.run(failure, lease::close);
            failure = CleanupFailures.run(failure, router.activity::leaveRouteOperation);
            participation.close();
            if (failure != null) {
                throw FailurePropagation.unchecked(failure, checked -> new IllegalStateException("Failed to close generation-history runtime route.", checked));
            }
        }

        private synchronized void releaseRuntimeScope() {
            if (activeScopes <= 0) {
                throw new IllegalStateException("Generation-history runtime route has no active scope.");
            }
            activeScopes--;
        }

        public static final class RuntimeScope implements NativeGenerationScope {
            private final RuntimeRoute route;
            private final IrisEngine.GenerationRuntimeScope runtimeScope;
            private final Thread owner;
            private final RuntimeRoute previousRoute;
            private final GenerationTransitionGate.Participation participation;
            private boolean closed;

            private RuntimeScope(
                    RuntimeRoute route,
                    IrisEngine.GenerationRuntimeScope runtimeScope,
                    Thread owner,
                    RuntimeRoute previousRoute,
                    GenerationTransitionGate.Participation participation
            ) {
                this.route = route;
                this.runtimeScope = runtimeScope;
                this.owner = owner;
                this.previousRoute = previousRoute;
                this.participation = participation;
            }

            @Override
            public void close() {
                if (closed) {
                    return;
                }
                if (Thread.currentThread() != owner) {
                    throw new IllegalStateException("Generation-history runtime scope closed from a different thread.");
                }
                closed = true;
                Throwable failure = CleanupFailures.run(null, runtimeScope::close);
                failure = CleanupFailures.run(failure, () -> route.router.restoreScopedRoute(route, previousRoute));
                failure = CleanupFailures.run(failure, route.router.activity::leaveRuntimeScope);
                failure = CleanupFailures.run(failure, route::releaseRuntimeScope);
                participation.close();
                if (failure != null) {
                    throw FailurePropagation.unchecked(failure, checked -> new IllegalStateException("Failed to close generation-history runtime scope.", checked));
                }
            }
        }
    }

    public record RuntimeOwnership(
            long activationId,
            IrisEngine.GenerationRuntimeBinding binding
    ) {
        public RuntimeOwnership {
            if (activationId <= 0L) {
                throw new IllegalArgumentException("Generation activation ID must be positive.");
            }
            Objects.requireNonNull(binding, "generation runtime binding");
        }
    }

    public static final class RuntimeStage implements AutoCloseable {
        private final RuntimeRoute route;
        private final RuntimeRoute.RuntimeScope runtimeScope;
        private final Thread owner;
        private boolean closed;

        private RuntimeStage(
                RuntimeRoute route,
                RuntimeRoute.RuntimeScope runtimeScope,
                Thread owner
        ) {
            this.route = route;
            this.runtimeScope = runtimeScope;
            this.owner = owner;
        }

        public GenerationHistory.GenerationStage generationStage() {
            return route.generationStage();
        }

        public GenerationActivation activation() {
            return route.activation();
        }

        public GenerationEpoch epoch() {
            return route.epoch();
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            if (Thread.currentThread() != owner) {
                throw new IllegalStateException("Generation-history stage closed from a different thread.");
            }
            Throwable failure = CleanupFailures.run(null, runtimeScope::close);
            failure = CleanupFailures.run(failure, route::close);
            closed = true;
            if (failure != null) {
                throw FailurePropagation.unchecked(failure, checked -> new IllegalStateException("Failed to close generation-history stage.", checked));
            }
        }
    }

    public static final class CoordinateScope implements NativeGenerationScope {
        private final int blockX;
        private final int blockZ;
        private final RuntimeRoute route;
        private final RuntimeStage stage;

        private CoordinateScope(int blockX, int blockZ, RuntimeRoute route, RuntimeStage stage) {
            this.blockX = blockX;
            this.blockZ = blockZ;
            this.route = route;
            this.stage = stage;
        }

        public int blockX() {
            return blockX;
        }

        public int blockZ() {
            return blockZ;
        }

        public int chunkX() {
            return route == null
                    ? Math.floorDiv(blockX, GenerationBoundary.CHUNK_SIZE)
                    : route.chunkX();
        }

        public int chunkZ() {
            return route == null
                    ? Math.floorDiv(blockZ, GenerationBoundary.CHUNK_SIZE)
                    : route.chunkZ();
        }

        public GenerationActivation activation() {
            if (route == null) {
                throw new IllegalStateException("Borrowed runtime coordinate scope has no history route metadata.");
            }
            return route.activation();
        }

        public GenerationEpoch epoch() {
            if (route == null) {
                throw new IllegalStateException("Borrowed runtime coordinate scope has no history route metadata.");
            }
            return route.epoch();
        }

        public boolean claimGeneratedSemantics() throws IOException {
            return stage != null && route.claimGeneratedSemantics();
        }

        @Override
        public void close() {
            if (stage != null) {
                stage.close();
            }
        }
    }
}
