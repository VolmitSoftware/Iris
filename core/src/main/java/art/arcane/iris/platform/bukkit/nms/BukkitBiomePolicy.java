package art.arcane.iris.platform.bukkit.nms;

import art.arcane.iris.platform.generation.ChunkGenerationHost;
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
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.platform.biome.BiomeColumns;
import art.arcane.iris.platform.biome.BiomeQueryRules;
import art.arcane.iris.platform.biome.BiomeResolution;
import art.arcane.iris.platform.biome.BiomeResolver;
import art.arcane.iris.platform.biome.EngineQueryScope;
import art.arcane.iris.platform.biome.QuartArea;
import art.arcane.iris.platform.biome.QuartKeys;
import art.arcane.iris.platform.registry.RegistryUtil;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.volmlib.nativelib.terrain.NativeBiomeRegistry;
import art.arcane.volmlib.nativelib.terrain.NativeBiomeSourcePolicy;
import art.arcane.volmlib.util.cache.AtomicCache;
import art.arcane.volmlib.util.math.RNG;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Biome;

import java.io.IOException;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class BukkitBiomePolicy<H, V> implements NativeBiomeSourcePolicy<H> {
    private static final int VISIBLE_MEMO_TRIM_QUART_Y_MASK = 63;

    private final RNG biomeRng;
    private final Engine engine;
    private final ChunkGenerationHost platformGenerator;
    private final NativeBiomeRegistry<H, V> biomeRegistry;
    private final Supplier<NativeBiomeRegistry<H, V>> possibleBiomeRegistry;
    private final BukkitBiomeCatalog<H, V> catalog;
    private final H fallbackBiome;
    private final BiomeResolver resolver;
    private final BiomeColumns engineColumns;
    private final BukkitRuntimeBiomes<H, V> runtimeBiomes;
    private final RuntimeBiomeMemo<H> visibleBiomes = new RuntimeBiomeMemo<>();
    private final RuntimeBiomeMemo<H> structureBiomes = new RuntimeBiomeMemo<>();
    private final RuntimeBiomeMemo<H> surfaceStructureBiomes = new RuntimeBiomeMemo<>();
    private final RuntimeBiomeMemo<H> naturalSurfaceStructureBiomes = new RuntimeBiomeMemo<>();
    private final ConcurrentHashMap<String, AtomicCache<Biome>> authoredVanillaBiomes = new ConcurrentHashMap<>();

    public BukkitBiomePolicy(RuntimeOptions<H, V> options, NativeBiomeRegistry<H, V> registry) {
        this.engine = options.engine();
        this.platformGenerator = options.platformGenerator();
        this.possibleBiomeRegistry = options.possibleBiomeRegistry();
        this.biomeRng = new RNG(options.seed());
        this.biomeRegistry = registry;
        this.catalog = new BukkitBiomeCatalog<>(registry, registry, registry.lookup(Biome.PLAINS));
        this.fallbackBiome = catalog.fallbackBiome();
        this.resolver = new BiomeResolver(engine);
        this.engineColumns = BiomeColumns.of(engine);
        this.runtimeBiomes = new BukkitRuntimeBiomes<>(registry, catalog, fallbackBiome, this::vanillaDerivativeHolder);
        if (engine instanceof IrisEngine irisEngine) {
            irisEngine.addGenerationRuntimeRetirementListener(this::evictRuntimeCaches);
        }
        runtimeBiomeState();
    }

    public static String customBiomeKey(IrisDimension dimension, String customBiomeId) {
        return dimension.getCustomBiomeKey(customBiomeId);
    }

    /**
     * The Bukkit biome a pack names, resolved exactly as Bukkit's registry resolves the spelling: nothing is trimmed
     * or lowercased, so a spelling Bukkit rejects names no biome and the caller's fallback applies.
     */
    public static Biome authoredVanillaBiome(String authoredBiome) {
        if (authoredBiome == null) {
            return null;
        }
        NamespacedKey key = NamespacedKey.fromString(authoredBiome);
        return key == null ? null : RegistryUtil.lookup(Biome.class).get(key);
    }

    @Override
    public Set<H> possibleBiomes() {
        return possibleBiomes(true);
    }

    public Set<H> possibleStructureBiomes() {
        return possibleBiomes(false);
    }

    public H getRetainedVanillaSpawnBiome(String derivativeKey) {
        return catalog.holder(derivativeKey);
    }

    public H getVanillaSpawnBiome(H biome) {
        if (biome == null) {
            return null;
        }
        return EngineQueryScope.attempt(engine, "bukkit_spawn_biome",
                () -> runtimeBiomeState().vanillaSpawnBiomes().get(biomeRegistry.value(biome)));
    }

    public H getVisibleSurfaceBiome(int blockX, int blockZ) {
        return EngineQueryScope.attempt(engine, "bukkit_surface_spawn_biome", () -> visibleSurfaceBiome(blockX, blockZ));
    }

    @Override
    public H getNoiseBiome(int x, int y, int z) {
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openHistoryCoordinateScope(x << 2, z << 2, "bukkit_structure_biome")) {
            return EngineQueryScope.require(engine, "bukkit_structure_biome", "structure biome lookup",
                    () -> structureBiome(x, y, z));
        }
    }

    @Override
    public BiomeLocation<H> findBiomeHorizontal(HorizontalQuery<H> query) {
        int quartStep = BiomeQueryRules.horizontalBiomeSearchQuartStep(query.y(), query.radius());
        if (quartStep == 1) {
            return query.fallback().get();
        }
        return EngineQueryScope.require(engine, "bukkit_structure_ring_biome", "structure ring biome lookup",
                () -> findNaturalSurfaceBiomeHorizontal(query, quartStep));
    }

    @Override
    public BiomeLocation<H> findClosestBiome3d(ClosestQuery<H> query) {
        GenerationSessionLease lease = EngineQueryScope.tryAcquireLease(engine, "bukkit_locate_visible_biome");
        if (lease == null) {
            throw new IllegalStateException("Iris visible biome search was rejected during an engine transition");
        }
        try (lease; IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
            prepareVisibleBiomeBatch();
            return locateVisibleBiome(query);
        }
    }

    @Override
    public Set<H> getBiomesWithin(NearbyQuery<H> query) {
        return EngineQueryScope.require(engine, "bukkit_biomes_within", "biome radius lookup",
                () -> surfaceBiomesWithin(query));
    }

    public H getVisibleNoiseBiome(int x, int y, int z) {
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openHistoryCoordinateScope(x << 2, z << 2, "bukkit_visible_biome")) {
            return EngineQueryScope.require(engine, "bukkit_visible_biome", "visible biome lookup", () -> {
                runtimeBiomeState();
                return getVisibleNoiseBiomeWithActiveGenerationLease(x, y, z);
            });
        }
    }

    public void prepareVisibleBiomeBatch() {
        if (!EngineQueryScope.isReady(engine)) {
            throw new IllegalStateException("Iris visible biome lookup has no active engine runtime");
        }
        runtimeBiomeState();
    }

    public H getVisibleNoiseBiomeWithActiveGenerationLease(int x, int y, int z) {
        return getVisibleNoiseBiomeWithActiveGenerationLease(x, y, z, null);
    }

    public H getVisibleNoiseBiomeWithActiveGenerationLease(int x, int y, int z,
                                                           IrisDimensionCarvingResolver.State resolverState) {
        return visibleBiome(x, y, z, resolverState, BiomeQueryRules.isBiomeCacheable(engine, x << 2, z << 2));
    }

    @Override
    public VisibleResolver<H> visibleResolver() {
        return new ChunkVisibleResolver();
    }

    private Set<H> possibleBiomes(boolean includeDimensionStack) {
        return EngineQueryScope.require(engine, "bukkit_possible_biomes", "possible biome lookup", () -> {
            runtimeBiomeState();
            NativeBiomeRegistry<H, V> worldRegistry =
                    Objects.requireNonNull(possibleBiomeRegistry.get(), "possible biome registry");
            return Set.copyOf(new BukkitBiomeCatalog<>(biomeRegistry, worldRegistry, worldRegistry.lookup(Biome.PLAINS))
                    .possibleBiomes(engine, includeDimensionStack));
        });
    }

    private H visibleSurfaceBiome(int blockX, int blockZ) {
        if (usesFlatStudioTerrain()) {
            return fallbackBiome;
        }
        runtimeBiomeState();
        int quartX = blockX >> 2;
        int quartZ = blockZ >> 2;
        int sampleX = quartX << 2;
        int sampleZ = quartZ << 2;
        boolean cacheable = BiomeQueryRules.isBiomeCacheable(engine, sampleX, sampleZ);
        int quartY = BiomeQueryRules.surfaceQuartY(engine, sampleX, sampleZ);
        return visibleBiome(quartX, quartY, quartZ, null, cacheable);
    }

    private H structureBiome(int x, int y, int z) {
        if (usesFlatStudioTerrain()) {
            return fallbackBiome;
        }
        if (isGuaranteedSurfaceBiome(y)) {
            return surfaceStructureBiome(x, z);
        }
        boolean cacheable = BiomeQueryRules.isBiomeCacheable(engine, x << 2, z << 2);
        return memoized(structureBiomes, QuartKeys.quart(x, y, z), cacheable, true,
                () -> resolveStructureBiomeHolder(x, y, z));
    }

    private H visibleBiome(int x, int y, int z, IrisDimensionCarvingResolver.State resolverState, boolean cacheable) {
        if (usesFlatStudioTerrain()) {
            return fallbackBiome;
        }
        boolean trimAllowed = (y & VISIBLE_MEMO_TRIM_QUART_Y_MASK) == 0;
        return memoized(visibleBiomes, QuartKeys.quart(x, y, z), cacheable, trimAllowed,
                () -> resolveVisibleBiomeHolder(x, y, z, resolverState, null, engineColumns, this::runtimeCustomHolder));
    }

    private H surfaceStructureBiome(int x, int z) {
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openHistoryCoordinateScope(x << 2, z << 2, "bukkit_surface_structure_biome")) {
            return memoized(surfaceStructureBiomes, QuartKeys.column(x, z), true, true,
                    () -> resolveSurfaceStructureBiomeHolder(x, z));
        }
    }

    private H naturalSurfaceStructureBiome(int x, int z) {
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored =
                     openHistoryCoordinateScope(x << 2, z << 2, "bukkit_natural_structure_biome")) {
            int runtimeId = engine.getCacheID();
            long key = QuartKeys.column(x, z);
            H cached = naturalSurfaceStructureBiomes.get(runtimeId, key);
            if (cached != null) {
                return cached;
            }
            return naturalSurfaceStructureBiomes.publish(runtimeId, key,
                    resolveNaturalSurfaceStructureBiomeHolder(x, z), true);
        }
    }

    /** A provisional answer is returned unmemoized, and an uncacheable column is resolved on every call. */
    private H memoized(RuntimeBiomeMemo<H> memo, long key, boolean cacheable, boolean trimAllowed, Supplier<H> resolve) {
        int runtimeId = engine.getCacheID();
        if (cacheable) {
            H cached = memo.get(runtimeId, key);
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
        return cacheable ? memo.publish(runtimeId, key, resolved, trimAllowed) : resolved;
    }

    private Set<H> surfaceBiomesWithin(NearbyQuery<H> query) {
        int y = query.y();
        int radius = query.radius();
        boolean monumentQuery = BiomeQueryRules.isMonumentSurfaceBiomeQuery(
                y, radius, engine.getMinHeight(), engine.getDimension().getFluidHeight());
        if (!monumentQuery && !isGuaranteedSurfaceBiome((y - radius) >> 2)) {
            return query.fallback().get();
        }
        QuartArea area = QuartArea.around(query.x(), query.z(), radius);
        Set<H> biomes = new HashSet<>(area.columnCount());
        area.forEachColumn((quartX, quartZ) -> biomes.add(surfaceStructureBiome(quartX, quartZ)));
        return biomes;
    }

    private BiomeLocation<H> findNaturalSurfaceBiomeHorizontal(HorizontalQuery<H> query, int quartStep) {
        int centerQuartX = query.x() >> 2;
        int centerQuartZ = query.z() >> 2;
        int quartRadius = query.radius() >> 2;
        Predicate<H> allowed = query.allowed();
        IntUnaryOperator random = query.random();
        BiomeLocation<H> selected = null;
        int matches = 0;
        for (int radius = 0; radius <= quartRadius; radius += quartStep) {
            for (int offsetZ = -radius; offsetZ <= radius; offsetZ += quartStep) {
                for (int offsetX = -radius; offsetX <= radius; offsetX += quartStep) {
                    int quartX = centerQuartX + offsetX;
                    int quartZ = centerQuartZ + offsetZ;
                    H holder = naturalSurfaceStructureBiome(quartX, quartZ);
                    if (!allowed.test(holder)) {
                        continue;
                    }
                    if (selected == null || random.applyAsInt(matches + 1) == 0) {
                        selected = new BiomeLocation<>(quartX << 2, query.y(), quartZ << 2, holder);
                    }
                    matches++;
                }
            }
        }
        return selected;
    }

    private BiomeLocation<H> locateVisibleBiome(ClosestQuery<H> query) {
        Set<H> candidates = new HashSet<>();
        for (H biome : catalog.visibleBiomes(engine, fallbackBiome)) {
            if (query.allowed().test(biome)) {
                candidates.add(biome);
            }
        }
        if (candidates.isEmpty()) {
            return null;
        }
        if (usesFlatStudioTerrain()) {
            H flat = getFallbackBiome();
            return query.search().search(candidates, (blockX, blockZ) -> blockY -> flat);
        }
        DimensionStackContext stackContext = engine.getDimensionStackContext();
        if (stackContext != null) {
            return query.search().search(candidates, (blockX, blockZ) -> visibleColumn(stackContext, blockX, blockZ));
        }
        BiomeSearchFilter filter = BiomeSearchFilter.of(engine, catalog.searchBiomeKeys(engine, candidates, getFallbackBiome()));
        return query.search().search(candidates, (blockX, blockZ) -> visibleColumn(filter, blockX, blockZ));
    }

    private Column<H> visibleColumn(DimensionStackContext context, int blockX, int blockZ) {
        int quartX = blockX >> 2;
        int quartZ = blockZ >> 2;
        DimensionStackLayout stackLayout = context.sample(quartX << 2, quartZ << 2);
        return blockY -> resolveVisibleBiomeHolder(quartX, blockY >> 2, quartZ, null, stackLayout, engineColumns,
                this::runtimeCustomHolder);
    }

    private Column<H> visibleColumn(BiomeSearchFilter filter, int blockX, int blockZ) {
        int quartX = blockX >> 2;
        int quartZ = blockZ >> 2;
        int minHeight = engine.getMinHeight();
        BiomeSearchFilter.Column column = filter.column(quartX << 2, quartZ << 2);
        return blockY -> column.admits(((blockY >> 2) << 2) - minHeight)
                ? locateVisibleBiomeHolder(quartX, blockY >> 2, quartZ)
                : null;
    }

    private H locateVisibleBiomeHolder(int quartX, int quartY, int quartZ) {
        try (GenerationHistoryRuntimeRouter.CoordinateScope ignored = openHistoryCoordinateScope(
                quartX << 2, quartZ << 2, "bukkit_locate_visible_biome")) {
            return resolveVisibleBiomeHolder(quartX, quartY, quartZ, null, null, engineColumns,
                    this::runtimeCustomHolder);
        }
    }

    private boolean isGuaranteedSurfaceBiome(int quartY) {
        return EngineQueryScope.isReady(engine) && BiomeQueryRules.isGuaranteedSurfaceBiome(engine, quartY);
    }

    private H resolveStructureBiomeHolder(int x, int y, int z) {
        BiomeResolution resolution = resolver.resolveStructure(engineColumns, x, y, z);
        if (resolution == null) {
            throw new IllegalStateException("Iris returned no structure biome at quart " + x + "," + y + "," + z);
        }
        return structureDerivativeHolder(resolution.irisBiome(), "structure biome",
                resolution.blockX() + "," + resolution.blockY() + "," + resolution.blockZ());
    }

    private H resolveSurfaceStructureBiomeHolder(int x, int z) {
        int blockX = x << 2;
        int blockZ = z << 2;
        IrisBiome irisBiome = engine.getComplex().getTrueBiomeStream().get(blockX, blockZ);
        if (irisBiome == null) {
            throw new IllegalStateException("Iris returned no surface structure biome at block " + blockX + "," + blockZ);
        }
        return structureDerivativeHolder(irisBiome, "structure biome", blockX + "," + blockZ);
    }

    private H resolveNaturalSurfaceStructureBiomeHolder(int x, int z) {
        int blockX = x << 2;
        int blockZ = z << 2;
        IrisBiome irisBiome = engine.getComplex().getNaturalTrueBiomeStream().get(blockX, blockZ);
        if (irisBiome == null) {
            throw new IllegalStateException("Iris returned no natural structure biome at block " + blockX + "," + blockZ);
        }
        return structureDerivativeHolder(irisBiome, "natural structure biome", blockX + "," + blockZ);
    }

    private H structureDerivativeHolder(IrisBiome irisBiome, String biomeKind, String blockLocation) {
        H holder = catalog.holder(irisBiome.getStructureDerivativeKey());
        if (holder == null) {
            throw new IllegalStateException("Iris " + biomeKind + " derivative '"
                    + irisBiome.getStructureDerivativeKey() + "' is not registered at block " + blockLocation);
        }
        return holder;
    }

    private H resolveVisibleBiomeHolder(int x, int y, int z, IrisDimensionCarvingResolver.State resolverState,
                                        DimensionStackLayout stackLayout, BiomeColumns columns,
                                        CustomBiomeLookup<H> customBiomes) {
        Optional<String> historicalKey = columns.complex().historicalPhysicalBiomeKeyAt(x << 2, y << 2, z << 2);
        if (historicalKey.isPresent()) {
            return resolvePhysicalBiomeHolder(historicalKey.get());
        }
        BiomeResolution resolution = resolver.resolveVisible(columns, x, y, z, resolverState, stackLayout);
        if (resolution == null) {
            return getFallbackBiome();
        }
        return resolution.irisBiome().isCustom()
                ? customBiomeHolder(resolution, customBiomes)
                : vanillaBiomeHolder(resolution);
    }

    private H vanillaBiomeHolder(BiomeResolution resolution) {
        IrisBiome irisBiome = resolution.irisBiome();
        String authoredBiome = resolution.underground()
                ? irisBiome.getAuthoredGroundBiome(biomeRng, engine, resolution.blockX(), resolution.blockY(), resolution.blockZ())
                : irisBiome.getAuthoredSkyBiome(biomeRng, engine, resolution.blockX(), resolution.blockY(), resolution.blockZ());
        H holder = biomeRegistry.lookup(resolvedVanillaBiome(authoredBiome));
        return holder != null ? holder : getFallbackBiome();
    }

    private H vanillaDerivativeHolder(IrisBiome irisBiome) {
        Biome vanillaDerivative = irisBiome.resolveVanillaDerivative(this::resolvedVanillaBiome);
        return biomeRegistry.lookup(vanillaDerivative);
    }

    /**
     * {@link #authoredVanillaBiome} remembered per spelling once it names a biome. A spelling that names none, or
     * whose lookup fails while the server registry is not ready yet, resolves to no biome and is tried again on the
     * next call.
     */
    private Biome resolvedVanillaBiome(String authoredBiome) {
        if (authoredBiome == null) {
            return null;
        }
        return authoredVanillaBiomes.computeIfAbsent(authoredBiome, spelling -> new AtomicCache<>())
                .aquire(() -> authoredVanillaBiome(authoredBiome));
    }

    private H customBiomeHolder(BiomeResolution resolution, CustomBiomeLookup<H> customBiomes) {
        IrisBiomeCustom customBiome = resolution.irisBiome().getCustomBiome(
                biomeRng, engine, resolution.blockX(), resolution.blockY(), resolution.blockZ());
        H holder = customBiome == null ? null : customBiomes.holder(resolution.dimension(), customBiome);
        return holder != null ? holder : getFallbackBiome();
    }

    private H runtimeCustomHolder(IrisDimension owner, IrisBiomeCustom customBiome) {
        return runtimeBiomeState().customBiomes().get(customBiomeKey(owner, customBiome.getId()));
    }

    private H resolvePhysicalBiomeHolder(String physicalKey) {
        H holder = catalog.holder(physicalKey);
        if (holder == null) {
            throw new IllegalStateException("Historical Iris biome '" + physicalKey
                    + "' is not registered in the active world registry.");
        }
        return holder;
    }

    private H getFallbackBiome() {
        if (fallbackBiome != null) {
            return fallbackBiome;
        }
        H holder = catalog.fallbackBiome();
        if (holder != null) {
            return holder;
        }
        throw new IllegalStateException("Unable to resolve any biome holder fallback for Iris biome source");
    }

    private boolean usesFlatStudioTerrain() {
        return platformGenerator != null && platformGenerator.usesFlatStudioTerrain();
    }

    private GenerationHistoryRuntimeRouter.CoordinateScope openHistoryCoordinateScope(int blockX, int blockZ,
                                                                                     String operation) {
        if (!(engine instanceof IrisEngine irisEngine)) {
            return null;
        }
        try {
            return irisEngine.openGenerationHistoryCoordinateScope(blockX, blockZ);
        } catch (IOException failure) {
            throw new IllegalStateException("Iris " + operation + " could not route generation history at "
                    + blockX + "," + blockZ + ".", failure);
        }
    }

    private void evictRuntimeCaches(int runtimeId) {
        runtimeBiomes.evict(runtimeId);
        visibleBiomes.evictRuntime(runtimeId);
        structureBiomes.evictRuntime(runtimeId);
        surfaceStructureBiomes.evictRuntime(runtimeId);
        naturalSurfaceStructureBiomes.evictRuntime(runtimeId);
    }

    private BukkitRuntimeBiomes.State<H, V> runtimeBiomeState() {
        return runtimeBiomes.current(engine);
    }

    private final class ChunkVisibleResolver implements VisibleResolver<H> {
        private final IrisDimensionCarvingResolver.State resolverState = new IrisDimensionCarvingResolver.State();
        private final boolean flat = usesFlatStudioTerrain();
        private BukkitChunkBiomeColumns<H> chunk;

        @Override
        public H biome(int quartX, int quartY, int quartZ) {
            if (flat) {
                return fallbackBiome;
            }
            int chunkX = quartX >> 2;
            int chunkZ = quartZ >> 2;
            BukkitChunkBiomeColumns<H> current = chunk;
            if (current == null || !current.covers(chunkX, chunkZ)) {
                current = new BukkitChunkBiomeColumns<>(engine, chunkX, chunkZ, runtimeBiomeState().customBiomes());
                chunk = current;
            }
            return resolveVisibleBiomeHolder(quartX, quartY, quartZ, resolverState, null, current, current);
        }
    }

    public record RuntimeOptions<H, V>(long seed, Engine engine, ChunkGenerationHost platformGenerator,
                                      Supplier<NativeBiomeRegistry<H, V>> possibleBiomeRegistry) {
        public RuntimeOptions {
            Objects.requireNonNull(engine, "engine");
            Objects.requireNonNull(possibleBiomeRegistry, "possible biome registry");
        }
    }
}
