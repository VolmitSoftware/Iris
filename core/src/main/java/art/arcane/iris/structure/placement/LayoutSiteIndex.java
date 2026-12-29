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

package art.arcane.iris.structure.placement;

import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.mantle.CaveForecast;
import art.arcane.iris.generation.memory.CaffeineParticipant;
import art.arcane.iris.generation.memory.ChunksInFlight;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.WorkAhead;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.structure.layout.EngineLayoutTerrain;
import art.arcane.iris.structure.layout.GroundColumn;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.layout.LayoutPlan;
import art.arcane.iris.structure.layout.LayoutSite;
import art.arcane.iris.structure.layout.LayoutTerrain;
import art.arcane.iris.structure.layout.NaturalGround;
import art.arcane.iris.structure.layout.PackPieceCatalog;
import art.arcane.iris.structure.layout.PieceCatalog;
import art.arcane.iris.structure.layout.PieceSizes;
import art.arcane.iris.structure.layout.PlannedPiece;
import art.arcane.volmlib.nativelib.terrain.NativeBlockPositionPredicate;
import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.IntConsumer;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The planned sites of one engine. A site is planned from the seed and the terrain alone, whoever asks first, and kept
 * while it is likely to be asked for again: its start chunk, neighbours checking for overlaps and /iris goto all read the
 * same plan. Of two sites that want the same space or stand too close the larger one stays, between equals the one with
 * the higher placement priority. A native structure wins over both.
 */
final class LayoutSiteIndex {
    private static final int CHUNK = 16;
    /** How far under the ground of a site another structure is out of its way. */
    private static final int DEEP = 8;
    /** How many columns a look at a spot takes along each side, and what a column that does not suit counts in blocks of height. */
    private static final int SAMPLES = 5;
    private static final int UNFIT = 4;
    /** A key, its answer and the entry that holds both. */
    private static final long ENTRY_BYTES = 128L;
    private static final Cache<RuntimeKey, LayoutSiteIndex> INDEXES = Caffeine.newBuilder().build();

    private final Engine engine;
    private final PackPieceCatalog pieces;
    private final CaveForecast caves;
    private final StructureChoice choice;
    private final List<LayoutGrid> grids;
    private final Cache<SiteKey, Planned> plans = Caffeine.newBuilder().maximumWeight(Long.MAX_VALUE)
            .weigher((SiteKey key, Planned plan) -> (int) Math.min(Integer.MAX_VALUE, plan.bytes())).build();
    private final SharedAnswers<SiteKey, Planned> planned = new SharedAnswers<>(plans, Planned::isFinal);
    /** The sites found so far and what they weigh. Counted apart from the cache, which may hold none on a full heap. */
    private final LongAdder fitting = new LongAdder();
    private final LongAdder fittingBytes = new LongAdder();
    private final CaffeineParticipant retained = new CaffeineParticipant("Structure sites", () -> plans, planned.meter(),
            () -> ChunksInFlight.bytes(fittingBytes.sum(), fitting.sum()));
    private final SharedAnswers<SiteKey, Boolean> natural = new SharedAnswers<>(Caffeine.newBuilder().maximumSize(16_384).build(), answer -> true);
    private final Cache<CellKey, Cell> cells = Caffeine.newBuilder().maximumSize(16_384).build();
    private final Cache<SiteKey, Boolean> standing = Caffeine.newBuilder().maximumSize(16_384).build();
    private final SharedAnswers<SearchedStart, Boolean> guessed = new SharedAnswers<>(Caffeine.newBuilder().maximumSize(4_096).build(), answer -> true);
    private final Cache<SearchedStart, Optional<IrisStructureLocator.ResolvedStart>> looked = Caffeine.newBuilder().maximumSize(4_096).build();

    private LayoutSiteIndex(Engine engine) {
        this.engine = engine;
        this.pieces = new PackPieceCatalog(engine.getData());
        this.caves = new CaveForecast(engine);
        this.choice = new StructureChoice(engine);
        Map<StructurePlacementScope.GridKey, LayoutGrid> found = new LinkedHashMap<>();
        for (IrisStructurePlacement placement : IrisStructureLocator.placements(engine)) {
            int radius = layoutRadius(placement);
            if (radius > 0) {
                found.merge(StructurePlacementScope.GridKey.of(placement), new LayoutGrid(placement, radius),
                        (known, other) -> known.radius() < other.radius() ? new LayoutGrid(known.placement(), other.radius()) : known);
            }
        }
        this.grids = List.copyOf(found.values());
        MemoryBudget.get().register(retained);
    }

    static LayoutSiteIndex of(Engine engine) {
        if (engine.isClosed()) {
            return new LayoutSiteIndex(engine);
        }
        RuntimeKey runtime = RuntimeKey.of(engine);
        LayoutSiteIndex known = INDEXES.getIfPresent(runtime);
        if (known != null) {
            return known;
        }
        LayoutSiteIndex index = new LayoutSiteIndex(engine);
        LayoutSiteIndex first = INDEXES.asMap().putIfAbsent(runtime, index);
        releaseWithRuntimes(engine);
        if (engine.isClosed()) {
            invalidate(engine);
        }
        return first == null ? index : first;
    }

    /** Drops what is kept for a pack of the engine as soon as the engine is done with that pack. */
    static void releaseWithRuntimes(Engine engine) {
        if (engine instanceof IrisEngine runtimes) {
            runtimes.addGenerationRuntimeRetirementListener(new Retirement(engine));
        }
    }

    static void invalidate(Engine engine) {
        INDEXES.asMap().keySet().removeIf(runtime -> runtime.engine() == engine);
        if (engine instanceof IrisEngine runtimes) {
            runtimes.removeGenerationRuntimeRetirementListener(new Retirement(engine));
        }
    }

    /** The key of the structure the placement starts in the chunk. */
    String chosen(IrisStructurePlacement placement, int chunkX, int chunkZ) {
        return choice.at(placement, chunkX, chunkZ);
    }

    /** The key of the structure the cell of the chunk draws before it knows the land. */
    String ofCell(IrisStructurePlacement placement, int chunkX, int chunkZ) {
        return choice.ofCell(placement, chunkX, chunkZ);
    }

    /** Whether the cell may start the placement at another spot than its first, see {@link StructureChoice#isOpen}. */
    boolean isOpen(IrisStructurePlacement placement, int chunkX, int chunkZ) {
        return choice.isOpen(placement, chunkX, chunkZ);
    }

    /** False when the placement starts a layout in the chunk that finds no place on {@link NaturalGround}. */
    boolean standsBeforeRivers(IrisStructurePlacement placement, int chunkX, int chunkZ) {
        return natural.get(SiteKey.of(placement, chunkX, chunkZ), true, () -> {
            IrisStructureLocator.Start start = IrisStructureLocator.naturalStart(engine, placement, chunkX, chunkZ);
            return start == null || !IrisStructureLocator.isNaturallySubmerged(engine, placement, start)
                    && plan(placement, chunkX, chunkZ, start, new NaturalGround(engine, start.key(), heights(placement)), new PieceSizes(pieces)) != null;
        });
    }

    /**
     * False when the land before rivers has no place here for what the cell draws, or when it has its site at a spot before
     * this one. Asked before anything else is planned for one of the later spots.
     */
    boolean mayTurnTo(IrisStructurePlacement placement, int chunkX, int chunkZ) {
        int[] first = StructurePlacementGrid.firstSpot(placement, chunkX, chunkZ, engine.getSeedManager().getMantle());
        if (first[0] == chunkX && first[1] == chunkZ) {
            return true;
        }
        // A confirmed earlier choice rules out this alternative without checking the natural ground.
        Cell known = cells.getIfPresent(new CellKey(StructurePlacementGrid.placementIdentity(placement), first[0], first[1]));
        return (known == null || !known.standsBefore(chunkX, chunkZ))
                && IrisStructureLocator.standsBeforeRivers(engine, placement, chunkX, chunkZ)
                && !standsEarlier(placement, chunkX, chunkZ);
    }

    /** Whether a search may expect one of the starts to stand, told from an outline of the water and without looking at its neighbours. */
    boolean seemsToStand(Set<String> structures, int chunkX, int chunkZ, Supplier<List<IrisStructurePlacement>> starts) {
        return guessed.get(new SearchedStart(structures, chunkX, chunkZ), true, () -> {
            try (HydrologyRuntime.OutlineScope ignored = engine.getComplex().outlineWater(chunkX * CHUNK + CHUNK / 2, chunkZ * CHUNK + CHUNK / 2)) {
                for (IrisStructurePlacement placement : starts.get()) {
                    if (placement.isUnderground()) {
                        return true;
                    }
                    IrisStructureLocator.Start start = IrisStructureLocator.start(engine, placement, chunkX, chunkZ);
                    if (start != null && plan(placement, chunkX, chunkZ, start, EngineLayoutTerrain.outlined(engine, start.key(), heights(placement)), new PieceSizes(pieces)) != null) {
                        return true;
                    }
                }
                return false;
            }
        });
    }

    /** Whether a search has looked at the chunk and found that none of the structures starts there. */
    boolean isRefused(Set<String> structures, int chunkX, int chunkZ) {
        Optional<IrisStructureLocator.ResolvedStart> known = looked.getIfPresent(new SearchedStart(structures, chunkX, chunkZ));
        return known != null && known.isEmpty();
    }

    /** The start an earlier search has found in the chunk; null when it found none or did not look. */
    IrisStructureLocator.ResolvedStart found(Set<String> structures, int chunkX, int chunkZ) {
        Optional<IrisStructureLocator.ResolvedStart> known = looked.getIfPresent(new SearchedStart(structures, chunkX, chunkZ));
        return known == null ? null : known.orElse(null);
    }

    void looked(Set<String> structures, int chunkX, int chunkZ, IrisStructureLocator.ResolvedStart found) {
        looked.put(new SearchedStart(structures, chunkX, chunkZ), Optional.ofNullable(found));
    }

    /**
     * The site the placement generates in the chunk; null when it does not fit there, another structure has the ground or its
     * cell has a site at a spot it prefers.
     */
    LayoutSite site(IrisStructurePlacement placement, int chunkX, int chunkZ, IrisStructureLocator.Start start) {
        SiteKey key = SiteKey.of(placement, chunkX, chunkZ);
        Boolean stands = standing.getIfPresent(key);
        if (stands == null) {
            long revision = ProvisionalSampling.revision();
            stands = stands(placement, chunkX, chunkZ, start);
            if (ProvisionalSampling.revision() == revision) {
                standing.put(key, stands);
            }
        }
        return stands ? planned(placement, chunkX, chunkZ, start) : null;
    }

    /** It only asks spots its cell prefers and cells that rank higher, so the question never comes back to it. */
    private boolean stands(IrisStructurePlacement placement, int chunkX, int chunkZ, IrisStructureLocator.Start start) {
        if (standsEarlier(placement, chunkX, chunkZ)) {
            return false;
        }
        LayoutSite site = planned(placement, chunkX, chunkZ, start);
        if (site == null || meetsNativeStructure(site)) {
            return false;
        }
        Rank rank = rank(placement, chunkX, chunkZ);
        return !losesToNeighbour(site, rank) && !isTooClose(start, rank);
    }

    /** Whether the cell has a site at one of the spots it tries before this one. */
    private boolean standsEarlier(IrisStructurePlacement placement, int chunkX, int chunkZ) {
        int[] first = StructurePlacementGrid.firstSpot(placement, chunkX, chunkZ, engine.getSeedManager().getMantle());
        if (first[0] == chunkX && first[1] == chunkZ) {
            return false;
        }
        Cell cell = cell(placement, first);
        if (standsAt(cell, 0, placement, first)) {
            return true;
        }
        List<int[]> spots = spots(placement, chunkX, chunkZ);
        for (int index = 1; index < spots.size(); index++) {
            int[] spot = spots.get(index);
            if (spot[0] == chunkX && spot[1] == chunkZ) {
                return false;
            }
            if (standsAt(cell, index, placement, spot)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a spot has the site of its cell, once those before it are known not to. */
    private boolean standsAt(Cell cell, int index, IrisStructurePlacement placement, int[] spot) {
        if (index < cell.refused) {
            return false;
        }
        if (index == cell.standing) {
            return true;
        }
        long revision = ProvisionalSampling.revision();
        boolean stands = siteAt(isOn(placement), spot[0], spot[1]) != null;
        if (ProvisionalSampling.revision() == revision) {
            if (stands) {
                cell.standing = index;
            } else if (index == cell.refused) {
                cell.refused = index + 1;
            }
        }
        return stands;
    }

    /** The {@link StructurePlacementGrid#spots} of the cell of a chunk in the order it tries them, the first of the grid always first. */
    List<int[]> spots(IrisStructurePlacement placement, int chunkX, int chunkZ) {
        List<int[]> spots = StructurePlacementGrid.spots(placement, chunkX, chunkZ, engine.getSeedManager().getMantle());
        if (spots.size() == 1) {
            return spots;
        }
        Cell cell = cell(placement, spots.getFirst());
        List<int[]> ordered = cell.spots;
        if (ordered == null) {
            // Lands on one grid may differ in their settings, so the land of the cell decides, whoever asks.
            IrisStructurePlacement ofLand = choice.ofLand(placement, chunkX, chunkZ);
            ordered = ofLand == null || ofLand.isUnderground() || engine.getComplex() == null ? spots : levelFirst(ofLand, spots);
            cell.spots = ordered;
        }
        return ordered;
    }

    /** The spots for each structure of a cell from the most level one on, as the land before rivers is. */
    private List<int[]> levelFirst(IrisStructurePlacement placement, List<int[]> spots) {
        long seed = engine.getSeedManager().getMantle();
        boolean isWet = placement.isAllowWater() || placement.isUnderwater();
        List<Spot> found = new ArrayList<>();
        for (int[] spot : spots.subList(1, spots.size())) {
            String key = chosen(placement, spot[0], spot[1]);
            IrisStructure structure = engine.getData().load(IrisStructure.class, key, false);
            int step = structure == null ? 1 : Math.max(1, radius(structure) * CHUNK / 4);
            found.add(new Spot(spot, StructurePlacementGrid.turn(placement, spot[0], spot[1], seed), roughness(new NaturalGround(engine, key, heights(placement)), spot, step, isWet)));
        }
        found.sort(Comparator.comparingInt(Spot::turn).thenComparingInt(Spot::roughness));
        List<int[]> ordered = new ArrayList<>(spots.size());
        ordered.add(spots.getFirst());
        found.forEach(spot -> ordered.add(spot.chunk()));
        return List.copyOf(ordered);
    }

    /** Which heights the ground may have where the placement stands on the surface, wherever its site moves from the start. */
    private static IntPredicate heights(IrisStructurePlacement placement) {
        return ground -> placement.isUnderground() || ground >= placement.getMinHeight() && ground <= placement.getMaxHeight();
    }

    /** How far the ground of a few columns around a spot goes up and down, in blocks. Water, land of another kind and heights the placement keeps out of count as steep. */
    private static int roughness(NaturalGround ground, int[] spot, int step, boolean isWet) {
        int least = Integer.MAX_VALUE;
        int most = Integer.MIN_VALUE;
        int unfit = 0;
        for (int column = 0; column < SAMPLES * SAMPLES; column++) {
            int x = spot[0] * CHUNK + CHUNK / 2 + (column % SAMPLES - SAMPLES / 2) * step;
            int z = spot[1] * CHUNK + CHUNK / 2 + (column / SAMPLES - SAMPLES / 2) * step;
            int height = ground.ground(x, z);
            least = Math.min(least, height);
            most = Math.max(most, height);
            unfit += !isWet && ground.isWater(x, z) || !ground.suits(x, z) || !ground.allows(height) ? 1 : 0;
        }
        return most - least + UNFIT * unfit;
    }

    private Cell cell(IrisStructurePlacement placement, int[] first) {
        return cells.get(new CellKey(StructurePlacementGrid.placementIdentity(placement), first[0], first[1]), key -> new Cell());
    }

    /** The site one of the wanted placements has in the chunk; null when none does. It may plan a layout, so ask what is drawn first. */
    private LayoutSite siteAt(Predicate<IrisStructurePlacement> wanted, int chunkX, int chunkZ) {
        if (!allowsStart(chunkX, chunkZ)) {
            return null;
        }
        for (IrisStructurePlacement placement : StructurePlacementScope.startsAt(engine, chunkX, chunkZ, wanted)) {
            IrisStructureLocator.Start start = mayTurnTo(placement, chunkX, chunkZ) ? IrisStructureLocator.start(engine, placement, chunkX, chunkZ) : null;
            LayoutSite site = start == null ? null : site(placement, chunkX, chunkZ, start);
            if (site != null) {
                return site;
            }
        }
        return null;
    }

    /** The same for what a cell starts in the chunk: at its first spot the placement itself, at the others whichever its land has on the grid. */
    private LayoutSite siteOfCell(IrisStructurePlacement placement, int chunkX, int chunkZ) {
        // Compared by its settings, since a region or biome that is loaded again brings its placements as new objects.
        return siteAt(isFirstSpot(placement, chunkX, chunkZ) ? placement::equals : isOn(placement), chunkX, chunkZ);
    }

    private static Predicate<IrisStructurePlacement> isOn(IrisStructurePlacement onGrid) {
        long grid = StructurePlacementGrid.placementIdentity(onGrid);
        return placement -> StructurePlacementGrid.placementIdentity(placement) == grid;
    }

    private boolean isFirstSpot(IrisStructurePlacement placement, int chunkX, int chunkZ) {
        int[] first = StructurePlacementGrid.firstSpot(placement, chunkX, chunkZ, engine.getSeedManager().getMantle());
        return first[0] == chunkX && first[1] == chunkZ;
    }

    /** The site as planned if no other cell wanted its ground; null when it does not fit there or its cell does not need the spot. */
    LayoutPlan undisturbed(IrisStructurePlacement placement, int chunkX, int chunkZ, IrisStructureLocator.Start start) {
        LayoutSite site = standsEarlier(placement, chunkX, chunkZ) ? null : planned(placement, chunkX, chunkZ, start);
        return site == null ? null : site.plan();
    }

    /** The site as it would stand without any other structure around. The server thread never waits for one: it plans its own on land that is not final yet. */
    private LayoutSite planned(IrisStructurePlacement placement, int chunkX, int chunkZ, IrisStructureLocator.Start start) {
        boolean mayWait = engine.getComplex() == null || !engine.getComplex().isPlatformMainThread();
        return planned.get(SiteKey.of(placement, chunkX, chunkZ), mayWait, () -> {
            long revision = ProvisionalSampling.revision();
            EngineLayoutTerrain terrain = new EngineLayoutTerrain(engine, caves.forPlan(), start.key(), heights(placement));
            LayoutSite site = plan(placement, chunkX, chunkZ, start, terrain, pieces);
            boolean fits = site != null && IrisStructureLocator.allowsFootprint(engine, site.plan().bounds());
            // A drawing asks the land again when it is baked, so it keeps it.
            long bytes = !fits ? 0L : site.plan().heapBytes() + (site.plan().drawing() == null ? 0L : terrain.heapBytes());
            if (fits) {
                fitting.increment();
                fittingBytes.add(bytes);
            }
            return new Planned(fits ? site : null, ProvisionalSampling.revision() == revision, ENTRY_BYTES + bytes);
        }).site();
    }

    private LayoutSite plan(IrisStructurePlacement placement, int chunkX, int chunkZ, IrisStructureLocator.Start start, LayoutTerrain terrain, PieceCatalog catalog) {
        try {
            WorkAhead.find(engine, pieces.unmeasured(start.structure()));
            return LayoutSite.plan(engine.getData(), start.structure(), catalog, terrain,
                    start.x(), start.y(), start.z(), placement.isUnderground(), start.layoutSeed(),
                    placement.isAllowWater() || placement.isUnderwater()).site();
        } catch (RuntimeException failure) {
            if (GenerationFailures.isEngineFailure(failure)) {
                throw failure;
            }
            GenerationFailures.skipStructure(start.key(), "its layout can not be planned", failure.toString(), chunkX, chunkZ);
            return null;
        }
    }

    /** The blocks of the sites that stand in the chunk or one right beside it; null when none does. Only sites that can reach that far are planned for it. */
    NativeBlockPositionPredicate blocksNear(int chunkX, int chunkZ) {
        LayoutBounds near = new LayoutBounds(chunkX * CHUNK, chunkZ * CHUNK, chunkX * CHUNK + CHUNK - 1, chunkZ * CHUNK + CHUNK - 1).grown(CHUNK);
        List<Volume> sites = new ArrayList<>();
        anyStartNear(near, 0, (other, startX, startZ) -> {
            IrisStructureLocator.Drawn drawn = IrisStructureLocator.drawn(engine, other, startX, startZ);
            LayoutSite site = drawn == null || !drawn.reaches(near) ? null : siteOfCell(other, startX, startZ);
            if (site != null && site.plan().bounds().intersects(near, 0)) {
                sites.add(new Volume(site.plan().bounds(), site.plan().minY(), site.plan().maxY()));
            }
            return false;
        });
        return sites.isEmpty() ? null : (x, y, z) -> {
            for (Volume site : sites) {
                if (y >= site.minY() && y <= site.maxY() && site.bounds().contains(x, z)) {
                    return true;
                }
            }
            return false;
        };
    }

    private boolean meetsNativeStructure(LayoutSite site) {
        LayoutPlan plan = site.plan();
        LayoutBounds bounds = plan.bounds();
        List<NativeStructureVolume> volumes = engine.getNativeStructureVolumes(bounds.minX(), bounds.minZ(), bounds.maxX(), bounds.maxZ());
        if (volumes == null) {
            return false;
        }
        for (NativeStructureVolume volume : volumes) {
            if (volume.intersects(bounds.minX(), plan.minY(), bounds.minZ(), bounds.maxX(), plan.maxY(), bounds.maxZ()) && !isFarUnder(volume, plan)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the structure lies deep in the ground wherever it is under the site, and under all the site has there. */
    private boolean isFarUnder(NativeStructureVolume volume, LayoutPlan plan) {
        LayoutTerrain terrain = new EngineLayoutTerrain(engine);
        int least = volume.maxY() + DEEP;
        LayoutBounds shared = new LayoutBounds(Math.max(volume.minX(), plan.bounds().minX()), Math.max(volume.minZ(), plan.bounds().minZ()),
                Math.min(volume.maxX(), plan.bounds().maxX()), Math.min(volume.maxZ(), plan.bounds().maxZ()));
        for (PlannedPiece piece : plan.pieces()) {
            if (piece.y() < least && piece.plot().intersects(shared, 0)) {
                return false;
            }
        }
        for (int x = shared.minX(); x <= shared.maxX(); x++) {
            for (int z = shared.minZ(); z <= shared.maxZ(); z++) {
                GroundColumn planned = plan.ground().at(x, z);
                if ((planned == null ? terrain.ground(x, z) : planned.y()) < least || plan.ground().raised(x, z).stream().anyMatch(run -> run.from() <= volume.maxY())) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Only a site that ranks higher is planned to compare, so two that overlap agree on the winner from either side. */
    private boolean losesToNeighbour(LayoutSite site, Rank rank) {
        return anyStands(site.plan().bounds(), rank, drawn -> drawn.reaches(site.plan().bounds()), rival -> rival.overlaps(site));
    }

    /** Whether a site that ranks higher stands nearer than both keep from each other. */
    private boolean isTooClose(IrisStructureLocator.Start start, Rank rank) {
        int apart = start.structure().getLayout().getApart();
        return apart > 0 && anyStands(new LayoutBounds(start.x(), start.z(), start.x(), start.z()).grown(apart), rank,
                drawn -> Math.hypot(drawn.x() - start.x(), drawn.z() - start.z()) < Math.min(apart, drawn.structure().requireLayout().getApart()), rival -> true);
    }

    /**
     * Whether a start near the bounds that ranks higher has a site that is in the way.
     *
     * @param nearby what is known of a start without planning it
     */
    private boolean anyStands(LayoutBounds bounds, Rank rank, Predicate<IrisStructureLocator.Drawn> nearby, Predicate<LayoutSite> isInTheWay) {
        List<Rival> rivals = new ArrayList<>();
        anyStartNear(bounds, rank.radius(), (other, chunkX, chunkZ) -> {
            IrisStructureLocator.Drawn drawn = IrisStructureLocator.drawn(engine, other, chunkX, chunkZ);
            Rank otherRank = drawn == null || !nearby.test(drawn) ? null : rank(other, chunkX, chunkZ);
            if (otherRank != null && otherRank.precedes(rank)) {
                rivals.add(new Rival(other, chunkX, chunkZ, otherRank));
            }
            return false;
        });
        // The highest first: the fewest others decide whether it stands.
        rivals.sort(Comparator.comparing(Rival::rank).reversed());
        for (Rival rival : rivals) {
            LayoutSite site = isPlannedClear(rival, isInTheWay) ? null : siteOfCell(rival.placement(), rival.chunkX(), rival.chunkZ());
            if (site != null && isInTheWay.test(site)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the first spot of a cell plans nothing that is in the way. Most sites stay far smaller than they may get, and
     * whether one stands takes the plans of everything around it too.
     */
    private boolean isPlannedClear(Rival rival, Predicate<LayoutSite> isInTheWay) {
        int chunkX = rival.chunkX();
        int chunkZ = rival.chunkZ();
        if (!allowsStart(chunkX, chunkZ)) {
            return true;
        }
        if (!isFirstSpot(rival.placement(), chunkX, chunkZ)) {
            return false;
        }
        for (IrisStructurePlacement placement : StructurePlacementScope.startsAt(engine, chunkX, chunkZ, rival.placement()::equals)) {
            IrisStructureLocator.Start start = IrisStructureLocator.start(engine, placement, chunkX, chunkZ);
            LayoutSite site = start == null ? null : planned(placement, chunkX, chunkZ, start);
            if (site != null && isInTheWay.test(site)) {
                return false;
            }
        }
        return true;
    }

    private Rank rank(IrisStructurePlacement placement, int chunkX, int chunkZ) {
        long seed = engine.getSeedManager().getMantle();
        int[] first = StructurePlacementGrid.firstSpot(placement, chunkX, chunkZ, seed);
        IrisStructure structure = engine.getData().load(IrisStructure.class, ofCell(placement, chunkX, chunkZ), false);
        return new Rank(structure == null ? 1 : radius(structure), StructurePlacementGrid.placementPriority(placement, first[0], first[1], seed), first[0], first[1]);
    }

    private boolean anyStartNear(LayoutBounds bounds, int leastRadius, StartTest test) {
        long seed = engine.getSeedManager().getMantle();
        boolean[] found = new boolean[1];
        for (LayoutGrid grid : grids) {
            if (grid.radius() < leastRadius) {
                continue;
            }
            // drawOrigin stays within the start chunk. Each grid already knows the largest
            // LayoutSite.radius of all its placements, including variants on other land.
            int minX = Math.floorDiv(bounds.minX(), CHUNK) - grid.radius();
            int maxX = Math.floorDiv(bounds.maxX(), CHUNK) + grid.radius();
            int minZ = Math.floorDiv(bounds.minZ(), CHUNK) - grid.radius();
            int maxZ = Math.floorDiv(bounds.maxZ(), CHUNK) + grid.radius();
            StructurePlacementGrid.forEachStart(grid.placement(), minX, minZ, maxX, maxZ, seed, (x, z) -> {
                for (IrisStructurePlacement placement : found[0] ? List.<IrisStructurePlacement>of() : startingAt(grid.placement(), x, z)) {
                    found[0] = found[0] || test.passes(placement, x, z);
                }
            });
            if (found[0]) {
                return true;
            }
        }
        return false;
    }

    /** The placements of a grid that may start in one of its spots: at the first whatever the rivers bring, at the others what the cell belongs to. */
    private List<IrisStructurePlacement> startingAt(IrisStructurePlacement onGrid, int chunkX, int chunkZ) {
        if (!isFirstSpot(onGrid, chunkX, chunkZ)) {
            IrisStructurePlacement ofLand = choice.ofLand(onGrid, chunkX, chunkZ);
            return ofLand == null || !ofLand.hasIrisStructures() ? List.of() : List.of(ofLand);
        }
        long grid = StructurePlacementGrid.placementIdentity(onGrid);
        Cell cell = cell(onGrid, new int[]{chunkX, chunkZ});
        List<IrisStructurePlacement> possible = cell.possible;
        if (possible == null) {
            possible = StructurePlacementScope.possibleAt(engine, grid, chunkX, chunkZ).stream().filter(IrisStructurePlacement::hasIrisStructures).toList();
            cell.possible = possible;
        }
        return possible;
    }

    private boolean allowsStart(int chunkX, int chunkZ) {
        return engine.getComplex() == null || engine.getComplex().allowsNewGenerationChunk(chunkX, chunkZ);
    }

    /** The largest reach of the placement's layouts in chunks; 0 when it places none. */
    private int layoutRadius(IrisStructurePlacement placement) {
        int radius = 0;
        if (placement.hasIrisStructures()) {
            for (String key : placement.getStructures()) {
                IrisStructure structure = engine.getData().load(IrisStructure.class, key, false);
                if (structure != null) {
                    radius = Math.max(radius, radius(structure));
                }
            }
        }
        return radius;
    }

    private static int radius(IrisStructure structure) {
        return Math.max(1, structure.getMaxSizeChunks());
    }

    /** The pack an engine runs, which is an older one while it generates land an older pack began. */
    record RuntimeKey(Engine engine, int id) {
        static RuntimeKey of(Engine engine) {
            return new RuntimeKey(engine, engine.getCacheID());
        }
    }

    /** Drops the plans of a runtime that is gone. Equal for the same engine, so that adding it again changes nothing. */
    private record Retirement(Engine engine) implements IntConsumer {
        @Override
        public void accept(int runtimeId) {
            RuntimeKey runtime = new RuntimeKey(engine, runtimeId);
            INDEXES.invalidate(runtime);
            IrisStructureLocator.forget(runtime);
        }
    }

    @FunctionalInterface
    private interface StartTest {
        boolean passes(IrisStructurePlacement placement, int chunkX, int chunkZ);
    }

    /** One of the placements of layouts on a grid, and the farthest any of them reaches in chunks. */
    private record LayoutGrid(IrisStructurePlacement placement, int radius) {
    }

    /**
     * @param site    null when the layout does not fit there
     * @param isFinal false when it was planned before the rivers around it were known
     * @param bytes   about how much memory it takes
     */
    private record Planned(LayoutSite site, boolean isFinal, long bytes) {
    }

    private record Volume(LayoutBounds bounds, int minY, int maxY) {
    }

    /**
     * What decides between two sites that want the same ground.
     *
     * @param chunkX the first spot of the cell, so that all its spots rank the same
     */
    private record Rank(int radius, long priority, int chunkX, int chunkZ) implements Comparable<Rank> {
        private static final Comparator<Rank> ORDER = Comparator.comparingInt(Rank::radius).thenComparing(Rank::priority, Long::compareUnsigned)
                .thenComparingInt(Rank::chunkX).thenComparingInt(Rank::chunkZ);

        @Override
        public int compareTo(Rank other) {
            return ORDER.compare(this, other);
        }

        boolean precedes(Rank other) {
            return compareTo(other) > 0;
        }
    }

    private record Rival(IrisStructurePlacement placement, int chunkX, int chunkZ, Rank rank) {
    }

    /** @param turn see {@link StructurePlacementGrid#turn} */
    private record Spot(int[] chunk, int turn, int roughness) {
    }

    /** A cell of a grid by its first spot. */
    private record CellKey(long grid, int chunkX, int chunkZ) {
    }

    /** What is known of the spots of a cell. */
    private static final class Cell {
        /** In the order it tries them, null until it needs more than the first. */
        private volatile List<int[]> spots;
        /** How many of them, from the first on, have no site. */
        private volatile int refused;
        /** The one that has the site, -1 until it is found. */
        private volatile int standing = -1;
        /** The placements that may count at the first one, null until they are asked for. */
        private volatile List<IrisStructurePlacement> possible;

        /** Called only for alternatives to the first spot. */
        private boolean standsBefore(int chunkX, int chunkZ) {
            int winner = standing;
            if (winner <= 0) {
                return winner == 0;
            }
            List<int[]> ordered = spots;
            if (ordered != null) {
                for (int i = winner + 1; i < ordered.size(); i++) {
                    int[] spot = ordered.get(i);
                    if (spot[0] == chunkX && spot[1] == chunkZ) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    /** What a search asks about, whichever placement answers. */
    private record SearchedStart(Set<String> structures, int chunkX, int chunkZ) {
    }

    private record SiteKey(long placement, int settings, int chunkX, int chunkZ) {
        static SiteKey of(IrisStructurePlacement placement, int chunkX, int chunkZ) {
            return new SiteKey(StructurePlacementGrid.placementIdentity(placement), placement.hashCode(), chunkX, chunkZ);
        }
    }
}
