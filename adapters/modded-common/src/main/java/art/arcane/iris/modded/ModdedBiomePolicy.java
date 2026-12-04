/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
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


package art.arcane.iris.modded;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.locator.BiomeSearchFilter;
import art.arcane.iris.generation.runtime.DimensionStackContext;
import art.arcane.iris.generation.runtime.DimensionStackLayout;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationSessionLease;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.platform.biome.BiomeColumns;
import art.arcane.iris.platform.biome.BiomeQueryRules;
import art.arcane.iris.platform.biome.BiomeResolution;
import art.arcane.iris.platform.biome.BiomeResolver;
import art.arcane.iris.platform.biome.EngineQueryScope;
import art.arcane.iris.platform.biome.OwnedBiome;
import art.arcane.iris.platform.biome.QuartArea;
import art.arcane.iris.platform.biome.QuartKeys;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.volmlib.nativelib.terrain.NativeBiomeSourceAccess;
import art.arcane.volmlib.nativelib.terrain.NativeBiomeSourcePolicy;
import art.arcane.volmlib.nativelib.terrain.NativeModdedBiomePolicy;
import art.arcane.volmlib.util.math.RNG;

import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

final class ModdedBiomePolicy<H, S> implements NativeModdedBiomePolicy<H, S> {
    private final NativeBiomeSourceAccess<H, S> access;
    private final UnresolvedBiomeWarnings warnings = new UnresolvedBiomeWarnings();
    private final ModdedBiomeCatalog<H> catalog;
    // Pack generation. Every cache on this source is keyed by it, which is what keeps memoized tables from
    // surviving a repoint with the previous pack's content.
    private final AtomicLong packGeneration = new AtomicLong();
    private volatile BiomeHolderTable<H> visibleBiomeCache = new BiomeHolderTable<>();
    private volatile BiomeHolderTable<H> structureBiomeCache = new BiomeHolderTable<>();
    private volatile BiomeHolderTable<H> surfaceStructureBiomeCache = new BiomeHolderTable<>();
    private volatile BiomeHolderTable<H> naturalStructureBiomeCache = new BiomeHolderTable<>();
    private volatile RuntimeCallbacks runtime;
    private volatile Set<String> possibleStructureBiomeKeys;
    private volatile ModdedBiomeKeySets biomeKeySets;
    private volatile PossibleBiomes<H> possibleBiomesCache;

    ModdedBiomePolicy(NativeBiomeSourceAccess<H, S> access) {
        this.access = Objects.requireNonNull(access, "access");
        this.catalog = new ModdedBiomeCatalog<>(access, warnings);
    }

    void bind(RuntimeCallbacks runtime) {
        this.runtime = runtime;
    }

    public void clearCaches() {
        // Republish empty tables instead of iterating: a repoint must not walk hundreds of thousands of slots
        // on the calling thread, and every reader is a pure function of the key so a lost entry is only a miss.
        // An empty table allocates no slot array, and a reader that captured the previous table writes its
        // in-flight value there, which is what keeps a pre-repoint holder from ever landing in the new table.
        packGeneration.incrementAndGet();
        visibleBiomeCache = new BiomeHolderTable<>();
        structureBiomeCache = new BiomeHolderTable<>();
        surfaceStructureBiomeCache = new BiomeHolderTable<>();
        naturalStructureBiomeCache = new BiomeHolderTable<>();
        warnings.reset();
        possibleStructureBiomeKeys = null;
        biomeKeySets = null;
        possibleBiomesCache = null;
    }

    public void evictRuntime(int runtimeIdentity) {
        visibleBiomeCache.evictRuntime(runtimeIdentity);
        structureBiomeCache.evictRuntime(runtimeIdentity);
        surfaceStructureBiomeCache.evictRuntime(runtimeIdentity);
        naturalStructureBiomeCache.evictRuntime(runtimeIdentity);
    }

    /**
     * Pack generation counter. Platform code that memoizes anything derived from this source (the imported
     * feature table) keys its memo on this value so {@code repoint} cannot leave stale content behind.
     */
    public long packGeneration() {
        return packGeneration.get();
    }

    /**
     * Overridden because {@code BiomeSource.possibleBiomes()} memoizes its answer for the lifetime of the
     * instance, and this source outlives a {@code repoint} to a different pack. The returned set keeps
     * biome-registry iteration order: vanilla builds its feature-per-step table with
     * {@code List.copyOf(possibleBiomes())}, and FeatureSorter's cycle detection walks that list, so an
     * unordered set makes cycle detection depend on JVM hash order.
     */
    @Override
    public Set<H> possibleBiomes() {
        return resolvePossibleBiomes().set();
    }

    /**
     * Registry-ordered view of {@link #possibleBiomes()} for platform code that has to build a feature table.
     */
    public List<H> orderedPossibleBiomes() {
        return resolvePossibleBiomes().ordered();
    }

    /**
     * Resolves any registered biome holder by key, whether or not this source can emit it. The imported feature
     * pass needs this: a biome's vanilla derivative is where its features come from, and a sea or shore biome's
     * structure derivative is rewritten away from that derivative, so the derivative itself is not always one of
     * the biomes this source claims. Null when the key is unknown or the registry is not up yet.
     */
    public H registeredBiome(String key) {
        NativeBiomeSourceAccess.RegistryView<H> registry = access.registry();
        return registry == null ? null : registry.lookup(key);
    }

    @Override
    public H getNoiseBiome(int quartX, int quartY, int quartZ, S sampler) {
        Engine engine = boundEngineOrNull();
        if (engine == null) {
            return access.serializedNoise(quartX, quartY, quartZ, sampler);
        }
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored = openHistoryCoordinateScope(
                engine, quartX << 2, quartZ << 2, "modded_structure_biome")) {
            return EngineQueryScope.require(engine, "modded_structure_biome", "structure biome lookup",
                    () -> structureBiome(engine, quartX, quartY, quartZ));
        }
    }

    @Override
    public NativeBiomeSourcePolicy.BiomeLocation<H> findClosestBiome3d(ClosestQuery<H, S> query) {
        Engine engine = boundEngineOrNull();
        if (engine == null) {
            return query.unboundFallback().get();
        }
        return EngineQueryScope.require(engine, "modded_locate_visible_biome", "visible biome search",
                () -> locateVisibleBiome(engine, query));
    }

    public H getVisibleNoiseBiome(int quartX, int quartY, int quartZ, S sampler) {
        Engine engine = boundEngineOrNull();
        if (engine == null) {
            return access.serializedNoise(quartX, quartY, quartZ, sampler);
        }
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored = openHistoryCoordinateScope(
                engine, quartX << 2, quartZ << 2, "modded_visible_biome")) {
            return EngineQueryScope.require(engine, "modded_visible_biome", "visible biome lookup",
                    () -> visibleBiome(engine, new QuartSample<>(quartX, quartY, quartZ, sampler)));
        }
    }

    public H getVisibleSurfaceBiome(int blockX, int blockZ) {
        Engine engine = boundEngineOrNull();
        if (engine == null) {
            return null;
        }
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored = openHistoryCoordinateScope(
                engine, blockX, blockZ, "modded_surface_spawn_biome")) {
            return EngineQueryScope.require(engine, "modded_surface_spawn_biome", "surface spawn biome lookup",
                    () -> visibleSurfaceBiome(engine, blockX, blockZ));
        }
    }

    public boolean isStructureReachable(Iterable<H> biomes) {
        Engine engine = boundEngineOrNull();
        if (engine == null) {
            return isStructureReachable(biomes, possibleStructureBiomeKeys());
        }
        GenerationSessionLease lease = EngineQueryScope.tryAcquireLease(engine, "modded_structure_reachability");
        if (lease == null) {
            throw new IllegalStateException("Iris structure reachability was rejected during an engine transition");
        }
        try (lease; IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
            return isStructureReachable(biomes, possibleStructureBiomeKeys());
        }
    }

    @Override
    public Set<H> getBiomesWithin(NearbyQuery<H, S> query) {
        Engine engine = boundEngineOrNull();
        if (engine == null) {
            return query.fallback().get();
        }
        GenerationSessionLease lease = EngineQueryScope.tryAcquireLease(engine, "modded_biomes_within");
        if (lease == null) {
            throw new IllegalStateException("Iris biome radius lookup was rejected during an engine transition");
        }
        try (lease) {
            if (!isSurfaceBiomeQuery(engine, lease, query)) {
                return query.fallback().get();
            }
            return surfaceBiomesWithin(engine, lease, query);
        }
    }

    public H requiredStructureBiome(int quartX, int quartY, int quartZ, S sampler) {
        RuntimeCallbacks current = runtime;
        if (current == null) {
            throw new IllegalStateException("Iris structure biome source is not bound to its generator");
        }
        Engine engine = current.awaitEngine().get();
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored = openHistoryCoordinateScope(
                engine, quartX << 2, quartZ << 2, "modded_structure_state_biome")) {
            return EngineQueryScope.require(engine, "modded_structure_state_biome", "structure biome lookup",
                    () -> naturalStructureBiome(engine, quartX, quartZ));
        }
    }

    @Override
    public Set<String> structureBiomeKeys() {
        return ModdedBiomeKeySets.requireConfiguredStructureBiomeKeys(biomeKeySets().structureRequired());
    }

    @Override
    public String structureStateKey() {
        return Objects.requireNonNull(runtime, "runtime").structureStateKey().get();
    }

    @Override
    public int horizontalSearchStep(int blockY, int searchRadius) {
        return BiomeQueryRules.horizontalBiomeSearchQuartStep(blockY, searchRadius);
    }

    static long biomeResolutionSeed(long worldSeed, int blockX, int blockY, int blockZ) {
        return worldSeed
                ^ ((long) blockX * 341873128712L)
                ^ ((long) blockY * 132897987541L)
                ^ ((long) blockZ * 42317861L);
    }

    static String customBiomeRef(String packName, IrisDimension dimension, String customBiomeId) {
        return ModdedWorldgenIds.biomeRef(packName, dimension.getLoadKey(), customBiomeId);
    }

    /**
     * Deliberately lock-free: resolving can bind an engine, which takes the generator monitor, and the
     * generator takes its monitor before invalidating this cache. A lock here would close that cycle. Two
     * threads racing only duplicate idempotent work.
     */
    private PossibleBiomes<H> resolvePossibleBiomes() {
        long generation = packGeneration.get();
        PossibleBiomes<H> cached = possibleBiomesCache;
        if (cached != null && cached.generation() == generation) {
            return cached;
        }
        List<H> ordered = catalog.possibleBiomes(biomeKeySets());
        PossibleBiomes<H> resolved = new PossibleBiomes<>(generation, ordered,
                Collections.unmodifiableSet(new LinkedHashSet<>(ordered)));
        possibleBiomesCache = resolved;
        return resolved;
    }

    private NativeBiomeSourcePolicy.BiomeLocation<H> locateVisibleBiome(Engine engine, ClosestQuery<H, S> query) {
        Set<H> candidates = new HashSet<>();
        for (H biome : catalog.visibleBiomes(biomeKeySets(), resolvePossibleBiomes().ordered())) {
            if (query.allowed().test(biome)) {
                candidates.add(biome);
            }
        }
        if (candidates.isEmpty()) {
            return null;
        }
        DimensionStackContext stackContext = engine.getDimensionStackContext();
        if (stackContext != null) {
            return query.search().search(candidates, (blockX, blockZ) -> {
                int quartX = blockX >> 2;
                int quartZ = blockZ >> 2;
                DimensionStackLayout stackLayout = stackContext.sample(quartX << 2, quartZ << 2);
                return blockY -> resolveVisibleBiome(engine, new QuartSample<>(quartX, blockY >> 2, quartZ,
                        query.sampler()), stackLayout);
            });
        }
        BiomeSearchFilter filter = BiomeSearchFilter.of(engine, searchBiomeKeys(engine, candidates));
        int minHeight = engine.getMinHeight();
        return query.search().search(candidates, (blockX, blockZ) -> {
            int quartX = blockX >> 2;
            int quartZ = blockZ >> 2;
            BiomeSearchFilter.Column column = filter.column(quartX << 2, quartZ << 2);
            return blockY -> column.admits(((blockY >> 2) << 2) - minHeight)
                    ? locateVisibleBiome(engine, new QuartSample<>(quartX, blockY >> 2, quartZ, query.sampler()))
                    : null;
        });
    }

    private H locateVisibleBiome(Engine engine, QuartSample<S> quart) {
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored = openHistoryCoordinateScope(
                engine, quart.quartX() << 2, quart.quartZ() << 2, "modded_locate_visible_biome")) {
            return resolveVisibleBiome(engine, quart, null);
        }
    }

    private Set<String> searchBiomeKeys(Engine engine, Set<H> candidates) {
        NativeBiomeSourceAccess.RegistryView<H> registry = access.registry();
        if (registry == null) {
            throw new IllegalStateException("Iris visible biome search has no biome registry");
        }
        H plains = registry.lookup(ModdedBiomeCatalog.FALLBACK_BIOME_KEY);
        boolean fallbackCandidate = plains != null && candidates.contains(plains);
        Set<String> keys = new HashSet<>();
        for (OwnedBiome ownedBiome : OwnedBiome.reachableIn(engine)) {
            if (emitsCandidate(engine, ownedBiome, registry, candidates, fallbackCandidate)) {
                keys.add(ownedBiome.biome().getLoadKey());
            }
        }
        return keys;
    }

    private boolean emitsCandidate(Engine engine, OwnedBiome ownedBiome, NativeBiomeSourceAccess.RegistryView<H> registry,
                                   Set<H> candidates, boolean fallbackCandidate) {
        IrisBiome irisBiome = ownedBiome.biome();
        if (!irisBiome.isCustom()) {
            return emitsAny(irisBiome.getVisibleBiomeKeys(engine), registry, candidates, fallbackCandidate);
        }
        for (IrisBiomeCustom customBiome : irisBiome.getCustomDerivitives()) {
            if (customBiome == null) {
                if (fallbackCandidate) {
                    return true;
                }
                continue;
            }
            String key = ownedBiome.dimension() == engine.getDimension() && ownedBiome.data() == engine.getData()
                    ? ModdedWorldgenIds.biomeRef(engine, customBiome.getId())
                    : ownedBiome.data().customBiomeResourceKey(ownedBiome.dimension(), customBiome);
            if (emits(registry, key, candidates, fallbackCandidate)) {
                return true;
            }
        }
        return false;
    }

    private static <H> boolean emitsAny(Iterable<String> keys, NativeBiomeSourceAccess.RegistryView<H> registry,
                                        Set<H> candidates, boolean fallbackCandidate) {
        for (String key : keys) {
            if (emits(registry, key, candidates, fallbackCandidate)) {
                return true;
            }
        }
        return false;
    }

    private static <H> boolean emits(NativeBiomeSourceAccess.RegistryView<H> registry, String key,
                                     Set<H> candidates, boolean fallbackCandidate) {
        H holder = key == null ? null : registry.lookup(key);
        return holder == null ? fallbackCandidate : candidates.contains(holder);
    }

    private H structureBiome(Engine engine, int quartX, int quartY, int quartZ) {
        if (BiomeQueryRules.isGuaranteedSurfaceBiome(engine, quartY)) {
            return surfaceStructureBiome(engine, quartX, quartZ);
        }
        boolean cacheable = BiomeQueryRules.isBiomeCacheable(engine, quartX << 2, quartZ << 2);
        return memoized(structureBiomeCache, engine, QuartKeys.quart(quartX, quartY, quartZ), cacheable,
                () -> resolveStructureBiome(engine, quartX, quartY, quartZ));
    }

    private H visibleBiome(Engine engine, QuartSample<S> quart) {
        boolean cacheable = BiomeQueryRules.isBiomeCacheable(engine, quart.quartX() << 2, quart.quartZ() << 2);
        return memoized(visibleBiomeCache, engine, QuartKeys.quart(quart.quartX(), quart.quartY(), quart.quartZ()),
                cacheable, () -> resolveVisibleBiome(engine, quart, null));
    }

    private H visibleSurfaceBiome(Engine engine, int blockX, int blockZ) {
        if (access.registry() == null) {
            throw new IllegalStateException("Iris surface spawn biome lookup has no biome registry");
        }
        int quartX = blockX >> 2;
        int quartZ = blockZ >> 2;
        int sampleX = quartX << 2;
        int sampleZ = quartZ << 2;
        boolean cacheable = BiomeQueryRules.isBiomeCacheable(engine, sampleX, sampleZ);
        int quartY = BiomeQueryRules.surfaceQuartY(engine, sampleX, sampleZ);
        long key = QuartKeys.quart(quartX, quartY, quartZ);
        int runtimeIdentity = engine.getCacheID();
        BiomeHolderTable<H> cache = visibleBiomeCache;
        if (cacheable) {
            H cached = cache.get(runtimeIdentity, key);
            if (cached != null) {
                return cached;
            }
        }
        H resolved = resolveVisibleBiome(engine, new QuartSample<>(quartX, quartY, quartZ, null), null);
        if (cacheable) {
            cache.put(runtimeIdentity, key, resolved);
        }
        return resolved;
    }

    private H surfaceStructureBiome(Engine engine, int quartX, int quartZ) {
        return memoized(surfaceStructureBiomeCache, engine, QuartKeys.column(quartX, quartZ), true,
                () -> resolveSurfaceStructureBiome(engine, quartX, quartZ));
    }

    // The structure state only samples biomes for the concentric-ring search, which reaches ~24k blocks out for
    // strongholds. The natural surface answers there without planning hydrology tiles, the same as the Bukkit ring search.
    private H naturalStructureBiome(Engine engine, int quartX, int quartZ) {
        long key = QuartKeys.column(quartX, quartZ);
        int runtimeIdentity = engine.getCacheID();
        BiomeHolderTable<H> cache = naturalStructureBiomeCache;
        H cached = cache.get(runtimeIdentity, key);
        if (cached != null) {
            return cached;
        }
        NativeBiomeSourceAccess.RegistryView<H> registry = requireRegistry();
        int blockX = quartX << 2;
        int blockZ = quartZ << 2;
        IrisBiome irisBiome = engine.getComplex().getNaturalTrueBiomeStream().get(blockX, blockZ);
        if (irisBiome == null) {
            throw new IllegalStateException("Iris returned no natural structure biome at block " + blockX + "," + blockZ);
        }
        H resolved = registry.lookup(irisBiome.getStructureDerivativeKey());
        if (resolved == null) {
            throw new IllegalStateException("Iris natural structure biome derivative '"
                    + irisBiome.getStructureDerivativeKey() + "' is not registered at block " + blockX + "," + blockZ);
        }
        cache.put(runtimeIdentity, key, resolved);
        return resolved;
    }

    /** A provisional answer is returned unmemoized, and an uncacheable column is resolved on every call. */
    private H memoized(BiomeHolderTable<H> cache, Engine engine, long key, boolean cacheable, Supplier<H> resolve) {
        int runtimeIdentity = engine.getCacheID();
        if (cacheable) {
            H cached = cache.get(runtimeIdentity, key);
            if (cached != null) {
                return cached;
            }
        }
        H resolved;
        try {
            resolved = ProvisionalSampling.memoizable(resolve);
        } catch (ProvisionalSampling.Unmemoizable provisional) {
            return provisional.value();
        }
        if (cacheable) {
            cache.put(runtimeIdentity, key, resolved);
        }
        return resolved;
    }

    private boolean isSurfaceBiomeQuery(Engine engine, GenerationSessionLease lease, NearbyQuery<H, S> query) {
        try (GenerationHistoryRuntimeRouter.CoordinateScope historyScope = openHistoryCoordinateScope(
                engine, query.x(), query.z(), "modded_biomes_within");
             IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
            if (!EngineQueryScope.isReady(engine)) {
                throw new IllegalStateException("Iris biome radius lookup has no active engine runtime");
            }
            boolean monumentQuery = BiomeQueryRules.isMonumentSurfaceBiomeQuery(
                    query.y(), query.radius(), engine.getMinHeight(), engine.getDimension().getFluidHeight());
            return monumentQuery || BiomeQueryRules.isGuaranteedSurfaceBiome(engine, (query.y() - query.radius()) >> 2);
        }
    }

    private Set<H> surfaceBiomesWithin(Engine engine, GenerationSessionLease lease, NearbyQuery<H, S> query) {
        QuartArea area = QuartArea.around(query.x(), query.z(), query.radius());
        Set<H> biomes = new HashSet<>(area.columnCount());
        area.forEachColumn((quartX, quartZ) -> {
            try (GenerationHistoryRuntimeRouter.CoordinateScope historyScope = openHistoryCoordinateScope(
                    engine, quartX << 2, quartZ << 2, "modded_biomes_within");
                 IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
                biomes.add(surfaceStructureBiome(engine, quartX, quartZ));
            }
        });
        return biomes;
    }

    private H resolveSurfaceStructureBiome(Engine engine, int quartX, int quartZ) {
        NativeBiomeSourceAccess.RegistryView<H> registry = access.registry();
        if (!EngineQueryScope.isReady(engine)) {
            throw new IllegalStateException("Iris structure biome lookup ran before engine binding");
        }
        if (registry == null) {
            throw new IllegalStateException("Iris structure biome lookup has no biome registry");
        }
        IrisBiome irisBiome = engine.getComplex().getTrueBiomeStream().get(quartX << 2, quartZ << 2);
        if (irisBiome == null) {
            throw new IllegalStateException("Iris returned no surface structure biome at quart "
                    + quartX + "," + quartZ);
        }
        H resolved = registry.lookup(irisBiome.getStructureDerivativeKey());
        if (resolved == null) {
            throw new IllegalStateException("Iris structure biome derivative '"
                    + irisBiome.getStructureDerivativeKey() + "' is not registered at quart "
                    + quartX + "," + quartZ);
        }
        return resolved;
    }

    private H resolveStructureBiome(Engine engine, int quartX, int quartY, int quartZ) {
        NativeBiomeSourceAccess.RegistryView<H> registry = access.registry();
        BiomeResolution resolution = new BiomeResolver(engine).resolveStructure(
                BiomeColumns.of(engine), quartX, quartY, quartZ);
        if (resolution == null) {
            throw new IllegalStateException("Iris returned no structure biome at quart "
                    + quartX + "," + quartY + "," + quartZ);
        }
        if (registry == null) {
            throw new IllegalStateException("Iris structure biome lookup has no biome registry");
        }
        H resolved = registry.lookup(resolution.irisBiome().getStructureDerivativeKey());
        if (resolved == null) {
            throw new IllegalStateException("Iris structure biome derivative '"
                    + resolution.irisBiome().getStructureDerivativeKey() + "' is not registered at block "
                    + resolution.blockX() + "," + resolution.blockY() + "," + resolution.blockZ());
        }
        return resolved;
    }

    private H resolveVisibleBiome(Engine engine, QuartSample<S> quart, DimensionStackLayout stackLayout) {
        NativeBiomeSourceAccess.RegistryView<H> registry = access.registry();
        BiomeResolution resolution = new BiomeResolver(engine).resolveVisible(BiomeColumns.of(engine),
                quart.quartX(), quart.quartY(), quart.quartZ(), null, stackLayout);
        if (resolution == null || registry == null) {
            return access.serializedNoise(quart.quartX(), quart.quartY(), quart.quartZ(), quart.sampler());
        }
        String historicalBiomeKey = engine.getComplex().historicalPhysicalBiomeKeyAt(
                resolution.blockX(), resolution.blockY(), resolution.blockZ()).orElse(null);
        if (historicalBiomeKey != null) {
            return historicalBiome(registry, historicalBiomeKey, resolution);
        }
        return resolution.irisBiome().isCustom()
                ? customVisibleBiome(engine, registry, resolution, quart)
                : vanillaVisibleBiome(engine, registry, resolution, quart);
    }

    private H historicalBiome(NativeBiomeSourceAccess.RegistryView<H> registry, String historicalBiomeKey,
                              BiomeResolution resolution) {
        H historical = registry.lookup(historicalBiomeKey);
        if (historical == null) {
            throw new IllegalStateException("Historical Iris biome '" + historicalBiomeKey
                    + "' is not registered at block " + resolution.blockX() + ","
                    + resolution.blockY() + "," + resolution.blockZ());
        }
        return historical;
    }

    private H vanillaVisibleBiome(Engine engine, NativeBiomeSourceAccess.RegistryView<H> registry,
                                  BiomeResolution resolution, QuartSample<S> quart) {
        IrisBiome irisBiome = resolution.irisBiome();
        RNG rng = visibleBiomeRng(engine, resolution);
        String biomeKey = resolution.underground()
                ? irisBiome.getGroundBiomeKey(rng, engine, resolution.blockX(), resolution.blockY(), resolution.blockZ())
                : irisBiome.getSkyBiomeKey(rng, engine, resolution.blockX(), resolution.blockY(), resolution.blockZ());
        return registeredOrFallback(registry, biomeKey, biomeKey, quart);
    }

    private H customVisibleBiome(Engine engine, NativeBiomeSourceAccess.RegistryView<H> registry,
                                 BiomeResolution resolution, QuartSample<S> quart) {
        IrisBiomeCustom customBiome = resolution.irisBiome().getCustomBiome(visibleBiomeRng(engine, resolution),
                engine, resolution.blockX(), resolution.blockY(), resolution.blockZ());
        if (customBiome == null) {
            return fallbackBiome(registry, "custom derivative of '" + resolution.irisBiome().getLoadKey() + "'", quart);
        }
        String logicalBiomeKey = customBiomeRef(
                resolution.data().getDataFolder().getName(), resolution.dimension(), customBiome.getId());
        String biomeKey = resolution.dimension() == engine.getDimension() && resolution.data() == engine.getData()
                ? ModdedWorldgenIds.biomeRef(engine, customBiome.getId())
                : resolution.data().customBiomeResourceKey(resolution.dimension(), customBiome);
        String unresolvedBiomeKey = logicalBiomeKey.equals(biomeKey)
                ? biomeKey
                : logicalBiomeKey + " mapped to " + biomeKey;
        return registeredOrFallback(registry, biomeKey, unresolvedBiomeKey, quart);
    }

    private RNG visibleBiomeRng(Engine engine, BiomeResolution resolution) {
        RuntimeCallbacks current = runtime;
        long worldSeed = current == null
                ? engine.getWorld().getRawWorldSeed()
                : current.visibleBiomeSeed().getAsLong();
        return new RNG(biomeResolutionSeed(worldSeed, resolution.blockX(), resolution.blockY(), resolution.blockZ()));
    }

    private H registeredOrFallback(NativeBiomeSourceAccess.RegistryView<H> registry, String biomeKey,
                                   String unresolvedBiomeKey, QuartSample<S> quart) {
        H resolved = registry.lookup(biomeKey);
        return resolved == null ? fallbackBiome(registry, unresolvedBiomeKey, quart) : resolved;
    }

    private H fallbackBiome(NativeBiomeSourceAccess.RegistryView<H> registry, String unresolvedKey,
                            QuartSample<S> quart) {
        H plains = registry.lookup(ModdedBiomeCatalog.FALLBACK_BIOME_KEY);
        warnUnresolvedBiome(unresolvedKey,
                plains == null ? "the serialized biome source" : ModdedBiomeCatalog.FALLBACK_BIOME_KEY, quart);
        if (plains != null) {
            return plains;
        }
        if (quart.sampler() == null) {
            throw new IllegalStateException("Iris cannot resolve a registered fallback biome");
        }
        return access.serializedNoise(quart.quartX(), quart.quartY(), quart.quartZ(), quart.sampler());
    }

    private void warnUnresolvedBiome(String unresolvedKey, String fallback, QuartSample<S> quart) {
        String key = unresolvedKey == null || unresolvedKey.isBlank() ? "<blank>" : unresolvedKey;
        if (!warnings.firstSighting(key)) {
            return;
        }
        ModdedIrisLog.warn("Iris biome " + key + " is not registered; using " + fallback
                + " at quart " + quart.quartX() + "," + quart.quartY() + "," + quart.quartZ()
                + " (wrong biome generates; regenerate the forced datapack and restart)");
    }

    private boolean isStructureReachable(Iterable<H> biomes, Set<String> possible) {
        for (H biome : biomes) {
            if (ModdedBiomeKeySets.isGeneratedBiomeKey(access.holderKey(biome), possible)) {
                return true;
            }
        }
        return false;
    }

    private Set<String> possibleStructureBiomeKeys() {
        Set<String> cached = possibleStructureBiomeKeys;
        if (cached != null) {
            return cached;
        }
        Set<String> possible = ModdedBiomeKeySets.requireConfiguredStructureBiomeKeys(
                biomeKeySets().structureRequired());
        NativeBiomeSourceAccess.RegistryView<H> registry = access.registry();
        if (registry == null) {
            throw new IllegalStateException("Iris cannot resolve structure biomes without the biome registry");
        }
        Set<String> missing = new LinkedHashSet<>(possible);
        missing.removeAll(catalog.registeredKeys(registry));
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Iris structure biomes are not registered: " + missing);
        }
        Set<String> resolved = Set.copyOf(possible);
        possibleStructureBiomeKeys = resolved;
        return resolved;
    }

    private ModdedBiomeKeySets biomeKeySets() {
        long generation = packGeneration.get();
        ModdedBiomeKeySets cached = biomeKeySets;
        if (cached != null && cached.generation() == generation) {
            return cached;
        }
        ModdedBiomeKeySets resolved = ModdedBiomeKeySets.collect(runtime, generation);
        biomeKeySets = resolved;
        return resolved;
    }

    private NativeBiomeSourceAccess.RegistryView<H> requireRegistry() {
        NativeBiomeSourceAccess.RegistryView<H> registry = access.registry();
        if (registry == null) {
            throw new IllegalStateException("Iris structure biome lookup has no biome registry");
        }
        return registry;
    }

    private Engine boundEngineOrNull() {
        RuntimeCallbacks current = runtime;
        return current == null ? null : current.currentEngine().get();
    }

    private GenerationHistoryRuntimeRouter.CoordinateScope openHistoryCoordinateScope(
            Engine engine,
            int blockX,
            int blockZ,
            String operation
    ) {
        RuntimeCallbacks current = runtime;
        if (current != null && current.historyBypass().test(engine)) {
            return null;
        }
        if (!(engine instanceof IrisEngine irisEngine)) {
            throw new IllegalStateException("Iris " + operation + " requires an IrisEngine runtime.");
        }
        GenerationHistoryRuntimeRouter router = irisEngine.getGenerationHistoryRuntimeRouter().orElseThrow(() ->
                new IllegalStateException("Iris " + operation
                        + " requires an attached generation-history runtime router."));
        try {
            return router.openCoordinateScope(blockX, blockZ);
        } catch (IOException failure) {
            throw new IllegalStateException("Iris " + operation + " could not route block "
                    + blockX + "," + blockZ + " through generation history.", failure);
        }
    }

    private record QuartSample<S>(int quartX, int quartY, int quartZ, S sampler) {
    }

    private record PossibleBiomes<H>(long generation, List<H> ordered, Set<H> set) {
    }

    record RuntimeCallbacks(Supplier<Engine> currentEngine, Supplier<Engine> awaitEngine,
                            Predicate<Engine> historyBypass, Supplier<Set<String>> configuredStructureKeys,
                            Function<Engine, Set<String>> retainedBiomeKeys, LongSupplier visibleBiomeSeed,
                            Supplier<String> structureStateKey) {
    }
}
