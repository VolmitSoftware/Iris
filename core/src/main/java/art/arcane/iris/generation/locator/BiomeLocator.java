package art.arcane.iris.generation.locator;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.BiomeEnvironment;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.world.history.SavedBiomeRuntime;
import art.arcane.iris.generation.runtime.GenerationSessionException;
import art.arcane.iris.generation.runtime.GenerationSessionLease;
import art.arcane.iris.generation.runtime.WrongEngineBroException;
import art.arcane.iris.generation.subterrain.IrisSubterrainFeature;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainPlan;
import art.arcane.iris.generation.subterrain.SubterrainPosition;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingEntry;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.world.history.GenerationSemanticIndex;
import art.arcane.iris.world.history.GenerationSemanticQueries;
import art.arcane.iris.world.history.GenerationFindCatalog;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.ChunkGenerationSemantics;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.util.math.Position2;
import art.arcane.volmlib.util.matter.MatterCavern;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

public final class BiomeLocator implements Locator<IrisBiome> {
    private static final Set<String> HAZARDOUS_FLOORS = Set.of("minecraft:magma_block", "minecraft:campfire",
            "minecraft:soul_campfire", "minecraft:cactus", "minecraft:powder_snow", "minecraft:pointed_dripstone");

    private static final int STRIPS = 12;

    private volatile long searchDeadline = Long.MAX_VALUE;
    private final String key;
    private final boolean authored;
    private SubterrainLocator.Query roomQuery;
    private CaveRange range;
    private boolean requireDryLanding = true;
    private volatile String roomId;
    private final NamedCaveSearch design;
    private Set<String> caveHosts = Set.of();
    private boolean configured;
    private int originWorldY;
    private boolean surfaceAllowed;
    private final Set<Position2> surfaceTargets = ConcurrentHashMap.newKeySet();
    private final Set<Position2> withoutCaves = ConcurrentHashMap.newKeySet();
    private final Set<Position2> strips = ConcurrentHashMap.newKeySet();
    private volatile SubterrainPosition authoredTarget;
    private final ConcurrentHashMap<Position2, SubterrainPosition> cavernTargets = new ConcurrentHashMap<>();
    private final HydrologyShoreTargets shores;

    public BiomeLocator(String key, boolean authored) {
        this(key, authored, null);
    }

    public static BiomeLocator forRoom(SubterrainLocator.Query query, CaveRange range, boolean teleport) {
        BiomeLocator locator = new BiomeLocator(query.biome(), true);
        locator.roomQuery = query;
        locator.requireDryLanding = teleport;
        return locator.within(range);
    }

    public boolean isRoomSearch() {
        return authored && !surfaceAllowed;
    }

    public BiomeLocator within(CaveRange range) {
        this.range = range;
        return this;
    }

    public static BiomeLocator forDesign(IrisCave cave) {
        return new BiomeLocator(cave.getLoadKey(), false, new NamedCaveSearch(cave));
    }

    private BiomeLocator(String key, boolean authored, NamedCaveSearch design) {
        this.design = design;
        this.key = key;
        this.authored = authored;
        this.shores = new HydrologyShoreTargets(Set.of(key));
    }

    public static Locator<IrisBiome> forBiome(Engine engine, String key, int originWorldY) {
        return forBiome(engine, key, originWorldY, false);
    }

    public static Locator<IrisBiome> forCaveBiome(Engine engine, String key, int originWorldY) {
        return forBiome(engine, key, originWorldY, true);
    }

    private static Locator<IrisBiome> forBiome(Engine engine, String key, int originWorldY, boolean undergroundOnly) {
        LandBiomeSampler land = LandBiomeSampler.of(engine);
        if (land != null && land.knows(key)) {
            return Locator.surfaceBiome(key);
        }
        boolean authored = false;
        boolean configured = GenerationFindCatalog.hasRetainedCaveBiome(engine, key);
        Set<String> caveHosts = new HashSet<>();
        boolean surfaceAllowed = !undergroundOnly && GenerationFindCatalog.hasRetainedSurfaceBiome(engine, key);
        for (IrisRegion region : engine.getDimension().getAllRegions(engine)) {
            if (!undergroundOnly) {
                for (String root : region.getLandBiomeKeys()) {
                    surfaceAllowed |= caveBranch(engine, root).contains(key);
                }
                for (String root : region.getSeaBiomeKeys()) {
                    surfaceAllowed |= caveBranch(engine, root).contains(key);
                }
                for (String root : region.getShoreBiomeKeys()) {
                    surfaceAllowed |= caveBranch(engine, root).contains(key);
                }
            }
            for (String root : region.getCaveBiomeKeys()) {
                Set<String> branch = caveBranch(engine, root);
                if (branch.contains(key)) {
                    caveHosts.addAll(branch);
                }
            }
        }
        for (IrisDimensionCarvingEntry entry : engine.getDimension().getCarving()) {
            if (entry.isEnabled() && !entry.getBiome().isEmpty() && caveBranch(engine, entry.getBiome()).contains(key)) {
                configured = true;
            }
        }
        for (IrisSubterrainFeature feature : engine.getDimension().getSubterrainFeatures()) {
            if (feature.isEnabled() && key.equals(feature.getBiome())) {
                authored = true;
            }
        }
        for (IrisBiome biome : engine.getAllBiomes()) {
            configured |= key.equals(biome.getCarvingBiome());
        }
        if (undergroundOnly) {
            // Mixed searches run a separate room query alongside the regional search.
            if (configured || !caveHosts.isEmpty()) authored = false;
            if (!authored && !configured && caveHosts.isEmpty()) {
                for (var cave : CaveCatalog.designs(engine).values()) {
                    if (cave.biomes().contains(key)) return forDesign(cave);
                }
            }
        }
        if (!undergroundOnly && !authored && !configured && caveHosts.isEmpty()) {
            return Locator.surfaceBiome(key);
        }
        BiomeLocator locator = new BiomeLocator(key, authored);
        locator.caveHosts = Set.copyOf(caveHosts);
        locator.configured = configured;
        locator.originWorldY = originWorldY;
        locator.surfaceAllowed = surfaceAllowed;
        return locator;
    }

    private static Set<String> caveBranch(Engine engine, String root) {
        Set<String> visited = new HashSet<>();
        ArrayDeque<String> pending = new ArrayDeque<>();
        pending.add(root);
        while (!pending.isEmpty()) {
            String candidate = pending.removeFirst();
            if (!visited.add(candidate)) {
                continue;
            }
            IrisBiome biome = engine.getData().getBiomeLoader().load(candidate);
            if (biome != null) {
                pending.addAll(biome.getChildKeys());
            }
        }
        return visited;
    }

    @Override
    public CompletableFuture<Position2> find(Engine engine, Position2 origin, long timeout, Consumer<Integer> checks)
            throws WrongEngineBroException {
        searchDeadline = System.nanoTime() + timeout * 1_000_000L;
        if (design != null) return design.find(engine, origin, searchDeadline, checks, range);
        if (!authored || surfaceAllowed) return findCave(engine, origin, checks);
        CompletableFuture<Position2> result = new CompletableFuture<>();
        CompletableFuture.runAsync(() -> {
            long deadline = System.nanoTime() + timeout * 1_000_000L;
            try (GenerationSessionLease lease = engine.acquireGenerationLease("cave_biome_locator");
                 IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
                BooleanSupplier running = () -> !result.isCancelled() && !engine.isClosing() && System.nanoTime() < deadline;
                Map<SubterrainLocator.Result, SubterrainLocator.Result> safeTargets = new HashMap<>();
                CaveRange bounds = range == null
                        ? new CaveRange((origin.getX() << 4) + 8, originWorldY, (origin.getZ() << 4) + 8, 32768)
                        : range;
                SubterrainLocator.Result found = GenerationSemanticQueries.nearestSubterrain(engine,
                        roomQuery == null ? new SubterrainLocator.Query("", null, key) : roomQuery,
                        bounds.x(), bounds.y(), bounds.z(), bounds.radius(),
                        running, candidate -> {
                            if (!requireDryLanding) return true;
                            SubterrainLocator.Result safe = dryAuthoredTarget(engine, candidate, running);
                            if (safe == null || !bounds.contains(safe.x(), safe.z())) {
                                return false;
                            }
                            safeTargets.put(candidate, safe);
                            return true;
                        }).orElse(null);
                if (found != null) {
                    if (requireDryLanding) found = safeTargets.get(found);
                    roomId = found.featureId();
                    authoredTarget = new SubterrainPosition(found.x(), found.y(), found.z());
                }
                checks.accept(1);
                result.complete(found == null ? null : new Position2(found.x() >> 4, found.z() >> 4));
            } catch (Throwable error) {
                result.completeExceptionally(error);
            }
        });
        return result;
    }

    private CompletableFuture<Position2> findCave(Engine engine, Position2 origin, Consumer<Integer> checks)
            throws WrongEngineBroException {
        if (engine.isClosed()) {
            throw new WrongEngineBroException();
        }
        CompletableFuture<Position2> result = new CompletableFuture<>();
        CompletableFuture.runAsync(() -> {
            try {
                result.complete(nearestCave(engine, origin, checks, result));
            } catch (Throwable error) {
                result.completeExceptionally(error);
            }
        });
        return result;
    }

    /** The nearest chunk to land in. A strip of the biome between two other caves is only used when no wider patch is near. */
    private Position2 nearestCave(Engine engine, Position2 origin, Consumer<Integer> checks, CompletableFuture<Position2> request)
            throws Exception {
        Position2 fallback = null;
        for (int passed = 0; passed < STRIPS; ) {
            Position2 found = nearest(engine, origin, checks, request);
            if (found == null) {
                break;
            }
            CaveLanding.Patch patch = patch(engine, found);
            Position2 open = patch.strip() && fallback != null ? null : openChunk(engine, found, patch);
            if (open != null && !patch.strip()) {
                return open;
            }
            withoutCaves.add(found);
            if (patch.strip()) {
                passed++;
                fallback = fallback == null ? open : fallback;
                for (int x = -CaveLanding.MOVE; x <= CaveLanding.MOVE; x++) {
                    for (int z = -CaveLanding.MOVE; z <= CaveLanding.MOVE; z++) {
                        strips.add(new Position2(found.getX() + x, found.getZ() + z));
                    }
                }
            }
        }
        return fallback;
    }

    private Position2 nearest(Engine engine, Position2 origin, Consumer<Integer> checks, CompletableFuture<Position2> request)
            throws Exception {
        long left = TimeUnit.NANOSECONDS.toMillis(searchDeadline - System.nanoTime());
        if (left <= 0 || request.isDone()) {
            return null;
        }
        HintedLocator<IrisBiome> search = new HintedLocator<>(this, ignored -> HintedLocator.SearchPlan.unpruned());
        CompletableFuture<Position2> nearest = range == null ? search.find(engine, origin, left, checks)
                : search.find(engine, origin, left, checks, range.chunkRadius());
        request.whenComplete((chunk, error) -> nearest.cancel(true));
        return nearest.get();
    }

    @Override
    public SearchCandidate nearestRecordedCandidate(Engine engine, Position2 origin, int maximumRadius) {
        GenerationHistory history = GenerationLocatorPolicy.history(engine).orElse(null);
        if (history == null) {
            return null;
        }
        Set<Position2> rejected = new HashSet<>(withoutCaves);
        rejected.addAll(strips);
        GenerationSemanticIndex.Query query = GenerationSemanticIndex.Query.acrossActivations(
                GenerationSemanticIndex.SemanticKind.CAVE_BIOME, key,
                new ChunkGenerationSemantics.BlockPosition((origin.getX() << 4) + 8, originWorldY,
                        (origin.getZ() << 4) + 8), maximumRadius);
        while (!engine.isClosing() && !Thread.currentThread().isInterrupted() && System.nanoTime() < searchDeadline) {
            GenerationSemanticIndex.Match match = history.findRecorded(query,
                    record -> !rejected.contains(new Position2(record.chunkX(), record.chunkZ()))).orElse(null);
            if (match == null) {
                return null;
            }
            Position2 chunk = new Position2(match.chunk().chunkX(), match.chunk().chunkZ());
            SubterrainPosition target = recorded(engine, chunk);
            if (target != null) {
                return new SearchCandidate(chunk, target.x(), target.z());
            }
            rejected.add(chunk);
        }
        return null;
    }

    private SubterrainPosition recorded(Engine engine, Position2 chunk) {
        SubterrainPosition target = position(engine, chunk);
        if (target == null || range != null && !range.contains(target)) {
            return null;
        }
        cavernTargets.put(chunk, target);
        return target;
    }

    CaveLanding.Patch patch(Engine engine, Position2 found) {
        SubterrainPosition target = position(engine, found);
        if (target == null || authored || surfaceTargets.contains(found)) {
            return new CaveLanding.Patch(List.of(), false);
        }
        int y = target.y() - engine.getMinHeight();
        return GenerationLocatorPolicy.evaluateValueScoped(engine, found, () -> CaveLanding.around(found, chunk -> {
            IrisBiome biome = engine.getCaveBiome((chunk.getX() << 4) + 8, y, (chunk.getZ() << 4) + 8);
            return biome != null && key.equals(biome.getLoadKey());
        }));
    }

    /** A chunk of the found patch with a cave to land in. The nearest one is mostly on the edge, so chunks further inside go first. */
    Position2 openChunk(Engine engine, Position2 found, CaveLanding.Patch patch) {
        if (authored || surfaceTargets.contains(found) || position(engine, found) == null) {
            return found;
        }
        List<Position2> chunks = new ArrayList<>(patch.deeper());
        chunks.add(found);
        for (Position2 chunk : chunks) {
            if (System.nanoTime() >= searchDeadline || engine.isClosing()) {
                return found;
            }
            if (GenerationLocatorPolicy.allowsActivePrediction(engine, chunk)
                    ? GenerationLocatorPolicy.evaluateScoped(engine, chunk, () -> hasCavern(engine, chunk))
                    : recorded(engine, chunk) != null) {
                return chunk;
            }
        }
        return null;
    }

    @Override
    public boolean matches(Engine engine, Position2 chunk) {
        if (withoutCaves.contains(chunk)) {
            return false;
        }
        if (surfaceAllowed && Locator.chunkContainsSurfaceBiome(engine, chunk, key, shores)) {
            surfaceTargets.add(chunk);
            return true;
        }
        return !strips.contains(chunk) && position(engine, chunk) != null;
    }

    boolean hasCavern(Engine engine, Position2 chunk) {
        try (GenerationSessionLease lease = engine.acquireGenerationLease("cave_biome_matter")) {
            ChunkContext context = new ChunkContext(chunk.getX() << 4, chunk.getZ() << 4, engine.getComplex(),
                    lease.sessionId(), false, ChunkContext.PrefillPlan.NONE, null);
            try (IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), context)) {
                engine.generateMatter(chunk.getX(), chunk.getZ(), true, context);
                CaveLanding landing = new CaveLanding();
                engine.getMantle().getMantle().iterateChunk(chunk.getX(), chunk.getZ(), MatterCavern.class, (x, y, z, cavern) -> {
                    if (dryCavern(cavern) && (range == null || range.contains((chunk.getX() << 4) + x, (chunk.getZ() << 4) + z))) {
                        landing.open(x, y, z);
                    }
                });
                for (CaveLanding.Gap gap : landing.tallestFirst(8, 0, 8)) {
                    int x = (chunk.getX() << 4) + gap.x();
                    int z = (chunk.getZ() << 4) + gap.z();
                    SubterrainPosition target = cavernPosition(engine, x, gap.y(), z);
                    if (target != null && cavernPosition(engine, x, gap.middle(), z) != null) {
                        cavernTargets.put(chunk, target);
                        return true;
                    }
                }
                return false;
            }
        } catch (GenerationSessionException error) {
            throw new IllegalStateException(error);
        }
    }

    public SubterrainPosition position(Engine engine, Position2 chunk) {
        if (design != null) return design.match() == null ? null : design.match().position();
        if (authoredTarget != null || cavernTargets.containsKey(chunk) || surfaceTargets.contains(chunk) || authored
                || activePredictionWithoutHistory(engine, chunk)) {
            return position(engine, chunk, Optional.empty());
        }
        try {
            CompletableFuture<Optional<SavedBiomeRuntime.ReadSession>> preparation = prepareRead(engine, chunk);
            Optional<SavedBiomeRuntime.ReadSession> read = searchDeadline == Long.MAX_VALUE
                    ? preparation.get() : preparation.get(Math.max(1L, searchDeadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            return position(engine, chunk, read);
        } catch (TimeoutException error) {
            return null;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new CompletionException(error);
        } catch (ExecutionException error) {
            throw new CompletionException(error.getCause());
        }
    }

    private SubterrainPosition position(Engine engine, Position2 chunk, Optional<SavedBiomeRuntime.ReadSession> read) {
        return GenerationLocatorPolicy.evaluateValueScoped(engine, chunk, () -> positionScoped(engine, chunk, read));
    }

    private SubterrainPosition positionScoped(Engine engine, Position2 chunk, Optional<SavedBiomeRuntime.ReadSession> read) {
        if (surfaceTargets.contains(chunk)) {
            int x = (chunk.getX() << 4) + 8;
            int z = (chunk.getZ() << 4) + 8;
            return new SubterrainPosition(x, engine.getMinHeight() + engine.getHeight(x, z, false) + 2, z);
        }
        SubterrainPosition cavern = cavernTargets.get(chunk);
        if (cavern != null) {
            return cavern;
        }
        int x = (chunk.getX() << 4) + 8;
        int z = (chunk.getZ() << 4) + 8;
        if (authored) {
            if (authoredTarget != null && authoredTarget.x() >> 4 == chunk.getX()
                    && authoredTarget.z() >> 4 == chunk.getZ()) {
                return authoredTarget;
            }
            for (SubterrainPlan plan : engine.getComplex().getSubterrainPlanner().plansForBounds(x - 8, z - 8, x + 7, z + 7)) {
                if (!key.equals(plan.biome())) {
                    continue;
                }
                SubterrainPosition anchor = plan.anchor();
                SubterrainCell owner = engine.getComplex().getSubterrainPlanner().sample(anchor.x(), anchor.y(), anchor.z());
                if (owner.occupied() && plan.id().equals(owner.room().featureId())) {
                    SubterrainLocator.Result safe = dryAuthoredTarget(engine,
                            new SubterrainLocator.Result(plan.id(), plan.family(), plan.biome(), anchor.x(), anchor.y(), anchor.z()),
                            () -> !engine.isClosing());
                    if (safe != null) {
                        return new SubterrainPosition(safe.x(), safe.y(), safe.z());
                    }
                }
            }
            return null;
        }
        if (read.isEmpty() && !configured && !caveHosts.isEmpty()) {
            IrisBiome host = engine.getCaveBiome(x, z);
            if (host == null || !caveHosts.contains(host.getLoadKey())) {
                return null;
            }
        }
        for (int radius = 0; radius <= (read.isPresent() ? 8 : 0); radius++) {
            for (int columnX = Math.max(x - 8, x - radius); columnX <= Math.min(x + 7, x + radius); columnX++) {
                for (int columnZ = Math.max(z - 8, z - radius); columnZ <= Math.min(z + 7, z + radius); columnZ++) {
                    if (Math.max(Math.abs(columnX - x), Math.abs(columnZ - z)) != radius) {
                        continue;
                    }
                    int top = Math.min(engine.getHeight() - 2, engine.getHeight(columnX, columnZ) - 2);
                    for (int y = top; y >= 1; y--) {
                        if (Thread.currentThread().isInterrupted() || engine.isClosing() || System.nanoTime() >= searchDeadline) {
                            return null;
                        }
                        IrisBiome saved = savedBiomeAt(columnX, y + engine.getMinHeight(), columnZ, read);
                        IrisBiome biome = saved != null ? saved : engine.getCaveBiome(columnX, y, columnZ);
                        if (biome != null && key.equals(biome.getLoadKey())) {
                            return new SubterrainPosition(columnX, y + engine.getMinHeight(), columnZ);
                        }
                    }
                }
            }
        }
        return null;
    }

    private static SubterrainLocator.Result dryAuthoredTarget(Engine engine, SubterrainLocator.Result candidate,
                                                               BooleanSupplier running) {
        return GenerationSemanticQueries.drySubterrainLanding(engine, candidate, running).orElse(null);
    }

    private static boolean activePredictionWithoutHistory(Engine engine, Position2 chunk) {
        if (!(engine instanceof IrisEngine irisEngine)) {
            return true;
        }
        GenerationHistoryRuntimeRouter router = irisEngine.getGenerationHistoryRuntimeRouter().orElse(null);
        if (router == null) {
            return true;
        }
        GenerationHistory history = router.history();
        return history.isActiveUnowned(chunk.getX(), chunk.getZ()) && history.semantics(chunk.getX(), chunk.getZ()).isEmpty();
    }

    public CompletableFuture<Optional<SavedBiomeRuntime.ReadSession>> prepareRead(Engine engine, Position2 chunk) {
        if (engine instanceof IrisEngine irisEngine) {
            GenerationHistoryRuntimeRouter router = irisEngine.getGenerationHistoryRuntimeRouter().orElse(null);
            if (router != null) {
                return router.biomes().readChunkAsync(chunk.getX(), chunk.getZ()).thenApply(Optional::of);
            }
        }
        return CompletableFuture.completedFuture(Optional.empty());
    }

    public SubterrainPosition landing(Engine engine, NativeWorld world, SubterrainPosition target,
                                     Optional<SavedBiomeRuntime.ReadSession> read) {
        return GenerationLocatorPolicy.evaluateValueScoped(engine, new Position2(target.x() >> 4, target.z() >> 4),
                () -> landingScoped(engine, world, target, read));
    }

    private SubterrainPosition landingScoped(Engine engine, NativeWorld world, SubterrainPosition target,
                                             Optional<SavedBiomeRuntime.ReadSession> read) {
        if (surfaceTargets.contains(new Position2(target.x() >> 4, target.z() >> 4))) {
            return target;
        }
        int minimumX = target.x() >> 4 << 4;
        int minimumZ = target.z() >> 4 << 4;
        int bottom = world.minHeight() + 1;
        CaveLanding landing = new CaveLanding();
        for (int x = minimumX; x < minimumX + 16; x++) {
            for (int z = minimumZ; z < minimumZ + 16; z++) {
                if (range != null && !range.contains(x, z)) continue;
                int top = Math.min(world.maxHeight() - 2, engine.getMinHeight() + engine.getHeight(x, z) - 1);
                for (int y = bottom; y <= top; y++) {
                    if ((design == null || design.match().contains(x, y, z)) && world.getBlock(x, y, z).isAir()) {
                        landing.open(x, y - bottom, z);
                    }
                }
            }
        }
        SubterrainPosition afloat = null;
        for (CaveLanding.Gap gap : landing.tallestFirst(target.x() & 15, target.y() - bottom, target.z() & 15)) {
            if (gap.height() < 2) {
                break;
            }
            SubterrainPosition at = new SubterrainPosition(minimumX + gap.x(), gap.y() + bottom, minimumZ + gap.z());
            NativeBlockState floor = world.getBlock(at.x(), at.y() - 1, at.z());
            boolean standable = standable(floor);
            if ((standable || afloat == null && "minecraft:water".equals(floor.materialKey())) && belongs(engine, at, read)
                    && (gap.height() < 3 || belongs(engine, new SubterrainPosition(at.x(), gap.middle() + bottom, at.z()), read))) {
                if (standable) {
                    return at;
                }
                afloat = at;
            }
        }
        return afloat;
    }

    private static boolean standable(NativeBlockState floor) {
        return floor.isSolid() && !floor.isFluid() && !floor.isWaterLogged() && !hazardous(floor);
    }

    private boolean belongs(Engine engine, SubterrainPosition at, Optional<SavedBiomeRuntime.ReadSession> read) {
        if (design != null) {
            return true;
        }
        if (roomId != null) {
            SubterrainCell cell = engine.getSubterrainCell(at.x(), at.y() - engine.getMinHeight(), at.z());
            if (!cell.occupied() || !roomId.equals(cell.room().featureId())) {
                return false;
            }
            if (key.isEmpty()) {
                return true;
            }
        }
        IrisBiome biome = biomeAt(engine, at.x(), at.y(), at.z(), read);
        return biome != null && key.equals(biome.getLoadKey());
    }

    private static IrisBiome biomeAt(Engine engine, int x, int worldY, int z,
                                      Optional<SavedBiomeRuntime.ReadSession> read) {
        IrisBiome saved = savedBiomeAt(x, worldY, z, read);
        return saved != null ? saved : engine.getBiomeOrMantle(x, worldY - engine.getMinHeight(), z);
    }

    private static IrisBiome savedBiomeAt(int x, int worldY, int z,
                                           Optional<SavedBiomeRuntime.ReadSession> read) {
        return read.flatMap(session -> session.resolve(x, worldY, z, false)).map(BiomeEnvironment::biome).orElse(null);
    }

    SubterrainPosition cavernPosition(Engine engine, int x, int y, int z) {
        IrisBiome biome = engine.getBiomeOrMantle(x, y, z);
        return biome != null && key.equals(biome.getLoadKey())
                ? new SubterrainPosition(x, y + engine.getMinHeight(), z) : null;
    }

    static boolean dryCavern(MatterCavern cavern) {
        return cavern != null && cavern.isCavern() && (cavern.isAir() || cavern.getLiquid() == 3);
    }

    private static boolean hazardous(NativeBlockState state) {
        String key = state.materialKey();
        if (key == null) {
            key = state.key().split("\\[", 2)[0];
        }
        return HAZARDOUS_FLOORS.contains(key);
    }
}
