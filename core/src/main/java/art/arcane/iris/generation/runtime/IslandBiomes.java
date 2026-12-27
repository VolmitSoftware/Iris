package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;

import java.util.Collection;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/** Which biome lists of the regions can put a biome with floating islands on the surface. */
final class IslandBiomes {
    private static final Set<InferredType> SURFACE = Set.of(InferredType.LAND, InferredType.SEA, InferredType.SHORE);

    private final Map<IrisRegion, Set<InferredType>> lists;
    private final boolean everywhere;

    private IslandBiomes(Map<IrisRegion, Set<InferredType>> lists, boolean everywhere) {
        this.lists = lists;
        this.everywhere = everywhere;
    }

    /** @param unlisted the biomes that show in any region without being in one of its lists */
    static IslandBiomes compile(Iterable<IrisRegion> regions, RegionBounds.Reach reach, Collection<IrisBiome> unlisted) {
        Map<IrisRegion, Set<InferredType>> lists = new IdentityHashMap<>();
        for (IrisRegion region : regions) {
            Set<InferredType> carrying = EnumSet.noneOf(InferredType.class);
            for (InferredType type : SURFACE) {
                if (anyCarries(reach.reachable(reach.biomes(region, type)))) {
                    carrying.add(type);
                }
            }
            if (!carrying.isEmpty()) {
                lists.put(region, carrying);
            }
        }
        return new IslandBiomes(lists, anyCarries(reach.reachable(unlisted)));
    }

    static boolean carries(IrisBiome biome) {
        return biome != null && biome.getFloatingChildBiomes() != null && !biome.getFloatingChildBiomes().isEmpty();
    }

    static boolean anyCarries(Iterable<IrisBiome> biomes) {
        for (IrisBiome biome : biomes) {
            if (carries(biome)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a biome with islands can show whatever the region is. */
    boolean everywhere() {
        return everywhere;
    }

    boolean in(IrisRegion region) {
        return everywhere || lists.containsKey(region);
    }

    /** The lists of a region that name a biome with islands, or have one among its descendants. */
    Set<InferredType> lists(IrisRegion region) {
        return lists.getOrDefault(region, Set.of());
    }
}
