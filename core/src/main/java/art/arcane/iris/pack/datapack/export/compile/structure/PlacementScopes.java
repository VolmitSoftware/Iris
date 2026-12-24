package art.arcane.iris.pack.datapack.export.compile.structure;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.datapack.export.VanillaResourceIdentifier;
import art.arcane.iris.pack.datapack.export.compile.ExportedBiomes;
import art.arcane.iris.pack.datapack.export.compile.PackCompileContext;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.iris.structure.placement.StructurePlacementScope;
import art.arcane.volmlib.util.collection.KList;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

final class PlacementScopes {
    private static final int MAX_CHILD_HOPS = 4;

    private PlacementScopes() {
    }

    static List<Scope> collect(PackCompileContext context, ExportedBiomes biomes) {
        IrisDimension dimension = context.dimension();
        IrisData data = context.data();
        Set<String> names = new HashSet<>();
        Map<String, IrisRegion> regions = regions(context);
        Map<String, SortedSet<String>> regionIds = new LinkedHashMap<>();
        regions.forEach((String key, IrisRegion region) -> regionIds.put(key, biomes.idsFor(closure(data,
                List.of(region.getLandBiomeKeys(), region.getSeaBiomeKeys(), region.getShoreBiomeKeys(), region.getCaveBiomeKeys())))));
        SortedMap<String, SortedSet<String>> idsByLoadKey = new TreeMap<>();
        SortedMap<String, IrisBiome> biomeByLoadKey = new TreeMap<>();
        for (Map.Entry<String, IrisBiome> biome : biomes.byId().entrySet()) {
            idsByLoadKey.computeIfAbsent(biome.getValue().getLoadKey(), ignored -> new TreeSet<>()).add(biome.getKey());
            biomeByLoadKey.putIfAbsent(biome.getValue().getLoadKey(), biome.getValue());
        }
        Winners winners = new Winners();
        for (Map.Entry<String, SortedSet<String>> biome : idsByLoadKey.entrySet()) {
            KList<IrisStructurePlacement> own = biomeByLoadKey.get(biome.getKey()).getStructures();
            for (String id : biome.getValue()) {
                List<KList<IrisStructurePlacement>> around = new ArrayList<>();
                regions.forEach((String key, IrisRegion region) -> {
                    if (regionIds.get(key).contains(id)) {
                        around.add(region.getStructures());
                    }
                });
                winners.add(id, own, around, dimension.getStructures());
            }
        }
        List<Scope> scopes = new ArrayList<>();
        scopes.add(new Scope(unique(names, "dimension"), "dimensions/" + dimension.getLoadKey(), biomes.ids(), new TreeSet<>(),
                winners.placed(dimension.getStructures())));
        for (Map.Entry<String, IrisRegion> region : regions.entrySet()) {
            SortedSet<String> ids = regionIds.get(region.getKey());
            SortedSet<String> shared = new TreeSet<>();
            for (Map.Entry<String, SortedSet<String>> other : regionIds.entrySet()) {
                if (!other.getKey().equals(region.getKey())) {
                    for (String id : ids) {
                        if (other.getValue().contains(id)) {
                            shared.add(id);
                        }
                    }
                }
            }
            scopes.add(new Scope(unique(names, "region/" + VanillaResourceIdentifier.sanitizePath(region.getKey())), "regions/" + region.getKey(),
                    ids, shared, winners.placed(region.getValue().getStructures())));
        }
        for (Map.Entry<String, SortedSet<String>> biome : idsByLoadKey.entrySet()) {
            scopes.add(new Scope(unique(names, "biome/" + VanillaResourceIdentifier.sanitizePath(biome.getKey())), "biomes/" + biome.getKey(),
                    biome.getValue(), new TreeSet<>(), winners.placed(biomeByLoadKey.get(biome.getKey()).getStructures())));
        }
        return List.copyOf(scopes);
    }

    /** The exported biomes that lie under the sea and nowhere else. */
    static SortedSet<String> seaBiomes(PackCompileContext context, ExportedBiomes biomes) {
        SortedSet<String> sea = new TreeSet<>();
        SortedSet<String> dry = new TreeSet<>();
        for (IrisRegion region : regions(context).values()) {
            sea.addAll(closure(context.data(), List.of(region.getSeaBiomeKeys())));
            dry.addAll(closure(context.data(), List.of(region.getLandBiomeKeys(), region.getShoreBiomeKeys())));
        }
        sea.removeAll(dry);
        return biomes.idsFor(sea);
    }

    private static Map<String, IrisRegion> regions(PackCompileContext context) {
        Map<String, IrisRegion> regions = new LinkedHashMap<>();
        for (String key : context.dimension().getRegionKeys()) {
            IrisRegion region = key == null ? null : context.data().getRegionLoader().load(key, false);
            if (region != null && !region.isCompatExcluded()) {
                regions.putIfAbsent(region.getLoadKey(), region);
            }
        }
        return regions;
    }

    /** The biomes of the pools and their children. */
    private static SortedSet<String> closure(IrisData data, List<KList<String>> pools) {
        SortedSet<String> keys = new TreeSet<>();
        List<IrisBiome> frontier = new ArrayList<>();
        for (KList<String> pool : pools) {
            for (IrisBiome biome : data.getBiomeLoader().loadAll(pool)) {
                if (!biome.isCompatExcluded() && keys.add(biome.getLoadKey())) {
                    frontier.add(biome);
                }
            }
        }
        for (int hop = 0; hop < MAX_CHILD_HOPS && !frontier.isEmpty(); hop++) {
            List<IrisBiome> next = new ArrayList<>();
            for (IrisBiome parent : frontier) {
                for (IrisBiome child : parent.getRealChildren(() -> data)) {
                    if (child != null && !child.isCompatExcluded() && keys.add(child.getLoadKey())) {
                        next.add(child);
                    }
                }
            }
            frontier = next;
        }
        return keys;
    }

    private static String unique(Set<String> names, String name) {
        String candidate = name;
        for (int suffix = 1; !names.add(candidate); suffix++) {
            candidate = name + "_" + suffix;
        }
        return candidate;
    }

    record Scope(String name, String label, SortedSet<String> biomeIds, SortedSet<String> shared, List<Placed> placements) {
        Scope {
            biomeIds = new TreeSet<>(biomeIds);
            shared = new TreeSet<>(shared);
            placements = List.copyOf(placements);
        }
    }

    /** A placement at its index in the pack file, the biomes it counts in, and those of them where it only counts in some regions. */
    record Placed(int index, IrisStructurePlacement placement, SortedSet<String> biomeIds, SortedSet<String> contested) {
    }

    private static final class Winners {
        private final Map<IrisStructurePlacement, Won> byPlacement = new IdentityHashMap<>();

        private void add(String id, KList<IrisStructurePlacement> biome, List<KList<IrisStructurePlacement>> regions,
                         KList<IrisStructurePlacement> dimension) {
            Map<IrisStructurePlacement, Integer> wins = new IdentityHashMap<>();
            for (KList<IrisStructurePlacement> region : regions.isEmpty() ? List.of(new KList<IrisStructurePlacement>()) : regions) {
                for (IrisStructurePlacement placement : StructurePlacementScope.nearest(biome, null, region, dimension)) {
                    wins.merge(placement, 1, Integer::sum);
                }
            }
            wins.forEach((IrisStructurePlacement placement, Integer count) -> {
                Won won = byPlacement.computeIfAbsent(placement, ignored -> new Won(new TreeSet<>(), new TreeSet<>()));
                won.biomeIds().add(id);
                if (count < regions.size()) {
                    won.contested().add(id);
                }
            });
        }

        private List<Placed> placed(KList<IrisStructurePlacement> placements) {
            List<Placed> placed = new ArrayList<>();
            for (int index = 0; placements != null && index < placements.size(); index++) {
                IrisStructurePlacement placement = placements.get(index);
                if (placement != null) {
                    Won won = byPlacement.getOrDefault(placement, new Won(new TreeSet<>(), new TreeSet<>()));
                    placed.add(new Placed(index, placement, won.biomeIds(), won.contested()));
                }
            }
            return placed;
        }

        private record Won(SortedSet<String> biomeIds, SortedSet<String> contested) {
        }
    }
}
