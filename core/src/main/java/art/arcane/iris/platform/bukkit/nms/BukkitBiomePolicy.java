package art.arcane.iris.platform.bukkit.nms;

import art.arcane.volmlib.nativelib.terrain.NativeBiomeRegistry;
import art.arcane.volmlib.nativelib.terrain.NativeBiomeSourcePolicy;
import java.util.function.IntUnaryOperator;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.generation.hydrology.grid.GridCompute;
import art.arcane.iris.generation.runtime.DimensionStackContext;
import art.arcane.iris.generation.runtime.DimensionStackLayout;
import art.arcane.iris.generation.runtime.DimensionTerrainContext;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationCounter;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.generation.runtime.GenerationSessionException;
import art.arcane.iris.generation.runtime.GenerationSessionLease;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.locator.BiomeSearchFilter;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.structure.nativegen.LandBiomeHolders;
import art.arcane.iris.structure.nativegen.NativeStructureGround;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.cache.CacheKey;
import com.github.benmanes.caffeine.cache.Caffeine;
import art.arcane.volmlib.util.math.RNG;
import org.bukkit.block.Biome;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.Objects;

public final class BukkitBiomePolicy<H, V> implements NativeBiomeSourcePolicy<H> {
    private static final int NOISE_BIOME_CACHE_MAX = 262144;
    private static final int STRONGHOLD_RING_SEARCH_Y = 0;
    private static final int STRONGHOLD_RING_SEARCH_RADIUS = 112;
    private static final int STRONGHOLD_RING_SEARCH_QUART_STEP = 4;

    private final RNG biomeRng;
    private final Engine engine;
    private final NativeBiomeRegistry<H, V> biomeCustomRegistry;
    private final NativeBiomeRegistry<H, V> biomeRegistry;
    private final Supplier<NativeBiomeRegistry<H, V>> possibleBiomeRegistry;
    private final H fallbackBiome;
    private final LandBiomeHolders<H> landBiomes;
    private final ConcurrentMap<RuntimeNoiseKey, H> noiseBiomeCache = biomeCache();
    private final ConcurrentMap<RuntimeNoiseKey, H> structureBiomeCache = biomeCache();
    private final ConcurrentMap<RuntimeColumnKey, H> surfaceStructureBiomeCache = biomeCache();
    private final ConcurrentMap<RuntimeColumnKey, H> naturalSurfaceStructureBiomeCache = biomeCache();
    private final ConcurrentHashMap<Integer, RuntimeBiomeState<H, V>> runtimeBiomeStates = new ConcurrentHashMap<>();

    private static <K, V> ConcurrentMap<K, V> biomeCache() {
        var builder = Caffeine.newBuilder().maximumSize(NOISE_BIOME_CACHE_MAX);
        if (GenerationCounter.ENABLED) {
            builder.evictionListener((key, value, cause) -> GenerationCounter.BIOME_CACHE_EVICTIONS.increment());
        }
        return builder.<K, V>build().asMap();
    }

    private static <K, V> V cached(ConcurrentMap<K, V> cache, K key) {
        V value = cache.get(key);
        if (GenerationCounter.ENABLED) {
            if (value == null) GenerationCounter.BIOME_CACHE_MISSES.increment();
            else GenerationCounter.BIOME_CACHE_HITS.increment();
        }
        return value;
    }

    public BukkitBiomePolicy(RuntimeOptions<H, V> options, NativeBiomeRegistry<H, V> registry) {
        Engine engine = options.engine();
        this.engine = engine;
        this.possibleBiomeRegistry = options.possibleBiomeRegistry();
        this.biomeRng = new RNG(options.seed());
        this.biomeCustomRegistry = registry;
        this.biomeRegistry = biomeCustomRegistry;
        this.fallbackBiome = resolveFallbackBiome(this.biomeRegistry, this.biomeCustomRegistry);
        this.landBiomes = new LandBiomeHolders<>(key -> resolveBiomeHolder(this.biomeRegistry, key));
        if (engine instanceof IrisEngine irisEngine) {
            irisEngine.addGenerationRuntimeRetirementListener(this::evictRuntimeCaches);
        }
        runtimeBiomeState();
    }

    @Override
    public boolean selectBiomeCorners(long seed, int[] cells, int count, byte[] choices) {
        return GridCompute.biomeCorners(seed, cells, count, choices);
    }

    private static <H, V> List<H> getAllBiomes(
            NativeBiomeRegistry<H, V> customRegistry,
            NativeBiomeRegistry<H, V> registry,
            Engine engine,
            boolean includeDimensionStack
    ) {
        LinkedHashSet<H> biomes = new LinkedHashSet<>();

        for (OwnedBiome ownedBiome : getHostOwnedBiomes(engine)) {
            IrisBiome i = ownedBiome.biome();
            H vanillaHolder = resolveBiomeHolder(registry, i.getStructureDerivativeKey());
            if (vanillaHolder == null) {
                throw new IllegalStateException("Iris structure biome derivative '"
                        + i.getStructureDerivativeKey() + "' is not registered for biome '" + i.getLoadKey() + "'");
            }
            biomes.add(vanillaHolder);
        }

        if (includeDimensionStack) {
            biomes.addAll(getVisibleBiomes(
                    customRegistry,
                    registry,
                    engine,
                    resolveFallbackBiome(registry, customRegistry)
            ));
        }

        if (biomes.isEmpty()) {
            throw new IllegalStateException("Iris pack '" + engine.getName()
                    + "' has no registered structure biomes");
        }
        return new ArrayList<>(biomes);
    }

    private static <H, V> List<H> getVisibleBiomes(
            NativeBiomeRegistry<H, V> customRegistry,
            NativeBiomeRegistry<H, V> registry,
            Engine engine,
            H fallback
    ) {
        LinkedHashSet<H> biomes = new LinkedHashSet<>();
        boolean fallbackPossible = false;
        for (OwnedBiome ownedBiome : getOwnedBiomes(engine)) {
            fallbackPossible |= addVisibleBiomeHolders(biomes, customRegistry, registry, engine, ownedBiome);
        }
        if (fallbackPossible && fallback != null) {
            biomes.add(fallback);
        }
        return new ArrayList<>(biomes);
    }

    private static <H, V> boolean addVisibleBiomeHolders(
            Set<H> biomes,
            NativeBiomeRegistry<H, V> customRegistry,
            NativeBiomeRegistry<H, V> registry,
            Engine engine,
            OwnedBiome ownedBiome
    ) {
        IrisBiome irisBiome = ownedBiome.biome();
        if (irisBiome.isCustom()) {
            for (IrisBiomeCustom customBiome : irisBiome.getCustomDerivitives()) {
                H customHolder = resolveCustomBiomeHolder(
                        customRegistry, engine, ownedBiome.dimension(), customBiome.getId());
                if (customHolder == null) {
                    throw new IllegalStateException("Iris custom visible biome '"
                            + customBiomeKey(ownedBiome.dimension(), customBiome.getId())
                            + "' is not registered");
                }
                biomes.add(customHolder);
            }
            return false;
        }
        boolean fallbackPossible = !addVisibleBiomeHolder(biomes, registry, irisBiome.getDerivativeKey());
        for (String scatter : irisBiome.getBiomeScatter()) {
            fallbackPossible |= !addVisibleBiomeHolder(biomes, registry, scatter);
        }
        for (String scatter : irisBiome.getBiomeSkyScatter()) {
            fallbackPossible |= !addVisibleBiomeHolder(biomes, registry, scatter);
        }
        return fallbackPossible;
    }

    private static <H, V> boolean addVisibleBiomeHolder(
            Set<H> biomes,
            NativeBiomeRegistry<H, V> registry,
            String biomeKey
    ) {
        H holder = resolveBiomeHolder(registry, biomeKey);
        if (holder == null) {
            return false;
        }
        biomes.add(holder);
        return true;
    }

    @SuppressWarnings("unchecked")

    @Override
    public Set<H> possibleBiomes() {
        return possibleBiomes(true);
    }

    public Set<H> possibleStructureBiomes() {
        return possibleBiomes(false);
    }

    private Set<H> possibleBiomes(boolean includeDimensionStack) {
        GenerationSessionLease lease = tryAcquireGenerationLease("bukkit_possible_biomes");
        if (lease == null) {
            throw new IllegalStateException("Iris possible biome lookup was rejected during an engine transition");
        }
        try (lease; IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
            if (!isRuntimeAvailable()) {
                throw new IllegalStateException("Iris possible biome lookup has no active engine runtime");
            }
            runtimeBiomeState();
            NativeBiomeRegistry<H, V> customRegistry = biomeCustomRegistry;
            NativeBiomeRegistry<H, V> worldRegistry = Objects.requireNonNull(possibleBiomeRegistry.get(), "possible biome registry");
            Set<H> biomes = new HashSet<>(getAllBiomes(
                    customRegistry, worldRegistry, engine, includeDimensionStack));
            if (includeDimensionStack) {
                biomes.addAll(new LandBiomeHolders<>(key -> resolveBiomeHolder(worldRegistry, key)).possible(engine.getCacheID(), land()));
            }
            return Set.copyOf(biomes);
        }
    }

    private KMap<String, H> fillCustomBiomes(NativeBiomeRegistry<H, V> customRegistry, Engine engine, H fallback) {
        KMap<String, H> m = new KMap<>();
        if (customRegistry == null) {
            return m;
        }

        for (OwnedBiome ownedBiome : getOwnedBiomes(engine)) {
            IrisBiome i = ownedBiome.biome();
            if (i.isCustom()) {
                for (IrisBiomeCustom j : i.getCustomDerivitives()) {
                    String key = customBiomeKey(ownedBiome.dimension(), j.getId());
                    H holder = resolveCustomBiomeHolder(
                            customRegistry, engine, ownedBiome.dimension(), j.getId());
                    if (holder == null) {
                        if (fallback != null) {
                            m.put(key, fallback);
                        }
                        IrisLogging.error("Cannot find biome for IrisBiomeCustom " + key
                                + " from engine " + engine.getName());
                        continue;
                    }
                    m.put(key, holder);
                }
            }
        }

        return m;
    }

    private Map<V, H> fillVanillaSpawnBiomes(NativeBiomeRegistry<H, V> customRegistry, NativeBiomeRegistry<H, V> registry, Engine engine) {
        IdentityHashMap<V, H> spawnBiomes = new IdentityHashMap<>();
        if (customRegistry == null || registry == null) {
            return Collections.unmodifiableMap(spawnBiomes);
        }

        for (OwnedBiome ownedBiome : getOwnedBiomes(engine)) {
            IrisBiome irisBiome = ownedBiome.biome();
            if (!irisBiome.isCustom()) {
                continue;
            }
            H vanillaHolder = registry.lookup(irisBiome.getVanillaDerivative());
            if (vanillaHolder == null) {
                continue;
            }
            for (IrisBiomeCustom customBiome : irisBiome.getCustomDerivitives()) {
                H customHolder = resolveCustomBiomeHolder(
                        customRegistry, engine, ownedBiome.dimension(), customBiome.getId());
                if (customHolder != null) {
                    spawnBiomes.putIfAbsent(customRegistry.value(customHolder), vanillaHolder);
                }
            }
        }

        return Collections.unmodifiableMap(spawnBiomes);
    }

    public H getRetainedVanillaSpawnBiome(String derivativeKey) {
        return resolveBiomeHolder(biomeRegistry, derivativeKey);
    }

    public H getVanillaSpawnBiome(H biome) {
        if (biome == null) {
            return null;
        }
        GenerationSessionLease lease = tryAcquireGenerationLease("bukkit_spawn_biome");
        if (lease == null) {
            return null;
        }
        try (lease; IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
            if (!isRuntimeAvailable()) {
                return null;
            }
            return runtimeBiomeState().vanillaSpawnBiomes().get(biomeRegistry.value(biome));
        }
    }

    public H getVisibleSurfaceBiome(int blockX, int blockZ) {
        GenerationSessionLease lease = tryAcquireGenerationLease("bukkit_surface_spawn_biome");
        if (lease == null) {
            return null;
        }
        try (lease; IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
            if (!isRuntimeAvailable()) {
                return null;
            }
            runtimeBiomeState();
            int quartX = ((blockX) >> 2);
            int quartZ = ((blockZ) >> 2);
            int sampleX = ((quartX) << 2);
            int sampleZ = ((quartZ) << 2);
            boolean cacheable = isBiomeCacheable(engine, sampleX, sampleZ);
            DimensionStackContext stackContext = engine.getDimensionStackContext();
            DimensionStackLayout.Layer layer = stackContext == null
                    ? null
                    : stackContext.getLayout(sampleX, sampleZ).surfaceLayer();
            int internalY = layer == null
                    ? Engine.hostHeight(engine, sampleX, sampleZ, true)
                    : layer.clippedSurfaceY();
            int quartY = ((internalY + engine.getWorld().minHeight()) >> 2);
            return getVisibleNoiseBiomeWithActiveGenerationLease(
                    quartX, quartY, quartZ, null, cacheable);
        }
    }

    @Override
    public H getNoiseBiome(int x, int y, int z) {
        int blockX = x << 2;
        int blockZ = z << 2;
        try (GenerationHistoryRuntimeRouter.CoordinateScope historyScope =
                     openHistoryCoordinateScope(blockX, blockZ, "bukkit_structure_biome");
             GenerationSessionLease lease = requireGenerationLease(
                     "bukkit_structure_biome",
                     "Iris structure biome lookup was rejected during an engine transition")) {
            if (!isRuntimeAvailable()) {
                throw new IllegalStateException("Iris structure biome lookup has no active engine runtime");
            }
            if (NativeStructureGround.refuses(engine, blockX, y << 2, blockZ)) {
                return landBiomes.nowhere();
            }
            try (IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
                return getStructureNoiseBiomeWithActiveGenerationLease(x, y, z);
            }
        }
    }

    private H getStructureNoiseBiomeWithActiveGenerationLease(int x, int y, int z) {
        if (isGuaranteedSurfaceBiome(y)) {
            return getSurfaceStructureBiomeHolder(x, z);
        }

        boolean cacheable = isBiomeCacheable(x, z);
        RuntimeNoiseKey cacheKey = new RuntimeNoiseKey(
                engine.getCacheID(), packNoiseKey(x, y, z));
        if (cacheable) {
            H cachedHolder = cached(structureBiomeCache, cacheKey);
            if (cachedHolder != null) {
                return cachedHolder;
            }
        }

        H resolvedHolder;
        try {
            resolvedHolder = ProvisionalSampling.memoizable(() -> resolveStructureBiomeHolder(x, y, z));
        } catch (ProvisionalSampling.Unmemoizable provisional) {
            return provisional.value();
        }
        if (!cacheable) {
            return resolvedHolder;
        }
        H existingHolder = structureBiomeCache.putIfAbsent(cacheKey, resolvedHolder);
        if (existingHolder != null) {
            return existingHolder;
        }

        return resolvedHolder;
    }

    @Override
    public BiomeLocation<H> findBiomeHorizontal(HorizontalQuery<H> query) {
        int x = query.x();
        int y = query.y();
        int z = query.z();
        int searchRadius = query.radius();
        Predicate<H> allowed = query.allowed();
        IntUnaryOperator random = query.random();
        int quartStep = horizontalBiomeSearchQuartStep(y, searchRadius);
        if (quartStep == 1) {
            return query.fallback().get();
        }
        GenerationSessionLease lease = tryAcquireGenerationLease("bukkit_structure_ring_biome");
        if (lease == null) {
            throw new IllegalStateException("Iris structure ring biome lookup was rejected during an engine transition");
        }
        try (lease; IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
            if (!isRuntimeAvailable()) {
                throw new IllegalStateException("Iris structure ring biome lookup has no active engine runtime");
            }
            return findNaturalSurfaceBiomeHorizontal(
                    x, y, z, searchRadius, quartStep, allowed, random);
        }
    }

    @Override
    public BiomeLocation<H> findClosestBiome3d(ClosestQuery<H> query) {
        GenerationSessionLease lease = tryAcquireGenerationLease("bukkit_locate_visible_biome");
        if (lease == null) {
            throw new IllegalStateException("Iris visible biome search was rejected during an engine transition");
        }
        try (lease; IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
            prepareVisibleBiomeBatch();
            Set<H> candidates = landBiomes.possible(engine.getCacheID(), land());
            candidates.addAll(getVisibleBiomes(biomeCustomRegistry, biomeRegistry, engine, fallbackBiome));
            candidates.removeIf(query.allowed().negate());
            if (candidates.isEmpty()) {
                return null;
            }
            DimensionStackContext stackContext = engine.getDimensionStackContext();
            if (stackContext != null) {
                return query.search().search(candidates, (blockX, blockZ) -> visibleColumn(stackContext, blockX, blockZ));
            }
            BiomeSearchFilter filter = BiomeSearchFilter.of(engine, searchBiomeKeys(candidates));
            return query.search().search(candidates, (blockX, blockZ) -> visibleColumn(filter, blockX, blockZ));
        }
    }

    private Column<H> visibleColumn(DimensionStackContext context, int blockX, int blockZ) {
        int quartX = blockX >> 2;
        int quartZ = blockZ >> 2;
        DimensionStackLayout stackLayout = context.sample(quartX << 2, quartZ << 2);
        return blockY -> resolveVisibleBiomeHolder(quartX, blockY >> 2, quartZ, null, stackLayout);
    }

    private Column<H> visibleColumn(BiomeSearchFilter filter, int blockX, int blockZ) {
        int quartX = blockX >> 2;
        int quartZ = blockZ >> 2;
        int minHeight = engine.getWorld().minHeight();
        if (landBiomes.nowhere(engine.getCacheID(), land(), quartX << 2, quartZ << 2) != null) {
            return blockY -> locateVisibleBiomeHolder(quartX, blockY >> 2, quartZ);
        }
        BiomeSearchFilter.Column column = filter.column(quartX << 2, quartZ << 2);
        return blockY -> column.admits(((blockY >> 2) << 2) - minHeight)
                ? locateVisibleBiomeHolder(quartX, blockY >> 2, quartZ)
                : null;
    }

    private H locateVisibleBiomeHolder(int quartX, int quartY, int quartZ) {
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored = openHistoryCoordinateScope(
                quartX << 2, quartZ << 2, "bukkit_locate_visible_biome")) {
            return resolveVisibleBiomeHolder(quartX, quartY, quartZ, null);
        }
    }

    private Set<String> searchBiomeKeys(Set<H> candidates) {
        H fallback = getFallbackBiome();
        Set<String> keys = new HashSet<>();
        for (OwnedBiome ownedBiome : getHostOwnedBiomes(engine)) {
            Set<H> holders = new HashSet<>();
            if (addVisibleBiomeHolders(holders, biomeCustomRegistry, biomeRegistry, engine, ownedBiome)) {
                holders.add(fallback);
            }
            if (!Collections.disjoint(holders, candidates)) {
                keys.add(ownedBiome.biome().getLoadKey());
            }
        }
        return keys;
    }

    public static int horizontalBiomeSearchQuartStep(int blockY, int searchRadius) {
        return blockY == STRONGHOLD_RING_SEARCH_Y && searchRadius == STRONGHOLD_RING_SEARCH_RADIUS
                ? STRONGHOLD_RING_SEARCH_QUART_STEP
                : 1;
    }

    @Override
    public Set<H> getBiomesWithin(NearbyQuery<H> query) {
        int x = query.x();
        int y = query.y();
        int z = query.z();
        int radius = query.radius();
        GenerationSessionLease lease = tryAcquireGenerationLease("bukkit_biomes_within");
        if (lease == null) {
            throw new IllegalStateException("Iris biome radius lookup was rejected during an engine transition");
        }
        try (lease; IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
            if (!isRuntimeAvailable()) {
                throw new IllegalStateException("Iris biome radius lookup has no active engine runtime");
            }
            int minQuartY = ((y - radius) >> 2);
            boolean monumentQuery = radius == 29
                    && y == engine.getMinHeight() + engine.getDimension().getFluidHeight();
            if (!monumentQuery && !isGuaranteedSurfaceBiome(minQuartY)) {
                return query.fallback().get();
            }
            int minQuartX = ((x - radius) >> 2);
            int maxQuartX = ((x + radius) >> 2);
            int minQuartZ = ((z - radius) >> 2);
            int maxQuartZ = ((z + radius) >> 2);
            int columns = (maxQuartX - minQuartX + 1) * (maxQuartZ - minQuartZ + 1);
            Set<H> biomes = new HashSet<>(columns);
            for (int quartZ = minQuartZ; quartZ <= maxQuartZ; quartZ++) {
                for (int quartX = minQuartX; quartX <= maxQuartX; quartX++) {
                    biomes.add(getSurfaceStructureBiomeHolder(quartX, quartZ));
                }
            }
            return biomes;
        }
    }

    private H getSurfaceStructureBiomeHolder(int x, int z) {
        int blockX = x << 2;
        int blockZ = z << 2;
        try (GenerationHistoryRuntimeRouter.CoordinateScope historyScope =
                     openHistoryCoordinateScope(blockX, blockZ, "bukkit_surface_structure_biome")) {
            RuntimeColumnKey columnKey = new RuntimeColumnKey(
                    engine.getCacheID(), packColumnKey(x, z));
            H surfaceHolder = cached(surfaceStructureBiomeCache, columnKey);
            if (surfaceHolder != null) {
                return surfaceHolder;
            }
            H resolvedSurfaceHolder;
            try {
                resolvedSurfaceHolder = ProvisionalSampling.memoizable(() -> resolveSurfaceStructureBiomeHolder(x, z));
            } catch (ProvisionalSampling.Unmemoizable provisional) {
                return provisional.value();
            }
            H existingSurfaceHolder = surfaceStructureBiomeCache.putIfAbsent(
                    columnKey, resolvedSurfaceHolder);
            if (existingSurfaceHolder != null) {
                return existingSurfaceHolder;
            }
            return resolvedSurfaceHolder;
        }
    }

    private BiomeLocation<H> findNaturalSurfaceBiomeHorizontal(
            int x,
            int y,
            int z,
            int searchRadius,
            int quartStep,
            Predicate<H> allowed,
            IntUnaryOperator random
    ) {
        int centerQuartX = ((x) >> 2);
        int centerQuartZ = ((z) >> 2);
        int quartRadius = ((searchRadius) >> 2);
        BiomeLocation<H> selected = null;
        int matches = 0;
        for (int radius = 0; radius <= quartRadius; radius += quartStep) {
            for (int offsetZ = -radius; offsetZ <= radius; offsetZ += quartStep) {
                for (int offsetX = -radius; offsetX <= radius; offsetX += quartStep) {
                    int quartX = centerQuartX + offsetX;
                    int quartZ = centerQuartZ + offsetZ;
                    H holder = getNaturalSurfaceStructureBiomeHolder(quartX, quartZ);
                    if (!allowed.test(holder)) {
                        continue;
                    }
                    if (selected == null || random.applyAsInt(matches + 1) == 0) {
                        selected = new BiomeLocation<>(quartX << 2, y, quartZ << 2, holder);
                    }
                    matches++;
                }
            }
        }
        return selected;
    }

    private H getNaturalSurfaceStructureBiomeHolder(int x, int z) {
        int blockX = x << 2;
        int blockZ = z << 2;
        try (GenerationHistoryRuntimeRouter.CoordinateScope historyScope =
                     openHistoryCoordinateScope(blockX, blockZ, "bukkit_natural_structure_biome")) {
            RuntimeColumnKey columnKey = new RuntimeColumnKey(
                    engine.getCacheID(), packColumnKey(x, z));
            H cachedHolder = cached(naturalSurfaceStructureBiomeCache, columnKey);
            if (cachedHolder != null) {
                return cachedHolder;
            }
            H resolvedHolder;
            try {
                resolvedHolder = ProvisionalSampling.memoizable(() -> resolveNaturalSurfaceStructureBiomeHolder(x, z));
            } catch (ProvisionalSampling.Unmemoizable provisional) {
                return provisional.value();
            }
            H existingHolder = naturalSurfaceStructureBiomeCache.putIfAbsent(
                    columnKey, resolvedHolder);
            if (existingHolder != null) {
                return existingHolder;
            }
            return resolvedHolder;
        }
    }

    private boolean isGuaranteedSurfaceBiome(int quartY) {
        if (engine == null || engine.isClosed() || engine.getComplex() == null) {
            return false;
        }
        if (engine.getDimension().allowsSubterrainFeatures()
                && engine.getDimension().getSubterrainFeatures() != null && !engine.getDimension().getSubterrainFeatures().isEmpty()) {
            return false;
        }
        int worldMinHeight = engine.getWorld().minHeight();
        int internalY = (quartY << 2) - worldMinHeight;
        int caveSwitchInternalY = Math.max(-8 - worldMinHeight, 40);
        return internalY > caveSwitchInternalY;
    }

    private H resolveSurfaceStructureBiomeHolder(int x, int z) {
        int blockX = x << 2;
        int blockZ = z << 2;
        H nowhere = landBiomes.nowhere(engine.getCacheID(), land(), blockX, blockZ);
        if (nowhere != null) {
            return nowhere;
        }
        IrisBiome irisBiome = resolveSurfaceStructureBiome(engine, blockX, blockZ);
        if (irisBiome == null) {
            throw new IllegalStateException("Iris returned no surface structure biome at block "
                    + blockX + "," + blockZ);
        }
        H holder = resolveBiomeHolder(biomeRegistry, irisBiome.getStructureDerivativeKey());
        if (holder == null) {
            throw new IllegalStateException("Iris structure biome derivative '"
                    + irisBiome.getStructureDerivativeKey() + "' is not registered at block "
                    + blockX + "," + blockZ);
        }
        return holder;
    }

    private H resolveNaturalSurfaceStructureBiomeHolder(int x, int z) {
        int blockX = x << 2;
        int blockZ = z << 2;
        H nowhere = landBiomes.nowhere(engine.getCacheID(), land(), blockX, blockZ);
        if (nowhere != null) {
            return nowhere;
        }
        IrisBiome irisBiome = engine.getComplex().getNaturalTrueBiomeStream().get(blockX, blockZ);
        if (irisBiome == null) {
            throw new IllegalStateException("Iris returned no natural structure biome at block "
                    + blockX + "," + blockZ);
        }
        H holder = resolveBiomeHolder(biomeRegistry, irisBiome.getStructureDerivativeKey());
        if (holder == null) {
            throw new IllegalStateException("Iris natural structure biome derivative '"
                    + irisBiome.getStructureDerivativeKey() + "' is not registered at block "
                    + blockX + "," + blockZ);
        }
        return holder;
    }

    public H getVisibleNoiseBiome(int x, int y, int z) {
        try (GenerationHistoryRuntimeRouter.CoordinateScope historyScope = openHistoryCoordinateScope(
                     x << 2, z << 2, "bukkit_visible_biome");
             GenerationSessionLease lease = requireGenerationLease(
                     "bukkit_visible_biome",
                     "Iris visible biome lookup was rejected during an engine transition");
             IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
            prepareVisibleBiomeBatch();
            return getVisibleNoiseBiomeWithActiveGenerationLease(x, y, z);
        }
    }

    public void prepareVisibleBiomeBatch() {
        if (!isRuntimeAvailable()) {
            throw new IllegalStateException("Iris visible biome lookup has no active engine runtime");
        }
        runtimeBiomeState();
    }

    public H getVisibleNoiseBiomeWithActiveGenerationLease(
            int x,
            int y,
            int z
    ) {
        return getVisibleNoiseBiomeWithActiveGenerationLease(x, y, z, null);
    }

    public H getVisibleNoiseBiomeWithActiveGenerationLease(
            int x,
            int y,
            int z,
            IrisDimensionCarvingResolver.State resolverState
    ) {
        boolean cacheable = isBiomeCacheable(x, z);
        return getVisibleNoiseBiomeWithActiveGenerationLease(
                x, y, z, resolverState, cacheable);
    }

    private H getVisibleNoiseBiomeWithActiveGenerationLease(
            int x,
            int y,
            int z,
            IrisDimensionCarvingResolver.State resolverState,
            boolean cacheable
    ) {
        RuntimeNoiseKey cacheKey = new RuntimeNoiseKey(
                engine.getCacheID(), packNoiseKey(x, y, z));
        if (cacheable) {
            H cachedHolder = cached(noiseBiomeCache, cacheKey);
            if (cachedHolder != null) {
                return cachedHolder;
            }
        }

        H resolvedHolder;
        try {
            resolvedHolder = ProvisionalSampling.memoizable(() -> resolveVisibleBiomeHolder(x, y, z, resolverState));
        } catch (ProvisionalSampling.Unmemoizable provisional) {
            return provisional.value();
        }
        if (!cacheable) {
            return resolvedHolder;
        }
        H existingHolder = noiseBiomeCache.putIfAbsent(cacheKey, resolvedHolder);
        if (existingHolder != null) {
            return existingHolder;
        }

        return resolvedHolder;
    }

    private boolean isBiomeCacheable(int quartX, int quartZ) {
        return isBiomeCacheable(
                engine,
                ((quartX) << 2),
                ((quartZ) << 2)
        );
    }

    public static boolean isBiomeCacheable(Engine engine, int blockX, int blockZ) {
        return !engine.answersFromNaturalTerrain(blockX, blockZ);
    }

    private GenerationSessionLease tryAcquireGenerationLease(String operation) {
        if (engine.isClosed()) {
            return null;
        }
        try {
            return engine.acquireGenerationLease(operation);
        } catch (GenerationSessionException e) {
            if (engine.isClosing() || e.isExpectedTeardown()) {
                return null;
            }
            throw new IllegalStateException("Iris biome source could not acquire generation session for "
                    + operation + ".", e);
        }
    }

    private GenerationSessionLease requireGenerationLease(String operation, String rejectionMessage) {
        GenerationSessionLease lease = tryAcquireGenerationLease(operation);
        if (lease == null) {
            throw new IllegalStateException(rejectionMessage);
        }
        return lease;
    }

    private LandRuntime land() {
        return engine.getComplex().getLand();
    }

    private boolean isRuntimeAvailable() {
        return !engine.isClosed() && engine.getComplex() != null;
    }

    private GenerationHistoryRuntimeRouter.CoordinateScope openHistoryCoordinateScope(
            int blockX,
            int blockZ,
            String operation
    ) {
        if (!(engine instanceof IrisEngine irisEngine)) {
            return null;
        }
        try {
            return irisEngine.openGenerationHistoryCoordinateScope(blockX, blockZ);
        } catch (IOException failure) {
            throw new IllegalStateException("Iris " + operation
                    + " could not route generation history at "
                    + blockX + "," + blockZ + ".", failure);
        }
    }

    private void evictRuntimeCaches(int runtimeId) {
        runtimeBiomeStates.remove(runtimeId);
        landBiomes.evictRuntime(runtimeId);
        noiseBiomeCache.keySet().removeIf(key -> key.runtimeId() == runtimeId);
        structureBiomeCache.keySet().removeIf(key -> key.runtimeId() == runtimeId);
        surfaceStructureBiomeCache.keySet().removeIf(key -> key.runtimeId() == runtimeId);
        naturalSurfaceStructureBiomeCache.keySet().removeIf(key -> key.runtimeId() == runtimeId);
    }

    private RuntimeBiomeState<H, V> runtimeBiomeState() {
        IrisDimension dimension = engine.getDimension();
        int runtimeId = engine.getCacheID();
        RuntimeBiomeState<H, V> existing = runtimeBiomeStates.get(runtimeId);
        if (existing != null) {
            if (existing.dimension() != dimension) {
                throw new IllegalStateException("Iris biome runtime cache ID is shared by different dimensions.");
            }
            return existing;
        }
        synchronized (runtimeBiomeStates) {
            existing = runtimeBiomeStates.get(runtimeId);
            if (existing != null) {
                if (existing.dimension() != dimension) {
                    throw new IllegalStateException("Iris biome runtime cache ID is shared by different dimensions.");
                }
                return existing;
            }
            KMap<String, H> refreshedCustomBiomes = fillCustomBiomes(
                    biomeCustomRegistry, engine, fallbackBiome);
            Map<V, H> refreshedSpawnBiomes = fillVanillaSpawnBiomes(
                    biomeCustomRegistry, biomeRegistry, engine);
            RuntimeBiomeState<H, V> created = new RuntimeBiomeState<>(
                    dimension,
                    refreshedCustomBiomes,
                    refreshedSpawnBiomes);
            runtimeBiomeStates.put(runtimeId, created);
            return created;
        }
    }

    private H resolveStructureBiomeHolder(int x, int y, int z) {
        H nowhere = landBiomes.nowhere(engine.getCacheID(), land(), x << 2, z << 2);
        if (nowhere != null) {
            return nowhere;
        }
        BiomeResolution resolution = resolveStructureBiomeResolution(x, y, z);
        if (resolution == null) {
            throw new IllegalStateException("Iris returned no structure biome at quart "
                    + x + "," + y + "," + z);
        }

        H holder = resolveBiomeHolder(
                biomeRegistry, resolution.irisBiome.getStructureDerivativeKey());
        if (holder == null) {
            throw new IllegalStateException("Iris structure biome derivative '"
                    + resolution.irisBiome.getStructureDerivativeKey() + "' is not registered at block "
                    + resolution.blockX + "," + resolution.blockY + "," + resolution.blockZ);
        }
        return holder;
    }

    private H resolveVisibleBiomeHolder(
            int x,
            int y,
            int z,
            IrisDimensionCarvingResolver.State resolverState
    ) {
        return resolveVisibleBiomeHolder(x, y, z, resolverState, null, null);
    }

    private H resolveVisibleBiomeHolder(
            int x,
            int y,
            int z,
            IrisDimensionCarvingResolver.State resolverState,
            DimensionStackLayout stackLayout
    ) {
        return resolveVisibleBiomeHolder(x, y, z, resolverState, stackLayout, null);
    }

    private H resolveVisibleBiomeHolder(
            int x,
            int y,
            int z,
            IrisDimensionCarvingResolver.State resolverState,
            DimensionStackLayout stackLayout,
            ChunkResolution chunk
    ) {
        int blockX = x << 2;
        int blockY = y << 2;
        int blockZ = z << 2;
        IrisComplex complex = chunk == null ? engine.getComplex() : chunk.complex;
        Optional<String> historicalKey = complex.historicalPhysicalBiomeKeyAt(
                blockX, blockY, blockZ);
        if (historicalKey.isPresent()) {
            return resolvePhysicalBiomeHolder(historicalKey.get());
        }
        H land = chunk == null ? landBiomes.at(engine.getCacheID(), complex.getLand(), blockX, blockY, blockZ)
                : chunk.land == null ? null : chunk.land.at(x & 3, blockY, z & 3);
        if (land != null) {
            return land;
        }
        BiomeResolution resolution = resolveBiomeResolution(
                x, y, z, resolverState, true, stackLayout, chunk);
        if (resolution == null) {
            return getFallbackBiome();
        }

        return resolveVisibleBiomeHolder(resolution, chunk);
    }

    private H resolveVisibleBiomeHolder(BiomeResolution resolution, ChunkResolution chunk) {
        if (resolution.irisBiome.isCustom()) {
            return resolveCustomHolder(resolution, chunk);
        }

        Biome vanillaBiome = resolution.underground
                ? resolution.irisBiome.getGroundBiome(biomeRng, engine, resolution.blockX, resolution.blockY, resolution.blockZ)
                : resolution.irisBiome.getSkyBiome(biomeRng, engine, resolution.blockX, resolution.blockY, resolution.blockZ);
        H holder = biomeRegistry.lookup(vanillaBiome);
        if (holder != null) {
            return holder;
        }

        return getFallbackBiome();
    }

    private H resolveCustomHolder(BiomeResolution resolution, ChunkResolution chunk) {
        IrisBiomeCustom customBiome = resolution.irisBiome.getCustomBiome(biomeRng, engine, resolution.blockX, resolution.blockY, resolution.blockZ);
        if (customBiome != null) {
            H holder = chunk == null
                    ? runtimeBiomeState().customBiomes().get(customBiomeKey(resolution.dimension, customBiome.getId()))
                    : chunk.customHolder(resolution.dimension, customBiome);
            if (holder != null) {
                return holder;
            }
        }

        return getFallbackBiome();
    }

    private BiomeResolution resolveStructureBiomeResolution(int x, int y, int z) {
        return resolveBiomeResolution(x, y, z, null, false, null, null);
    }

    private H resolvePhysicalBiomeHolder(String physicalKey) {
        H holder = resolveBiomeHolder(biomeCustomRegistry, physicalKey);
        if (holder == null) {
            holder = resolveBiomeHolder(biomeRegistry, physicalKey);
        }
        if (holder == null) {
            throw new IllegalStateException("Historical Iris biome '" + physicalKey
                    + "' is not registered in the active world registry.");
        }
        return holder;
    }

    private BiomeResolution resolveBiomeResolution(
            int x,
            int y,
            int z,
            IrisDimensionCarvingResolver.State resolverState,
            boolean includeDimensionStack,
            DimensionStackLayout stackLayout,
            ChunkResolution chunk
    ) {
        if (engine == null || engine.isClosed()) {
            return null;
        }

        if ((chunk == null ? engine.getComplex() : chunk.complex) == null) {
            return null;
        }

        int blockX = x << 2;
        int blockZ = z << 2;
        int blockY = y << 2;
        int worldMinHeight = chunk == null ? engine.getWorld().minHeight() : chunk.worldMinHeight;
        int internalY = blockY - worldMinHeight;
        int caveSwitchInternalY = Math.max(-8 - worldMinHeight, 40);
        IrisBiome featureBiome = chunk != null && !chunk.subterrain
                ? null : engine.getSubterrainBiome(blockX, internalY, blockZ);
        if (featureBiome != null) {
            return new BiomeResolution(featureBiome, true, chunk == null ? engine.getDimension() : chunk.dimension,
                    blockX, blockY, blockZ);
        }
        DimensionStackLayout.Layer stackLayer = includeDimensionStack
                ? stackLayout == null
                        ? resolveDimensionStackLayer(
                                chunk == null ? engine.getDimensionStackContext() : chunk.stackContext,
                                blockX, internalY, blockZ)
                        : stackLayout.layerAt(internalY)
                : null;
        IrisDimension owningDimension = stackLayer == null
                ? chunk == null ? engine.getDimension() : chunk.dimension
                : stackLayer.terrainContext().getDimension();
        if (stackLayer != null && !stackLayer.terrainContext().isSelfReferencing()) {
            IrisBiome stackedBiome = stackLayer.biome();
            return stackedBiome == null
                    ? null
                    : new BiomeResolution(
                            stackedBiome, false, owningDimension, blockX, blockY, blockZ);
        }
        boolean deepUnderground = internalY <= caveSwitchInternalY;
        boolean underground = false;
        IrisBiome irisBiome;
        if (stackLayer != null) {
            int surfaceInternalY = stackLayer.surfaceY();
            underground = internalY <= surfaceInternalY - 8;
            irisBiome = underground
                    ? engine.getCaveBiome(
                            blockX,
                            internalY,
                            blockZ,
                            resolverState,
                            stackLayer.biome(),
                            surfaceInternalY
                    )
                    : stackLayer.biome();
        } else if (deepUnderground) {
            int surfaceInternalY = chunk == null
                    ? Engine.hostHeight(engine, blockX, blockZ, true)
                    : chunk.hostHeight(blockX, blockZ);
            underground = internalY <= surfaceInternalY - 8;
            irisBiome = underground
                    ? engine.getCaveBiome(blockX, internalY, blockZ, resolverState)
                    : hostSurfaceBiome(chunk, blockX, blockZ);
        } else {
            irisBiome = hostSurfaceBiome(chunk, blockX, blockZ);
        }
        if (irisBiome == null && underground) {
            irisBiome = stackLayer == null
                    ? hostSurfaceBiome(chunk, blockX, blockZ)
                    : stackLayer.biome();
        }
        if (irisBiome == null) {
            return null;
        }

        return new BiomeResolution(
                irisBiome, underground, owningDimension, blockX, blockY, blockZ);
    }

    private IrisBiome hostSurfaceBiome(ChunkResolution chunk, int blockX, int blockZ) {
        return chunk == null ? engine.getHostSurfaceBiome(blockX, blockZ) : chunk.hostSurfaceBiome(blockX, blockZ);
    }

    private H getFallbackBiome() {
        if (fallbackBiome != null) {
            return fallbackBiome;
        }

        H holder = resolveFallbackBiome(biomeRegistry, biomeCustomRegistry);
        if (holder != null) {
            return holder;
        }

        throw new IllegalStateException("Unable to resolve any biome holder fallback for Iris biome source");
    }

    private static long packNoiseKey(int x, int y, int z) {
        return (((long) x & 67108863L) << 38)
                | (((long) z & 67108863L) << 12)
                | ((long) y & 4095L);
    }

    private static long packColumnKey(int x, int z) {
        return ((long) x << 32) ^ ((long) z & 4294967295L);
    }

    private static <H, V> H resolveCustomBiomeHolder(
            NativeBiomeRegistry<H, V> customRegistry,
            Engine engine,
            IrisDimension dimension,
            String customBiomeId
    ) {
        if (customRegistry == null || engine == null || dimension == null
                || customBiomeId == null || customBiomeId.isBlank()) {
            return null;
        }

        return customRegistry.lookupCustom(engine.getData().customBiomeResourceKey(dimension, customBiomeId));
    }

    public static String customBiomeKey(IrisDimension dimension, String customBiomeId) {
        return dimension.getCustomBiomeKey(customBiomeId);
    }

    private static List<OwnedBiome> getOwnedBiomes(Engine engine) {
        ArrayList<OwnedBiome> biomes = new ArrayList<>(getHostOwnedBiomes(engine));
        DimensionStackContext stackContext = engine.getDimensionStackContext();
        if (stackContext == null) {
            return biomes;
        }
        for (DimensionTerrainContext terrainContext : stackContext.getLayersBottomToTop()) {
            if (terrainContext.isSelfReferencing()) {
                continue;
            }
            IrisDimension dimension = terrainContext.getDimension();
            addOwnedBiomes(
                    biomes,
                    dimension,
                    dimension.getReachableBiomes(terrainContext)
            );
        }
        return biomes;
    }

    private static List<OwnedBiome> getHostOwnedBiomes(Engine engine) {
        IrisDimension hostDimension = engine.getDimension();
        ArrayList<OwnedBiome> biomes = new ArrayList<>();
        addOwnedBiomes(biomes, hostDimension, hostDimension.getReachableBiomes(engine));
        return biomes;
    }

    private static void addOwnedBiomes(
            List<OwnedBiome> target,
            IrisDimension dimension,
            Iterable<IrisBiome> biomes
    ) {
        for (IrisBiome biome : biomes) {
            if (biome != null) {
                target.add(new OwnedBiome(dimension, biome));
            }
        }
    }

    private static DimensionStackLayout.Layer resolveDimensionStackLayer(
            DimensionStackContext stackContext,
            int blockX,
            int internalY,
            int blockZ
    ) {
        return stackContext == null ? null : stackContext.getLayerAt(blockX, internalY, blockZ);
    }

    private static IrisBiome resolveSurfaceStructureBiome(Engine engine, int blockX, int blockZ) {
        return engine.getComplex().getTrueBiomeStream().get(blockX, blockZ);
    }

    private static <H, V> H resolveBiomeHolder(NativeBiomeRegistry<H, V> registry, String biomeKey) {
        return registry == null ? null : registry.lookup(biomeKey);
    }

    private static <H, V> H resolveFallbackBiome(NativeBiomeRegistry<H, V> registry, NativeBiomeRegistry<H, V> customRegistry) {
        H plains = registry.lookup(Biome.PLAINS);
        if (plains != null) {
            return plains;
        }

        H vanilla = firstHolder(registry);
        if (vanilla != null) {
            return vanilla;
        }

        return firstHolder(customRegistry);
    }

    private static <H, V> H firstHolder(NativeBiomeRegistry<H, V> registry) {
        return registry == null ? null : registry.first();
    }

    private static final class BiomeResolution {
        private final IrisBiome irisBiome;
        private final boolean underground;
        private final IrisDimension dimension;
        private final int blockX;
        private final int blockY;
        private final int blockZ;

        private BiomeResolution(
                IrisBiome irisBiome,
                boolean underground,
                IrisDimension dimension,
                int blockX,
                int blockY,
                int blockZ
        ) {
            this.irisBiome = irisBiome;
            this.underground = underground;
            this.dimension = dimension;
            this.blockX = blockX;
            this.blockY = blockY;
            this.blockZ = blockZ;
        }
    }

    private final class ChunkVisibleResolver implements VisibleResolver<H> {
        private ChunkResolution chunk;
        private IrisDimensionCarvingResolver.State resolverState;

        @Override
        public H biome(int quartX, int quartY, int quartZ) {
            int chunkX = quartX >> 2;
            int chunkZ = quartZ >> 2;
            ChunkResolution current = chunk;
            if (current == null || current.chunkX != chunkX || current.chunkZ != chunkZ) {
                current = new ChunkResolution(chunkX, chunkZ);
                chunk = current;
                resolverState = IrisDimensionCarvingResolver.threadState(engine);
            }
            return resolveVisibleBiomeHolder(quartX, quartY, quartZ, resolverState, null, current);
        }
    }

    private final class ChunkResolution {
        private static final int COLUMNS = 16;

        private final int chunkX;
        private final int chunkZ;
        private final IrisComplex complex;
        private final IrisDimension dimension;
        private final DimensionStackContext stackContext;
        private final int worldMinHeight;
        private final boolean subterrain;
        private final LandBiomeHolders.Chunk<H> land;
        private final RuntimeBiomeState<H, V> runtimeState;
        private final int[] hostHeights = new int[COLUMNS];
        private final boolean[] hostHeightResolved = new boolean[COLUMNS];
        private final IrisBiome[] hostSurfaces = new IrisBiome[COLUMNS];
        private final boolean[] hostSurfaceResolved = new boolean[COLUMNS];
        private IrisDimension[] customDimensions = new IrisDimension[4];
        private IrisBiomeCustom[] customBiomes = new IrisBiomeCustom[4];
        private Object[] customHolders = new Object[4];
        private int customCount;

        private ChunkResolution(int chunkX, int chunkZ) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.complex = engine.getComplex();
            this.dimension = engine.getDimension();
            this.stackContext = engine.getDimensionStackContext();
            this.worldMinHeight = engine.getWorld().minHeight();
            this.subterrain = !engine.subterrainAbsentInChunk(chunkX, chunkZ);
            this.land = landBiomes.chunk(engine.getCacheID(), complex.getLand(), chunkX, chunkZ);
            this.runtimeState = runtimeBiomeState();
        }

        private int hostHeight(int blockX, int blockZ) {
            int column = column(blockX, blockZ);
            if (!hostHeightResolved[column]) {
                hostHeights[column] = Engine.hostHeight(engine, blockX, blockZ, true);
                hostHeightResolved[column] = true;
            }
            return hostHeights[column];
        }

        private IrisBiome hostSurfaceBiome(int blockX, int blockZ) {
            int column = column(blockX, blockZ);
            if (!hostSurfaceResolved[column]) {
                hostSurfaces[column] = engine.getHostSurfaceBiome(blockX, blockZ);
                hostSurfaceResolved[column] = true;
            }
            return hostSurfaces[column];
        }

        @SuppressWarnings("unchecked")
        private H customHolder(IrisDimension owner, IrisBiomeCustom custom) {
            for (int index = 0; index < customCount; index++) {
                if (customBiomes[index] == custom && customDimensions[index] == owner) {
                    return (H) customHolders[index];
                }
            }
            H holder = runtimeState.customBiomes().get(customBiomeKey(owner, custom.getId()));
            if (customCount == customBiomes.length) {
                customDimensions = Arrays.copyOf(customDimensions, customCount * 2);
                customBiomes = Arrays.copyOf(customBiomes, customCount * 2);
                customHolders = Arrays.copyOf(customHolders, customCount * 2);
            }
            customDimensions[customCount] = owner;
            customBiomes[customCount] = custom;
            customHolders[customCount++] = holder;
            return holder;
        }

        private static int column(int blockX, int blockZ) {
            return ((blockX & 15) >> 2) << 2 | ((blockZ & 15) >> 2);
        }
    }

    private record OwnedBiome(IrisDimension dimension, IrisBiome biome) {
    }

    // Long.hashCode folds the high and low halves together. On a 512 x 512 grid of
    // columns that gives only 512 hashes. Mix the coordinates before folding them.
    record RuntimeNoiseKey(int runtimeId, long coordinateKey) {
        @Override
        public int hashCode() {
            return 31 * runtimeId + (int) CacheKey.mix(coordinateKey);
        }
    }

    record RuntimeColumnKey(int runtimeId, long coordinateKey) {
        @Override
        public int hashCode() {
            return 31 * runtimeId + (int) CacheKey.mix(coordinateKey);
        }
    }

    private record RuntimeBiomeState<H, V>(
            IrisDimension dimension,
            KMap<String, H> customBiomes,
            Map<V, H> vanillaSpawnBiomes
    ) {
    }
    public record RuntimeOptions<H, V>(long seed, Engine engine,
                                      Supplier<NativeBiomeRegistry<H, V>> possibleBiomeRegistry) {
        public RuntimeOptions {
            Objects.requireNonNull(engine, "engine");
            Objects.requireNonNull(possibleBiomeRegistry, "possible biome registry");
        }
    }
    @Override
    public VisibleResolver<H> visibleResolver() {
        return new ChunkVisibleResolver();
    }

}
