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
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.structure.layout.EngineLayoutTerrain;
import art.arcane.iris.structure.layout.GroundColumn;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.layout.LayoutPlan;
import art.arcane.iris.structure.layout.LayoutSite;
import art.arcane.iris.structure.layout.LayoutTerrain;
import art.arcane.iris.structure.layout.NaturalGround;
import art.arcane.iris.structure.layout.PackPieceCatalog;
import art.arcane.iris.structure.layout.PlannedPiece;
import art.arcane.volmlib.nativelib.terrain.NativeBlockPositionPredicate;
import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/**
 * The planned sites of one engine. A site is planned from the seed and the terrain alone, whoever asks first, and kept
 * while it is likely to be asked for again: its start chunk, neighbours checking for overlaps and /iris goto all read the
 * same plan. Of two sites that want the same space or stand too close the larger one stays, between equals the one with
 * the higher placement priority. A native structure wins over both, and both win over a structure assembled from pieces.
 */
final class LayoutSiteIndex {
    private static final int CHUNK = 16;
    /** How far under the ground of a site another structure is out of its way. */
    private static final int DEEP = 8;
    /** Shaped columns and objects kept, over all plans. */
    private static final int MAX_CACHED_WEIGHT = 300_000;
    private static final int PIECE_WEIGHT = 8;
    private static final int PLAN_WEIGHT = 64;
    private static final Cache<RuntimeKey, LayoutSiteIndex> INDEXES = Caffeine.newBuilder().build();

    private final Engine engine;
    private final PackPieceCatalog pieces;
    private final CaveForecast caves;
    private final List<LayoutPlacement> placements;
    private final int reachChunks;
    private final SharedAnswers<SiteKey, Planned> planned = new SharedAnswers<>(Caffeine.newBuilder().maximumWeight(MAX_CACHED_WEIGHT)
            .weigher((SiteKey key, Planned plan) -> plan.weight()).build(), Planned::isFinal);
    private final SharedAnswers<SiteKey, Boolean> natural = new SharedAnswers<>(Caffeine.newBuilder().maximumSize(4_096).build(), answer -> true);
    private final Cache<SiteKey, Boolean> cleared = Caffeine.newBuilder().maximumSize(4_096).build();
    private final SharedAnswers<SearchedStart, Boolean> guessed = new SharedAnswers<>(Caffeine.newBuilder().maximumSize(4_096).build(), answer -> true);
    private final Cache<SearchedStart, Boolean> refused = Caffeine.newBuilder().maximumSize(4_096).build();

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
    }

    static LayoutSiteIndex of(Engine engine) {
        if (engine.isClosed()) {
            return new LayoutSiteIndex(engine);
        }
        RuntimeKey runtime = new RuntimeKey(engine, engine.getCacheID());
        LayoutSiteIndex known = INDEXES.getIfPresent(runtime);
        if (known != null) {
            return known;
        }
        LayoutSiteIndex index = new LayoutSiteIndex(engine);
        LayoutSiteIndex first = INDEXES.asMap().putIfAbsent(runtime, index);
        if (engine instanceof IrisEngine runtimes) {
            runtimes.addGenerationRuntimeRetirementListener(new Retirement(engine));
        }
        if (engine.isClosed()) {
            invalidate(engine);
        }
        return first == null ? index : first;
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
            return start == null || (!start.submerged() || placement.forcesPieces(start.structure(), 1))
                    && plan(placement, chunkX, chunkZ, start, new NaturalGround(engine, start.key())) != null;
        });
    }

    /** Whether a search may expect one of the starts to stand, told from an outline of the water and without looking at its neighbours. */
    boolean seemsToStand(String structure, int chunkX, int chunkZ, Supplier<List<IrisStructurePlacement>> starts) {
        return guessed.get(new SearchedStart(structure, chunkX, chunkZ), true, () -> {
            try (HydrologyRuntime.OutlineScope ignored = engine.getComplex().outlineWater(chunkX * CHUNK + CHUNK / 2, chunkZ * CHUNK + CHUNK / 2)) {
                for (IrisStructurePlacement placement : starts.get()) {
                    IrisStructureLocator.Start start = IrisStructureLocator.start(engine, placement, chunkX, chunkZ);
                    if (start != null && (start.structure().getLayout() == null
                            || plan(placement, chunkX, chunkZ, start, EngineLayoutTerrain.outlined(engine, start.key())) != null)) {
                        return true;
                    }
                }
                return false;
            }
        });
    }

    /** Whether a search has looked at the chunk and found that the structure does not start there. */
    boolean isRefused(String structure, int chunkX, int chunkZ) {
        return refused.getIfPresent(new SearchedStart(structure, chunkX, chunkZ)) != null;
    }

    void refuse(String structure, int chunkX, int chunkZ) {
        refused.put(new SearchedStart(structure, chunkX, chunkZ), true);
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
            Rank rank = Rank.of(placement, start, chunkX, chunkZ, engine);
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
            LayoutSite site = plan(placement, chunkX, chunkZ, start, new EngineLayoutTerrain(engine, caves.forPlan(), start.key()));
            boolean fits = site != null && IrisStructureLocator.allowsFootprint(engine, site.plan().bounds());
            return new Planned(fits ? site : null, ProvisionalSampling.revision() == revision);
        }).site();
    }

    private LayoutSite plan(IrisStructurePlacement placement, int chunkX, int chunkZ, IrisStructureLocator.Start start, LayoutTerrain terrain) {
        try {
            return LayoutSite.plan(engine.getData(), start.structure(), pieces, terrain,
                    start.x(), start.y(), start.z(), start.layoutSeed(),
                    placement.isAllowWater() || placement.isUnderwater()).site();
        } catch (RuntimeException failure) {
            if (GenerationFailures.isEngineFailure(failure)) {
                throw failure;
            }
            GenerationFailures.skipStructure(start.key(), "its layout can not be planned", failure.toString(), chunkX, chunkZ);
            return null;
        }
    }

    /** Whether a site that stands takes ground of a structure with these corners. */
    boolean covers(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        LayoutBounds bounds = new LayoutBounds(minX, minZ, maxX, maxZ);
        return anyStartNear(bounds, 0, (other, chunkX, chunkZ) -> {
            IrisStructureLocator.Start start = startThatReaches(other, chunkX, chunkZ, bounds);
            LayoutSite site = start == null ? null : site(other.placement(), chunkX, chunkZ, start);
            return site != null && site.plan().bounds().intersects(bounds, 0) && site.plan().minY() <= maxY && site.plan().maxY() >= minY;
        });
    }

    /** The blocks of the sites that stand in the chunk or one right beside it; null when none does. Only sites that can reach that far are planned for it. */
    NativeBlockPositionPredicate blocksNear(int chunkX, int chunkZ) {
        LayoutBounds near = new LayoutBounds(chunkX * CHUNK, chunkZ * CHUNK, chunkX * CHUNK + CHUNK - 1, chunkZ * CHUNK + CHUNK - 1).grown(CHUNK);
        List<Volume> sites = new ArrayList<>();
        anyStartNear(near, 0, (other, startX, startZ) -> {
            IrisStructureLocator.Start start = startThatReaches(other, startX, startZ, near);
            LayoutSite site = start == null ? null : site(other.placement(), startX, startZ, start);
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
            IrisStructureLocator.Start rival = startThatReaches(other, chunkX, chunkZ, around);
            return rival != null && Math.hypot(rival.x() - start.x(), rival.z() - start.z()) < Math.min(apart, rival.structure().getLayout().getApart())
                    && Rank.of(other.placement(), rival, chunkX, chunkZ, engine).precedes(rank) && site(other.placement(), chunkX, chunkZ, rival) != null;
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
                    (x, z) -> found[0] = found[0] || test.passes(other, x, z));
            if (found[0]) {
                return true;
            }
        }
        return false;
    }

    private boolean takesGround(LayoutPlacement neighbour, int chunkX, int chunkZ, LayoutSite site, Rank rank) {
        IrisStructurePlacement other = neighbour.placement();
        IrisStructureLocator.Start start = startThatReaches(neighbour, chunkX, chunkZ, site.plan().bounds());
        if (start == null || !Rank.of(other, start, chunkX, chunkZ, engine).precedes(rank)) {
            return false;
        }
        LayoutSite rival = planned(other, chunkX, chunkZ, start);
        return rival != null && rival.overlaps(site) && !meetsNativeStructure(rival);
    }

    /** The layout the placement starts in the chunk; null when it starts none there or none that can get as far as the bounds. */
    private IrisStructureLocator.Start startThatReaches(LayoutPlacement layout, int chunkX, int chunkZ, LayoutBounds bounds) {
        int reach = (layout.radius() + 1) * CHUNK;
        LayoutBounds farthest = new LayoutBounds(chunkX * CHUNK - reach, chunkZ * CHUNK - reach, chunkX * CHUNK + reach, chunkZ * CHUNK + reach);
        if (!farthest.intersects(bounds, 0) || !isPlacedAt(layout.placement(), chunkX, chunkZ)
                || engine.getComplex() != null && !engine.getComplex().allowsNewGenerationChunk(chunkX, chunkZ)) {
            return null;
        }
        IrisStructureLocator.Start start = IrisStructureLocator.start(engine, layout.placement(), chunkX, chunkZ);
        return start == null || start.structure().getLayout() == null ? null : start;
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
                if (structure != null && structure.getLayout() != null) {
                    radius = Math.max(radius, radius(structure));
                }
            }
        }
        return radius;
    }

    private static int radius(IrisStructure structure) {
        return Math.max(1, structure.getMaxSizeChunks());
    }

    private record RuntimeKey(Engine engine, int id) {
    }

    /** Drops the plans of a runtime that is gone. Equal for the same engine, so that adding it again changes nothing. */
    private record Retirement(Engine engine) implements IntConsumer {
        @Override
        public void accept(int runtimeId) {
            INDEXES.invalidate(new RuntimeKey(engine, runtimeId));
        }
    }

    @FunctionalInterface
    private interface StartTest {
        boolean passes(LayoutPlacement placement, int chunkX, int chunkZ);
    }

    /** A placement of layouts, and the farthest any of them reaches in chunks. */
    private record LayoutPlacement(IrisStructurePlacement placement, int radius) {
    }

    /**
     * @param site    null when the layout does not fit there
     * @param isFinal false when it was planned before the rivers around it were known
     */
    private record Planned(LayoutSite site, boolean isFinal) {
        private int weight() {
            return site == null ? 1 : PLAN_WEIGHT + site.plan().ground().size() + site.plan().pieces().size() * PIECE_WEIGHT;
        }
    }

    private record Volume(LayoutBounds bounds, int minY, int maxY) {
    }

    /** What decides between two sites that want the same ground. */
    private record Rank(int radius, long priority, int chunkX, int chunkZ) {
        static Rank of(IrisStructurePlacement placement, IrisStructureLocator.Start start, int chunkX, int chunkZ, Engine engine) {
            return new Rank(LayoutSiteIndex.radius(start.structure()),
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
    private record SearchedStart(String structure, int chunkX, int chunkZ) {
    }

    private record SiteKey(long placement, int settings, int chunkX, int chunkZ) {
        static SiteKey of(IrisStructurePlacement placement, int chunkX, int chunkZ) {
            return new SiteKey(StructurePlacementGrid.placementIdentity(placement), placement.hashCode(), chunkX, chunkZ);
        }
    }
}
