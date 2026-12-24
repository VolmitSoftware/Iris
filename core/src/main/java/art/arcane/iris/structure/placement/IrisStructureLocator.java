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
import art.arcane.volmlib.nativelib.terrain.structure.StructureStagePolicy;
import art.arcane.volmlib.nativelib.terrain.structure.StructureWaterRules;

import art.arcane.volmlib.nativelib.terrain.NativeBlockPositionPredicate;
import art.arcane.volmlib.nativelib.terrain.StructureLocateLimitException;

import art.arcane.volmlib.util.structure.StructureTerrainMode;

import art.arcane.volmlib.util.structure.StructureCarveShape;

import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.structure.nativegen.NativeStructurePlacementPlanner;
import art.arcane.iris.structure.nativegen.NativeStructureStartPlan;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.layout.LayoutPlan;
import art.arcane.iris.structure.layout.LayoutSite;
import art.arcane.iris.structure.graph.StructureGraphCatalog;
import art.arcane.iris.structure.graph.StructureGraphCompilation;
import art.arcane.iris.structure.graph.StructureAssemblyResult;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.structure.nativegen.IrisNativeStructure;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.structure.nativegen.NativeStructureSuppression;
import art.arcane.iris.structure.object.ObjectPlaceMode;
import art.arcane.iris.structure.object.IrisObjectVacuum;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.Position2;
import art.arcane.volmlib.util.math.RNG;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Finds where Iris assembly and native jigsaw placements generate. A structure key matches
 * an Iris structure load key, its {@code vanillaSource}, or a configured native registry key.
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
    private static final int MAX_BURIAL_COLUMNS = 2_000_000;
    private static final int UNDERGROUND_SURFACE_CLEARANCE = 1;
    private static final long CAVE_ANCHOR_DOMAIN = 0x43415645414E4348L;
    private static final Pattern NAMESPACED_RESOURCE_KEY = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");

    /** Indexes of live engines; each engine invalidates its own entries when it closes. */
    private static final Cache<Engine, PlacementIndex> INDEX_CACHE = Caffeine.newBuilder().build();
    private static final Cache<Engine, LocatableIndex> LOCATABLE_INDEX_CACHE = Caffeine.newBuilder().build();
    private static final PlacementIndex EMPTY_INDEX = new PlacementIndex(
            Collections.emptySet(), Collections.emptySet(), Collections.emptySet(), Collections.emptySet(),
            Collections.emptySet(), Collections.emptyList());
    private static final LocatableIndex EMPTY_LOCATABLE_INDEX = new LocatableIndex(
            Collections.emptySet(), Collections.emptySet(), Collections.emptySet(),
            Collections.emptySet(), Collections.emptySet(), Collections.emptySet());
    private static final LocateResult NOT_FOUND_RESULT = new LocateResult(LocateStatus.NOT_FOUND, 0, 0, 0);
    private static final LocateResult SEARCH_LIMIT_RESULT =
            new LocateResult(LocateStatus.SEARCH_LIMIT_REACHED, 0, 0, 0);
    private static final Comparator<LocatedCandidate> NEAREST_FIRST = Comparator.comparingLong(LocatedCandidate::distanceSquared)
            .thenComparingInt(candidate -> candidate.resolved().originX())
            .thenComparingInt(candidate -> candidate.resolved().originZ());

    private IrisStructureLocator() {
    }

    /** Structure keys referenced by any Iris assembly or native jigsaw placement. */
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
                || placementIndex.vanillaAliases.contains(normalizedKey);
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
        for (IrisStructurePlacement placement : index(engine).placements) {
            if (placement.hasIrisStructures() && matches(placement, key, engine.getData())) {
                return true;
            }
        }
        return false;
    }

    public static boolean suppressesVanilla(Engine engine, String vanillaKey) {
        if (engine == null || vanillaKey == null || vanillaKey.isEmpty()) {
            return false;
        }
        return index(engine).suppressedVanillaSources.contains(normalize(vanillaKey));
    }

    public static void invalidate(Engine engine) {
        if (engine != null) {
            INDEX_CACHE.invalidate(engine);
            LOCATABLE_INDEX_CACHE.invalidate(engine);
            LayoutSiteIndex.invalidate(engine);
        }
    }

    public static boolean startsInChunk(Engine engine, String key, int cx, int cz) {
        if (!isPlaced(engine, key)) {
            return false;
        }
        return resolveInChunk(engine, key, cx, cz) != null;
    }

    /** False where {@link #startsInChunk} is false for certain, known without looking at the terrain. */
    static boolean mayStartInChunk(Engine engine, String key, int chunkX, int chunkZ) {
        IrisData data = engine.getData();
        return isPlaced(engine, key)
                && StructurePlacementScope.mayStartAt(engine, chunkX, chunkZ, placement -> matches(placement, key, data) && mayDraw(engine, placement, key, chunkX, chunkZ));
    }

    /**
     * False when the placement draws another of its structures in the chunk. A start below ground draws its height first,
     * which takes a look at the world.
     */
    private static boolean mayDraw(Engine engine, IrisStructurePlacement placement, String key, int chunkX, int chunkZ) {
        if (placement.hasNativeStructures() || placement.resolvedAnchor() != IrisStructureAnchorMode.SURFACE) {
            return true;
        }
        RNG rng = StructurePlacementGrid.placementRng(placement, chunkX, chunkZ, engine.getSeedManager().getMantle());
        drawOrigin(rng, chunkX, chunkZ);
        String drawn = selectStructureKey(placement, rng);
        IrisStructure structure = drawn == null ? null : engine.getData().load(IrisStructure.class, drawn, false);
        return structure == null || isNamed(drawn, structure, key);
    }

    public static LocateResult locateInChunk(Engine engine, String key, int chunkX, int chunkZ) {
        if (!isPlaced(engine, key)) {
            return NOT_FOUND_RESULT;
        }
        ResolvedStart resolved = resolveInChunk(engine, key, chunkX, chunkZ);
        if (resolved == null) {
            return NOT_FOUND_RESULT;
        }
        return new LocateResult(
                LocateStatus.FOUND,
                resolved.originX(),
                resolved.baseY(),
                resolved.originZ()
        );
    }

    /** Finds the start nearest to a block. Once the time is up it answers with the nearest one it knows by then. */
    public static LocateResult locate(Engine engine, String key, int fromBlockX, int fromBlockZ,
                                      int maxRadiusChunks, CandidateFilter candidateFilter, long timeoutMillis) {
        NearestStart nearest = new NearestStart(fromBlockX, fromBlockZ);
        IrisContext caller = IrisContext.get();
        CompletableFuture<LocateResult> search = new CompletableFuture<>();
        Thread.ofPlatform().daemon().name("Iris Structure Search").start(() -> {
            try (IrisContext.Scope ignored = caller == null ? null : IrisContext.open(engine, caller.getGenerationSessionId(), null)) {
                search.complete(locateFiltered(engine, key, maxRadiusChunks, candidateFilter, nearest));
            } catch (StructureLocateLimitException ignored) {
                search.complete(SEARCH_LIMIT_RESULT);
            } catch (Throwable failure) {
                search.completeExceptionally(failure);
            }
        });
        CompletableFuture<LocateResult> answer = search.copy()
                .completeOnTimeout(SEARCH_LIMIT_RESULT, timeoutMillis, TimeUnit.MILLISECONDS);
        LocateResult result = answer.join();
        LocatedCandidate found = nearest.stop();
        return result.limitReached() && found != null ? found(found) : result;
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
        int maximumRing = Math.max(0, Math.min(maxSearchRadius, 2048));
        int centerChunkX = fromBlockX >> 4;
        int centerChunkZ = fromBlockZ >> 4;
        PlacementCatalog catalog = collectPlacementCatalog(engine, key);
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
                engine, key, fromBlockX, fromBlockZ, seed, catalog, activeFilter, candidateBudget);

        for (int ring = 0; ring <= maximumRing; ring++) {
            boolean foundInRing = false;
            for (RandomSpreadParameters parameters : catalog.randomSpread()) {
                LocatedCandidate candidate = firstRandomSpreadCandidateInRing(
                        engine, key, fromBlockX, fromBlockZ,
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
                        engine, key, fromBlockX, fromBlockZ,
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
                return found(best);
            }
        }
        return best == null ? NOT_FOUND_RESULT : found(best);
    }

    private static LocatedCandidate nearestConcentricCandidate(
            Engine engine, String key, int fromBlockX, int fromBlockZ,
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
                ResolvedStart resolved = resolveInChunk(engine, key, candidate[0], candidate[1]);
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
            Engine engine, String key, int fromBlockX, int fromBlockZ,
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
                int[] candidate = StructurePlacementGrid.randomSpreadCellChunk(
                        centerCellX + offsetX, centerCellZ + offsetZ,
                        spacing, parameters.separation(), parameters.salt(), seed);
                ResolvedStart resolved = resolveInChunk(engine, key, candidate[0], candidate[1]);
                if (resolved != null && candidateFilter.accept(candidate[0], candidate[1])) {
                    return new LocatedCandidate(
                            resolved, blockDistanceSquared(resolved, fromBlockX, fromBlockZ));
                }
            }
        }
        return null;
    }

    private static LocatedCandidate firstDensityCandidateInRing(
            Engine engine, String key, int fromBlockX, int fromBlockZ,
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
                ResolvedStart resolved = resolveInChunk(engine, key, chunkX, chunkZ);
                if (resolved != null && candidateFilter.accept(chunkX, chunkZ)) {
                    return new LocatedCandidate(
                            resolved, blockDistanceSquared(resolved, fromBlockX, fromBlockZ));
                }
            }
        }
        return null;
    }

    private static LocateResult locateFiltered(Engine engine, String key, int maxRadiusChunks,
                                               CandidateFilter candidateFilter, NearestStart nearest) {
        if (!isPlaced(engine, key)) {
            return NOT_FOUND_RESULT;
        }
        CandidateFilter activeFilter = Objects.requireNonNull(candidateFilter, "Structure locate filter must not be null");
        int max = Math.max(0, Math.min(maxRadiusChunks, 2048));
        int pcx = nearest.blockX >> 4;
        int pcz = nearest.blockZ >> 4;
        PlacementCatalog catalog = collectPlacementCatalog(engine, key);
        if (catalog.randomSpread().isEmpty() && catalog.concentricRings().isEmpty() && !catalog.hasDensity()) {
            return NOT_FOUND_RESULT;
        }
        SeedManager seedManager = engine.getSeedManager();
        if (seedManager == null) {
            throw new IllegalStateException("Iris structure locate requires a bound seed manager for '" + key + "'");
        }
        long seed = seedManager.getMantle();
        StartLooks looks = looks(engine, key, nearest);
        for (RandomSpreadParameters parameters : catalog.randomSpread) {
            addSpreadStarts(engine, key, parameters, max, activeFilter, nearest, looks);
        }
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
                if (!withinRadius(candidate[0], candidate[1], pcx, pcz, max)
                        || !nearest.isOpen(candidate[0], candidate[1])) {
                    continue;
                }
                ResolvedStart resolved = resolveInChunk(engine, key, candidate[0], candidate[1]);
                if (resolved != null && activeFilter.accept(candidate[0], candidate[1])) {
                    nearest.offer(resolved);
                }
            }
        }

        if (catalog.hasDensity) {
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
                        ResolvedStart resolved = resolveInChunk(engine, key, cx, cz);
                        if (resolved != null && activeFilter.accept(cx, cz)) {
                            nearest.offer(resolved);
                        }
                    }
                }
            }
        }

        LocatedCandidate best = nearest.best;
        return best == null ? NOT_FOUND_RESULT : found(best);
    }

    private static void addSpreadStarts(Engine engine, String key, RandomSpreadParameters parameters, int max, CandidateFilter filter,
                                        NearestStart nearest, StartLooks looks) {
        long seed = engine.getSeedManager().getMantle();
        int pcx = nearest.blockX >> 4;
        int pcz = nearest.blockZ >> 4;
        int spacing = Math.max(1, parameters.spacing());
        int centerCellX = Math.floorDiv(pcx, spacing);
        int centerCellZ = Math.floorDiv(pcz, spacing);
        int cellRadius = (max / spacing) + 2;
        PriorityQueue<int[]> ahead = new PriorityQueue<>(Comparator.comparingLong(nearest::distanceLowerBound));

        for (int r = 0; r <= cellRadius; r++) {
            long ringDistance = squareSaturated(chunkDeltaBlockDistanceLowerBound(cellRingDistanceLowerBound(
                    r, spacing, pcx, pcz, centerCellX, centerCellZ)));
            addUpTo(engine, key, ringDistance, ahead, nearest, looks);
            if (!nearest.isOpen(ringDistance)) {
                break;
            }
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    int[] candidate = StructurePlacementGrid.randomSpreadCellChunk(
                            centerCellX + dx, centerCellZ + dz, spacing, parameters.separation(), parameters.salt(), seed);
                    if (withinRadius(candidate[0], candidate[1], pcx, pcz, max)
                            && filter.accept(candidate[0], candidate[1])) {
                        ahead.add(candidate);
                    }
                }
            }
        }
        addUpTo(engine, key, Long.MAX_VALUE, ahead, nearest, looks);
    }

    /** Hands on the starts up to this squared distance, nearest first and without those an earlier search has seen refused. */
    private static void addUpTo(Engine engine, String key, long distanceSquared, PriorityQueue<int[]> ahead, NearestStart nearest, StartLooks looks) {
        while (!ahead.isEmpty() && nearest.distanceLowerBound(ahead.peek()) <= distanceSquared) {
            int[] next = ahead.poll();
            boolean isRefused = hasLayout(engine, key) && LayoutSiteIndex.of(engine).isRefused(key, next[0], next[1]);
            if (nearest.isOpen(next[0], next[1]) && !isRefused && mayStartInChunk(engine, key, next[0], next[1])) {
                looks.add(next);
            }
        }
    }

    /**
     * How a search looks at a start. Planning a site takes the rivers around it, which is most of the work and refuses most
     * sites, so for a layout on the surface it guesses from an outline of the water first.
     */
    private static StartLooks looks(Engine engine, String key, NearestStart nearest) {
        IrisData data = engine.getData();
        boolean layout = hasLayout(engine, key);
        boolean guesses = layout && engine.getComplex() != null && engine.getComplex().hasRivers() && placements(engine).stream()
                .filter(placement -> matches(placement, key, data))
                .allMatch(placement -> !placement.hasNativeStructures() && placement.resolvedAnchor() == IrisStructureAnchorMode.SURFACE);
        IrisContext context = IrisContext.get();
        return new StartLooks(chunk -> nearest.isOpen(chunk[0], chunk[1]), chunk -> {
            try (IrisContext.Scope ignored = context == null ? null : IrisContext.open(engine, context.getGenerationSessionId(), null)) {
                return !guesses || LayoutSiteIndex.of(engine).seemsToStand(key, chunk[0], chunk[1], () -> startsIn(engine, key, chunk[0], chunk[1]));
            }
        }, chunk -> {
            // Taken before the look: the pack may be loaded again while a search that timed out still finishes it.
            LayoutSiteIndex sites = layout ? LayoutSiteIndex.of(engine) : null;
            long revision = ProvisionalSampling.revision();
            ResolvedStart resolved = resolveInChunk(engine, key, chunk[0], chunk[1]);
            if (resolved != null) {
                nearest.offer(resolved);
            } else if (sites != null && ProvisionalSampling.revision() == revision) {
                sites.refuse(key, chunk[0], chunk[1]);
            }
            return resolved != null;
        });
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
        Start start = start(engine, placement, cx, cz);
        if (start == null) {
            return null;
        }
        return start.structure().getLayout() == null
                ? resolveAssembly(engine, placement, cx, cz, start) : resolveLayout(engine, placement, cx, cz, start);
    }

    /**
     * The ground a start may take, from its plan alone and before anything else claims it, so it is the same whoever asks
     * first and never less than what is generated there. Null when the start finds no room.
     */
    public static SiteGround siteGround(Engine engine, IrisStructurePlacement placement, int cx, int cz) {
        if (!placesLayouts(engine, placement)) {
            return new SiteGround(null, null, Integer.MIN_VALUE);
        }
        Start start = start(engine, placement, cx, cz);
        if (start == null) {
            return null;
        }
        if (start.structure().getLayout() == null) {
            return new SiteGround(start.structure(), null, Integer.MIN_VALUE);
        }
        LayoutPlan plan = LayoutSiteIndex.of(engine).undisturbed(placement, cx, cz, start);
        return plan == null ? null : new SiteGround(start.structure(), plan.bounds(), plan.minY());
    }

    private static boolean placesLayouts(Engine engine, IrisStructurePlacement placement) {
        return placement.getStructures().stream().anyMatch(key -> hasLayout(engine, key));
    }

    /** The blocks of the planned sites that stand in the chunk or one right beside it, for whatever is generated after them; null when none does. */
    public static NativeBlockPositionPredicate siteBlocksNear(Engine engine, int chunkX, int chunkZ) {
        return LayoutSiteIndex.of(engine).blocksNear(chunkX, chunkZ);
    }

    private static boolean hasLayout(Engine engine, String key) {
        IrisStructure structure = engine.getData().load(IrisStructure.class, key, false);
        return structure != null && structure.getLayout() != null;
    }

    /**
     * False when the placement draws a layout in the chunk that finds no place on the land before rivers. Such a layout is not
     * generated, even where rivers would make room: this is known at once, so nobody plans the rivers around every start.
     */
    static boolean standsBeforeRivers(Engine engine, IrisStructurePlacement placement, int chunkX, int chunkZ) {
        IrisComplex complex = engine.getComplex();
        return placement.resolvedAnchor() != IrisStructureAnchorMode.SURFACE || complex == null || !complex.hasRivers()
                || !placesLayouts(engine, placement) || LayoutSiteIndex.of(engine).standsBeforeRivers(placement, chunkX, chunkZ);
    }

    private static ResolvedPlacement resolveLayout(Engine engine, IrisStructurePlacement placement, int cx, int cz, Start start) {
        LayoutSite site = LayoutSiteIndex.of(engine).site(placement, cx, cz, start);
        if (!placementOutput(placement, start.key(), cx, cz, site != null, "its layout found no room", null)) {
            return null;
        }
        return new ResolvedPlacement(placement, start.key(), start.structure(), site, start.rng(), site.plan().known());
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
        PlacementAnchor anchor = resolveAnchor(engine, placement, cx, cz, origin.getX(), origin.getZ(), rng);
        if (anchor == null) {
            return null;
        }
        int originX = anchor.x();
        int originZ = anchor.z();
        int baseY = anchor.y();

        boolean submerged = !placement.resolvedAnchor().isCave() && !placement.isUnderwater()
                && NativeStructurePlacementPlanner.isSubmerged(engine, originX, originZ);
        String selectedKey = selectStructureKey(placement, rng);
        if (selectedKey == null || selectedKey.isBlank()) {
            if (submerged) {
                return null;
            }
            throw new IllegalStateException("Iris structure placement selected a blank structure key");
        }
        IrisStructure structure = engine.getData().load(IrisStructure.class, selectedKey, false);
        if (structure == null) {
            if (submerged) {
                return null;
            }
            throw new IllegalStateException("Iris structure placement references missing structure '"
                    + selectedKey + "'");
        }
        if (structure.isCompatExcluded()) {
            // Gated out on this Minecraft version; the pack report already says why.
            return null;
        }
        if (submerged && !placement.forcesPieces(structure, 1)) {
            return null;
        }
        long layoutSeed = structure.getLayout() == null ? 0 : rng.nextLong();
        return new Start(selectedKey, structure, rng, layoutSeed, originX, baseY, originZ, submerged);
    }

    /** The layout a surface placement draws in the chunk, on the ground as it is before rivers; null when it draws none. */
    static Start naturalStart(Engine engine, IrisStructurePlacement placement, int cx, int cz) {
        RNG rng = StructurePlacementGrid.placementRng(placement, cx, cz, engine.getSeedManager().getMantle());
        Position2 origin = drawOrigin(rng, cx, cz);
        String key = selectStructureKey(placement, rng);
        IrisStructure structure = key == null ? null : engine.getData().load(IrisStructure.class, key, false);
        if (structure == null || structure.getLayout() == null) {
            return null;
        }
        int ground = engine.getComplex().naturalTrueHeight(origin.getX(), origin.getZ());
        boolean submerged = !placement.isUnderwater() && ground < engine.getDimension().getFluidHeight();
        return new Start(key, structure, rng, rng.nextLong(), origin.getX(), engine.getMinHeight() + ground, origin.getZ(), submerged);
    }

    /**
     * What a placement starts in a chunk, before anything is known about its blocks.
     *
     * @param layoutSeed what a layout plans its site from
     */
    record Start(String key, IrisStructure structure, RNG rng, long layoutSeed, int x, int y, int z, boolean submerged) {
    }

    /**
     * @param bounds the columns the structure stays inside; null when only its assembly tells
     * @param minY   the lowest world height it builds at; {@link Integer#MIN_VALUE} when only its assembly tells
     */
    public record SiteGround(IrisStructure structure, LayoutBounds bounds, int minY) {
    }

    private static ResolvedPlacement resolveAssembly(Engine engine, IrisStructurePlacement placement, int cx, int cz, Start start) {
        String selectedKey = start.key();
        IrisStructure structure = start.structure();
        RNG rng = start.rng();
        int originX = start.x();
        int baseY = start.y();
        int originZ = start.z();
        boolean submerged = start.submerged();
        StructureAssemblyResult assembly = assemble(engine, structure, selectedKey, new IrisPosition(originX, baseY, originZ), rng);
        if (submerged && !placement.forcesPieces(structure, assembly.pieces().size())) {
            return null;
        }
        if (!placementOutput(placement, selectedKey, cx, cz,
                assembly.hasOutput(), "assembly " + assembly.status(), assembly.detail())) {
            return null;
        }
        KList<PlacedStructurePiece> pieces = new KList<>(assembly.pieces());
        pieces = alignCavePieces(pieces, placement, baseY);
        pieces = alignSurfacePieces(pieces, placement, structure, baseY);
        if (!placementOutput(placement, selectedKey, cx, cz,
                pieces != null && !pieces.isEmpty(), "surface alignment left no pieces", null)) {
            return null;
        }
        boolean exactY = hasExactY(placement, structure, pieces);

        int worldMin = engine.getMinHeight() + 1;
        int worldMax = engine.getMinHeight() + engine.getHeight() - 1;
        if (exactY) {
            Integer verticalShift = resolveVerticalShift(pieces, placement, baseY, worldMin, worldMax);
            if (!placementOutput(placement, selectedKey, cx, cz, verticalShift != null,
                    "pieces do not fit the vertical bounds", null)) {
                return null;
            }
            if (verticalShift != 0) {
                pieces = shiftPieces(pieces, verticalShift);
                baseY += verticalShift;
            }
        }
        if (placement.isAnchoredUnderground() && !placement.resolvedAnchor().isCave()) {
            Integer burialShift = resolveUndergroundBurialShift(
                    engine, pieces, placement, baseY, worldMin, worldMax);
            if (!placementOutput(placement, selectedKey, cx, cz, burialShift != null,
                    "pieces cannot stay buried", null)) {
                return null;
            }
            if (burialShift != 0) {
                pieces = shiftPieces(pieces, burialShift);
                baseY += burialShift;
            }
        }

        long configuredRadius = (long) Math.max(1, structure.getMaxSizeChunks()) * 16L;
        int structureRadius = (int) Math.min(Integer.MAX_VALUE, configuredRadius);
        boolean withinBounds = fitsHorizontalBounds(pieces, originX, originZ, structureRadius)
                && (!exactY || fitsVerticalBounds(pieces, worldMin, worldMax));
        if (!placementOutput(placement, selectedKey, cx, cz, withinBounds,
                "pieces exceed the structure or world bounds", null)) {
            return null;
        }
        if (!placement.isAnchoredUnderground() && !placement.isAllowWater()
                && !placement.forcesPieces(structure, pieces.size())
                && !StructureWaterRules.admitsFootprint(IrisStructureWater.mantle(engine.getComplex()), pieceFootprints(pieces))) {
            return null;
        }
        if (!allowsResolvedFootprint(engine, placement, structure, pieces)) {
            return null;
        }
        int[] bounds = writtenBounds(placement, structure, pieces);
        if (!placementOutput(placement, selectedKey, cx, cz,
                !LayoutSiteIndex.of(engine).covers(bounds[0], bounds[1], bounds[2], bounds[3], bounds[4], bounds[5]),
                "a planned site has its ground", null)) {
            return null;
        }
        return new ResolvedPlacement(placement, selectedKey, structure, pieces, rng, originX, baseY, originZ, exactY);
    }

    private static StructureAssemblyResult assemble(Engine engine, IrisStructure structure, String key, IrisPosition origin, RNG rng) {
        StructureGraphCompilation compilation = StructureGraphCatalog.compile(engine.getData(), structure);
        if (!compilation.isAssemblyViable()) {
            throw new IllegalStateException("Iris structure '" + key + "' has no runtime-viable assembly graph");
        }
        return StructureAssembler.forData(engine.getData(), structure, origin).assemble(rng);
    }

    public static boolean allowsResolvedFootprint(Engine engine, ResolvedPlacement resolved) {
        Objects.requireNonNull(resolved, "resolved placement");
        if (resolved.site() != null) {
            return allowsFootprint(engine, resolved.site().plan().bounds());
        }
        return allowsResolvedFootprint(engine, resolved.placement(), resolved.structure(), resolved.pieces());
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

    static boolean fitsWorldBounds(KList<PlacedStructurePiece> pieces, int worldMin, int worldMax,
                                  int originX, int originZ, int structureRadius) {
        int[] bounds = computeBounds(pieces);
        if (bounds == null) {
            return false;
        }
        return fitsVerticalBounds(bounds, worldMin, worldMax)
                && fitsHorizontalBounds(bounds, originX, originZ, structureRadius);
    }

    private static ResolvedStart resolveInChunk(Engine engine, String key, int cx, int cz) {
        String normalizedKey = normalize(key);
        if (hasNativePlacement(engine, key)) {
            for (NativeStructureStartPlan plan : NativeStructurePlacementPlanner.plansAt(engine, cx, cz)) {
                if (normalize(plan.source().getStructure()).equals(normalizedKey)) {
                    return new ResolvedStart(cx << 4, plan.baseY(), cz << 4);
                }
            }
        }
        for (IrisStructurePlacement placement : startsIn(engine, key, cx, cz)) {
            ResolvedPlacement resolved = resolvePlacement(engine, placement, cx, cz);
            if (resolved != null && matchesResolved(resolved, key)) {
                return new ResolvedStart(
                        resolved.originX(), resolved.baseY(), resolved.originZ());
            }
        }
        return null;
    }

    /** The placements that start in the chunk and may start the structure. */
    private static List<IrisStructurePlacement> startsIn(Engine engine, String key, int cx, int cz) {
        IrisData data = engine.getData();
        return StructurePlacementScope.startsAt(engine, cx, cz,
                placement -> !placement.hasNativeStructures() && matches(placement, key, data) && mayDraw(engine, placement, key, cx, cz));
    }

    private static PlacementAnchor resolveAnchor(
            Engine engine,
            IrisStructurePlacement placement,
            int chunkX,
            int chunkZ,
            int originX,
            int originZ,
            RNG rng
    ) {
        if (placement.resolvedAnchor().isCave()) {
            StructureCaveAnchorResolver.Anchor caveAnchor = StructureCaveAnchorResolver.resolve(
                    engine, placement, chunkX, chunkZ, rng.nextParallelRNG(CAVE_ANCHOR_DOMAIN));
            return caveAnchor == null ? null : new PlacementAnchor(caveAnchor.x(), caveAnchor.y(), caveAnchor.z());
        }
        Integer baseY = resolveBaseY(engine, placement, originX, originZ, rng);
        return baseY == null ? null : new PlacementAnchor(originX, baseY, originZ);
    }

    private static Integer resolveBaseY(Engine engine, IrisStructurePlacement placement, int originX, int originZ, RNG rng) {
        int worldMin = engine.getMinHeight() + 1;
        int worldMax = engine.getMinHeight() + engine.getHeight() - 1;
        if (worldMin > worldMax) {
            return null;
        }
        if (placement.resolvedAnchor() == IrisStructureAnchorMode.SURFACE) {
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

    static Integer resolveVerticalShift(KList<PlacedStructurePiece> pieces, IrisStructurePlacement placement,
                                        int baseY, int worldMin, int worldMax) {
        int[] bounds = computeBounds(pieces);
        if (bounds == null) {
            return null;
        }
        if (!placement.isAnchoredUnderground() || placement.resolvedAnchor().isCave()) {
            return bounds[1] >= worldMin && bounds[4] <= worldMax ? 0 : null;
        }
        int bandMin = Math.max(worldMin, Math.min(placement.getMinHeight(), placement.getMaxHeight()));
        int bandMax = Math.min(worldMax, Math.max(placement.getMinHeight(), placement.getMaxHeight()));
        int minimumShift = Math.max(worldMin - bounds[1], bandMin - baseY);
        int maximumShift = Math.min(worldMax - bounds[4], bandMax - baseY);
        if (minimumShift > maximumShift) {
            return null;
        }
        if (minimumShift > 0) {
            return minimumShift;
        }
        if (maximumShift < 0) {
            return maximumShift;
        }
        return 0;
    }

    static Integer resolveUndergroundBurialShift(Engine engine, KList<PlacedStructurePiece> pieces,
                                                  IrisStructurePlacement placement, int baseY,
                                                  int worldMin, int worldMax) {
        int[] bounds = computeBounds(pieces);
        if (engine == null || bounds == null || placement == null || !placement.isAnchoredUnderground()
                || placement.resolvedAnchor().isCave()) {
            return null;
        }

        IrisStructureTerrain terrain = placement.resolvedTerrain();
        StructureTerrainMode terrainMode = terrain.resolvedMode();
        boolean forceCarve = terrainMode == StructureTerrainMode.FORCE_CARVE;
        boolean bore = terrainMode == StructureTerrainMode.BORE;
        int sideExtension = forceCarve || bore ? Math.max(0, terrain.getHorizontalPadding()) : 0;
        StructureCarveShape carveShape = terrain.resolvedShape();
        int topExtension = forceCarve
                ? carveShape.maximumCeilingExtension(
                        terrain.getCeilingPadding(), terrain.resolvedErosionStrength())
                : bore ? Math.max(0, terrain.getCeilingPadding()) : 0;
        int bottomExtension = forceCarve || bore ? Math.max(0, terrain.getFloorPadding()) : 0;
        int bandMin = Math.max(worldMin, Math.min(placement.getMinHeight(), placement.getMaxHeight()));
        int bandMax = Math.min(worldMax, Math.max(placement.getMinHeight(), placement.getMaxHeight()));
        int minimumShift = Math.max(worldMin - (bounds[1] - bottomExtension), bandMin - baseY);
        int maximumShift = Math.min(0, Math.min(worldMax - (bounds[4] + topExtension), bandMax - baseY));
        if (minimumShift > maximumShift) {
            return null;
        }

        Long2IntOpenHashMap surfaceHeights = new Long2IntOpenHashMap();
        surfaceHeights.defaultReturnValue(Integer.MIN_VALUE);
        if (bore || forceCarve && carveShape == StructureCarveShape.BOX) {
            maximumShift = resolveBurialEnvelopeShift(
                    engine,
                    bounds[0] - sideExtension,
                    bounds[3] + sideExtension,
                    bounds[2] - sideExtension,
                    bounds[5] + sideExtension,
                    bounds[4] + topExtension,
                    maximumShift,
                    surfaceHeights
            );
            if (maximumShift == Integer.MIN_VALUE) {
                return null;
            }
        } else {
            for (PlacedStructurePiece piece : pieces) {
                maximumShift = resolveBurialEnvelopeShift(
                        engine,
                        piece.getMinX() - sideExtension,
                        piece.getMaxX() + sideExtension,
                        piece.getMinZ() - sideExtension,
                        piece.getMaxZ() + sideExtension,
                        piece.getMaxY() + topExtension,
                        maximumShift,
                        surfaceHeights
                );
                if (maximumShift == Integer.MIN_VALUE) {
                    return null;
                }
            }
        }
        return minimumShift > maximumShift ? null : maximumShift;
    }

    private static int resolveBurialEnvelopeShift(Engine engine, int minX, int maxX, int minZ, int maxZ,
                                                   int envelopeTopY, int maximumShift,
                                                   Long2IntOpenHashMap surfaceHeights) {
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                long columnKey = ((long) x << 32) ^ (z & 0xffffffffL);
                int surfaceY = surfaceHeights.get(columnKey);
                if (surfaceY == Integer.MIN_VALUE) {
                    if (surfaceHeights.size() >= MAX_BURIAL_COLUMNS) {
                        return Integer.MIN_VALUE;
                    }
                    surfaceY = Engine.hostHeight(engine, x, z, true) + engine.getMinHeight();
                    surfaceHeights.put(columnKey, surfaceY);
                }
                int allowedTopY = surfaceY - UNDERGROUND_SURFACE_CLEARANCE;
                maximumShift = Math.min(maximumShift, allowedTopY - envelopeTopY);
            }
        }
        return maximumShift;
    }

    static String selectStructureKey(IrisStructurePlacement placement, RNG rng) {
        if (placement == null || placement.getStructures() == null || placement.getStructures().isEmpty()) {
            return null;
        }
        return placement.getStructures().get(rng.nextInt(placement.getStructures().size()));
    }

    static KList<PlacedStructurePiece> alignCavePieces(
            KList<PlacedStructurePiece> pieces,
            IrisStructurePlacement placement,
            int anchorY
    ) {
        IrisStructureAnchorMode mode = placement.resolvedAnchor();
        if (!mode.isCave()) {
            return pieces;
        }
        int[] bounds = computeBounds(pieces);
        if (bounds == null) {
            return pieces;
        }
        int targetY = switch (mode) {
            case CAVE_FLOOR -> bounds[1];
            case CAVE_CEILING -> bounds[4];
            case CAVE_CENTER, CAVE_ANY -> bounds[1] + Math.floorDiv(bounds[4] - bounds[1], 2);
            default -> anchorY;
        };
        return shiftPieces(pieces, anchorY - targetY);
    }

    private static KList<PlacedStructurePiece> alignSurfacePieces(KList<PlacedStructurePiece> pieces,
                                                                  IrisStructurePlacement placement,
                                                                  IrisStructure structure, int baseY) {
        if (placement.isAnchoredUnderground() || pieces.size() <= 1
                || structure.getPlaceMode() == ObjectPlaceMode.STRUCTURE_PIECE
                || structure.getPlaceMode() == ObjectPlaceMode.FLOATING) {
            return pieces;
        }
        int[] bounds = computeBounds(pieces);
        return bounds == null ? pieces : shiftPieces(pieces, baseY - bounds[1]);
    }

    static boolean hasExactY(IrisStructurePlacement placement, IrisStructure structure,
                             KList<PlacedStructurePiece> pieces) {
        return placement.isAnchoredUnderground() || pieces.size() > 1
                || structure.getPlaceMode() == ObjectPlaceMode.STRUCTURE_PIECE
                || structure.getPlaceMode() == ObjectPlaceMode.FLOATING;
    }

    private static boolean fitsVerticalBounds(KList<PlacedStructurePiece> pieces, int worldMin, int worldMax) {
        int[] bounds = computeBounds(pieces);
        return bounds != null && fitsVerticalBounds(bounds, worldMin, worldMax);
    }

    private static boolean fitsVerticalBounds(int[] bounds, int worldMin, int worldMax) {
        return bounds[1] >= worldMin && bounds[4] <= worldMax;
    }

    private static boolean fitsHorizontalBounds(KList<PlacedStructurePiece> pieces, int originX, int originZ,
                                                int structureRadius) {
        int[] bounds = computeBounds(pieces);
        return bounds != null && fitsHorizontalBounds(bounds, originX, originZ, structureRadius);
    }

    private static boolean fitsHorizontalBounds(int[] bounds, int originX, int originZ, int structureRadius) {
        return bounds[0] >= originX - structureRadius && bounds[3] <= originX + structureRadius
                && bounds[2] >= originZ - structureRadius && bounds[5] <= originZ + structureRadius;
    }

    private static KList<PlacedStructurePiece> shiftPieces(KList<PlacedStructurePiece> pieces, int shiftY) {
        KList<PlacedStructurePiece> shifted = new KList<>();
        for (PlacedStructurePiece piece : pieces) {
            shifted.add(new PlacedStructurePiece(
                    piece.getPiece(), piece.getObject(), piece.getX(), piece.getY() + shiftY, piece.getZ(), piece.getRotation(),
                    piece.getMinX(), piece.getMinY() + shiftY, piece.getMinZ(),
                    piece.getMaxX(), piece.getMaxY() + shiftY, piece.getMaxZ()));
        }
        return shifted;
    }

    private static int[] computeBounds(KList<PlacedStructurePiece> pieces) {
        if (pieces == null || pieces.isEmpty()) {
            return null;
        }
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (PlacedStructurePiece piece : pieces) {
            minX = Math.min(minX, piece.getMinX());
            minY = Math.min(minY, piece.getMinY());
            minZ = Math.min(minZ, piece.getMinZ());
            maxX = Math.max(maxX, piece.getMaxX());
            maxY = Math.max(maxY, piece.getMaxY());
            maxZ = Math.max(maxZ, piece.getMaxZ());
        }
        return new int[]{minX, minY, minZ, maxX, maxY, maxZ};
    }

    private static boolean allowsResolvedFootprint(
            Engine engine,
            IrisStructurePlacement placement,
            IrisStructure structure,
            KList<PlacedStructurePiece> pieces
    ) {
        int[] bounds = computeBounds(pieces);
        if (bounds == null) {
            return false;
        }
        int padding = horizontalPadding(placement, structure, pieces);
        return engine.getComplex().allowsNewGenerationFootprint(
                saturatedOffset(bounds[0], -padding),
                saturatedOffset(bounds[2], -padding),
                saturatedOffset(bounds[3], padding),
                saturatedOffset(bounds[5], padding)
        );
    }

    private static int horizontalPadding(IrisStructurePlacement placement, IrisStructure structure, KList<PlacedStructurePiece> pieces) {
        IrisStructureTerrain terrain = placement.resolvedTerrain();
        int padding = carvesAround(terrain) ? Math.max(0, terrain.getHorizontalPadding()) : 0;
        if (pieces.size() == 1 && !placement.isAnchoredUnderground()
                && IrisObjectVacuum.isVacuumMode(structure.getPlaceMode())) {
            padding = Math.max(padding, IrisObjectVacuum.resolveRadius(structure.getPlaceMode(), null));
        }
        return padding;
    }

    /** The pieces and what is carved around them. */
    private static int[] writtenBounds(IrisStructurePlacement placement, IrisStructure structure, KList<PlacedStructurePiece> pieces) {
        int[] bounds = computeBounds(pieces);
        int padding = horizontalPadding(placement, structure, pieces);
        bounds[0] = saturatedOffset(bounds[0], -padding);
        bounds[2] = saturatedOffset(bounds[2], -padding);
        bounds[3] = saturatedOffset(bounds[3], padding);
        bounds[5] = saturatedOffset(bounds[5], padding);
        IrisStructureTerrain terrain = placement.resolvedTerrain();
        if (carvesAround(terrain)) {
            int head = Math.max(0, terrain.getCeilingPadding());
            bounds[1] = saturatedOffset(bounds[1], -Math.max(0, terrain.getFloorPadding()));
            bounds[4] = saturatedOffset(bounds[4], terrain.resolvedMode() == StructureTerrainMode.BORE ? head
                    : terrain.resolvedShape().maximumCeilingExtension(head, terrain.resolvedErosionStrength()));
        }
        return bounds;
    }

    private static boolean carvesAround(IrisStructureTerrain terrain) {
        StructureTerrainMode mode = terrain.resolvedMode();
        return mode == StructureTerrainMode.FORCE_CARVE || mode == StructureTerrainMode.BORE;
    }

    private static List<StructureStagePolicy.Footprint> pieceFootprints(KList<PlacedStructurePiece> pieces) {
        List<StructureStagePolicy.Footprint> footprints = new ArrayList<>(pieces.size());
        for (PlacedStructurePiece piece : pieces) {
            footprints.add(new StructureStagePolicy.Footprint(piece.getMinX(), piece.getMinZ(), piece.getMaxX(), piece.getMaxZ()));
        }
        return footprints;
    }

    private static int saturatedOffset(int coordinate, int offset) {
        long result = (long) coordinate + offset;
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, result));
    }

    private static int randomInclusive(RNG rng, int minimum, int maximum) {
        if (minimum == maximum) {
            return minimum;
        }
        return minimum + rng.nextInt((maximum - minimum) + 1);
    }

    private static PlacementCatalog collectPlacementCatalog(Engine engine, String key) {
        Set<RandomSpreadParameters> randomSpread = new LinkedHashSet<>();
        List<IrisStructurePlacement> concentricRings = new ArrayList<>();
        boolean hasDensity = false;
        for (IrisStructurePlacement placement : index(engine).placements) {
            if (!isSearchablePlacement(engine, placement)
                    || !matches(placement, key, engine.getData())) {
                continue;
            }
            if (placement.getDistribution() == StructureDistribution.RANDOM_SPREAD) {
                randomSpread.add(new RandomSpreadParameters(
                        Math.max(1, placement.getSpacing()), placement.getSeparation(),
                        StructurePlacementGrid.placementSalt(placement)));
            } else if (placement.getDistribution() == StructureDistribution.CONCENTRIC_RINGS) {
                concentricRings.add(placement);
            } else if (placement.getDistribution() == StructureDistribution.DENSITY) {
                hasDensity = true;
            }
        }
        return new PlacementCatalog(List.copyOf(randomSpread), List.copyOf(concentricRings), hasDensity);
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
        long worldMin = (long) engine.getMinHeight() + (placement.isAnchoredUnderground() ? 1L : 0L);
        long worldMax = (long) engine.getMinHeight() + engine.getHeight()
                - (placement.resolvedAnchor().isCave() ? 2L : 1L);
        if (worldMin > worldMax) {
            return false;
        }
        long configuredMin = placement.isAnchoredUnderground()
                ? Math.min(placement.getMinHeight(), placement.getMaxHeight())
                : placement.getMinHeight();
        long configuredMax = placement.isAnchoredUnderground()
                ? Math.max(placement.getMinHeight(), placement.getMaxHeight())
                : placement.getMaxHeight();
        return configuredMin <= configuredMax && configuredMin <= worldMax && configuredMax >= worldMin;
    }

    private static long blockDistanceSquared(
            ResolvedStart resolved, int fromBlockX, int fromBlockZ) {
        long dx = (long) resolved.originX() - fromBlockX;
        long dz = (long) resolved.originZ() - fromBlockZ;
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

    private static LocateResult found(LocatedCandidate candidate) {
        ResolvedStart resolved = candidate.resolved();
        return new LocateResult(LocateStatus.FOUND, resolved.originX(), resolved.baseY(), resolved.originZ());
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

    private record PlacementAnchor(int x, int y, int z) {
    }

    private static boolean matches(IrisStructurePlacement placement, String key, IrisData data) {
        if (placement == null || key == null || data == null) {
            return false;
        }
        String normalizedKey = normalize(key);
        if (placement.getNativeStructures() != null) {
            for (IrisNativeStructure source : placement.getNativeStructures()) {
                if (source != null && normalize(source.getStructure()).equals(normalizedKey)) {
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
            if (normalize(structureKey).equals(normalizedKey)
                    || normalize(structure.getLoadKey()).equals(normalizedKey)
                    || normalize(structure.getVanillaSource()).equals(normalizedKey)) {
                return true;
            }
        }
        return false;
    }

    static boolean matchesResolved(ResolvedPlacement resolved, String key) {
        return isNamed(resolved.structureKey(), resolved.structure(), key);
    }

    private static boolean isNamed(String structureKey, IrisStructure structure, String key) {
        String normalizedKey = normalize(key);
        return normalize(structureKey).equals(normalizedKey)
                || normalize(structure.getLoadKey()).equals(normalizedKey)
                || normalize(structure.getVanillaSource()).equals(normalizedKey);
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
        return INDEX_CACHE.get(engine, ignored -> build(engine));
    }

    private static LocatableIndex locatableIndex(Engine engine) {
        if (engine == null) {
            return EMPTY_LOCATABLE_INDEX;
        }
        if (engine.isClosed()) {
            return buildLocatableIndex(engine);
        }
        return LOCATABLE_INDEX_CACHE.get(engine, ignored -> buildLocatableIndex(engine));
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
                addLocatableKey(structure.getVanillaSource(), keys, normalizedKeys);
                addLocatableKey(structure.getVanillaSource(), editableKeys, normalizedEditableKeys);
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
        Set<String> vanillaAliases = new LinkedHashSet<>();
        Set<String> suppressedVanillaSources = new LinkedHashSet<>();
        List<IrisStructurePlacement> placements = new ArrayList<>();
        collect(engine.getDimension().getStructures(), data, loadKeys, normalizedLoadKeys, vanillaAliases,
                suppressedVanillaSources, placements, true);
        KList<IrisRegion> regions = engine.getDimension().getAllRegions(engine);
        if (regions != null) {
            for (IrisRegion region : regions) {
                collect(region == null ? null : region.getStructures(), data,
                        loadKeys, normalizedLoadKeys, vanillaAliases,
                        suppressedVanillaSources, placements, false);
            }
        }
        KList<IrisBiome> biomes = engine.getDimension().getReachableBiomes(engine);
        if (biomes != null) {
            for (IrisBiome biome : biomes) {
                collect(biome == null ? null : biome.getStructures(), data,
                        loadKeys, normalizedLoadKeys, vanillaAliases,
                        suppressedVanillaSources, placements, false);
            }
        }
        return new PlacementIndex(
                Collections.unmodifiableSet(loadKeys),
                Collections.unmodifiableSet(normalizedLoadKeys),
                Collections.unmodifiableSet(vanillaAliases),
                Collections.unmodifiableSet(suppressedVanillaSources),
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
                                Set<String> normalizedLoadKeys, Set<String> vanillaAliases,
                                Set<String> suppressedVanillaSources,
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
                    vanillaAliases.add(normalize(sourceKey));
                    if (replacesNative) {
                        suppressedVanillaSources.add(normalize(sourceKey));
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
                if (structure.getVanillaSource() != null && !structure.getVanillaSource().isBlank()) {
                    vanillaAliases.add(normalize(structure.getVanillaSource()));
                }
                if (replacesNative) {
                    String vanillaSource = structure.getVanillaSource();
                    if (vanillaSource == null || !NAMESPACED_RESOURCE_KEY.matcher(vanillaSource).matches()) {
                        throw new IllegalStateException("REPLACE_SOURCE structure '" + structureKey
                                + "' must declare a valid namespaced vanillaSource");
                    }
                    if (structure.getLayout() == null && !StructureGraphCatalog.guaranteesRuntimeOutput(data, structure)) {
                        throw new IllegalStateException("REPLACE_SOURCE structure '" + structureKey
                                + "' is not runtime-viable; native generation will not be used as a fallback");
                    }
                    suppressedVanillaSources.add(normalize(vanillaSource));
                }
            }
            placements.add(placement);
        }
    }

    /**
     * A structure a placement generates in a chunk.
     *
     * @param pieces what it is assembled from; a planned site has none here
     * @param site   the site its layout planned; null for one assembled from a start pool
     */
    public record ResolvedPlacement(IrisStructurePlacement placement, String structureKey, IrisStructure structure,
                                    KList<PlacedStructurePiece> pieces, LayoutSite site, RNG rng,
                                    int originX, int baseY, int originZ, boolean exactY) {
        ResolvedPlacement(IrisStructurePlacement placement, String structureKey, IrisStructure structure,
                          LayoutSite site, RNG rng, IrisPosition known) {
            this(placement, structureKey, structure, new KList<>(), site, rng, known.getX(), known.getY(), known.getZ(), true);
        }

        public ResolvedPlacement(IrisStructurePlacement placement, String structureKey, IrisStructure structure,
                                 KList<PlacedStructurePiece> pieces, RNG rng,
                                 int originX, int baseY, int originZ, boolean exactY) {
            this(placement, structureKey, structure, pieces, null, rng, originX, baseY, originZ, exactY);
        }

        /** Every object at its place. A planned site bakes its objects now, so ask only when they are about to be written. */
        @Override
        public KList<PlacedStructurePiece> pieces() {
            return site == null ? pieces : site.pieces();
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

    private record RandomSpreadParameters(int spacing, int separation, int salt) {
    }

    private record PlacementCatalog(List<RandomSpreadParameters> randomSpread,
                                    List<IrisStructurePlacement> concentricRings, boolean hasDensity) {
    }

    private record LocatableIndex(Set<String> keys, Set<String> normalizedKeys,
                                  Set<String> editableKeys, Set<String> normalizedEditableKeys,
                                  Set<String> nativeKeys, Set<String> normalizedNativeKeys) {
    }

    private record ResolvedStart(int originX, int baseY, int originZ) {
    }

    private record LocatedCandidate(ResolvedStart resolved, long distanceSquared) {
    }

    /** The nearest start a search knows. A check that has started can not be broken off, so a stopped search leaves it to end by itself. */
    private static final class NearestStart {
        private final int blockX;
        private final int blockZ;
        private volatile LocatedCandidate best;
        private volatile boolean stopped;

        private NearestStart(int blockX, int blockZ) {
            this.blockX = blockX;
            this.blockZ = blockZ;
        }

        private synchronized void offer(ResolvedStart start) {
            LocatedCandidate candidate = new LocatedCandidate(start, blockDistanceSquared(start, blockX, blockZ));
            if (!stopped && (best == null || NEAREST_FIRST.compare(candidate, best) < 0)) {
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
            return !stopped && (found == null || distanceSquared < found.distanceSquared());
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
        private final Set<String> vanillaAliases;
        private final Set<String> suppressedVanillaSources;
        private final Set<String> nativeKeys;
        private final List<IrisStructurePlacement> placements;

        private PlacementIndex(Set<String> loadKeys, Set<String> normalizedLoadKeys,
                               Set<String> vanillaAliases, Set<String> suppressedVanillaSources,
                               Set<String> nativeKeys,
                               List<IrisStructurePlacement> placements) {
            this.loadKeys = loadKeys;
            this.normalizedLoadKeys = normalizedLoadKeys;
            this.vanillaAliases = vanillaAliases;
            this.suppressedVanillaSources = suppressedVanillaSources;
            this.nativeKeys = nativeKeys;
            this.placements = placements;
        }
    }
}
