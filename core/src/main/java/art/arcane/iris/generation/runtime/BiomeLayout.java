package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.generation.stream.RarityStream;
import art.arcane.iris.generation.stream.WeightedStream;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.TerrainFiles;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** Which biome a dimension's regions put at a place, down to the child biomes. It remembers no places. */
final class BiomeLayout implements RegionBounds.Reach {
    private final TerrainFiles files;
    private final NoiseRuntime runtime;
    private final RNG seeds;
    private final BiomePickFields pickNoise;
    private final IrisBiome noCave = new IrisBiome().setInferredType(InferredType.CAVE);
    private final RegionBiomes regions;
    // Copy-on-write: reads happen per column on every burst thread; the synchronizedMap
    // monitor was taken on every HIT. Writes are once per biome and bounded, so a fresh map
    // per insert is cheap. Identity keying is load-bearing (IrisBiome is mutable/value-hashed).
    private volatile IdentityHashMap<IrisBiome, ChildChoice> children = new IdentityHashMap<>();
    private final Object childrenLock = new Object();

    BiomeLayout(Source source, Collection<IrisRegion> regions, List<InferredType> types) {
        files = source.files();
        runtime = source.runtime();
        seeds = source.seeds();
        pickNoise = source.pickNoise();
        this.regions = RegionBiomes.compile(regions, types, this::pick);
    }

    RegionBiomes regions() {
        return regions;
    }

    /** The noise that picks one of the region's biomes of this type, before rarity splits it. */
    ProceduralStream<Double> pickNoise(IrisRegion region, InferredType type) {
        return pickNoise.get(region, type);
    }

    @Override
    public List<IrisBiome> biomes(IrisRegion region, InferredType type) {
        return files.biomes(region, type);
    }

    /** These biomes and all their descendants. */
    @Override
    public Set<IrisBiome> reachable(Collection<IrisBiome> biomes) {
        Set<IrisBiome> reached = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<IrisBiome> pending = new ArrayDeque<>(biomes);
        while (!pending.isEmpty()) {
            IrisBiome biome = pending.poll();
            if (reached.add(biome)) {
                pending.addAll(files.children(biome));
            }
        }
        return reached;
    }

    /** The biome at the end of the chain of children that starts at this one. */
    IrisBiome implode(IrisBiome biome, double x, double z) {
        IrisBiome current = biome;
        for (int hop = 0; hop < IrisBiome.CHILD_HOPS && !current.getChildren().isEmpty(); hop++) {
            ChildChoice choice = choice(current);
            IrisBiome picked = choice.at(x, z);
            if (picked == current && choice.fixed()) {
                return current;
            }
            current = picked;
        }
        return current;
    }

    IrisBiome child(IrisBiome parent, double x, double z) {
        return choice(parent).at(x, z);
    }

    private ProceduralStream<IrisBiome> pick(IrisRegion region, InferredType type) {
        ProceduralStream<Double> noise = pickNoise(region, type);
        if (region.hasWeightedBiomes(type)) {
            KList<Weighted<IrisBiome>> weighted = files.weightedBiomes(region, type);
            return listed(region, type, weighted, new WeightedStream<>(noise, weighted));
        }
        KList<IrisBiome> biomes = files.biomes(region, type);
        return listed(region, type, biomes, new RarityStream<>(noise, biomes));
    }

    private ProceduralStream<IrisBiome> listed(IrisRegion region, InferredType type, List<?> biomes, ProceduralStream<IrisBiome> picked) {
        return switch (type) {
            case CAVE -> picked.onNull(noCave);
            case LAND -> {
                requireLandBiomes(region, biomes);
                yield picked;
            }
            case SEA, SHORE -> biomes.isEmpty() ? RegionBiomes.NONE : picked;
        };
    }

    /**
     * Every region needs a land biome: the surface falls back to land wherever it leaves sea or shore, and a region
     * without sea biomes picks its continental sea from land too.
     */
    static void requireLandBiomes(IrisRegion region, List<?> landBiomes) {
        if (!landBiomes.isEmpty()) {
            return;
        }
        String regionKey = region.getLoadKey() == null || region.getLoadKey().isBlank() ? "<unkeyed>" : region.getLoadKey();
        throw new IllegalStateException(region.getLandBiomes().isEmpty()
                ? "Region '" + regionKey + "' has no landBiomes; every region needs at least one land biome."
                : "Region '" + regionKey + "' has no landBiomes this Minecraft version can generate; every listed land biome is excluded.");
    }

    /** Whether the biomes of this dimension follow from the coordinates alone, with no expression among their noises. */
    static boolean hasFixedNoise(IrisDimension dimension, Iterable<IrisBiome> biomes) {
        if (!hasFixedNoise(dimension.getRegionStyle()) || !hasFixedNoise(dimension.getContinentalStyle())
                || !hasFixedNoise(dimension.getLandBiomeStyle()) || !hasFixedNoise(dimension.getSeaBiomeStyle())) {
            return false;
        }
        for (IrisBiome biome : biomes) {
            if (!biome.getChildren().isEmpty() && !hasFixedNoise(biome.getChildStyle())) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasFixedNoise(IrisGeneratorStyle style) {
        for (IrisGeneratorStyle current = style; current != null; current = current.getFracture()) {
            if (current.getExpression() != null) {
                return false;
            }
        }
        return true;
    }

    private ChildChoice choice(IrisBiome biome) {
        ChildChoice known = children.get(biome);
        return known == null ? learn(biome) : known;
    }

    private ChildChoice learn(IrisBiome biome) {
        synchronized (childrenLock) {
            ChildChoice known = children.get(biome);
            if (known != null) {
                return known;
            }
            ChildChoice created = new ChildChoice(ChildSelectionPlan.of(biome, files),
                    biome.createChildrenGenerator(seeds, runtime), hasFixedNoise(biome.getChildStyle()));
            IdentityHashMap<IrisBiome, ChildChoice> next = new IdentityHashMap<>(children);
            next.put(biome, created);
            children = next;
            return created;
        }
    }

    record Source(TerrainFiles files, NoiseRuntime runtime, RNG seeds, BiomePickFields pickNoise) {
    }

    /** @param fixed whether the same place always picks the same child, so that a biome picking itself ends the chain */
    private record ChildChoice(ChildSelectionPlan plan, CNG noise, boolean fixed) {
        private IrisBiome at(double x, double z) {
            return plan.select(noise, x, z);
        }
    }
}
