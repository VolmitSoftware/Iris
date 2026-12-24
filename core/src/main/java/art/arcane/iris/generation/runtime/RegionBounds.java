package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;

import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class RegionBounds {
    private final Map<IrisRegion, Constants> regions;
    private final Map<IrisBiome, GeneratorBounds[]> picks;

    private RegionBounds(Map<IrisRegion, Constants> regions, Map<IrisBiome, GeneratorBounds[]> picks) {
        this.regions = regions;
        this.picks = picks;
    }

    static RegionBounds compile(Collection<IrisRegion> regions, int groups, Reach reach, GroupBounds bounds) {
        IdentityHashMap<IrisRegion, Constants> compiled = new IdentityHashMap<>(Math.max(16, regions.size() * 2));
        IdentityHashMap<IrisBiome, GeneratorBounds[]> picks = new IdentityHashMap<>();
        for (IrisRegion region : regions) {
            if (compiled.containsKey(region)) {
                continue;
            }
            GeneratorBounds[] land = typeConstants(reach.biomes(region, InferredType.LAND), groups, reach, bounds, picks);
            GeneratorBounds[] sea = typeConstants(reach.biomes(region, InferredType.SEA), groups, reach, bounds, picks);
            GeneratorBounds[] any = new GeneratorBounds[groups];
            for (int group = 0; group < groups; group++) {
                any[group] = land[group] == sea[group] ? land[group] : null;
            }
            compiled.put(region, new Constants(any, land, sea));
        }
        return new RegionBounds(compiled, picks);
    }

    Constants of(IrisRegion region) {
        return regions.get(region);
    }

    GeneratorBounds pick(IrisBiome picked, int group) {
        GeneratorBounds[] constants = picks.get(picked);
        return constants == null ? null : constants[group];
    }

    private static GeneratorBounds[] typeConstants(List<IrisBiome> picked, int groups, Reach reach, GroupBounds bounds,
                                               Map<IrisBiome, GeneratorBounds[]> picks) {
        if (picked.isEmpty()) {
            return new GeneratorBounds[groups];
        }
        Set<IrisBiome> reached = Collections.newSetFromMap(new IdentityHashMap<>());
        for (IrisBiome biome : picked) {
            Collection<IrisBiome> descendants = reach.reachable(List.of(biome));
            reached.addAll(descendants);
            if (!picks.containsKey(biome)) {
                picks.put(biome, constants(descendants, groups, bounds));
            }
        }
        return constants(reached, groups, bounds);
    }

    private static GeneratorBounds[] constants(Collection<IrisBiome> biomes, int groups, GroupBounds bounds) {
        GeneratorBounds[] constants = new GeneratorBounds[groups];
        for (int group = 0; group < groups; group++) {
            constants[group] = constant(biomes, group, bounds);
        }
        return constants;
    }

    private static GeneratorBounds constant(Collection<IrisBiome> biomes, int group, GroupBounds bounds) {
        GeneratorBounds first = null;
        for (IrisBiome biome : biomes) {
            GeneratorBounds next = bounds.of(group, biome);
            if (first == null) {
                first = next;
            } else if (first != next) {
                return null;
            }
        }
        return first;
    }

    record Constants(GeneratorBounds[] any, GeneratorBounds[] land, GeneratorBounds[] sea) {
        GeneratorBounds any(int group) {
            return any[group];
        }

        GeneratorBounds typed(InferredType type, int group) {
            return switch (type) {
                case LAND -> land[group];
                case SEA -> sea[group];
                case SHORE, CAVE -> null;
            };
        }
    }

    record Pick(IrisRegion region, InferredType type, IrisBiome biome) {
    }

    interface Reach {
        List<IrisBiome> biomes(IrisRegion region, InferredType type);

        Collection<IrisBiome> reachable(Collection<IrisBiome> biomes);
    }

    /** Biomes that agree on a group must get the same instance for it. */
    @FunctionalInterface
    interface GroupBounds {
        GeneratorBounds of(int group, IrisBiome biome);
    }
}
