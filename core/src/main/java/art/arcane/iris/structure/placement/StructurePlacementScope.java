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

    /**
     * The placement on the grid that counts in the chunk by the biome before rivers, which is known without planning any;
     * null when none does or its start lies in the sea.
     *
     * @param grid a {@link StructurePlacementGrid#placementIdentity}
     */
    static IrisStructurePlacement beforeRivers(Engine engine, long grid, int chunkX, int chunkZ) {
        IrisComplex complex = engine.getComplex();
        int blockX = (chunkX << 4) + 8;
        int blockZ = (chunkZ << 4) + 8;
        ScopeIndex index = scopeIndex(engine);
        IrisBiome biome = complex == null || !index.biome() ? null : complex.naturalSurfaceBiome(blockX, blockZ);
        for (IrisStructurePlacement placement : placementsAt(engine, index, biome, blockX, blockZ)) {
            if (StructurePlacementGrid.placementIdentity(placement) == grid) {
                return biome != null && biome.isSea() && !placement.isUnderwater() ? null : placement;
            }
        }
        return null;
    }

    /** Every placement on the grid that may count in the chunk, whatever the rivers make of its biome. */
    static List<IrisStructurePlacement> possibleAt(Engine engine, long grid, int chunkX, int chunkZ) {
        ScopeIndex index = scopeIndex(engine);
        IrisComplex complex = engine.getComplex();
        int blockX = (chunkX << 4) + 8;
        int blockZ = (chunkZ << 4) + 8;
        KList<IrisBiome> biomes = complex == null || !index.biome() ? new KList<>() : complex.possibleTrueBiomes(blockX, blockZ);
        List<IrisStructurePlacement> possible = new ArrayList<>();
        for (int option = 0; option < Math.max(1, biomes.size()); option++) {
            for (IrisStructurePlacement placement : placementsAt(engine, index, biomes.isEmpty() ? null : biomes.get(option), blockX, blockZ)) {
                if (StructurePlacementGrid.placementIdentity(placement) == grid && !possible.contains(placement)) {
                    possible.add(placement);
                }
            }
        }
        return possible;
    }

    private static KList<IrisStructurePlacement> placementsAt(Engine engine, ScopeIndex index, IrisBiome biome, int blockX, int blockZ) {
        IrisComplex complex = engine.getComplex();
        IrisRegion region = complex == null || !index.region() ? null : complex.getRegionStream().get(blockX, blockZ);
        IrisBiome cave = complex == null || !index.underground() ? null : complex.getCaveBiomeStream().get(blockX, blockZ);
        return nearest(cave == null ? null : underground(cave), biome == null ? null : biome.getStructures(),
                region == null ? null : region.getStructures(), index.dimension() ? engine.getDimension().getStructures() : null);
    }

    /** A cave biome places what starts below the surface. The land above it has a biome of its own. */
    private static KList<IrisStructurePlacement> underground(IrisBiome cave) {
        KList<IrisStructurePlacement> placements = new KList<>();
        if (cave.getStructures() == null) {
            return placements;
        }
        for (IrisStructurePlacement placement : cave.getStructures()) {
            if (placement != null && placement.isUnderground()) {
                placements.add(placement);
            }
        }
        return placements;
    }

    /**
     * Whether the structure is one that is placed on the land at a column or in the caves below. Water and shores count as the
     * land behind them, and also suit what they place themselves.
     */
    public static boolean suits(Engine engine, String structure, int x, int z) {
        return suits(engine, structure, x, z, IrisComplex::getTrueBiomeStream, complex -> new KList<>(complex.getTrueBiomeStream().get(x, z)));
    }

    /**
     * The same by the biomes there are before rivers, which are known without planning any. A river may bring a shore, so any
     * that is possible will do.
     */
    public static boolean suitsWithoutRivers(Engine engine, String structure, int x, int z) {
        return suits(engine, structure, x, z, IrisComplex::getBaseBiomeStream, complex -> complex.possibleTrueBiomes(x, z));
    }

    /**
     * Whether a structure that stands on its shore may reach over a column beside it. Most of them are longer than a beach is
     * wide. False for a structure that no shore places.
     */
    public static boolean reachesPastShore(Engine engine, String structure, int x, int z) {
        IrisComplex complex = engine.getComplex();
        return complex != null && scopeIndex(engine).biome() && complex.possibleTrueBiomes(x, z).stream()
                .anyMatch(biome -> biome.isShore() && places(biome.getStructures(), structure));
    }

    /**
     * @param biomes   where the land is
     * @param surfaces the biomes the column may show
     */
    private static boolean suits(Engine engine, String structure, int x, int z, Function<IrisComplex, ProceduralStream<IrisBiome>> biomes,
                                 Function<IrisComplex, KList<IrisBiome>> surfaces) {
        IrisComplex complex = engine.getComplex();
        if (complex == null) {
            return true;
        }
        ScopeIndex index = scopeIndex(engine);
        IrisBiome biome = index.biome() ? biomes.apply(complex).get(x, z) : null;
        if (biome != null && !biome.isLand()) {
            biome = complex.getLandBiomeStream().get(x, z);
        }
        return places(placementsAt(engine, index, biome, x, z), structure)
                || index.biome() && surfaces.apply(complex).stream().anyMatch(surface -> placesOffLand(surface, structure));
    }

    /** Leaves out what the region and the dimension place there, since the land behind may replace it. */
    private static boolean placesOffLand(IrisBiome biome, String structure) {
        return biome != null && !biome.isLand() && places(biome.getStructures(), structure);
    }

    private static boolean places(KList<IrisStructurePlacement> placements, String structure) {
        return placements != null && placements.stream().anyMatch(placement -> placement != null && placement.getStructures().contains(structure));
    }

    /** The placements that count where these scopes meet, given nearest first. Of those that share a placementId only the nearest does. */
    @SafeVarargs
    public static KList<IrisStructurePlacement> nearest(KList<IrisStructurePlacement>... scopes) {
        KList<IrisStructurePlacement> placements = new KList<>();
        Set<IrisStructurePlacement> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (KList<IrisStructurePlacement> scope : scopes) {
            addUnique(placements, seen, scope);
        }
        return placements;
    }

    /**
     * The wanted placements that start in the chunk, nearest scope first; not those whose layout finds no place there before
     * rivers, unless the chunk is one their cell only turns to when others are refused. The chunk's biome needs the rivers
     * around it, so it is read only where it decides.
     */
    public static KList<IrisStructurePlacement> startsAt(Engine engine, int chunkX, int chunkZ, Predicate<IrisStructurePlacement> wanted) {
        Engine activeEngine = Objects.requireNonNull(engine, "Structure placement scope requires an engine");
        Predicate<IrisStructurePlacement> stands = placement -> IrisStructureLocator.mayStand(activeEngine, placement, chunkX, chunkZ);
        List<KList<IrisStructurePlacement>> possible = possibleStarts(activeEngine, chunkX, chunkZ, wanted, stands);
        return switch (possible.size()) {
            case 0 -> new KList<>();
            case 1 -> possible.getFirst();
            default -> starting(activeEngine, chunkX, chunkZ, wanted, stands, placementsAt(activeEngine, chunkX, chunkZ));
        };
    }

    /** Those of {@link #startsAt} that a map shows: a cell with several spots for its one structure has it at the first of them, as far as is known without planning rivers. */
    public static KList<IrisStructurePlacement> expectedAt(Engine engine, int chunkX, int chunkZ, Predicate<IrisStructurePlacement> wanted) {
        KList<IrisStructurePlacement> starts = startsAt(engine, chunkX, chunkZ, wanted);
        starts.removeIf(placement -> !IrisStructureLocator.standsBeforeRivers(engine, placement, chunkX, chunkZ) || isExpectedEarlier(engine, placement, chunkX, chunkZ));
        return starts;
    }

    private static boolean isExpectedEarlier(Engine engine, IrisStructurePlacement placement, int chunkX, int chunkZ) {
        long grid = StructurePlacementGrid.placementIdentity(placement);
        return LayoutSiteIndex.of(engine).spots(placement, chunkX, chunkZ).stream()
                .takeWhile(spot -> spot[0] != chunkX || spot[1] != chunkZ)
                .anyMatch(spot -> startsAt(engine, spot[0], spot[1], other -> StructurePlacementGrid.placementIdentity(other) == grid).stream()
                        .anyMatch(earlier -> IrisStructureLocator.standsBeforeRivers(engine, earlier, spot[0], spot[1])));
    }

    /** False where no wanted placement starts, whatever the rivers make of the biome. */
    static boolean mayStartAt(Engine engine, int chunkX, int chunkZ, Predicate<IrisStructurePlacement> wanted) {
        return possibleStarts(engine, chunkX, chunkZ, wanted, placement -> true).stream().flatMap(KList::stream)
                .anyMatch(placement -> IrisStructureLocator.standsBeforeRivers(engine, placement, chunkX, chunkZ));
    }

    /** False where the grids and the biomes let no wanted placement start. It plans nothing, so it is quick to ask of many chunks. */
    static boolean allowsStartAt(Engine engine, int chunkX, int chunkZ, Predicate<IrisStructurePlacement> wanted) {
        return possibleStarts(engine, chunkX, chunkZ, wanted, placement -> true).stream().anyMatch(starts -> !starts.isEmpty());
    }

    /** What starts in the chunk for each biome it may have, every answer once. */
    private static List<KList<IrisStructurePlacement>> possibleStarts(Engine engine, int chunkX, int chunkZ, Predicate<IrisStructurePlacement> wanted,
                                                                      Predicate<IrisStructurePlacement> stands) {
        if (!gridsAllow(engine, chunkX, chunkZ, wanted)) {
            return List.of();
        }
        ScopeIndex index = scopeIndex(engine);
        IrisComplex complex = engine.getComplex();
        if (complex == null || !index.biome()) {
            return List.of(starting(engine, chunkX, chunkZ, wanted, stands, placementsAt(engine, chunkX, chunkZ)));
        }
        int blockX = (chunkX << 4) + 8;
        int blockZ = (chunkZ << 4) + 8;
        List<KList<IrisStructurePlacement>> possible = new ArrayList<>();
        for (IrisBiome biome : complex.possibleTrueBiomes(blockX, blockZ)) {
            KList<IrisStructurePlacement> starts = starting(engine, chunkX, chunkZ, wanted, stands, placementsAt(engine, index, biome, blockX, blockZ));
            if (possible.stream().noneMatch(known -> isSame(known, starts))) {
                possible.add(starts);
            }
        }
        return possible;
    }

    private static KList<IrisStructurePlacement> starting(Engine engine, int chunkX, int chunkZ, Predicate<IrisStructurePlacement> wanted,
                                                          Predicate<IrisStructurePlacement> stands, KList<IrisStructurePlacement> placements) {
        long seed = engine.getSeedManager().getMantle();
        placements.removeIf(placement -> !isStart(placement, chunkX, chunkZ, seed) || !wanted.test(placement) || !stands.test(placement));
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
        boolean underground = allBiomes == null;
        if (allBiomes != null) {
            for (IrisBiome candidate : allBiomes) {
                biome |= collect(grids, candidate.getStructures(), false);
                underground |= !underground(candidate).isEmpty();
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
        return new ScopeIndex(biome, underground, region, ofDimension, allBiomes != null && allRegions != null, List.copyOf(grids.values()));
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
    private record ScopeIndex(boolean biome, boolean underground, boolean region, boolean dimension, boolean complete, List<Grid> grids) {
    }

    /** The placements that start in the same chunks. */
    private record Grid(List<Scoped> placements) {
    }

    private record Scoped(IrisStructurePlacement placement, boolean ofRegion) {
    }

    record GridKey(long identity, int spots, int spacing, int separation, double density, int ringCount, int ringDistance, int ringSpread) {
        static GridKey of(IrisStructurePlacement placement) {
            return new GridKey(StructurePlacementGrid.placementIdentity(placement), StructurePlacementGrid.spotCount(placement), placement.getSpacing(), placement.getSeparation(),
                    placement.getDensity(), placement.getRingCount(), placement.getRingDistance(), placement.getRingSpread());
        }
    }
}
