package art.arcane.iris.structure.placement;

import art.arcane.iris.generation.runtime.Engine;

import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

public final class StructurePlacementScope {
    /** Scope indexes of live engines; each engine invalidates its own entry when it closes. */
    private static final Map<Engine, CachedScopeIndex> SCOPE_INDEXES = new IdentityHashMap<>();

    private StructurePlacementScope() {
    }

    /** The placements of the chunk, nearest scope first. */
    static KList<IrisStructurePlacement> placementsAt(Engine engine, int chunkX, int chunkZ) {
        Engine activeEngine = Objects.requireNonNull(engine, "Structure placement scope requires an engine");
        IrisComplex complex = activeEngine.getComplex();
        int blockX = (chunkX << 4) + 8;
        int blockZ = (chunkZ << 4) + 8;
        ScopeIndex index = scopeIndex(activeEngine);
        IrisBiome biome = complex == null || !index.biome() ? null : complex.getTrueBiomeStream().get(blockX, blockZ);
        return placementsAt(activeEngine, index, biome, blockX, blockZ);
    }

    private static KList<IrisStructurePlacement> placementsAt(Engine engine, ScopeIndex index, IrisBiome biome, int blockX, int blockZ) {
        IrisComplex complex = engine.getComplex();
        IrisBiome caveBiome = complex == null || !index.caveBiome() ? null : complex.getCaveBiomeStream().get(blockX, blockZ);
        IrisRegion region = complex == null || !index.region() ? null : complex.getRegionStream().get(blockX, blockZ);
        return nearest(biome == null ? null : biome.getStructures(), caveBiome == null ? null : caveBiome.getStructures(),
                region == null ? null : region.getStructures(), index.dimension() ? engine.getDimension().getStructures() : null);
    }

    /** Whether the structure is one that is placed on the land at a column. Water and shores count as the land behind them. */
    public static boolean suits(Engine engine, String structure, int x, int z) {
        return suits(engine, structure, x, z, IrisComplex::getTrueBiomeStream);
    }

    /** The same by the biomes there are before rivers, which are known without planning any. */
    public static boolean suitsWithoutRivers(Engine engine, String structure, int x, int z) {
        return suits(engine, structure, x, z, IrisComplex::getBaseBiomeStream);
    }

    private static boolean suits(Engine engine, String structure, int x, int z, Function<IrisComplex, ProceduralStream<IrisBiome>> biomes) {
        IrisComplex complex = engine.getComplex();
        if (complex == null) {
            return true;
        }
        ScopeIndex index = scopeIndex(engine);
        IrisBiome biome = index.biome() ? biomes.apply(complex).get(x, z) : null;
        if (biome != null && !biome.isLand()) {
            biome = complex.getLandBiomeStream().get(x, z);
        }
        IrisRegion region = index.region() ? complex.getRegionStream().get(x, z) : null;
        return nearest(biome == null ? null : biome.getStructures(), null, region == null ? null : region.getStructures(),
                index.dimension() ? engine.getDimension().getStructures() : null).stream().anyMatch(placement -> placement.getStructures().contains(structure));
    }

    /** The placements that count where these scopes meet. Of those that share a placementId only the nearest does; a cave biome adds what starts in caves. */
    public static KList<IrisStructurePlacement> nearest(KList<IrisStructurePlacement> biome, KList<IrisStructurePlacement> caveBiome,
                                                        KList<IrisStructurePlacement> region, KList<IrisStructurePlacement> dimension) {
        KList<IrisStructurePlacement> placements = new KList<>();
        Set<IrisStructurePlacement> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        addUnique(placements, seen, biome);
        addCaveUnique(placements, seen, caveBiome);
        addUnique(placements, seen, region);
        addUnique(placements, seen, dimension);
        return placements;
    }

    /**
     * The wanted placements that start in the chunk, nearest scope first; not those whose layout finds no place there before
     * rivers. The chunk's biome needs the rivers around it, so it is read only where it decides.
     */
    public static KList<IrisStructurePlacement> startsAt(Engine engine, int chunkX, int chunkZ, Predicate<IrisStructurePlacement> wanted) {
        Engine activeEngine = Objects.requireNonNull(engine, "Structure placement scope requires an engine");
        List<KList<IrisStructurePlacement>> possible = possibleStarts(activeEngine, chunkX, chunkZ, wanted);
        return switch (possible.size()) {
            case 0 -> new KList<>();
            case 1 -> possible.getFirst();
            default -> starting(activeEngine, chunkX, chunkZ, wanted, placementsAt(activeEngine, chunkX, chunkZ));
        };
    }

    /** False where no wanted placement starts, whatever the rivers make of the biome. */
    static boolean mayStartAt(Engine engine, int chunkX, int chunkZ, Predicate<IrisStructurePlacement> wanted) {
        return possibleStarts(engine, chunkX, chunkZ, wanted).stream().anyMatch(starts -> !starts.isEmpty());
    }

    /** What starts in the chunk for each biome it may have, every answer once. */
    private static List<KList<IrisStructurePlacement>> possibleStarts(Engine engine, int chunkX, int chunkZ, Predicate<IrisStructurePlacement> wanted) {
        if (!gridsAllow(engine, chunkX, chunkZ, wanted)) {
            return List.of();
        }
        ScopeIndex index = scopeIndex(engine);
        IrisComplex complex = engine.getComplex();
        if (complex == null || !index.biome()) {
            return List.of(starting(engine, chunkX, chunkZ, wanted, placementsAt(engine, chunkX, chunkZ)));
        }
        int blockX = (chunkX << 4) + 8;
        int blockZ = (chunkZ << 4) + 8;
        List<KList<IrisStructurePlacement>> possible = new ArrayList<>();
        for (IrisBiome biome : complex.possibleTrueBiomes(blockX, blockZ)) {
            KList<IrisStructurePlacement> starts = starting(engine, chunkX, chunkZ, wanted, placementsAt(engine, index, biome, blockX, blockZ));
            if (possible.stream().noneMatch(known -> isSame(known, starts))) {
                possible.add(starts);
            }
        }
        return possible;
    }

    private static KList<IrisStructurePlacement> starting(Engine engine, int chunkX, int chunkZ, Predicate<IrisStructurePlacement> wanted,
                                                          KList<IrisStructurePlacement> placements) {
        long seed = engine.getSeedManager().getMantle();
        placements.removeIf(placement -> !isStart(placement, chunkX, chunkZ, seed) || !wanted.test(placement)
                || !IrisStructureLocator.standsBeforeRivers(engine, placement, chunkX, chunkZ));
        return placements;
    }

    private static boolean isStart(IrisStructurePlacement placement, int chunkX, int chunkZ, long seed) {
        return placement != null && placement.getDistribution() != null
                && StructurePlacementGrid.startsInChunk(placement, chunkX, chunkZ, seed);
    }

    private static boolean isSame(KList<IrisStructurePlacement> left, KList<IrisStructurePlacement> right) {
        if (left.size() != right.size()) {
            return false;
        }
        for (int index = 0; index < left.size(); index++) {
            if (left.get(index) != right.get(index)) {
                return false;
            }
        }
        return true;
    }

    /** False where no wanted placement starts, judged by the grids and the region alone. */
    private static boolean gridsAllow(Engine engine, int chunkX, int chunkZ, Predicate<IrisStructurePlacement> wanted) {
        long seed = engine.getSeedManager().getMantle();
        ScopeIndex index = scopeIndex(engine);
        if (!index.complete()) {
            return true;
        }
        boolean ofRegion = false;
        for (Grid grid : index.grids()) {
            if (!StructurePlacementGrid.startsInChunk(grid.placements().getFirst().placement(), chunkX, chunkZ, seed)) {
                continue;
            }
            for (Scoped scoped : grid.placements()) {
                if (scoped.ofRegion() && ofRegion || !wanted.test(scoped.placement())) {
                    continue;
                }
                if (!scoped.ofRegion()) {
                    return true;
                }
                ofRegion = true;
            }
        }
        if (!ofRegion || engine.getComplex() == null) {
            return false;
        }
        IrisRegion region = engine.getComplex().getRegionStream().get((chunkX << 4) + 8, (chunkZ << 4) + 8);
        return region != null && region.getStructures() != null && region.getStructures().stream()
                .anyMatch(placement -> isStart(placement, chunkX, chunkZ, seed) && wanted.test(placement));
    }

    public static void invalidate(Engine engine) {
        synchronized (SCOPE_INDEXES) {
            SCOPE_INDEXES.remove(engine);
        }
    }

    static boolean isIndexed(Engine engine) {
        synchronized (SCOPE_INDEXES) {
            return SCOPE_INDEXES.containsKey(engine);
        }
    }

    private static ScopeIndex scopeIndex(Engine engine) {
        if (engine.isClosed()) {
            return buildScopeIndex(engine);
        }
        int revision = engine.getCacheID();
        synchronized (SCOPE_INDEXES) {
            CachedScopeIndex cached = SCOPE_INDEXES.get(engine);
            if (cached != null && cached.revision() == revision) {
                return cached.index();
            }
            ScopeIndex index = buildScopeIndex(engine);
            SCOPE_INDEXES.put(engine, new CachedScopeIndex(revision, index));
            return index;
        }
    }

    private static ScopeIndex buildScopeIndex(Engine engine) {
        Map<GridKey, Grid> grids = new LinkedHashMap<>();
        KList<IrisBiome> allBiomes = engine.getAllBiomes();
        boolean biome = allBiomes == null;
        boolean caveBiome = allBiomes == null;
        if (allBiomes != null) {
            for (IrisBiome candidate : allBiomes) {
                biome |= collect(grids, candidate.getStructures(), false);
                caveBiome |= candidate.getStructures() != null && candidate.getStructures().stream()
                        .anyMatch(placement -> placement != null && placement.resolvedAnchor().isCave());
            }
        }
        IrisDimension dimension = engine.getDimension();
        KList<IrisRegion> allRegions = dimension == null ? new KList<>() : dimension.getAllRegions(engine);
        boolean region = allRegions == null;
        if (allRegions != null) {
            for (IrisRegion candidate : allRegions) {
                region |= collect(grids, candidate.getStructures(), true);
            }
        }
        boolean ofDimension = dimension != null && collect(grids, dimension.getStructures(), false);
        return new ScopeIndex(biome, caveBiome, region, ofDimension, allBiomes != null && allRegions != null, List.copyOf(grids.values()));
    }

    private static boolean collect(Map<GridKey, Grid> grids, KList<IrisStructurePlacement> placements, boolean ofRegion) {
        if (placements == null) {
            return false;
        }
        for (IrisStructurePlacement placement : placements) {
            if (placement != null && placement.getDistribution() != null) {
                grids.computeIfAbsent(GridKey.of(placement), key -> new Grid(new ArrayList<>())).placements()
                        .add(new Scoped(placement, ofRegion));
            }
        }
        return !placements.isEmpty();
    }

    private static void addUnique(KList<IrisStructurePlacement> destination,
                                  Set<IrisStructurePlacement> seen,
                                  KList<IrisStructurePlacement> source) {
        if (source == null) {
            return;
        }
        for (IrisStructurePlacement placement : source) {
            if (placement != null && seen.add(placement)) {
                addNearest(destination, placement);
            }
        }
    }

    private static void addCaveUnique(KList<IrisStructurePlacement> destination,
                                      Set<IrisStructurePlacement> seen,
                                      KList<IrisStructurePlacement> source) {
        if (source == null) {
            return;
        }
        for (IrisStructurePlacement placement : source) {
            if (placement != null && placement.resolvedAnchor().isCave() && seen.add(placement)) {
                addNearest(destination, placement);
            }
        }
    }

    private static void addNearest(KList<IrisStructurePlacement> destination, IrisStructurePlacement placement) {
        String id = placement.getPlacementId();
        if (id != null && !id.isBlank()) {
            for (IrisStructurePlacement nearer : destination) {
                if (id.equals(nearer.getPlacementId())) {
                    return;
                }
            }
        }
        destination.add(placement);
    }

    private record CachedScopeIndex(int revision, ScopeIndex index) {
    }

    /** Which scopes place anything, and every placement of the pack by the grid it starts on; not complete when a scope could not be listed. */
    private record ScopeIndex(boolean biome, boolean caveBiome, boolean region, boolean dimension, boolean complete, List<Grid> grids) {
    }

    /** The placements that start in the same chunks. */
    private record Grid(List<Scoped> placements) {
    }

    private record Scoped(IrisStructurePlacement placement, boolean ofRegion) {
    }

    private record GridKey(long identity, int spacing, int separation, double density, int ringCount, int ringDistance, int ringSpread) {
        private static GridKey of(IrisStructurePlacement placement) {
            return new GridKey(StructurePlacementGrid.placementIdentity(placement), placement.getSpacing(), placement.getSeparation(),
                    placement.getDensity(), placement.getRingCount(), placement.getRingDistance(), placement.getRingSpread());
        }
    }
}
