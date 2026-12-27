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
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.IntConsumer;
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
    /** A key, its answer and the entry that holds both. */
    private static final long ENTRY_BYTES = 128L;
    private static final Cache<RuntimeKey, LayoutSiteIndex> INDEXES = Caffeine.newBuilder().build();

    private final Engine engine;
    private final PackPieceCatalog pieces;
    private final CaveForecast caves;
    private final List<LayoutPlacement> placements;
    private final int reachChunks;
    private final Cache<SiteKey, Planned> plans = Caffeine.newBuilder().maximumWeight(Long.MAX_VALUE)
            .weigher((SiteKey key, Planned plan) -> (int) Math.min(Integer.MAX_VALUE, plan.bytes())).build();
    private final SharedAnswers<SiteKey, Planned> planned = new SharedAnswers<>(plans, Planned::isFinal);
    /** The sites found so far and what they weigh. Counted apart from the cache, which may hold none on a full heap. */
    private final LongAdder fitting = new LongAdder();
    private final LongAdder fittingBytes = new LongAdder();
    private final CaffeineParticipant retained = new CaffeineParticipant("Structure sites", () -> plans, planned.meter(),
            () -> ChunksInFlight.bytes(fittingBytes.sum(), fitting.sum()));
    private final SharedAnswers<SiteKey, Boolean> natural = new SharedAnswers<>(Caffeine.newBuilder().maximumSize(4_096).build(), answer -> true);
    private final Cache<SiteKey, Boolean> cleared = Caffeine.newBuilder().maximumSize(4_096).build();
    private final SharedAnswers<SearchedStart, Boolean> guessed = new SharedAnswers<>(Caffeine.newBuilder().maximumSize(4_096).build(), answer -> true);
    private final Cache<SearchedStart, Optional<IrisStructureLocator.ResolvedStart>> looked = Caffeine.newBuilder().maximumSize(4_096).build();

    private LayoutSiteIndex(Engine engine) {
        this.engine = engine;
        this.pieces = new PackPieceCatalog(engine.getData());
        this.caves = new CaveForecast(engine);
        this.placements = new ArrayList<>();
        int reach = 0;
        for (IrisStructurePlacement placement : IrisStructureLocator.placements(engine)) {
            int radius = layoutRadius(placement);
            if (radius > 0) {
                if (placements.stream().noneMatch(known -> known.placement().equals(placement))) {
                    placements.add(new LayoutPlacement(placement, radius));
                }
                reach = Math.max(reach, radius);
            }
        }
        this.reachChunks = reach;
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

    /** False when the placement starts a layout in the chunk that finds no place on {@link NaturalGround}. */
    boolean standsBeforeRivers(IrisStructurePlacement placement, int chunkX, int chunkZ) {
        return natural.get(SiteKey.of(placement, chunkX, chunkZ), true, () -> {
            IrisStructureLocator.Start start = IrisStructureLocator.naturalStart(engine, placement, chunkX, chunkZ);
            return start == null || !IrisStructureLocator.isNaturallySubmerged(engine, placement, start)
                    && plan(placement, chunkX, chunkZ, start, new NaturalGround(engine, start.key()), new PieceSizes(pieces)) != null;
        });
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
                    if (start != null && plan(placement, chunkX, chunkZ, start, EngineLayoutTerrain.outlined(engine, start.key()), new PieceSizes(pieces)) != null) {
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

    /** The site the placement generates in the chunk; null when it does not fit there or another structure has the ground. */
    LayoutSite site(IrisStructurePlacement placement, int chunkX, int chunkZ, IrisStructureLocator.Start start) {
        long revision = ProvisionalSampling.revision();
        LayoutSite site = planned(placement, chunkX, chunkZ, start);
        if (site == null) {
            return null;
        }
        SiteKey key = SiteKey.of(placement, chunkX, chunkZ);
        Boolean wins = cleared.getIfPresent(key);
        if (wins == null) {
            Rank rank = Rank.of(placement, start.structure(), chunkX, chunkZ, engine);
            wins = !meetsNativeStructure(site) && !losesToNeighbour(site, rank) && !isTooClose(start, rank);
            if (ProvisionalSampling.revision() == revision) {
                cleared.put(key, wins);
            }
        }
        return wins ? site : null;
    }

    /** The site as planned if nothing else wanted its ground; null when it does not fit there. */
    LayoutPlan undisturbed(IrisStructurePlacement placement, int chunkX, int chunkZ, IrisStructureLocator.Start start) {
        LayoutSite site = planned(placement, chunkX, chunkZ, start);
        return site == null ? null : site.plan();
    }

    /** The site as it would stand without any other structure around. The server thread never waits for one: it plans its own on land that is not final yet. */
    private LayoutSite planned(IrisStructurePlacement placement, int chunkX, int chunkZ, IrisStructureLocator.Start start) {
        boolean mayWait = engine.getComplex() == null || !engine.getComplex().isPlatformMainThread();
        return planned.get(SiteKey.of(placement, chunkX, chunkZ), mayWait, () -> {
            long revision = ProvisionalSampling.revision();
            EngineLayoutTerrain terrain = new EngineLayoutTerrain(engine, caves.forPlan(), start.key());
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
            IrisStructureLocator.Start start = drawn == null || !drawn.reaches(near) ? null : startAt(other, startX, startZ);
            LayoutSite site = start == null ? null : site(other, startX, startZ, start);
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
        return anyStartNear(site.plan().bounds(), rank.radius(), (other, chunkX, chunkZ) -> takesGround(other, chunkX, chunkZ, site, rank));
    }

    /** Whether a site that ranks higher stands nearer than both keep from each other. */
    private boolean isTooClose(IrisStructureLocator.Start start, Rank rank) {
        int apart = start.structure().getLayout().getApart();
        LayoutBounds around = new LayoutBounds(start.x(), start.z(), start.x(), start.z()).grown(apart);
        return apart > 0 && anyStartNear(around, rank.radius(), (other, chunkX, chunkZ) -> {
            IrisStructureLocator.Drawn drawn = IrisStructureLocator.drawn(engine, other, chunkX, chunkZ);
            if (drawn == null || Math.hypot(drawn.x() - start.x(), drawn.z() - start.z()) >= Math.min(apart, drawn.structure().requireLayout().getApart())
                    || !Rank.of(other, drawn.structure(), chunkX, chunkZ, engine).precedes(rank)) {
                return false;
            }
            IrisStructureLocator.Start rival = startAt(other, chunkX, chunkZ);
            return rival != null && site(other, chunkX, chunkZ, rival) != null;
        });
    }

    private boolean anyStartNear(LayoutBounds bounds, int leastRadius, StartTest test) {
        long seed = engine.getSeedManager().getMantle();
        int minX = Math.floorDiv(bounds.minX(), CHUNK) - reachChunks - 1;
        int maxX = Math.floorDiv(bounds.maxX(), CHUNK) + reachChunks + 1;
        int minZ = Math.floorDiv(bounds.minZ(), CHUNK) - reachChunks - 1;
        int maxZ = Math.floorDiv(bounds.maxZ(), CHUNK) + reachChunks + 1;
        boolean[] found = new boolean[1];
        for (LayoutPlacement other : placements) {
            if (other.radius() < leastRadius) {
                continue;
            }
            StructurePlacementGrid.forEachStart(other.placement(), minX, minZ, maxX, maxZ, seed,
                    (x, z) -> found[0] = found[0] || test.passes(other.placement(), x, z));
            if (found[0]) {
                return true;
            }
        }
        return false;
    }

    private boolean takesGround(IrisStructurePlacement other, int chunkX, int chunkZ, LayoutSite site, Rank rank) {
        IrisStructureLocator.Drawn drawn = IrisStructureLocator.drawn(engine, other, chunkX, chunkZ);
        if (drawn == null || !Rank.of(other, drawn.structure(), chunkX, chunkZ, engine).precedes(rank) || !drawn.reaches(site.plan().bounds())) {
            return false;
        }
        IrisStructureLocator.Start start = startAt(other, chunkX, chunkZ);
        LayoutSite rival = start == null ? null : planned(other, chunkX, chunkZ, start);
        return rival != null && rival.overlaps(site) && !meetsNativeStructure(rival);
    }

    /** The start of the placement in the chunk; null when it starts nothing there. It may plan a layout, so ask what is drawn first. */
    private IrisStructureLocator.Start startAt(IrisStructurePlacement placement, int chunkX, int chunkZ) {
        if (!isPlacedAt(placement, chunkX, chunkZ) || engine.getComplex() != null && !engine.getComplex().allowsNewGenerationChunk(chunkX, chunkZ)) {
            return null;
        }
        return IrisStructureLocator.start(engine, placement, chunkX, chunkZ);
    }

    /** Compared by their settings, since a region or biome that is loaded again brings its placements as new objects. */
    private boolean isPlacedAt(IrisStructurePlacement placement, int chunkX, int chunkZ) {
        return !StructurePlacementScope.startsAt(engine, chunkX, chunkZ, placement::equals).isEmpty();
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

    /** A placement of layouts, and the farthest any of them reaches in chunks. */
    private record LayoutPlacement(IrisStructurePlacement placement, int radius) {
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

    /** What decides between two sites that want the same ground. */
    private record Rank(int radius, long priority, int chunkX, int chunkZ) {
        static Rank of(IrisStructurePlacement placement, IrisStructure structure, int chunkX, int chunkZ, Engine engine) {
            return new Rank(LayoutSiteIndex.radius(structure),
                    StructurePlacementGrid.placementPriority(placement, chunkX, chunkZ, engine.getSeedManager().getMantle()), chunkX, chunkZ);
        }

        boolean precedes(Rank other) {
            if (radius != other.radius) {
                return radius > other.radius;
            }
            int compared = Long.compareUnsigned(priority, other.priority);
            if (compared == 0) {
                compared = chunkX == other.chunkX ? Integer.compare(chunkZ, other.chunkZ) : Integer.compare(chunkX, other.chunkX);
            }
            return compared > 0;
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
