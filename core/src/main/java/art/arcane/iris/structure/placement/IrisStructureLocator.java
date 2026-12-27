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

package art.arcane.iris.structure.placement;

import art.arcane.volmlib.nativelib.terrain.structure.StructureLocateCandidate;

import art.arcane.volmlib.nativelib.terrain.NativeBlockPositionPredicate;
import art.arcane.volmlib.nativelib.terrain.StructureLocateLimitException;



import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.structure.nativegen.NativeStructurePlacementPlanner;
import art.arcane.iris.structure.nativegen.NativeStructureStartPlan;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.structure.placement.LayoutSiteIndex.RuntimeKey;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.layout.LayoutPlan;
import art.arcane.iris.structure.layout.LayoutSite;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.structure.nativegen.IrisNativeStructure;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.structure.nativegen.NativeStructureSuppression;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.Position2;
import art.arcane.volmlib.util.math.RNG;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Finds where Iris structures and placed native structures generate. A structure key matches
 * an Iris structure load key, a key in its {@code standsInFor}, or a configured native registry key.
 *
 * A per-engine index of placed keys is cached so {@code /locate} and {@code /iris goto} skip
 * the grid scan entirely for keys that are not placed (keeping them as fast as vanilla).
 *
 * For RANDOM_SPREAD placements (the common, vanilla-style spaced grid) the locator jumps
 * straight to the single candidate chunk in each spacing-sized grid cell rather than testing
 * every chunk -- roughly a {@code spacing^2} reduction in placement checks, matching vanilla
 * locate performance. Density placements use a bounded per-chunk ring scan, while concentric
 * placements enumerate their finite configured starts directly.
 */
public final class IrisStructureLocator {
    private static final int CANDIDATE_BUDGET = 4_096;
    private static final int MAX_RADIUS_CHUNKS = 2_048;
    private static final Pattern NAMESPACED_RESOURCE_KEY = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");

    /** Indexes of live engines, one for each pack an engine runs; each engine invalidates its own entries when it closes. */
    private static final Cache<RuntimeKey, PlacementIndex> INDEX_CACHE = Caffeine.newBuilder().build();
    private static final Cache<RuntimeKey, LocatableIndex> LOCATABLE_INDEX_CACHE = Caffeine.newBuilder().build();
    /** The search of an engine that nobody waits for any more. */
    private static final Map<Engine, NearestStart> GOING_ON = new ConcurrentHashMap<>();
    private static final long GOES_ON_SECONDS = 60L;
    private static final PlacementIndex EMPTY_INDEX = new PlacementIndex(
            Collections.emptySet(), Collections.emptySet(), Collections.emptyMap(), Collections.emptySet(),
            Collections.emptySet(), Collections.emptyList());
    private static final LocatableIndex EMPTY_LOCATABLE_INDEX = new LocatableIndex(
            Collections.emptySet(), Collections.emptySet(), Collections.emptySet(),
            Collections.emptySet(), Collections.emptySet(), Collections.emptySet());
    private static final LocateResult NOT_FOUND_RESULT = new LocateResult(LocateStatus.NOT_FOUND, 0, 0, 0);
    private static final LocateResult SEARCH_LIMIT_RESULT =
            new LocateResult(LocateStatus.SEARCH_LIMIT_REACHED, 0, 0, 0);
    private static final Comparator<LocatedCandidate> NEAREST_FIRST = Comparator.comparingLong(LocatedCandidate::distanceSquared)
            .thenComparingInt(candidate -> candidate.resolved().known().getX())
            .thenComparingInt(candidate -> candidate.resolved().known().getZ());

    private IrisStructureLocator() {
    }

    /** Structure keys referenced by any placement of an Iris or a native structure. */
    public static Set<String> placedKeys(Engine engine) {
        if (engine == null) {
            return Collections.emptySet();
        }
        return index(engine).loadKeys;
    }

    public static boolean isPlaced(Engine engine, String key) {
        if (engine == null || key == null || key.isEmpty()) {
            return false;
        }
        PlacementIndex placementIndex = index(engine);
        String normalizedKey = normalize(key);
        return placementIndex.normalizedLoadKeys.contains(normalizedKey)
                || placementIndex.standIns.containsKey(normalizedKey);
    }

    /** The placed structures of the pack that stand in for one of the Minecraft structures, by load key. */
    public static Set<String> standInsFor(Engine engine, Collection<String> keys) {
        Map<String, Set<String>> standIns = index(engine).standIns;
        Set<String> found = new LinkedHashSet<>();
        for (String key : keys) {
            found.addAll(standIns.getOrDefault(normalize(key), Set.of()));
        }
        return found;
    }

    /** What a structure may be called to be the one that is searched, in lower case. */
    private static Set<String> names(Engine engine, String key) {
        Set<String> names = normalized(standInsFor(engine, List.of(key)));
        names.add(normalize(key));
        return names;
    }

    private static Set<String> normalized(Collection<String> keys) {
        Set<String> normalized = new HashSet<>();
        for (String key : keys) {
            normalized.add(normalize(key));
        }
        return normalized;
    }

    public static boolean hasLocatablePlacement(Engine engine, String key) {
        if (engine == null || key == null || key.isBlank()) {
            return false;
        }
        return locatableIndex(engine).normalizedKeys().contains(normalize(key));
    }

    public static boolean hasLocatableEditablePlacement(Engine engine, String key) {
        if (engine == null || key == null || key.isBlank()) {
            return false;
        }
        return locatableIndex(engine).normalizedEditableKeys().contains(normalize(key));
    }

    public static boolean hasLocatableNativePlacement(Engine engine, String key) {
        if (engine == null || key == null || key.isBlank()) {
            return false;
        }
        return locatableIndex(engine).normalizedNativeKeys().contains(normalize(key));
    }

    public static Set<String> locatableKeys(Engine engine) {
        return locatableIndex(engine).keys();
    }

    public static Set<String> locatableEditableKeys(Engine engine) {
        return locatableIndex(engine).editableKeys();
    }

    public static Set<String> locatableNativeKeys(Engine engine) {
        return locatableIndex(engine).nativeKeys();
    }

    public static boolean hasNativePlacement(Engine engine, String key) {
        if (engine == null || key == null || key.isBlank()) {
            return false;
        }
        return index(engine).nativeKeys.contains(normalize(key));
    }

    public static boolean hasEditablePlacement(Engine engine, String key) {
        if (engine == null || key == null || key.isBlank()) {
            return false;
        }
        Set<String> names = names(engine, key);
        for (IrisStructurePlacement placement : index(engine).placements) {
            if (placement.hasIrisStructures() && matches(placement, names, engine.getData())) {
                return true;
            }
        }
        return false;
    }

    public static boolean suppressesVanilla(Engine engine, String vanillaKey) {
        if (engine == null || vanillaKey == null || vanillaKey.isEmpty()) {
            return false;
        }
        return index(engine).suppressedSources.contains(normalize(vanillaKey));
    }

    public static void invalidate(Engine engine) {
        if (engine != null) {
            INDEX_CACHE.asMap().keySet().removeIf(runtime -> runtime.engine() == engine);
            LOCATABLE_INDEX_CACHE.asMap().keySet().removeIf(runtime -> runtime.engine() == engine);
            LayoutSiteIndex.invalidate(engine);
            endLeftover(engine, GOING_ON.get(engine));
        }
    }

    static void forget(RuntimeKey runtime) {
        INDEX_CACHE.invalidate(runtime);
        LOCATABLE_INDEX_CACHE.invalidate(runtime);
    }

    public static boolean startsInChunk(Engine engine, String key, int cx, int cz) {
        if (!isPlaced(engine, key)) {
            return false;
        }
        return resolveInChunk(engine, names(engine, key), cx, cz) != null;
    }

    /** False where {@link #startsInChunk} is false for certain, known without looking at the terrain. */
    static boolean mayStartInChunk(Engine engine, String key, int chunkX, int chunkZ) {
        return isPlaced(engine, key) && mayStartInChunk(engine, names(engine, key), chunkX, chunkZ);
    }

    private static boolean mayStartInChunk(Engine engine, Set<String> names, int chunkX, int chunkZ) {
        return StructurePlacementScope.mayStartAt(engine, chunkX, chunkZ, starting(engine, names, chunkX, chunkZ));
    }

    /** The placements that start one of the structures if they start anything in the chunk. */
    private static Predicate<IrisStructurePlacement> starting(Engine engine, Set<String> names, int chunkX, int chunkZ) {
        IrisData data = engine.getData();
        return placement -> matches(placement, names, data) && draws(engine, placement, names, chunkX, chunkZ);
    }

    /** False when the placement starts another of its structures in the chunk. */
    private static boolean draws(Engine engine, IrisStructurePlacement placement, Set<String> names, int chunkX, int chunkZ) {
        if (placement.hasNativeStructures()) {
            return true;
        }
        String key = LayoutSiteIndex.of(engine).chosen(placement, chunkX, chunkZ);
        IrisStructure structure = engine.getData().load(IrisStructure.class, key, false);
        return structure == null || isNamed(key, structure, names);
    }

    public static LocateResult locateInChunk(Engine engine, String key, int chunkX, int chunkZ) {
        if (!isPlaced(engine, key)) {
            return NOT_FOUND_RESULT;
        }
        ResolvedStart resolved = resolveInChunk(engine, names(engine, key), chunkX, chunkZ);
        return resolved == null ? NOT_FOUND_RESULT : found(resolved);
    }

    /** Finds the start nearest to a block. Once the time is up it answers with the nearest one it knows by then. */
    public static LocateResult locate(Engine engine, String key, int fromBlockX, int fromBlockZ,
                                      int maxRadiusChunks, CandidateFilter candidateFilter, long timeoutMillis) {
        if (engine == null || key == null || key.isEmpty()) {
            return NOT_FOUND_RESULT;
        }
        NearestStart nearest = new NearestStart(fromBlockX, fromBlockZ, Long.MAX_VALUE);
        boolean searched = search(engine, () -> new Search(names(engine, key), spacing -> maxRadiusChunks, candidateFilter, chunks -> List.of()),
                nearest, timeoutMillis);
        LocatedCandidate found = nearest.stop();
        return found != null ? found(found.resolved()) : searched ? NOT_FOUND_RESULT : SEARCH_LIMIT_RESULT;
    }

    /**
     * Finds the start nearest to a block of a structure that stands in for one of the Minecraft structures; null when there
     * is none. Once the time is up it answers with the nearest one it knows by then, and goes on looking for the next that asks.
     *
     * @param radius     counted like Minecraft counts it, in cells of the grid a placement starts its structures on
     * @param nearerThan the squared distance in blocks a start has to beat
     * @param older      knows the starts in the land of older packs
     */
    public static StandIn locateStandIn(Engine engine, Collection<String> keys, int fromBlockX, int fromBlockZ, int radius, long nearerThan,
                                        CandidateFilter candidateFilter, OlderStarts older, long timeoutMillis) {
        NearestStart nearest = new NearestStart(fromBlockX, fromBlockZ, nearerThan);
        endLeftover(engine, GOING_ON.get(engine));
        boolean searched = search(engine, () -> {
            Set<String> structures = standInsFor(engine, keys);
            return new Search(normalized(structures), spacing -> (int) Math.min(MAX_RADIUS_CHUNKS, (long) radius * spacing), candidateFilter,
                    chunks -> older.nearest(structures, chunks));
        }, nearest, timeoutMillis);
        LocatedCandidate found = nearest.best;
        if (!searched) {
            goOn(engine, nearest);
        }
        return found == null ? null : standIn(normalized(keys), found.resolved());
    }

    /** Lets a search go on after its time was up, until another one begins: what it looks at is known to the next. */
    private static void goOn(Engine engine, NearestStart nearest) {
        endLeftover(engine, GOING_ON.put(engine, nearest));
        CompletableFuture.delayedExecutor(GOES_ON_SECONDS, TimeUnit.SECONDS).execute(() -> endLeftover(engine, nearest));
        if (engine.isClosed()) {
            endLeftover(engine, nearest);
        }
    }

    private static void endLeftover(Engine engine, NearestStart leftover) {
        if (leftover != null) {
            GOING_ON.remove(engine, leftover);
            leftover.stop();
        }
    }

    /** The structures it stands in for, spelled like the registry does; the pack check takes "stronghold" and capitals as well. */
    public static List<String> originals(IrisStructure structure) {
        return structure.getStandsInFor().stream().map(ContentGate::normalizeState)
                .filter(key -> key != null && NAMESPACED_RESOURCE_KEY.matcher(key).matches()).toList();
    }

    private static StandIn standIn(Set<String> asked, ResolvedStart start) {
        for (String original : originals(start.structure())) {
            if (asked.contains(original)) {
                return new StandIn(original, start.chunkX(), start.chunkZ(), start.goal());
            }
        }
        throw new IllegalStateException("Iris structure '" + start.structure().getLoadKey() + "' stands in for none of " + asked);
    }

    /**
     * Searches on a thread of its own, which knows the pack that generates now even when the caller stands in older land.
     * False when the search ended early, by its time or by the number of starts it may look at.
     */
    private static boolean search(Engine engine, Supplier<Search> search, NearestStart nearest, long timeoutMillis) {
        IrisContext caller = IrisContext.get();
        CompletableFuture<Boolean> finished = new CompletableFuture<>();
        Thread.ofPlatform().daemon().name("Iris Structure Search").start(() -> {
            try (IrisContext.Scope ignored = caller == null ? null : IrisContext.open(engine, caller.getGenerationSessionId(), null)) {
                searchPlacements(engine, search.get(), nearest);
                finished.complete(true);
            } catch (StructureLocateLimitException ignored) {
                finished.complete(false);
            } catch (Throwable failure) {
                finished.completeExceptionally(failure);
            }
        });
        return finished.copy().completeOnTimeout(false, timeoutMillis, TimeUnit.MILLISECONDS).join();
    }

    public static LocateResult locateInPlacementRings(
            Engine engine, String key, int fromBlockX, int fromBlockZ,
            int maxSearchRadius, CandidateFilter candidateFilter) {
        try {
            return locateInPlacementRingsFiltered(
                    engine, key, fromBlockX, fromBlockZ, maxSearchRadius, candidateFilter);
        } catch (StructureLocateLimitException ignored) {
            return SEARCH_LIMIT_RESULT;
        }
    }

    private static LocateResult locateInPlacementRingsFiltered(
            Engine engine, String key, int fromBlockX, int fromBlockZ,
            int maxSearchRadius, CandidateFilter candidateFilter) {
        if (!isPlaced(engine, key)) {
            return NOT_FOUND_RESULT;
        }
        CandidateFilter activeFilter = Objects.requireNonNull(
                candidateFilter, "Structure locate filter must not be null");
        int maximumRing = Math.clamp(maxSearchRadius, 0, MAX_RADIUS_CHUNKS);
        int centerChunkX = fromBlockX >> 4;
        int centerChunkZ = fromBlockZ >> 4;
        // A structure that stands in for this one is no start of Minecraft that could be verified.
        Set<String> names = Set.of(normalize(key));
        PlacementCatalog catalog = collectPlacementCatalog(engine, names);
        if (catalog.randomSpread().isEmpty()
                && catalog.concentricRings().isEmpty() && !catalog.hasDensity()) {
            return NOT_FOUND_RESULT;
        }
        SeedManager seedManager = engine.getSeedManager();
        if (seedManager == null) {
            throw new IllegalStateException(
                    "Iris structure locate requires a bound seed manager for '" + key + "'");
        }
        long seed = seedManager.getMantle();
        CandidateBudget candidateBudget = new CandidateBudget();
        LocatedCandidate best = nearestConcentricCandidate(
                engine, names, fromBlockX, fromBlockZ, seed, catalog, activeFilter, candidateBudget);

        for (int ring = 0; ring <= maximumRing; ring++) {
            boolean foundInRing = false;
            for (RandomSpreadParameters parameters : catalog.randomSpread().keySet()) {
                LocatedCandidate candidate = firstRandomSpreadCandidateInRing(
                        engine, names, fromBlockX, fromBlockZ,
                        centerChunkX, centerChunkZ, ring, seed,
                        parameters, activeFilter, candidateBudget);
                if (candidate == null) {
                    continue;
                }
                foundInRing = true;
                if (best == null || candidate.distanceSquared() < best.distanceSquared()) {
                    best = candidate;
                }
            }
            if (catalog.hasDensity()) {
                LocatedCandidate candidate = firstDensityCandidateInRing(
                        engine, names, fromBlockX, fromBlockZ,
                        centerChunkX, centerChunkZ, ring,
                        activeFilter, candidateBudget);
                if (candidate != null) {
                    foundInRing = true;
                    if (best == null || candidate.distanceSquared() < best.distanceSquared()) {
                        best = candidate;
                    }
                }
            }
            if (foundInRing) {
                return found(best.resolved());
            }
        }
        return best == null ? NOT_FOUND_RESULT : found(best.resolved());
    }

    private static LocatedCandidate nearestConcentricCandidate(
            Engine engine, Set<String> names, int fromBlockX, int fromBlockZ,
            long seed, PlacementCatalog catalog, CandidateFilter candidateFilter,
            CandidateBudget candidateBudget) {
        LocatedCandidate best = null;
        Set<Long> checkedChunks = new LinkedHashSet<>();
        for (IrisStructurePlacement placement : catalog.concentricRings()) {
            int count = Math.max(1, placement.getRingCount());
            for (int placementIndex = 0; placementIndex < count; placementIndex++) {
                candidateBudget.claim();
                int[] candidate = StructurePlacementGrid.concentricRingChunk(
                        placement, placementIndex, seed);
                if (candidate == null || !checkedChunks.add(chunkKey(candidate[0], candidate[1]))) {
                    continue;
                }
                ResolvedStart resolved = resolveInChunk(engine, names, candidate[0], candidate[1]);
                if (resolved == null || !candidateFilter.accept(candidate[0], candidate[1])) {
                    continue;
                }
                long distanceSquared = blockDistanceSquared(
                        resolved, fromBlockX, fromBlockZ);
                if (best == null || distanceSquared < best.distanceSquared()) {
                    best = new LocatedCandidate(resolved, distanceSquared);
                }
            }
        }
        return best;
    }

    private static LocatedCandidate firstRandomSpreadCandidateInRing(
            Engine engine, Set<String> names, int fromBlockX, int fromBlockZ,
            int centerChunkX, int centerChunkZ, int ring, long seed,
            RandomSpreadParameters parameters, CandidateFilter candidateFilter,
            CandidateBudget candidateBudget) {
        int spacing = Math.max(1, parameters.spacing());
        int centerCellX = Math.floorDiv(centerChunkX, spacing);
        int centerCellZ = Math.floorDiv(centerChunkZ, spacing);
        for (int offsetX = -ring; offsetX <= ring; offsetX++) {
            boolean edgeX = offsetX == -ring || offsetX == ring;
            for (int offsetZ = -ring; offsetZ <= ring; offsetZ++) {
                boolean edgeZ = offsetZ == -ring || offsetZ == ring;
                if (!edgeX && !edgeZ) {
                    continue;
                }
                candidateBudget.claim();
                for (int[] candidate : parameters.spots(centerCellX + offsetX, centerCellZ + offsetZ, seed)) {
                    ResolvedStart resolved = resolveInChunk(engine, names, candidate[0], candidate[1]);
                    if (resolved != null && candidateFilter.accept(candidate[0], candidate[1])) {
                        return new LocatedCandidate(
                                resolved, blockDistanceSquared(resolved, fromBlockX, fromBlockZ));
                    }
                }
            }
        }
        return null;
    }

    private static LocatedCandidate firstDensityCandidateInRing(
            Engine engine, Set<String> names, int fromBlockX, int fromBlockZ,
            int centerChunkX, int centerChunkZ, int ring,
            CandidateFilter candidateFilter, CandidateBudget candidateBudget) {
        for (int offsetX = -ring; offsetX <= ring; offsetX++) {
            boolean edgeX = offsetX == -ring || offsetX == ring;
            for (int offsetZ = -ring; offsetZ <= ring; offsetZ++) {
                boolean edgeZ = offsetZ == -ring || offsetZ == ring;
                if (!edgeX && !edgeZ) {
                    continue;
                }
                int chunkX = centerChunkX + offsetX;
                int chunkZ = centerChunkZ + offsetZ;
                candidateBudget.claim();
                ResolvedStart resolved = resolveInChunk(engine, names, chunkX, chunkZ);
                if (resolved != null && candidateFilter.accept(chunkX, chunkZ)) {
                    return new LocatedCandidate(
                            resolved, blockDistanceSquared(resolved, fromBlockX, fromBlockZ));
                }
            }
        }
        return null;
    }

    private static void searchPlacements(Engine engine, Search search, NearestStart nearest) {
        Set<String> names = search.names();
        CandidateFilter activeFilter = Objects.requireNonNull(search.filter(), "Structure locate filter must not be null");
        int pcx = nearest.blockX >> 4;
        int pcz = nearest.blockZ >> 4;
        PlacementCatalog catalog = collectPlacementCatalog(engine, names);
        if (catalog.randomSpread().isEmpty() && catalog.concentricRings().isEmpty() && !catalog.hasDensity()) {
            return;
        }
        SeedManager seedManager = engine.getSeedManager();
        if (seedManager == null) {
            throw new IllegalStateException("Iris structure locate requires a bound seed manager for " + names);
        }
        long seed = seedManager.getMantle();
        int widest = catalog.randomSpread().keySet().stream().mapToInt(RandomSpreadParameters::spacing).max().orElse(1);
        for (OlderStart older : search.older().apply(search.chunks(widest))) {
            IrisStructure structure = engine.getData().load(IrisStructure.class, older.structure(), false);
            nearest.offer(new ResolvedStart(structure, older.chunkX(), older.chunkZ(), older.known(), older.known()));
        }
        StartLooks<CellStarts> looks = looks(engine, names, nearest);
        addSpreadStarts(engine, search, catalog.randomSpread(), nearest, looks);
        looks.finish();

        CandidateBudget candidateBudget = new CandidateBudget();

        Set<Long> checkedRingChunks = new LinkedHashSet<>();
        for (IrisStructurePlacement placement : catalog.concentricRings) {
            int count = Math.max(1, placement.getRingCount());
            for (int placementIndex = 0; placementIndex < count; placementIndex++) {
                candidateBudget.claim();
                int[] candidate = StructurePlacementGrid.concentricRingChunk(placement, placementIndex, seed);
                if (candidate == null || !checkedRingChunks.add(chunkKey(candidate[0], candidate[1]))) {
                    continue;
                }
                if (!withinRadius(candidate[0], candidate[1], pcx, pcz, search.chunks(MAX_RADIUS_CHUNKS))
                        || !nearest.isOpen(candidate[0], candidate[1])) {
                    continue;
                }
                ResolvedStart resolved = resolveInChunk(engine, names, candidate[0], candidate[1]);
                if (resolved != null && activeFilter.accept(candidate[0], candidate[1])) {
                    nearest.offer(resolved);
                }
            }
        }

        if (catalog.hasDensity) {
            int max = search.chunks(1);
            for (int r = 0; r <= max; r++) {
                if (!nearest.isOpen(squareSaturated(chunkDeltaBlockDistanceLowerBound(r)))) {
                    break;
                }
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        int cx = pcx + dx;
                        int cz = pcz + dz;
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r || !nearest.isOpen(cx, cz)) {
                            continue;
                        }
                        candidateBudget.claim();
                        ResolvedStart resolved = resolveInChunk(engine, names, cx, cz);
                        if (resolved != null && activeFilter.accept(cx, cz)) {
                            nearest.offer(resolved);
                        }
                    }
                }
            }
        }
    }

    /** Hands on the cells of all grids together, nearest first, so that a grid whose starts all are refused holds up none of the others. */
    private static void addSpreadStarts(Engine engine, Search search, Map<RandomSpreadParameters, IrisStructurePlacement> grids, NearestStart nearest,
                                        StartLooks<CellStarts> looks) {
        long seed = engine.getSeedManager().getMantle();
        PriorityQueue<CellStarts> ahead = new PriorityQueue<>(Comparator.comparingLong(CellStarts::distance));
        PriorityQueue<GridRings> rings = new PriorityQueue<>(Comparator.comparingLong(GridRings::distance));
        grids.forEach((grid, onGrid) -> rings.add(new GridRings(grid, onGrid, search.chunks(grid.spacing()), nearest)));
        while (!rings.isEmpty() && nearest.isOpen(rings.peek().distance())) {
            GridRings next = rings.poll();
            addUpTo(engine, search.names(), next.distance(), ahead, nearest, looks);
            next.addStarts(seed, search.filter(), ahead);
            if (next.advance()) {
                rings.add(next);
            }
        }
        addUpTo(engine, search.names(), Long.MAX_VALUE, ahead, nearest, looks);
    }

    /** Hands on the cells up to this squared distance, nearest first and without the chunks that are ruled out at once. */
    private static void addUpTo(Engine engine, Set<String> names, long distanceSquared, PriorityQueue<CellStarts> ahead, NearestStart nearest,
                                StartLooks<CellStarts> looks) {
        while (!ahead.isEmpty() && ahead.peek().distance() <= distanceSquared) {
            CellStarts cell = ahead.poll();
            List<int[]> possible = cell.chunks().stream().filter(chunk -> nearest.isOpen(chunk[0], chunk[1])
                    && !LayoutSiteIndex.of(engine).isRefused(names, chunk[0], chunk[1])
                    && StructurePlacementScope.allowsStartAt(engine, chunk[0], chunk[1], starting(engine, names, chunk[0], chunk[1]))).toList();
            if (!possible.isEmpty()) {
                looks.add(new CellStarts(cell.onGrid(), possible, cell.distance()));
            }
        }
    }

    /** Whether one of the starts seems to stand and nothing else at a spot its cell tries before. */
    private static boolean seemsToStand(Engine engine, Set<String> names, CellStarts cell) {
        LayoutSiteIndex sites = LayoutSiteIndex.of(engine);
        long grid = StructurePlacementGrid.placementIdentity(cell.onGrid());
        for (int[] spot : tried(engine, cell)) {
            int x = spot[0];
            int z = spot[1];
            if (sites.isRefused(names, x, z)) {
                continue;
            }
            if (holds(cell.chunks(), spot) && mayStartInChunk(engine, names, x, z)) {
                if (sites.found(names, x, z) != null || sites.seemsToStand(names, x, z, () -> startsIn(engine, names, x, z))) {
                    return true;
                }
            } else if (StructurePlacementScope.mayStartAt(engine, x, z, placement -> StructurePlacementGrid.placementIdentity(placement) == grid)) {
                return false;
            }
        }
        return false;
    }

    private static List<int[]> tried(Engine engine, CellStarts cell) {
        int[] chunk = cell.chunks().getFirst();
        return LayoutSiteIndex.of(engine).spots(cell.onGrid(), chunk[0], chunk[1]);
    }

    private static boolean holds(List<int[]> chunks, int[] chunk) {
        return chunks.stream().anyMatch(other -> other[0] == chunk[0] && other[1] == chunk[1]);
    }

    /**
     * How a search looks at a cell. Planning a site takes the rivers around it, which is most of the work and refuses most
     * sites, so for a layout on the surface it guesses from an outline of the water first.
     */
    private static StartLooks<CellStarts> looks(Engine engine, Set<String> names, NearestStart nearest) {
        IrisData data = engine.getData();
        boolean layout = placements(engine).stream().filter(placement -> matches(placement, names, data)).noneMatch(IrisStructurePlacement::hasNativeStructures);
        boolean guesses = layout && engine.getComplex() != null && engine.getComplex().hasRivers();
        IrisContext context = IrisContext.get();
        return new StartLooks<>(cell -> nearest.isOpen(cell.distance()), cell -> {
            try (IrisContext.Scope ignored = context == null ? null : IrisContext.open(engine, context.getGenerationSessionId(), null)) {
                return !guesses || seemsToStand(engine, names, cell);
            }
        }, cell -> {
            try (IrisContext.Scope ignored = context == null ? null : IrisContext.open(engine, context.getGenerationSessionId(), null)) {
                return tried(engine, cell).stream().anyMatch(spot -> holds(cell.chunks(), spot) && nearest.isOpen(spot[0], spot[1])
                        && lookAt(engine, names, layout, nearest, spot[0], spot[1]));
            }
        });
    }

    private static boolean lookAt(Engine engine, Set<String> names, boolean layout, NearestStart nearest, int chunkX, int chunkZ) {
        // Taken before the look: the pack may be loaded again while a search that timed out still finishes it.
        LayoutSiteIndex sites = layout ? LayoutSiteIndex.of(engine) : null;
        ResolvedStart known = sites == null ? null : sites.found(names, chunkX, chunkZ);
        long revision = ProvisionalSampling.revision();
        ResolvedStart resolved = known == null ? resolveInChunk(engine, names, chunkX, chunkZ) : known;
        if (resolved != null) {
            nearest.offer(resolved);
        }
        if (sites != null && ProvisionalSampling.revision() == revision) {
            sites.looked(names, chunkX, chunkZ, resolved);
        }
        return resolved != null;
    }

    static boolean withinRadius(int chunkX, int chunkZ,
                                int centerChunkX, int centerChunkZ, int radius) {
        return Math.abs((long) chunkX - centerChunkX) <= radius
                && Math.abs((long) chunkZ - centerChunkZ) <= radius;
    }

    public static ResolvedPlacement resolvePlacement(Engine engine, IrisStructurePlacement placement, int cx, int cz) {
        if (engine == null || engine.getData() == null || engine.getSeedManager() == null) {
            throw new IllegalStateException("Iris structure placement requires a fully bound engine");
        }
        NativeStructurePlacementPlanner.validateBackend(placement);
        if (!placement.hasIrisStructures() || placement.getDistribution() == null) {
            throw new IllegalStateException("Iris structure placement is missing its distribution or structure list");
        }
        Start start = isFirstSpot(engine, placement, cx, cz) || LayoutSiteIndex.of(engine).mayTurnTo(placement, cx, cz) ? start(engine, placement, cx, cz) : null;
        if (start == null) {
            return null;
        }
        LayoutSite site = LayoutSiteIndex.of(engine).site(placement, cx, cz, start);
        if (!placementOutput(placement, start.key(), cx, cz, site != null, "its layout found no room", null)) {
            return null;
        }
        return new ResolvedPlacement(placement, start.key(), start.structure(), site, start.rng(), site.plan().known());
    }

    /**
     * The ground a start may take, from its plan alone and before anything else claims it, so it is the same whoever asks
     * first and never less than what is generated there. Null when the start finds no room.
     */
    public static SiteGround siteGround(Engine engine, IrisStructurePlacement placement, int cx, int cz) {
        Start start = isFirstSpot(engine, placement, cx, cz) || LayoutSiteIndex.of(engine).mayTurnTo(placement, cx, cz) ? start(engine, placement, cx, cz) : null;
        if (start == null) {
            return null;
        }
        LayoutPlan plan = LayoutSiteIndex.of(engine).undisturbed(placement, cx, cz, start);
        return plan == null ? null : new SiteGround(start.structure(), plan.bounds(), plan.built(), plan.minY());
    }

    /** The blocks of the planned sites that stand in the chunk or one right beside it, for whatever is generated after them; null when none does. */
    public static NativeBlockPositionPredicate siteBlocksNear(Engine engine, int chunkX, int chunkZ) {
        return LayoutSiteIndex.of(engine).blocksNear(chunkX, chunkZ);
    }

    /**
     * False when what the placement draws in the chunk belongs in another land, or when it finds no place there on the land
     * before rivers. Such a layout is not generated, even where rivers would make room: this is known at once, so nobody
     * plans the rivers around every start.
     */
    static boolean standsBeforeRivers(Engine engine, IrisStructurePlacement placement, int chunkX, int chunkZ) {
        if (!placement.hasIrisStructures()) {
            return true;
        }
        if (!isOpen(engine, placement, chunkX, chunkZ)) {
            return false;
        }
        IrisComplex complex = engine.getComplex();
        return placement.isUnderground() || complex == null || !complex.hasRivers()
                || LayoutSiteIndex.of(engine).standsBeforeRivers(placement, chunkX, chunkZ);
    }

    /** The same without a look at the land where a cell only turns to the chunk when others are refused. */
    static boolean mayStand(Engine engine, IrisStructurePlacement placement, int chunkX, int chunkZ) {
        return isFirstSpot(engine, placement, chunkX, chunkZ) ? standsBeforeRivers(engine, placement, chunkX, chunkZ)
                : !placement.hasIrisStructures() || isOpen(engine, placement, chunkX, chunkZ);
    }

    private static boolean isOpen(Engine engine, IrisStructurePlacement placement, int chunkX, int chunkZ) {
        return isFirstSpot(engine, placement, chunkX, chunkZ) || LayoutSiteIndex.of(engine).isOpen(placement, chunkX, chunkZ);
    }

    private static boolean isFirstSpot(Engine engine, IrisStructurePlacement placement, int chunkX, int chunkZ) {
        int[] first = StructurePlacementGrid.firstSpot(placement, chunkX, chunkZ, engine.getSeedManager().getMantle());
        return first[0] == chunkX && first[1] == chunkZ;
    }

    private static Position2 drawOrigin(RNG rng, int chunkX, int chunkZ) {
        int x = (chunkX << 4) + rng.nextInt(16);
        return new Position2(x, (chunkZ << 4) + rng.nextInt(16));
    }

    /** Which structure the placement starts in the chunk and where; null when it starts none. */
    static Start start(Engine engine, IrisStructurePlacement placement, int cx, int cz) {
        long seed = engine.getSeedManager().getMantle();
        if (!StructurePlacementGrid.startsInChunk(placement, cx, cz, seed)) {
            return null;
        }

        RNG rng = StructurePlacementGrid.placementRng(placement, cx, cz, seed);
        Position2 origin = drawOrigin(rng, cx, cz);
        Integer baseY = resolveBaseY(engine, placement, origin.getX(), origin.getZ(), rng);
        if (baseY == null) {
            return null;
        }
        if (!placement.isUnderwater() && NativeStructurePlacementPlanner.isSubmerged(engine, origin.getX(), origin.getZ())) {
            return null;
        }
        String selectedKey = LayoutSiteIndex.of(engine).chosen(placement, cx, cz);
        IrisStructure structure = engine.getData().load(IrisStructure.class, selectedKey, false);
        if (structure == null) {
            throw new IllegalStateException("Iris structure placement references missing structure '"
                    + selectedKey + "'");
        }
        if (structure.isCompatExcluded()) {
            // Gated out on this Minecraft version; the pack report already says why.
            return null;
        }
        structure.requireLayout();
        return new Start(selectedKey, structure, rng, rng.nextLong(), origin.getX(), baseY, origin.getZ());
    }

    /** The structure the placement draws in the chunk and where, told without a look at the land; null when it draws none. */
    static Drawn drawn(Engine engine, IrisStructurePlacement placement, int cx, int cz) {
        String key = LayoutSiteIndex.of(engine).chosen(placement, cx, cz);
        IrisStructure structure = engine.getData().load(IrisStructure.class, key, false);
        if (structure == null || structure.isCompatExcluded()) {
            return null;
        }
        Position2 origin = drawOrigin(StructurePlacementGrid.placementRng(placement, cx, cz, engine.getSeedManager().getMantle()), cx, cz);
        return new Drawn(structure, origin.getX(), origin.getZ());
    }

    /** The layout a surface placement draws in the chunk, on the ground as it is before rivers; null when it draws none. */
    static Start naturalStart(Engine engine, IrisStructurePlacement placement, int cx, int cz) {
        RNG rng = StructurePlacementGrid.placementRng(placement, cx, cz, engine.getSeedManager().getMantle());
        Position2 origin = drawOrigin(rng, cx, cz);
        String key = LayoutSiteIndex.of(engine).chosen(placement, cx, cz);
        IrisStructure structure = engine.getData().load(IrisStructure.class, key, false);
        if (structure == null || structure.getLayout() == null) {
            return null;
        }
        int ground = engine.getComplex().naturalTrueHeight(origin.getX(), origin.getZ());
        return new Start(key, structure, rng, rng.nextLong(), origin.getX(), engine.getMinHeight() + ground, origin.getZ());
    }

    /** Whether the start of {@link #naturalStart} lies under the sea and the placement keeps out of it. */
    static boolean isNaturallySubmerged(Engine engine, IrisStructurePlacement placement, Start start) {
        if (placement.isUnderwater()) {
            return false;
        }
        int ground = start.y() - engine.getMinHeight();
        LandRuntime land = engine.getComplex().getLand();
        // Dry ground of a datapack can lie below the sea.
        return land == null || land.plan().owner(start.x(), start.z()) == LandPlan.IRIS ? ground < engine.getDimension().getFluidHeight()
                : ground < Math.round(engine.getComplex().getWaterHeadStream().getDouble(start.x(), start.z()));
    }

    /** What a placement draws in a chunk, whether or not the land lets it start there. */
    record Drawn(IrisStructure structure, int x, int z) {
        /** Whether a site of the structure could get as far as the bounds. */
        boolean reaches(LayoutBounds bounds) {
            return new LayoutBounds(x, z, x, z).grown(LayoutSite.radius(structure.getMaxSizeChunks())).intersects(bounds, 0);
        }
    }

    /**
     * What a placement starts in a chunk, before anything is known about its blocks.
     *
     * @param layoutSeed what a layout plans its site from
     */
    record Start(String key, IrisStructure structure, RNG rng, long layoutSeed, int x, int y, int z) {
    }

    /**
     * @param bounds the columns the structure stays inside
     * @param built  those and the ones it may dig a way into a cave through
     * @param minY   the lowest world height it builds at
     */
    public record SiteGround(IrisStructure structure, LayoutBounds bounds, LayoutBounds built, int minY) {
    }

    public static boolean allowsResolvedFootprint(Engine engine, ResolvedPlacement resolved) {
        return allowsFootprint(engine, resolved.site().plan().bounds());
    }

    static boolean allowsFootprint(Engine engine, LayoutBounds bounds) {
        IrisComplex complex = engine.getComplex();
        return complex == null || complex.allowsNewGenerationFootprint(bounds.minX(), bounds.minZ(), bounds.maxX(), bounds.maxZ());
    }

    public static boolean placementOutput(IrisStructurePlacement placement, String structureKey, int chunkX, int chunkZ,
                                          boolean outputPresent, String cause, String detail) {
        if (outputPresent) {
            return true;
        }
        if (placement != null && NativeStructureSuppression.REPLACE_SOURCE == placement.getNativeSuppression()) {
            String key = structureKey == null || structureKey.isBlank()
                    ? String.valueOf(placement.getStructures()) : structureKey;
            GenerationFailures.skipStructure(key, cause, detail, chunkX, chunkZ);
        }
        return false;
    }

    private static ResolvedStart resolveInChunk(Engine engine, Set<String> names, int cx, int cz) {
        if (!Collections.disjoint(index(engine).nativeKeys, names)) {
            for (NativeStructureStartPlan plan : NativeStructurePlacementPlanner.plansAt(engine, cx, cz)) {
                if (names.contains(normalize(plan.source().getStructure()))) {
                    IrisPosition corner = new IrisPosition(cx << 4, plan.baseY(), cz << 4);
                    return new ResolvedStart(null, cx, cz, corner, corner);
                }
            }
        }
        for (IrisStructurePlacement placement : startsIn(engine, names, cx, cz)) {
            ResolvedPlacement resolved = resolvePlacement(engine, placement, cx, cz);
            if (resolved != null && matchesResolved(resolved, names)) {
                LayoutPlan plan = resolved.site().plan();
                return new ResolvedStart(resolved.structure(), cx, cz, plan.known(), plan.goal());
            }
        }
        return null;
    }

    /** The placements that start in the chunk and may start the structure. */
    private static List<IrisStructurePlacement> startsIn(Engine engine, Set<String> names, int cx, int cz) {
        Predicate<IrisStructurePlacement> starting = starting(engine, names, cx, cz);
        return StructurePlacementScope.startsAt(engine, cx, cz, placement -> !placement.hasNativeStructures() && starting.test(placement));
    }

    private static Integer resolveBaseY(Engine engine, IrisStructurePlacement placement, int originX, int originZ, RNG rng) {
        int worldMin = engine.getMinHeight() + 1;
        int worldMax = engine.getMinHeight() + engine.getHeight() - 1;
        if (worldMin > worldMax) {
            return null;
        }
        if (!placement.isUnderground()) {
            int surfaceY = Engine.hostHeight(engine, originX, originZ, true) + engine.getMinHeight();
            return surfaceY < placement.getMinHeight() || surfaceY > placement.getMaxHeight() ? null : surfaceY;
        }
        int bandMin = Math.max(worldMin, Math.min(placement.getMinHeight(), placement.getMaxHeight()));
        int bandMax = Math.min(worldMax, Math.max(placement.getMinHeight(), placement.getMaxHeight()));
        if (bandMin > bandMax) {
            return null;
        }
        return randomInclusive(rng, bandMin, bandMax);
    }

    private static int randomInclusive(RNG rng, int minimum, int maximum) {
        if (minimum == maximum) {
            return minimum;
        }
        return minimum + rng.nextInt((maximum - minimum) + 1);
    }

    private static PlacementCatalog collectPlacementCatalog(Engine engine, Set<String> names) {
        Map<RandomSpreadParameters, IrisStructurePlacement> randomSpread = new LinkedHashMap<>();
        List<IrisStructurePlacement> concentricRings = new ArrayList<>();
        boolean hasDensity = false;
        for (IrisStructurePlacement placement : index(engine).placements) {
            if (!isSearchablePlacement(engine, placement)
                    || !matches(placement, names, engine.getData())) {
                continue;
            }
            if (placement.getDistribution() == StructureDistribution.RANDOM_SPREAD) {
                randomSpread.putIfAbsent(new RandomSpreadParameters(
                        Math.max(1, placement.getSpacing()), placement.getSeparation(),
                        StructurePlacementGrid.placementSalt(placement), StructurePlacementGrid.spotCount(placement)), placement);
            } else if (placement.getDistribution() == StructureDistribution.CONCENTRIC_RINGS) {
                concentricRings.add(placement);
            } else if (placement.getDistribution() == StructureDistribution.DENSITY) {
                hasDensity = true;
            }
        }
        return new PlacementCatalog(randomSpread, List.copyOf(concentricRings), hasDensity);
    }

    static boolean isSearchableDensityPlacement(Engine engine, IrisStructurePlacement placement) {
        return placement != null
                && placement.getDistribution() == StructureDistribution.DENSITY
                && isSearchablePlacement(engine, placement);
    }

    static boolean isSearchablePlacement(Engine engine, IrisStructurePlacement placement) {
        if (engine == null || placement == null || placement.getDistribution() == null
                || engine.getHeight() <= 0) {
            return false;
        }
        if (placement.getDistribution() == StructureDistribution.DENSITY
                && !(placement.getDensity() > 0.0)) {
            return false;
        }
        long worldMin = (long) engine.getMinHeight() + (placement.isUnderground() ? 1L : 0L);
        long worldMax = (long) engine.getMinHeight() + engine.getHeight()
                - 1L;
        if (worldMin > worldMax) {
            return false;
        }
        long configuredMin = placement.isUnderground()
                ? Math.min(placement.getMinHeight(), placement.getMaxHeight())
                : placement.getMinHeight();
        long configuredMax = placement.isUnderground()
                ? Math.max(placement.getMinHeight(), placement.getMaxHeight())
                : placement.getMaxHeight();
        return configuredMin <= configuredMax && configuredMin <= worldMax && configuredMax >= worldMin;
    }

    private static long blockDistanceSquared(
            ResolvedStart resolved, int fromBlockX, int fromBlockZ) {
        long dx = (long) resolved.known().getX() - fromBlockX;
        long dz = (long) resolved.known().getZ() - fromBlockZ;
        return distanceSquaredSaturated(dx, dz);
    }

    static long chunkBlockDistanceSquaredLowerBound(
            int chunkX, int chunkZ, int fromBlockX, int fromBlockZ) {
        long minimumX = (long) chunkX << 4;
        long minimumZ = (long) chunkZ << 4;
        long dx = axisDistance(fromBlockX, minimumX, minimumX + 15L);
        long dz = axisDistance(fromBlockZ, minimumZ, minimumZ + 15L);
        return distanceSquaredSaturated(dx, dz);
    }

    private static long axisDistance(long point, long minimum, long maximum) {
        if (point < minimum) {
            return minimum - point;
        }
        if (point > maximum) {
            return point - maximum;
        }
        return 0L;
    }

    private static long chunkDeltaBlockDistanceLowerBound(long chunkDelta) {
        return chunkDelta <= 0L ? 0L : chunkDelta * 16L - 15L;
    }

    private static long distanceSquaredSaturated(long dx, long dz) {
        long xSquared = squareSaturated(dx);
        long zSquared = squareSaturated(dz);
        if (Long.MAX_VALUE - xSquared < zSquared) {
            return Long.MAX_VALUE;
        }
        return xSquared + zSquared;
    }

    private static long squareSaturated(long value) {
        long absolute = Math.abs(value);
        if (absolute > 3_037_000_499L) {
            return Long.MAX_VALUE;
        }
        return absolute * absolute;
    }

    private static LocateResult found(ResolvedStart start) {
        return new LocateResult(LocateStatus.FOUND, start.known().getX(), start.known().getY(), start.known().getZ());
    }

    static long cellRingDistanceLowerBound(int ring, int spacing, int pcx, int pcz,
                                           int centerCellX, int centerCellZ) {
        if (ring <= 0) {
            return 0L;
        }
        int localX = pcx - (centerCellX * spacing);
        int localZ = pcz - (centerCellZ * spacing);
        long ringOffset = (long) ring * spacing;
        long positiveX = ringOffset - localX;
        long negativeX = ringOffset + localX - (spacing - 1L);
        long positiveZ = ringOffset - localZ;
        long negativeZ = ringOffset + localZ - (spacing - 1L);
        return Math.min(Math.min(positiveX, negativeX), Math.min(positiveZ, negativeZ));
    }

    private static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) ^ (cz & 0xffffffffL);
    }

    private static boolean matches(IrisStructurePlacement placement, Set<String> names, IrisData data) {
        if (placement == null || data == null) {
            return false;
        }
        if (placement.getNativeStructures() != null) {
            for (IrisNativeStructure source : placement.getNativeStructures()) {
                if (source != null && names.contains(normalize(source.getStructure()))) {
                    return true;
                }
            }
        }
        if (placement.getStructures() == null) {
            return false;
        }
        for (String structureKey : placement.getStructures()) {
            if (structureKey == null || structureKey.isBlank()) {
                continue;
            }
            IrisStructure structure = data.load(IrisStructure.class, structureKey, false);
            if (structure == null) {
                continue;
            }
            if (isNamed(structureKey, structure, names)) {
                return true;
            }
        }
        return false;
    }

    static boolean matchesResolved(ResolvedPlacement resolved, Set<String> names) {
        return isNamed(resolved.structureKey(), resolved.structure(), names);
    }

    private static boolean isNamed(String structureKey, IrisStructure structure, Set<String> names) {
        return names.contains(normalize(structureKey)) || names.contains(normalize(structure.getLoadKey()));
    }

    private static String normalize(String key) {
        return key == null ? "" : key.toLowerCase(Locale.ROOT);
    }

    /** Every structure placement the engine's dimension, regions and biomes list. */
    static List<IrisStructurePlacement> placements(Engine engine) {
        return index(engine).placements;
    }

    private static PlacementIndex index(Engine engine) {
        if (engine == null) {
            return EMPTY_INDEX;
        }
        if (engine.getData() == null || engine.getDimension() == null) {
            throw new IllegalStateException("Iris structure index requires a fully bound engine and dimension");
        }
        if (engine.isClosed()) {
            return build(engine);
        }
        return INDEX_CACHE.get(RuntimeKey.of(engine), ignored -> {
            LayoutSiteIndex.releaseWithRuntimes(engine);
            return build(engine);
        });
    }

    private static LocatableIndex locatableIndex(Engine engine) {
        if (engine == null) {
            return EMPTY_LOCATABLE_INDEX;
        }
        if (engine.isClosed()) {
            return buildLocatableIndex(engine);
        }
        return LOCATABLE_INDEX_CACHE.get(RuntimeKey.of(engine), ignored -> buildLocatableIndex(engine));
    }

    private static LocatableIndex buildLocatableIndex(Engine engine) {
        IrisData data = engine.getData();
        Set<String> keys = new LinkedHashSet<>();
        Set<String> normalizedKeys = new LinkedHashSet<>();
        Set<String> editableKeys = new LinkedHashSet<>();
        Set<String> normalizedEditableKeys = new LinkedHashSet<>();
        Set<String> nativeKeys = new LinkedHashSet<>();
        Set<String> normalizedNativeKeys = new LinkedHashSet<>();
        for (IrisStructurePlacement placement : index(engine).placements) {
            if (!isSearchablePlacement(engine, placement)) {
                continue;
            }
            if (placement.hasNativeStructures()) {
                for (IrisNativeStructure source : placement.getNativeStructures()) {
                    addLocatableKey(source.getStructure(), keys, normalizedKeys);
                    addLocatableKey(source.getStructure(), nativeKeys, normalizedNativeKeys);
                }
                continue;
            }
            for (String structureKey : placement.getStructures()) {
                IrisStructure structure = data.load(IrisStructure.class, structureKey, false);
                if (structure == null) {
                    throw new IllegalStateException(
                            "Iris structure placement references missing structure '" + structureKey + "'");
                }
                addLocatableKey(structureKey, keys, normalizedKeys);
                addLocatableKey(structureKey, editableKeys, normalizedEditableKeys);
                addLocatableKey(structure.getLoadKey(), keys, normalizedKeys);
                addLocatableKey(structure.getLoadKey(), editableKeys, normalizedEditableKeys);
                for (String original : originals(structure)) {
                    addLocatableKey(original, keys, normalizedKeys);
                    addLocatableKey(original, editableKeys, normalizedEditableKeys);
                }
            }
        }
        return new LocatableIndex(
                Collections.unmodifiableSet(keys),
                Collections.unmodifiableSet(normalizedKeys),
                Collections.unmodifiableSet(editableKeys),
                Collections.unmodifiableSet(normalizedEditableKeys),
                Collections.unmodifiableSet(nativeKeys),
                Collections.unmodifiableSet(normalizedNativeKeys));
    }

    private static void addLocatableKey(String key, Set<String> keys, Set<String> normalizedKeys) {
        if (key == null || key.isBlank()) {
            return;
        }
        String trimmedKey = key.trim();
        keys.add(trimmedKey);
        normalizedKeys.add(normalize(trimmedKey));
    }

    private static PlacementIndex build(Engine engine) {
        IrisData data = engine.getData();
        Set<String> loadKeys = new LinkedHashSet<>();
        Set<String> normalizedLoadKeys = new LinkedHashSet<>();
        Map<String, Set<String>> standIns = new HashMap<>();
        Set<String> suppressedSources = new LinkedHashSet<>();
        List<IrisStructurePlacement> placements = new ArrayList<>();
        collect(engine.getDimension().getStructures(), data, loadKeys, normalizedLoadKeys, standIns,
                suppressedSources, placements, true);
        KList<IrisRegion> regions = engine.getDimension().getAllRegions(engine);
        if (regions != null) {
            for (IrisRegion region : regions) {
                collect(region == null ? null : region.getStructures(), data,
                        loadKeys, normalizedLoadKeys, standIns,
                        suppressedSources, placements, false);
            }
        }
        KList<IrisBiome> biomes = engine.getDimension().getReachableBiomes(engine);
        if (biomes != null) {
            for (IrisBiome biome : biomes) {
                collect(biome == null ? null : biome.getStructures(), data,
                        loadKeys, normalizedLoadKeys, standIns,
                        suppressedSources, placements, false);
            }
        }
        return new PlacementIndex(
                Collections.unmodifiableSet(loadKeys),
                Collections.unmodifiableSet(normalizedLoadKeys),
                Collections.unmodifiableMap(standIns),
                Collections.unmodifiableSet(suppressedSources),
                nativeKeys(placements),
                List.copyOf(placements));
    }

    private static Set<String> nativeKeys(List<IrisStructurePlacement> placements) {
        Set<String> nativeKeys = new LinkedHashSet<>();
        for (IrisStructurePlacement placement : placements) {
            if (!placement.hasNativeStructures()) {
                continue;
            }
            for (IrisNativeStructure source : placement.getNativeStructures()) {
                if (source != null) {
                    nativeKeys.add(normalize(source.getStructure()));
                }
            }
        }
        return Collections.unmodifiableSet(nativeKeys);
    }

    private static void collect(KList<IrisStructurePlacement> source, IrisData data, Set<String> loadKeys,
                                Set<String> normalizedLoadKeys, Map<String, Set<String>> standIns,
                                Set<String> suppressedSources,
                                List<IrisStructurePlacement> placements, boolean allowNativeSuppression) {
        if (source == null) {
            return;
        }
        for (IrisStructurePlacement placement : source) {
            if (placement == null) {
                throw new IllegalStateException("Iris structure placement list contains a null placement");
            }
            if (placement.getDistribution() == null) {
                throw new IllegalStateException("Iris structure placement is missing its distribution");
            }
            NativeStructurePlacementPlanner.validateBackend(placement);
            boolean replacesNative = NativeStructureSuppression.REPLACE_SOURCE == placement.getNativeSuppression();
            if (replacesNative && !allowNativeSuppression) {
                throw new IllegalStateException("REPLACE_SOURCE is only valid on dimension-level structure placements");
            }
            if (placement.hasNativeStructures()) {
                for (IrisNativeStructure nativeStructure : placement.getNativeStructures()) {
                    if (nativeStructure == null
                            || nativeStructure.getStructure() == null
                            || !NAMESPACED_RESOURCE_KEY.matcher(nativeStructure.getStructure()).matches()) {
                        throw new IllegalStateException("Native structure placement contains an invalid structure key");
                    }
                    String sourceKey = nativeStructure.getStructure();
                    loadKeys.add(sourceKey);
                    normalizedLoadKeys.add(normalize(sourceKey));
                    if (replacesNative) {
                        suppressedSources.add(normalize(sourceKey));
                    }
                }
                placements.add(placement);
                continue;
            }
            for (String structureKey : placement.getStructures()) {
                if (structureKey == null || structureKey.isBlank()) {
                    throw new IllegalStateException(replacesNative
                            ? "REPLACE_SOURCE contains a blank Iris structure reference"
                            : "Iris structure placement contains a blank structure reference");
                }
                IrisStructure structure = data.load(IrisStructure.class, structureKey, false);
                if (structure == null) {
                    throw new IllegalStateException((replacesNative
                            ? "REPLACE_SOURCE references missing Iris structure '"
                            : "Iris structure placement references missing structure '")
                            + structureKey + "'");
                }
                loadKeys.add(structureKey);
                normalizedLoadKeys.add(normalize(structureKey));
                if (structure.getLoadKey() != null && !structure.getLoadKey().isBlank()) {
                    loadKeys.add(structure.getLoadKey());
                    normalizedLoadKeys.add(normalize(structure.getLoadKey()));
                }
                List<String> originals = originals(structure);
                for (String original : originals) {
                    standIns.computeIfAbsent(original, ignored -> new LinkedHashSet<>()).add(structureKey);
                }
                if (replacesNative) {
                    if (originals.isEmpty()) {
                        throw new IllegalStateException("REPLACE_SOURCE structure '" + structureKey
                                + "' must stand in for a valid namespaced structure");
                    }
                    suppressedSources.addAll(originals);
                }
            }
            placements.add(placement);
        }
    }

    /**
     * A structure a placement generates in a chunk.
     *
     * @param site the site its layout planned
     */
    public record ResolvedPlacement(IrisStructurePlacement placement, String structureKey, IrisStructure structure,
                                    LayoutSite site, RNG rng, int originX, int baseY, int originZ) {
        ResolvedPlacement(IrisStructurePlacement placement, String structureKey, IrisStructure structure,
                          LayoutSite site, RNG rng, IrisPosition known) {
            this(placement, structureKey, structure, site, rng, known.getX(), known.getY(), known.getZ());
        }

        /** Every object at its place. The site bakes its objects now, so ask only when they are about to be written. */
        public KList<PlacedStructurePiece> pieces() {
            return site.pieces();
        }
    }

    public enum LocateStatus {
        FOUND,
        NOT_FOUND,
        SEARCH_LIMIT_REACHED
    }

    public record LocateResult(LocateStatus status, int originX, int baseY, int originZ) implements StructureLocateCandidate {
        public boolean limitReached() {
            return status == LocateStatus.SEARCH_LIMIT_REACHED;
        }

        public boolean found() {
            return status == LocateStatus.FOUND;
        }
    }

    @FunctionalInterface
    public interface CandidateFilter {
        boolean accept(int chunkX, int chunkZ);
    }

    /** @param spots how many chunks of a cell may have its start */
    private record RandomSpreadParameters(int spacing, int separation, int salt, int spots) {
        private List<int[]> spots(int cellX, int cellZ, long seed) {
            return StructurePlacementGrid.cellSpots(cellX, cellZ, spacing, separation, salt, spots, seed);
        }
    }

    /**
     * The chunks a cell of a grid may have its one start in.
     *
     * @param onGrid   one of the placements on the grid
     * @param distance the squared distance in blocks that none of them falls below
     */
    private record CellStarts(IrisStructurePlacement onGrid, List<int[]> chunks, long distance) {
    }

    /** The cells of one grid, ring by ring outwards from the block a search begins at. */
    private static final class GridRings {
        private final RandomSpreadParameters grid;
        private final IrisStructurePlacement onGrid;
        private final NearestStart nearest;
        private final int maxChunks;
        private final int chunkX;
        private final int chunkZ;
        private final int cellX;
        private final int cellZ;
        private int ring;

        private GridRings(RandomSpreadParameters grid, IrisStructurePlacement onGrid, int maxChunks, NearestStart nearest) {
            this.grid = grid;
            this.onGrid = onGrid;
            this.nearest = nearest;
            this.maxChunks = maxChunks;
            this.chunkX = nearest.blockX >> 4;
            this.chunkZ = nearest.blockZ >> 4;
            this.cellX = Math.floorDiv(chunkX, grid.spacing());
            this.cellZ = Math.floorDiv(chunkZ, grid.spacing());
        }

        /** The squared distance in blocks that no start of the ring falls below. */
        private long distance() {
            return squareSaturated(chunkDeltaBlockDistanceLowerBound(cellRingDistanceLowerBound(ring, grid.spacing(), chunkX, chunkZ, cellX, cellZ)));
        }

        private void addStarts(long seed, CandidateFilter filter, Collection<CellStarts> cells) {
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dz = -ring; dz <= ring; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
                        continue;
                    }
                    List<int[]> starts = grid.spots(cellX + dx, cellZ + dz, seed).stream()
                            .filter(start -> withinRadius(start[0], start[1], chunkX, chunkZ, maxChunks) && filter.accept(start[0], start[1])).toList();
                    if (!starts.isEmpty()) {
                        cells.add(new CellStarts(onGrid, starts, starts.stream().mapToLong(nearest::distanceLowerBound).min().getAsLong()));
                    }
                }
            }
        }

        /** False when there is no ring left within reach. */
        private boolean advance() {
            return ++ring <= maxChunks / grid.spacing() + 2;
        }
    }

    private record PlacementCatalog(Map<RandomSpreadParameters, IrisStructurePlacement> randomSpread,
                                    List<IrisStructurePlacement> concentricRings, boolean hasDensity) {
    }

    private record LocatableIndex(Set<String> keys, Set<String> normalizedKeys,
                                  Set<String> editableKeys, Set<String> normalizedEditableKeys,
                                  Set<String> nativeKeys, Set<String> normalizedNativeKeys) {
    }

    /**
     * A start as a search answers with it.
     *
     * @param structure null for a structure of Minecraft that the pack places
     * @param known     where /iris goto leads
     * @param goal      where a map of Minecraft leads
     */
    record ResolvedStart(IrisStructure structure, int chunkX, int chunkZ, IrisPosition known, IrisPosition goal) {
    }

    /**
     * A structure of the pack that answers for one of Minecraft.
     *
     * @param key    the Minecraft structure that was asked for, in lower case
     * @param chunkX the chunk it starts in
     * @param goal   the block a map to it leads to
     */
    public record StandIn(String key, int chunkX, int chunkZ, IrisPosition goal) {
    }

    /** A structure in the land of an older pack, of which only the position it is known at is left. */
    public record OlderStart(String structure, int chunkX, int chunkZ, IrisPosition known) {
    }

    @FunctionalInterface
    public interface OlderStarts {
        /** The nearest start of each structure that is no farther away than this many chunks. */
        List<OlderStart> nearest(Set<String> structures, int chunks);
    }

    /**
     * @param names the structures that count, as {@link #names} has them
     * @param reach how many chunks away a structure of a placement with this spacing may start
     * @param older the starts in the land of older packs, up to a number of chunks away
     */
    private record Search(Set<String> names, IntUnaryOperator reach, CandidateFilter filter, IntFunction<List<OlderStart>> older) {
        private int chunks(int spacing) {
            return Math.clamp(reach.applyAsInt(spacing), 0, MAX_RADIUS_CHUNKS);
        }
    }

    private record LocatedCandidate(ResolvedStart resolved, long distanceSquared) {
    }

    /** The nearest start a search knows. A check that has started can not be broken off, so a stopped search leaves it to end by itself. */
    private static final class NearestStart {
        private final int blockX;
        private final int blockZ;
        private final long nearerThan;
        private volatile LocatedCandidate best;
        private volatile boolean stopped;

        private NearestStart(int blockX, int blockZ, long nearerThan) {
            this.blockX = blockX;
            this.blockZ = blockZ;
            this.nearerThan = nearerThan;
        }

        private synchronized void offer(ResolvedStart start) {
            LocatedCandidate candidate = new LocatedCandidate(start, blockDistanceSquared(start, blockX, blockZ));
            if (!stopped && candidate.distanceSquared() < nearerThan && (best == null || NEAREST_FIRST.compare(candidate, best) < 0)) {
                best = candidate;
            }
        }

        private synchronized LocatedCandidate stop() {
            stopped = true;
            return best;
        }

        private long distanceLowerBound(int[] chunk) {
            return distanceLowerBound(chunk[0], chunk[1]);
        }

        private long distanceLowerBound(int chunkX, int chunkZ) {
            return chunkBlockDistanceSquaredLowerBound(chunkX, chunkZ, blockX, blockZ);
        }

        private boolean isOpen(int chunkX, int chunkZ) {
            return isOpen(distanceLowerBound(chunkX, chunkZ));
        }

        /** Whether a start at least this far away could still be the answer. */
        private boolean isOpen(long distanceSquared) {
            LocatedCandidate found = best;
            return !stopped && distanceSquared < (found == null ? nearerThan : found.distanceSquared());
        }
    }

    private static final class CandidateBudget {
        private int checked;

        private void claim() {
            if (checked >= CANDIDATE_BUDGET) {
                throw new StructureLocateLimitException();
            }
            checked++;
        }
    }

    private static final class PlacementIndex {
        private final Set<String> loadKeys;
        private final Set<String> normalizedLoadKeys;
        private final Map<String, Set<String>> standIns;
        private final Set<String> suppressedSources;
        private final Set<String> nativeKeys;
        private final List<IrisStructurePlacement> placements;

        private PlacementIndex(Set<String> loadKeys, Set<String> normalizedLoadKeys,
                               Map<String, Set<String>> standIns, Set<String> suppressedSources,
                               Set<String> nativeKeys,
                               List<IrisStructurePlacement> placements) {
            this.loadKeys = loadKeys;
            this.normalizedLoadKeys = normalizedLoadKeys;
            this.standIns = standIns;
            this.suppressedSources = suppressedSources;
            this.nativeKeys = nativeKeys;
            this.placements = placements;
        }
    }
}
