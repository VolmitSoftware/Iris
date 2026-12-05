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

import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.nativegen.NativeStructurePlacementPlanner;
import art.arcane.iris.structure.nativegen.NativeStructureStartPlan;
import art.arcane.volmlib.nativelib.terrain.StructureLocateLimitException;
import art.arcane.volmlib.nativelib.terrain.structure.StructureLocateCandidate;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;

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
    private static final int MAX_SEARCH_RADIUS = 2048;
    private static final LocateResult NOT_FOUND_RESULT = new LocateResult(LocateStatus.NOT_FOUND, 0, 0, 0);
    private static final LocateResult SEARCH_LIMIT_RESULT =
            new LocateResult(LocateStatus.SEARCH_LIMIT_REACHED, 0, 0, 0);

    private IrisStructureLocator() {
    }

    /** Structure keys referenced by any Iris assembly or native jigsaw placement. */
    public static Set<String> placedKeys(StructureWorld engine) {
        if (engine == null) {
            return Collections.emptySet();
        }
        return StructurePlacementIndex.of(engine).loadKeys();
    }

    public static boolean isPlaced(StructureWorld engine, String key) {
        if (engine == null || key == null || key.isEmpty()) {
            return false;
        }
        return StructurePlacementIndex.of(engine).places(StructureKeys.normalize(key));
    }

    public static boolean hasLocatablePlacement(StructureWorld engine, String key) {
        if (engine == null || key == null || key.isBlank()) {
            return false;
        }
        return StructureLocatableIndex.of(engine).all().contains(key);
    }

    public static boolean hasLocatableEditablePlacement(StructureWorld engine, String key) {
        if (engine == null || key == null || key.isBlank()) {
            return false;
        }
        return StructureLocatableIndex.of(engine).editable().contains(key);
    }

    public static boolean hasLocatableNativePlacement(StructureWorld engine, String key) {
        if (engine == null || key == null || key.isBlank()) {
            return false;
        }
        return StructureLocatableIndex.of(engine).nativeStructures().contains(key);
    }

    public static Set<String> locatableKeys(StructureWorld engine) {
        return StructureLocatableIndex.of(engine).all().keys();
    }

    public static Set<String> locatableEditableKeys(StructureWorld engine) {
        return StructureLocatableIndex.of(engine).editable().keys();
    }

    public static Set<String> locatableNativeKeys(StructureWorld engine) {
        return StructureLocatableIndex.of(engine).nativeStructures().keys();
    }

    public static boolean hasNativePlacement(StructureWorld engine, String key) {
        if (engine == null || key == null || key.isBlank()) {
            return false;
        }
        return StructurePlacementIndex.of(engine).placesNative(StructureKeys.normalize(key));
    }

    public static boolean hasEditablePlacement(StructureWorld engine, String key) {
        if (engine == null || key == null || key.isBlank()) {
            return false;
        }
        for (IrisStructurePlacement placement : StructurePlacementIndex.of(engine).placements()) {
            if (placement.hasIrisStructures() && StructureKeys.matches(placement, key, engine.getData())) {
                return true;
            }
        }
        return false;
    }

    public static boolean suppressesVanilla(StructureWorld engine, String vanillaKey) {
        if (engine == null || vanillaKey == null || vanillaKey.isEmpty()) {
            return false;
        }
        return StructurePlacementIndex.of(engine).suppressesVanilla(StructureKeys.normalize(vanillaKey));
    }

    public static void invalidate(StructureWorld engine) {
        if (engine != null) {
            StructurePlacementIndex.invalidate(engine);
            StructureLocatableIndex.invalidate(engine);
        }
    }

    public static boolean startsInChunk(StructureWorld engine, String key, int cx, int cz) {
        if (!isPlaced(engine, key)) {
            return false;
        }
        return startIn(engine, key, cx, cz) != null;
    }

    public static LocateResult locateInChunk(StructureWorld engine, String key, int chunkX, int chunkZ) {
        if (!isPlaced(engine, key)) {
            return NOT_FOUND_RESULT;
        }
        return found(startIn(engine, key, chunkX, chunkZ));
    }

    public static LocateResult locate(StructureWorld engine, String key, int fromBlockX, int fromBlockZ, int maxRadiusChunks) {
        return locate(engine, key, fromBlockX, fromBlockZ, maxRadiusChunks, (chunkX, chunkZ) -> true);
    }

    /** The start nearest to the block within a square chunk radius. */
    public static LocateResult locate(StructureWorld engine, String key, int fromBlockX, int fromBlockZ,
                                      int maxRadiusChunks, CandidateFilter candidateFilter) {
        int radiusChunks = clampSearchRadius(maxRadiusChunks);
        return search(engine, key, fromBlockX, fromBlockZ, candidateFilter,
                (probe, seed, catalog) -> new NearestStructureStartSearch(probe, seed, radiusChunks).search(catalog));
    }

    /** The nearest start of the first placement ring around the block that has one, like vanilla's locate. */
    public static LocateResult locateInPlacementRings(
            StructureWorld engine, String key, int fromBlockX, int fromBlockZ,
            int maxSearchRadius, CandidateFilter candidateFilter) {
        int maximumRing = clampSearchRadius(maxSearchRadius);
        return search(engine, key, fromBlockX, fromBlockZ, candidateFilter,
                (probe, seed, catalog) -> new RingStructureStartSearch(probe, seed).search(catalog, maximumRing));
    }

    public static ResolvedPlacement resolvePlacement(StructureWorld engine, IrisStructurePlacement placement, int cx, int cz) {
        return new StructurePlacementResolver(engine).resolve(placement, cx, cz);
    }

    public static boolean allowsResolvedFootprint(StructureWorld engine, ResolvedPlacement resolved) {
        Objects.requireNonNull(resolved, "resolved placement");
        return new StructurePlacementResolver(engine)
                .allowsFootprint(resolved.placement(), resolved.structure(), resolved.pieces());
    }

    public static boolean placementOutput(IrisStructurePlacement placement, String structureKey, int chunkX, int chunkZ,
                                          boolean outputPresent, String cause, String detail) {
        return StructurePlacementResolver.hasOutput(
                placement, structureKey, chunkX, chunkZ, outputPresent, cause, detail);
    }

    private static LocateResult search(StructureWorld engine, String key, int fromBlockX, int fromBlockZ,
                                       CandidateFilter candidateFilter, StartSearch startSearch) {
        try {
            return searchWithinBudget(engine, key, fromBlockX, fromBlockZ, candidateFilter, startSearch);
        } catch (StructureLocateLimitException ignored) {
            return SEARCH_LIMIT_RESULT;
        }
    }

    private static LocateResult searchWithinBudget(StructureWorld engine, String key, int fromBlockX, int fromBlockZ,
                                                   CandidateFilter candidateFilter, StartSearch startSearch) {
        if (!isPlaced(engine, key)) {
            return NOT_FOUND_RESULT;
        }
        StructureCandidateProbe probe = new StructureCandidateProbe(
                (chunkX, chunkZ) -> startIn(engine, key, chunkX, chunkZ), candidateFilter, fromBlockX, fromBlockZ);
        StructureSearchCatalog catalog = StructureSearchCatalog.of(engine, key);
        if (catalog.isEmpty()) {
            return NOT_FOUND_RESULT;
        }
        long seed = searchSeed(engine, key);
        return found(startSearch.search(probe, seed, catalog));
    }

    private static long searchSeed(StructureWorld engine, String key) {
        SeedManager seedManager = engine.getSeedManager();
        if (seedManager == null) {
            throw new IllegalStateException("Iris structure locate requires a bound seed manager for '" + key + "'");
        }
        return seedManager.getMantle();
    }

    private static int clampSearchRadius(int radius) {
        return Math.max(0, Math.min(radius, MAX_SEARCH_RADIUS));
    }

    private static StructureStart startIn(StructureWorld engine, String key, int cx, int cz) {
        IrisData data = engine.getData();
        StructureStart nativeStart = nativeStartIn(engine, key, cx, cz);
        if (nativeStart != null) {
            return nativeStart;
        }
        for (IrisStructurePlacement placement : StructurePlacementScope.placementsAt(engine, cx, cz)) {
            if (!StructureKeys.matches(placement, key, data) || placement.hasNativeStructures()) {
                continue;
            }
            ResolvedPlacement resolved = resolvePlacement(engine, placement, cx, cz);
            if (resolved != null && StructureKeys.matchesResolved(resolved, key)) {
                return new StructureStart(resolved.originX(), resolved.baseY(), resolved.originZ());
            }
        }
        return null;
    }

    private static StructureStart nativeStartIn(StructureWorld engine, String key, int cx, int cz) {
        if (!hasNativePlacement(engine, key)) {
            return null;
        }
        String normalizedKey = StructureKeys.normalize(key);
        for (NativeStructureStartPlan plan : NativeStructurePlacementPlanner.plansAt(engine, cx, cz)) {
            if (StructureKeys.normalize(plan.source().getStructure()).equals(normalizedKey)) {
                return new StructureStart(cx << 4, plan.baseY(), cz << 4);
            }
        }
        return null;
    }

    private static LocateResult found(StructureStart start) {
        if (start == null) {
            return NOT_FOUND_RESULT;
        }
        return new LocateResult(LocateStatus.FOUND, start.originX(), start.baseY(), start.originZ());
    }

    public record ResolvedPlacement(IrisStructurePlacement placement, String structureKey, IrisStructure structure,
                                    KList<PlacedStructurePiece> pieces, RNG rng,
                                    int originX, int baseY, int originZ, boolean exactY) {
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

    @FunctionalInterface
    private interface StartSearch {
        StructureStart search(StructureCandidateProbe probe, long seed, StructureSearchCatalog catalog);
    }
}
