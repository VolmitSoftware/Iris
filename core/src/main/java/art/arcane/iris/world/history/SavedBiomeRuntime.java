package art.arcane.iris.world.history;

import art.arcane.iris.generation.runtime.GenerationClosedException;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.subterrain.SubterrainRasterizer;
import art.arcane.iris.generation.runtime.BiomeEnvironment;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.RegionSelection;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.util.cache.AtomicCache;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.iris.spi.IrisLogging;

import it.unimi.dsi.fastutil.longs.Long2LongLinkedOpenHashMap;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Function;

public final class SavedBiomeRuntime implements AutoCloseable {
    private static final int MAXIMUM_QUERIES = 128;
    private static final int MAXIMUM_PENDING_QUERIES = 256;
    private static final long MAXIMUM_QUERY_BYTES = SavedBiomeChunk.MAXIMUM_ESTIMATED_BYTES;

    // Activation IDs are positive. Mixed chunks always use the full per-cell query.
    private static final long UNOWNED = 0L;
    private static final long NO_SHORTCUT = -1L;
    private static final int MAXIMUM_SPAWN_SOURCES = 16_384;
    private final Long2LongLinkedOpenHashMap spawnSources = new Long2LongLinkedOpenHashMap();

    private final IrisEngine engine;
    private final GenerationHistory history;
    private final SavedBiomeStore store;
    private final Map<String, Definitions> definitions = new ConcurrentHashMap<>();
    private final Map<Long, SubterrainPlanner> subterrainPlanners = new ConcurrentHashMap<>();
    private final LinkedHashMap<Long, PreparedQuery> queries = new LinkedHashMap<>(32, 0.75F, true);
    private final Map<Long, PendingQuery> pending = new HashMap<>();
    private final ReentrantReadWriteLock consumption = new ReentrantReadWriteLock();
    private long queryBytes;
    private final ExecutorService reads = Executors.newFixedThreadPool(2, task -> {
        Thread thread = new Thread(task, "Iris Saved Biomes");
        thread.setDaemon(true);
        return thread;
    });
    private volatile boolean closed;

    SavedBiomeRuntime(IrisEngine engine, GenerationHistory history) throws IOException {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.history = Objects.requireNonNull(history, "history");
        store = history.savedBiomes();
        spawnSources.defaultReturnValue(NO_SHORTCUT);
    }

    public Optional<BiomeEnvironment> resolve(int blockX, int worldY, int blockZ, boolean surface) {
        return resolve(blockX, worldY, blockZ, surface ? QueryKind.SURFACE : QueryKind.VOLUME);
    }

    public <T> T readSurfaceBiome(int blockX, int blockZ, Function<Optional<BiomeEnvironment>, T> reader)
            throws InterruptedException {
        Objects.requireNonNull(reader, "reader");
        PreparedQuery prepared;
        try {
            prepared = queryAsync(Math.floorDiv(blockX, 16), Math.floorDiv(blockZ, 16)).get();
        } catch (ExecutionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtimeFailure) {
                throw runtimeFailure;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Unable to prepare a saved biome preview.", cause);
        }
        consumption.readLock().lockInterruptibly();
        try {
            requireOpen();
            return reader.apply(resolve(prepared, blockX, 0, blockZ, QueryKind.SURFACE));
        } finally {
            consumption.readLock().unlock();
        }
    }

    public NativeBiomeSpawnSelection nativeSpawnSelection(int blockX, int worldY, int blockZ, String physicalBiomeKey) {
        int chunkX = Math.floorDiv(blockX, 16);
        int chunkZ = Math.floorDiv(blockZ, 16);
        long owner;
        synchronized (queries) {
            requireOpen();
            owner = spawnSources.getAndMoveToLast(key(chunkX, chunkZ));
        }
        if (owner == NO_SHORTCUT) {
            PreparedQuery prepared = query(chunkX, chunkZ);
            if (prepared.failure() != null) {
                throw prepared.failure();
            }
            owner = prepared.spawnOwner();
            if (owner == NO_SHORTCUT) {
                SavedBiomeChunk chunk = prepared.chunk().orElseThrow();
                int y = Math.clamp(worldY, chunk.header().minimumY(), chunk.header().maximumYExclusive() - 1);
                owner = chunk.biomeAt(Math.floorMod(blockX, 16), y, Math.floorMod(blockZ, 16)).activationId();
            }
        }
        if (owner == UNOWNED) {
            return new NativeBiomeSpawnSelection(NativeBiomeSpawnSelection.Mode.CURRENT, "");
        }
        return spawnSelection(owner, physicalBiomeKey);
    }

    private NativeBiomeSpawnSelection spawnSelection(long activationId, String physicalBiomeKey) {
        GenerationActivation activation = history.manifest().activation(activationId).orElseThrow(() ->
                new SavedBiomeUnavailableException("Historical biome generation is missing: " + activationId, false));
        Definitions source = definitions.get(activation.epochId());
        String derivative = source == null ? null : source.nativeDerivatives().get(physicalBiomeKey);
        return derivative == null
                ? new NativeBiomeSpawnSelection(NativeBiomeSpawnSelection.Mode.NONE, "")
                : new NativeBiomeSpawnSelection(NativeBiomeSpawnSelection.Mode.RETAINED, derivative);
    }

    public void prepareChunk(int chunkX, int chunkZ) {
        PreparedQuery prepared = query(chunkX, chunkZ);
        if (prepared.failure() != null) {
            throw prepared.failure();
        }
    }

    public CompletableFuture<ReadSession> readChunkAsync(int chunkX, int chunkZ) {
        return queryAsync(chunkX, chunkZ).thenApply(prepared -> {
            if (prepared.failure() != null) {
                throw prepared.failure();
            }
            return new ReadSession(new ReadOptions(this, prepared, chunkX, chunkZ));
        });
    }

    public boolean mayHaveBlockDropRules(String material) {
        if (engine.getData().hasBlockDropRules(material)) {
            return true;
        }
        GenerationManifest manifest = history.manifest();
        String activeEpoch = manifest.activeEpoch().epochId();
        for (GenerationEpoch epoch : manifest.epochs()) {
            if (epoch.epochId().equals(activeEpoch)) {
                continue;
            }
            Definitions source = definitions.get(epoch.epochId());
            if (source == null || source.data().hasBlockDropRules(material)) {
                return true;
            }
        }
        return false;
    }

    public Optional<BiomeEnvironment> resolveCaveBase(int blockX, int blockZ) {
        return resolve(blockX, 0, blockZ, QueryKind.CAVE_BASE);
    }

    public Optional<SubterrainCell> subterrainCell(int blockX, int worldY, int blockZ) {
        int chunkX = Math.floorDiv(blockX, 16);
        int chunkZ = Math.floorDiv(blockZ, 16);
        if (history.isActiveUnowned(chunkX, chunkZ) && history.semantics(chunkX, chunkZ).isEmpty()) {
            return Optional.empty();
        }
        try {
            long activationId = history.resolveActivation(chunkX, chunkZ).activationId();
            return Optional.of(subterrainPlanner(activationId).sample(blockX, worldY, blockZ));
        } catch (IOException failure) {
            throw new UncheckedIOException("Unable to read saved subterrain definitions", failure);
        }
    }

    public SubterrainPlanner subterrainPlanner(long activationId) throws IOException {
        consumption.readLock().lock();
        try {
            requireOpen();
            SubterrainPlanner cached = subterrainPlanners.get(activationId);
            if (cached != null) {
                return cached;
            }
            GenerationActivation activation = history.manifest().activation(activationId).orElseThrow(() ->
                    new IOException("Saved subterrain generation is missing: " + activationId));
            TransitionGenerationPlan transition = activation.isInitial() ? null : history.transitionPlan(activationId);
            SubterrainPlanner planner = definitions(activationId).subterrainPlanner().restrictTo(bounds ->
                    transition == null || transition.allowsNewFootprint(
                            bounds.minX(), bounds.minZ(), bounds.maxX(), bounds.maxZ()));
            SubterrainPlanner existing = subterrainPlanners.putIfAbsent(activationId, planner);
            return existing == null ? planner : existing;
        } finally {
            consumption.readLock().unlock();
        }
    }

    private Optional<BiomeEnvironment> resolve(int blockX, int worldY, int blockZ, QueryKind kind) {
        int chunkX = Math.floorDiv(blockX, 16);
        int chunkZ = Math.floorDiv(blockZ, 16);
        return resolve(query(chunkX, chunkZ), blockX, worldY, blockZ, kind);
    }

    private Optional<BiomeEnvironment> resolve(PreparedQuery query, int blockX, int worldY, int blockZ, QueryKind kind) {
        if (query.failure() != null) {
            throw query.failure();
        }
        if (query.chunk().isEmpty()) {
            return Optional.empty();
        }
        SavedBiomeChunk chunk = query.chunk().get();
        int localX = Math.floorMod(blockX, 16);
        int localZ = Math.floorMod(blockZ, 16);
        SavedBiomeChunk.Cell cell = switch (kind) {
            case SURFACE -> chunk.surfaceAt(localX, localZ);
            case CAVE_BASE -> chunk.caveBaseAt(localX, localZ);
            case VOLUME -> chunk.biomeAt(localX, Math.max(chunk.header().minimumY(),
                    Math.min(worldY, chunk.header().maximumYExclusive() - 1)), localZ);
        };
        if (!cell.isResolved()) {
            throw new SavedBiomeUnavailableException("This position has no recorded Iris biome identity for generation "
                    + cell.activationId() + ". The saved terrain and Minecraft biome remain available, but Iris biome rules cannot run.", false);
        }
        SavedBiomeUnavailableException unavailable = query.cellFailures().get(cell);
        if (unavailable != null) {
            throw unavailable;
        }
        BiomeEnvironment environment = query.environments().get(cell);
        if (environment == null) {
            throw new SavedBiomeUnavailableException("Historical biome definitions are unavailable for generation " + cell.activationId() + ".", false);
        }
        return Optional.of(environment);
    }

    public Optional<SavedBiomeChunk> snapshot(int chunkX, int chunkZ) throws IOException {
        requireOpen();
        Optional<SavedBiomeChunk> saved = store.get(chunkX, chunkZ);
        if (saved.isPresent()) {
            return saved;
        }
        if (history.isActiveUnowned(chunkX, chunkZ) && history.semantics(chunkX, chunkZ).isEmpty()) {
            return Optional.empty();
        }
        long activationId = history.resolveActivation(chunkX, chunkZ).activationId();
        Definitions source = definitions(activationId);
        Optional<SavedBiomeChunk> recovered = SavedBiomeRecovery.recover(new SavedBiomeRecovery.Input(
                history, chunkX, chunkZ, source.data(), source.dimension()));
        if (recovered.isPresent()) {
            store.claimAndPersist(recovered.get());
            return recovered;
        }
        throw new SavedBiomeUnavailableException("This chunk has no exact saved Iris biome assignment for generation "
                + activationId + ". Its terrain is preserved; historical biome rules cannot be recovered safely.", false);
    }

    public long activationAt(int chunkX, int chunkZ) {
        return history.resolveActivation(chunkX, chunkZ).activationId();
    }

    public void capture(SavedBiomeChunk chunk) throws IOException {
        requireOpen();
        store.claimAndPersist(chunk);
        invalidate(chunk.chunkX(), chunk.chunkZ(), false);
    }

    void invalidateQueries(Collection<GenerationBoundary.ChunkCoordinate> chunks) {
        for (GenerationBoundary.ChunkCoordinate chunk : chunks) {
            invalidate(chunk.chunkX(), chunk.chunkZ(), false);
        }
    }

    public void unloadChunk(int chunkX, int chunkZ) {
        invalidate(chunkX, chunkZ, true);
    }

    private void invalidate(int chunkX, int chunkZ, boolean unloading) {
        synchronized (queries) {
            long key = key(chunkX, chunkZ);
            spawnSources.remove(key);
            PreparedQuery removed = queries.remove(key);
            if (removed != null) {
                queryBytes -= removed.estimatedBytes();
            }
            PendingQuery loading = pending.get(key);
            if (loading != null) {
                // Complete existing readers, but don't repopulate the cache after unload.
                loading.skipCache |= unloading;
                loading.invalidated |= !unloading;
            }
        }
    }

    @Override
    public synchronized void close() {
        synchronized (queries) {
            closed = true;
            reads.shutdown();
        }
        boolean interrupted = false;
        Throwable failure = null;
        try {
            while (true) {
                try {
                    if (reads.awaitTermination(1L, TimeUnit.DAYS)) {
                        break;
                    }
                } catch (InterruptedException interruption) {
                    interrupted = true;
                }
            }
            synchronized (queries) {
                queries.clear();
                spawnSources.clear();
                pending.clear();
                queryBytes = 0L;
            }
            consumption.writeLock().lock();
            try {
                for (Definitions source : definitions.values()) {
                    try {
                        try {
                            source.data().unregisterEngine(engine);
                        } finally {
                            source.data().close();
                        }
                    } catch (Throwable closeFailure) {
                        if (failure == null) {
                            failure = closeFailure;
                        } else {
                            failure.addSuppressed(closeFailure);
                        }
                    }
                }
                definitions.clear();
                subterrainPlanners.clear();
            } finally {
                consumption.writeLock().unlock();
            }
            if (failure != null) {
                throw new IllegalStateException("Unable to close saved biome definitions", failure);
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    int cachedQueryCount() {
        synchronized (queries) {
            return queries.size();
        }
    }

    long cachedQueryBytes() {
        synchronized (queries) {
            return queryBytes;
        }
    }

    int pendingQueryCount() {
        synchronized (queries) {
            return pending.size();
        }
    }

    private PreparedQuery query(int chunkX, int chunkZ) {
        synchronized (queries) {
            requireOpen();
            PreparedQuery cached = queries.get(key(chunkX, chunkZ));
            if (cached != null) {
                return cached;
            }
            queryAsync(chunkX, chunkZ);
        }
        throw loading(chunkX, chunkZ);
    }

    private CompletableFuture<PreparedQuery> queryAsync(int chunkX, int chunkZ) {
        long key = key(chunkX, chunkZ);
        synchronized (queries) {
            requireOpen();
            PreparedQuery cached = queries.get(key);
            if (cached != null) {
                return CompletableFuture.completedFuture(cached);
            }
            PendingQuery loading = pending.get(key);
            if (loading != null) {
                return loading.result;
            }
            if (pending.size() >= MAXIMUM_PENDING_QUERIES) {
                return CompletableFuture.failedFuture(loading(chunkX, chunkZ));
            }
            PendingQuery requested = new PendingQuery();
            pending.put(key, requested);
            reads.execute(() -> readQuery(chunkX, chunkZ, requested));
            return requested.result;
        }
    }

    private static SavedBiomeUnavailableException loading(int chunkX, int chunkZ) {
        return SavedBiomeUnavailableException.pendingRead("Saved biome information is loading at chunk "
                + chunkX + "," + chunkZ + ". Try again shortly.");
    }

    private void readQuery(int chunkX, int chunkZ, PendingQuery loading) {
        long key = key(chunkX, chunkZ);
        PreparedQuery prepared = null;
        try {
            if (!closed) {
                Optional<SavedBiomeChunk> saved = snapshot(chunkX, chunkZ);
                prepared = saved.isEmpty()
                        ? new PreparedQuery(Optional.empty(), Map.of(), Map.of(), null, 256L, UNOWNED)
                        : prepareDefinitions(saved.get());
            }
        } catch (SavedBiomeUnavailableException unavailable) {
            if (!closed) {
                IrisLogging.warnOnce("saved-biome:" + history.paths().dimensionRoot() + ":" + unavailable.getMessage(),
                        unavailable.getMessage());
            }
            prepared = new PreparedQuery(Optional.empty(), Map.of(), Map.of(), unavailable, 512L, NO_SHORTCUT);
        } catch (IOException | RuntimeException failure) {
            if (!closed && IrisLogging.warnOnce("saved-biome:" + history.paths().dimensionRoot() + ":" + failure.getMessage(),
                    "Failed to read saved biome information for chunk " + chunkX + "," + chunkZ + ".")) {
                IrisLogging.reportError(failure);
            }
            prepared = new PreparedQuery(Optional.empty(), Map.of(), Map.of(), new SavedBiomeUnavailableException(
                    "Unable to read the saved biome at chunk " + chunkX + "," + chunkZ + ".", failure), 512L, NO_SHORTCUT);
        } catch (Error failure) {
            loading.result.completeExceptionally(failure);
            throw failure;
        } finally {
            boolean refresh;
            synchronized (queries) {
                refresh = !closed && loading.invalidated;
                if (refresh) {
                    loading.invalidated = false;
                    reads.execute(() -> readQuery(chunkX, chunkZ, loading));
                } else {
                    pending.remove(key, loading);
                    if (!closed && !loading.skipCache && prepared != null) {
                        cacheQuery(key, prepared);
                    }
                }
            }
            if (!refresh) {
                if (closed || prepared == null) {
                    loading.result.completeExceptionally(new GenerationClosedException("Saved biome runtime is closed."));
                } else {
                    loading.result.complete(prepared);
                }
            }
        }
    }

    private void cacheQuery(long key, PreparedQuery prepared) {
        if (prepared.spawnOwner() != NO_SHORTCUT) {
            spawnSources.putAndMoveToLast(key, prepared.spawnOwner());
            if (spawnSources.size() > MAXIMUM_SPAWN_SOURCES) {
                spawnSources.removeFirstLong();
            }
        }
        PreparedQuery previous = queries.put(key, prepared);
        if (previous != null) {
            queryBytes -= previous.estimatedBytes();
        }
        queryBytes += prepared.estimatedBytes();
        Iterator<Map.Entry<Long, PreparedQuery>> entries = queries.entrySet().iterator();
        while (queries.size() > MAXIMUM_QUERIES || queryBytes > MAXIMUM_QUERY_BYTES) {
            queryBytes -= entries.next().getValue().estimatedBytes();
            entries.remove();
        }
    }

    private PreparedQuery prepareDefinitions(SavedBiomeChunk chunk) throws IOException {
        if (chunk.estimatedBytes() + 256L > MAXIMUM_QUERY_BYTES) {
            throw new SavedBiomeUnavailableException("Saved biome definitions exceed the query memory limit.", false);
        }
        Map<SavedBiomeChunk.Cell, BiomeEnvironment> environments = new HashMap<>();
        Map<SavedBiomeChunk.Cell, SavedBiomeUnavailableException> failures = new HashMap<>();
        Set<Long> nativeOwners = new HashSet<>();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                SavedBiomeChunk.Column column = chunk.column(x, z);
                prepareEnvironment(chunk, column.surface(), environments, failures);
                prepareEnvironment(chunk, column.caveBase(), environments, failures);
                for (SavedBiomeChunk.Span span : column.vertical()) {
                    if (nativeOwners.add(span.cell().activationId())) {
                        prepareNativeDefinitions(span.cell().activationId());
                    }
                    prepareEnvironment(chunk, span.cell(), environments, failures);
                }
            }
        }
        return new PreparedQuery(Optional.of(chunk), Map.copyOf(environments), Map.copyOf(failures), null,
                chunk.estimatedBytes() + environments.size() * 256L + failures.size() * 512L + 256L,
                nativeOwners.size() == 1 ? nativeOwners.iterator().next() : NO_SHORTCUT);
    }

    private void prepareNativeDefinitions(long activationId) throws IOException {
        try {
            definitions(activationId);
        } catch (SavedBiomeUnavailableException unavailable) {
            IrisLogging.warnOnce("saved-biome:" + history.paths().dimensionRoot() + ":" + unavailable.getMessage(),
                    unavailable.getMessage());
        }
    }

    private void prepareEnvironment(SavedBiomeChunk chunk, SavedBiomeChunk.Cell cell,
                                    Map<SavedBiomeChunk.Cell, BiomeEnvironment> environments,
                                    Map<SavedBiomeChunk.Cell, SavedBiomeUnavailableException> failures) throws IOException {
        if (!cell.isResolved() || environments.containsKey(cell) || failures.containsKey(cell)) {
            return;
        }
        if (chunk.estimatedBytes() + environments.size() * 256L + (failures.size() + 1L) * 512L + 256L > MAXIMUM_QUERY_BYTES) {
            throw new SavedBiomeUnavailableException("Saved biome definitions exceed the query memory limit.", false);
        }
        try {
            environments.put(cell, definitions(cell.activationId()).environment(cell));
        } catch (SavedBiomeUnavailableException unavailable) {
            failures.put(cell, unavailable);
            IrisLogging.warnOnce("saved-biome:" + history.paths().dimensionRoot() + ":" + unavailable.getMessage(),
                    unavailable.getMessage());
        }
    }

    private Definitions definitions(long activationId) throws IOException {
        GenerationActivation activation = history.manifest().activation(activationId).orElseThrow(() ->
                new IOException("Historical biome generation is missing: " + activationId));
        String epochId = activation.epochId();
        Definitions cached = definitions.get(epochId);
        if (cached != null) {
            return cached;
        }
        synchronized (definitions) {
            cached = definitions.get(epochId);
            if (cached != null) {
                return cached;
            }
            GenerationEpoch epoch = history.manifest().epoch(activation.epochId()).orElseThrow(() ->
                    new IOException("Historical biome epoch is missing: " + activation.epochId()));
            Path pack = history.paths().packRoot(epoch.epochId());
            if (!Files.exists(pack, LinkOption.NOFOLLOW_LINKS)) {
                throw new SavedBiomeUnavailableException("The saved pack definitions for generation " + activationId
                        + " are missing. Its terrain remains saved, but its Iris biome rules cannot run.", false);
            }
            IrisData data = IrisData.openRuntime(history.packRoot(activationId).toFile());
            try {
                data.bindGenerationRegistryContract(epoch.registryContract());
                data.registerEngine(engine);
                IrisDimension dimension = data.getDimensionLoader().load(epoch.dimensionContract().dimensionKey());
                if (dimension == null) {
                    throw new IOException("Historical dimension is no longer supported: " + epoch.dimensionContract().dimensionKey());
                }
                if (dimension.allowsSubterrainFeatures()) {
                    SubterrainRasterizer.validateMaterials(dimension.getSubterrainFeatures());
                }
                AtomicCache<ProceduralStream<IrisRegion>> regionSelection = new AtomicCache<>();
                Definitions loaded = new Definitions(data, dimension, NativeBiomeSpawnSelection.retainedDerivatives(data),
                        resolveFocusRegions(data, dimension), new SubterrainPlanner(new SubterrainPlanner.Options(
                        dimension.allowsSubterrainFeatures() ? dimension.getSubterrainFeatures() : List.of(),
                        new SeedManager(epoch.worldSeed()).getBodies(),
                        dimension.getMinHeight(), dimension.getMaxHeight(),
                        (x, z) -> regionSelection.aquire(() -> RegionSelection.restore(new RegionSelection.Snapshot(
                                dimension, data, new SeedManager(epoch.worldSeed()).getComplex(),
                                engine.isStudio() && "bukkit".equals(IrisPlatforms.get().platformName()))))
                                .get(x, z).getLoadKey())));
                data.prepareBlockDropRules();
                definitions.put(epochId, loaded);
                return loaded;
            } catch (Throwable failure) {
                data.unregisterEngine(engine);
                data.close();
                throw failure;
            }
        }
    }

    private void requireOpen() {
        if (closed) {
            throw new GenerationClosedException("Saved biome runtime is closed.");
        }
    }

    private static Map<String, IrisRegion> resolveFocusRegions(IrisData data, IrisDimension dimension) {
        Map<String, IrisRegion> regions = new HashMap<>();
        Set<String> dimensions = new HashSet<>();
        dimensions.add(dimension.getLoadKey());
        if (dimension.hasUpperDimension()) {
            dimensions.add(dimension.getUpperDimension());
        }
        if (dimension.hasDimensionStack()) {
            dimensions.addAll(dimension.getDimensionStack().getDimensions());
        }
        for (String key : dimensions) {
            IrisDimension source = key.equals(dimension.getLoadKey()) ? dimension : data.getDimensionLoader().load(key);
            if (source == null || source.isCompatExcluded()) {
                continue;
            }
            if (source.getStudioMode().biomeSizeChunks() > 0) {
                for (IrisBiome biome : source.getAllBiomes(() -> data)) {
                    if (!biome.isCompatExcluded()) {
                        IrisRegion region = source.resolveFocusRegion(biome, () -> data);
                        regions.put(region.getLoadKey(), region);
                    }
                }
            }
            if (source.getFocus() == null || source.getFocus().isBlank()) {
                continue;
            }
            IrisBiome focus = data.getBiomeLoader().load(source.getFocus());
            if (focus != null && !focus.isCompatExcluded()) {
                IrisRegion region = source.resolveFocusRegion(focus, () -> data);
                regions.put(region.getLoadKey(), region);
            }
        }
        return Map.copyOf(regions);
    }

    private static long key(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    public static final class ReadSession {
        private final ReadOptions options;

        private ReadSession(ReadOptions options) {
            this.options = options;
        }

        public Optional<BiomeEnvironment> resolve(int blockX, int worldY, int blockZ, boolean surface) {
            if (blockX >> 4 != options.chunkX() || blockZ >> 4 != options.chunkZ()) {
                throw new IllegalArgumentException("Saved biome read coordinates must remain inside the prepared chunk");
            }
            SavedBiomeRuntime runtime = options.runtime();
            runtime.consumption.readLock().lock();
            try {
                runtime.requireOpen();
                return runtime.resolve(options.query(), blockX, worldY, blockZ,
                        surface ? QueryKind.SURFACE : QueryKind.VOLUME);
            } finally {
                runtime.consumption.readLock().unlock();
            }
        }
    }

    private record ReadOptions(SavedBiomeRuntime runtime, PreparedQuery query, int chunkX, int chunkZ) {
    }

    private record PreparedQuery(Optional<SavedBiomeChunk> chunk,
                                 Map<SavedBiomeChunk.Cell, BiomeEnvironment> environments,
                                 Map<SavedBiomeChunk.Cell, SavedBiomeUnavailableException> cellFailures,
                                 SavedBiomeUnavailableException failure, long estimatedBytes, long spawnOwner) {
    }

    private static final class PendingQuery {
        private final CompletableFuture<PreparedQuery> result = new CompletableFuture<>();
        private boolean invalidated;
        private boolean skipCache;
    }

    private enum QueryKind {
        SURFACE, CAVE_BASE, VOLUME
    }

    private record Definitions(IrisData data, IrisDimension dimension, Map<String, String> nativeDerivatives,
                               Map<String, IrisRegion> focusRegions, SubterrainPlanner subterrainPlanner) {
        private BiomeEnvironment environment(SavedBiomeChunk.Cell cell) {
            IrisBiome biome = data.getBiomeLoader().load(cell.biomeKey());
            IrisRegion region = data.getRegionLoader().load(cell.regionKey());
            if (region == null) {
                region = focusRegions.get(cell.regionKey());
            }
            if (biome == null || region == null) {
                throw new SavedBiomeUnavailableException("Historical biome " + cell.biomeKey() + " in region "
                        + cell.regionKey() + " is no longer supported for generation " + cell.activationId()
                        + ". Its terrain remains saved, but its Iris biome rules cannot run.", false);
            }
            return new BiomeEnvironment(cell.activationId(), biome, region, dimension, data);
        }
    }
}
