package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeGeneratorLink;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisInterpolator;
import art.arcane.volmlib.util.interpolation.NoiseBounds;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The generators that shape the ground of a dimension and the height range every biome gives each of them.
 * Generators with the same interpolator form a group: they share the biome lookups around a place and nothing else.
 */
final class TerrainGenerators {
    private static final Comparator<IrisGenerator> ORDER = Comparator
            .comparing((IrisGenerator generator) -> generator.getInterpolator().getFunction().name())
            .thenComparingDouble(generator -> generator.getInterpolator().getHorizontalScale())
            .thenComparing(IrisGenerator::getLoadKey);

    private final IrisGenerator[] generators;
    private final IrisInterpolator[] interpolators;
    private final int[] starts;
    private final List<List<GeneratorBounds>> distinct = new ArrayList<>();
    // Copy on write, keyed by identity: biomes compare by value and change while they load.
    private volatile Map<IrisBiome, GeneratorBounds[]> links;

    private TerrainGenerators(IrisGenerator[] generators, IrisInterpolator[] interpolators, int[] starts,
                              Collection<IrisBiome> biomes) {
        this.generators = generators;
        this.interpolators = interpolators;
        this.starts = starts;
        for (int group = 0; group < interpolators.length; group++) {
            distinct.add(new ArrayList<>());
        }
        Map<IrisBiome, GeneratorBounds[]> known = new IdentityHashMap<>(Math.max(16, biomes.size()));
        for (IrisBiome biome : biomes) {
            known.put(biome, read(biome));
        }
        links = known;
    }

    /** Generators no biome gives a height range are left out. */
    static TerrainGenerators compile(Collection<IrisBiome> biomes, DataProvider provider) {
        Map<String, IrisGenerator> linked = new TreeMap<>();
        for (IrisBiome biome : biomes) {
            for (IrisBiomeGeneratorLink link : biome.getGenerators()) {
                IrisGenerator generator = link.getCachedGenerator(provider);
                String key = generator.getLoadKey();
                if (biome.getGenLinkMin(key) != 0D || biome.getGenLinkMax(key) != 0D) {
                    linked.putIfAbsent(key, generator);
                }
            }
        }
        IrisGenerator[] generators = linked.values().toArray(new IrisGenerator[0]);
        Arrays.sort(generators, ORDER);
        List<IrisInterpolator> interpolators = new ArrayList<>();
        int[] starts = new int[generators.length + 1];
        for (int index = 0; index < generators.length; index++) {
            IrisInterpolator interpolator = generators[index].getInterpolator();
            if (interpolators.isEmpty() || !interpolators.getLast().equals(interpolator)) {
                starts[interpolators.size()] = index;
                interpolators.add(interpolator);
            }
        }
        starts[interpolators.size()] = generators.length;
        return new TerrainGenerators(generators, interpolators.toArray(new IrisInterpolator[0]),
                Arrays.copyOf(starts, interpolators.size() + 1), biomes);
    }

    int size() {
        return generators.length;
    }

    IrisGenerator[] generators() {
        return generators;
    }

    int groups() {
        return interpolators.length;
    }

    IrisInterpolator interpolator(int group) {
        return interpolators[group];
    }

    int start(int group) {
        return starts[group];
    }

    int end(int group) {
        return starts[group + 1];
    }

    /** What a biome gives the generators of a group. Equal ranges are one instance for every biome of the dimension. */
    GeneratorBounds links(int group, IrisBiome biome) {
        GeneratorBounds[] known = links.get(biome);
        return (known == null ? learn(biome) : known)[group];
    }

    private synchronized GeneratorBounds[] learn(IrisBiome biome) {
        GeneratorBounds[] known = links.get(biome);
        if (known != null) {
            return known;
        }
        Map<IrisBiome, GeneratorBounds[]> extended = new IdentityHashMap<>(links);
        GeneratorBounds[] ranges = read(biome);
        extended.put(biome, ranges);
        links = extended;
        return ranges;
    }

    private GeneratorBounds[] read(IrisBiome biome) {
        GeneratorBounds[] ranges = new GeneratorBounds[groups()];
        for (int group = 0; group < ranges.length; group++) {
            ranges[group] = shared(distinct.get(group), read(biome, group));
        }
        return ranges;
    }

    private static GeneratorBounds shared(List<GeneratorBounds> distinct, GeneratorBounds candidate) {
        for (GeneratorBounds known : distinct) {
            if (known.sameAs(candidate)) {
                return known;
            }
        }
        distinct.add(candidate);
        return candidate;
    }

    private GeneratorBounds read(IrisBiome biome, int group) {
        int[] linked = new int[end(group) - start(group)];
        NoiseBounds[] bounds = new NoiseBounds[linked.length];
        int size = 0;
        for (int generator = start(group); generator < end(group); generator++) {
            String key = generators[generator].getLoadKey();
            double low = biome.getGenLinkMin(key);
            double high = biome.getGenLinkMax(key);
            if (low != 0D || high != 0D) {
                linked[size] = generator;
                bounds[size++] = new NoiseBounds(low, high);
            }
        }
        return size == 0 ? GeneratorBounds.NONE : new GeneratorBounds(Arrays.copyOf(linked, size), Arrays.copyOf(bounds, size));
    }
}
