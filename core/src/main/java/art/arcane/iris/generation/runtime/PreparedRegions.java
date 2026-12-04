package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeGeneratorLink;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.image.IrisImageMapRuntime;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisInterpolator;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.studio.generation.BiomeBuffetLayout;
import art.arcane.volmlib.util.collection.KList;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The regions a complex generates and the noise generators their biomes bring, gathered before any stream compiles:
 * the Studio buffet's cells, a focused region, or the dimension's regions with the image maps' regions and biomes.
 */
final class PreparedRegions {
    private final BiomeFocus focus;
    private final BiomePicking picking;
    private final IrisImageMapRuntime imageMaps;
    private final DataProvider provider;
    private final KList<IrisRegion> regions = new KList<>();
    private final Map<IrisInterpolator, Set<IrisGenerator>> generators = new HashMap<>();
    private final Set<IrisBiome> generatorBiomes = Collections.newSetFromMap(new IdentityHashMap<>());

    private PreparedRegions(BiomeFocus focus, BiomePicking picking, IrisImageMapRuntime imageMaps) {
        this.focus = focus;
        this.picking = picking;
        this.imageMaps = imageMaps;
        this.provider = picking::data;
    }

    static PreparedRegions prepare(IrisDimension dimension, BiomeFocus focus, BiomePicking picking, IrisImageMapRuntime imageMaps) {
        PreparedRegions prepared = new PreparedRegions(focus, picking, imageMaps);
        if (focus.buffetActive()) {
            prepared.prepareBuffetCells();
        } else if (focus.region() != null) {
            prepared.prepareWithNaturalBiomes(focus.region());
        } else {
            prepared.prepareDimension(dimension);
        }
        return prepared;
    }

    KList<IrisRegion> regions() {
        return regions;
    }

    Map<IrisInterpolator, Set<IrisGenerator>> generators() {
        return generators;
    }

    Set<IrisBiome> generatorBiomes() {
        return generatorBiomes;
    }

    /** The generator groups that shape the base terrain; without a focus only groups a reachable base biome uses. */
    TerrainGenerators terrainGenerators() {
        GeneratorGroup[] groups = focus.biome() == null && !focus.buffetActive()
                ? GeneratorGroup.contributing(GeneratorGroup.freeze(generators), baseCapableBiomes())
                : GeneratorGroup.freeze(generators);
        return TerrainGenerators.freeze(groups, generatorBiomes, focus.biome());
    }

    /** Each Studio buffet cell's own generator groups, from its biome and its region's natural biomes. */
    Map<IrisBiome, GeneratorGroup[]> buffetGeneratorGroups() {
        if (!focus.buffetActive()) {
            return Map.of();
        }
        Map<IrisBiome, GeneratorGroup[]> cells = new IdentityHashMap<>();
        for (BiomeBuffetLayout.Cell cell : focus.buffet().cells()) {
            Map<IrisInterpolator, Set<IrisGenerator>> groups = new HashMap<>();
            KList<IrisBiome> biomes = new KList<>(cell.region().getNaturalBiomes(provider));
            biomes.add(cell.biome());
            for (IrisBiome biome : biomes) {
                for (IrisBiomeGeneratorLink link : biome.getGenerators()) {
                    IrisGenerator generator = link.getCachedGenerator(provider);
                    groups.computeIfAbsent(generator.getInterpolator(), ignored -> new HashSet<>()).add(generator);
                }
            }
            cells.put(cell.biome(), GeneratorGroup.freeze(groups));
        }
        return cells;
    }

    /** Every biome a base pick can land on: the regions' land and sea biomes, the image-mapped biomes and their children. */
    Collection<IrisBiome> baseCapableBiomes() {
        Set<IrisBiome> reached = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<IrisBiome> pending = new ArrayDeque<>();
        for (IrisRegion region : regions) {
            pending.addAll(picking.load(region, InferredType.LAND));
            pending.addAll(picking.load(region, InferredType.SEA));
        }
        pending.addAll(imageMaps.getMappedBiomes());
        while (!pending.isEmpty()) {
            IrisBiome biome = pending.poll();
            if (!reached.add(biome)) {
                continue;
            }
            for (IrisBiome child : biome.getRealChildren(provider)) {
                if (child != null) {
                    pending.add(child);
                }
            }
        }
        return reached;
    }

    /** Validates every generating biome's 3D terrain and answers whether any of them turns it on. */
    boolean enablesTerrain3D() {
        boolean enabled = false;
        for (IrisBiome biome : generatorBiomes) {
            if (biome.getTerrain3D() != null) {
                biome.getTerrain3D().validate();
                enabled |= biome.getTerrain3D().isEnabled();
            }
        }
        return enabled;
    }

    static boolean hasFixedNaturalBiomeNoise(IrisDimension dimension, Iterable<IrisBiome> biomes) {
        if (!BiomeChildSelector.hasFixedNoise(dimension.getRegionStyle()) || !BiomeChildSelector.hasFixedNoise(dimension.getContinentalStyle())
                || !BiomeChildSelector.hasFixedNoise(dimension.getLandBiomeStyle()) || !BiomeChildSelector.hasFixedNoise(dimension.getSeaBiomeStyle())) {
            return false;
        }
        for (IrisBiome biome : biomes) {
            if (!biome.getChildren().isEmpty() && !BiomeChildSelector.hasFixedNoise(biome.getChildStyle())) {
                return false;
            }
        }
        return true;
    }

    private void prepareBuffetCells() {
        for (BiomeBuffetLayout.Cell cell : focus.buffet().cells()) {
            prepareWithNaturalBiomes(cell.region());
            registerGenerators(cell.biome());
        }
    }

    private void prepareDimension(IrisDimension dimension) {
        for (String regionKey : dimension.getRegions()) {
            IrisRegion region = picking.data().getRegionLoader().load(regionKey);
            if (region == null || region.isCompatExcluded()) {
                continue;
            }
            prepareWithNaturalBiomes(region);
        }
        for (IrisRegion region : imageMaps.getMappedRegions()) {
            prepareWithNaturalBiomes(region);
        }
        imageMaps.getMappedBiomes().forEach(this::registerGenerators);
    }

    private void prepareWithNaturalBiomes(IrisRegion region) {
        picking.preload(region);
        regions.add(region);
        region.getNaturalBiomes(provider).forEach(this::registerGenerators);
    }

    private void registerGenerators(IrisBiome biome) {
        generatorBiomes.add(biome);
        biome.getGenerators().forEach(link -> registerGenerator(link.getCachedGenerator(provider)));
    }

    private void registerGenerator(IrisGenerator cachedGenerator) {
        generators.computeIfAbsent(cachedGenerator.getInterpolator(), ignored -> new HashSet<>()).add(cachedGenerator);
    }
}
