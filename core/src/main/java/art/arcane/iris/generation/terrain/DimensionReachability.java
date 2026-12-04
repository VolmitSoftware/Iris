package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.image.IrisImageMap;
import art.arcane.iris.generation.image.IrisImageMapApplication;
import art.arcane.iris.generation.image.IrisImageMapBinding;
import art.arcane.iris.generation.subterrain.IrisSubterrainFeature;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.validation.CompatPools;
import art.arcane.iris.world.entity.IrisSpawnGroup;
import art.arcane.iris.world.entity.IrisSpawner;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The regions and biomes a dimension can place, found by walking its declarations. Lookups the walk depends on go
 * back through the dimension so a stubbed dimension answers them.
 */
final class DimensionReachability {
    private static final String IRIS_NAMESPACE = "iris:";

    private DimensionReachability() {
    }

    static KList<IrisRegion> allRegions(IrisDimension dimension, DataProvider provider) {
        KMap<String, IrisRegion> regions = new KMap<>();
        IrisData data = provider == null ? null : provider.getData();
        if (data == null || data.getRegionLoader() == null) {
            return regions.v();
        }
        addDeclaredRegions(dimension, data, regions);
        addImageMapRegions(dimension, data, regions);
        addFocusRegion(dimension, data, regions);
        return regions.v();
    }

    private static void addDeclaredRegions(IrisDimension dimension, IrisData data, KMap<String, IrisRegion> regions) {
        for (int index = 0; index < dimension.getRegions().size(); index++) {
            String key = dimension.getRegions().get(index);
            IrisRegion region = data.getRegionLoader().load(key);
            if (region == null) {
                continue;
            }
            if (region.isCompatExcluded()) {
                CompatPools.drop(data, region, "dimension", dimension.getLoadKey(),
                        "regions[" + index + "] " + key, null);
                continue;
            }
            regions.put(key, region);
        }
    }

    private static void addImageMapRegions(IrisDimension dimension, IrisData data, KMap<String, IrisRegion> regions) {
        for (IrisImageMapBinding binding : dimension.getImageMaps()) {
            if (binding == null || binding.getApplication() != IrisImageMapApplication.REGION) {
                continue;
            }
            IrisImageMap map = data.getImageMapLoader().load(binding.getMap());
            if (map == null || map.getColors() == null) {
                continue;
            }
            for (String target : imageMapTargets(map)) {
                String key = localImageMapTarget(target);
                IrisRegion region = data.getRegionLoader().load(key);
                if (region != null && !region.isCompatExcluded()) {
                    regions.put(key, region);
                }
            }
        }
    }

    private static void addFocusRegion(IrisDimension dimension, IrisData data, KMap<String, IrisRegion> regions) {
        if (!dimension.hasFocusRegion()) {
            return;
        }
        IrisRegion focus = data.getRegionLoader().load(dimension.getFocusRegion());
        if (focus != null && !focus.isCompatExcluded()) {
            regions.put(dimension.getFocusRegion(), focus);
        }
    }

    static KList<IrisBiome> allBiomes(DataProvider provider) {
        if (provider == null) {
            return new KList<>();
        }
        IrisData data = provider.getData();
        if (data == null || data.getBiomeLoader() == null) {
            return new KList<>();
        }
        return data.getBiomeLoader().loadAll(data.getBiomeLoader().getPossibleKeys());
    }

    static KList<IrisBiome> reachableBiomes(IrisDimension dimension, DataProvider provider) {
        KMap<String, IrisBiome> biomes = new KMap<>();
        IrisData data = provider == null ? null : provider.getData();
        if (data == null || data.getRegionLoader() == null || data.getBiomeLoader() == null) {
            return biomes.v();
        }
        Deque<String> pending = rootBiomeKeys(dimension, provider);
        walkBiomeTree(data, pending, dimension.getCarvingEntryIndex(), biomes);
        return biomes.v();
    }

    private static Deque<String> rootBiomeKeys(IrisDimension dimension, DataProvider provider) {
        Deque<String> pending = new ArrayDeque<>();
        addBiomeKey(pending, dimension.getFocus());
        KList<IrisRegion> regions = dimension.getAllRegions(provider);
        for (IrisRegion region : regions) {
            if (region != null) {
                addBiomeKeys(pending, region.getNaturalBiomeIds());
            }
        }
        addBiomeKeys(pending, ShoreBiomeLineages.placed(dimension, regions, provider));
        addBiomeKeys(pending, dimension.getImageMapBiomeKeys(provider));

        KList<IrisDimensionCarvingEntry> carvingEntries = dimension.getCarving();
        if (carvingEntries != null) {
            for (IrisDimensionCarvingEntry entry : carvingEntries) {
                if (entry != null && entry.isEnabled()) {
                    addBiomeKey(pending, entry.getBiome());
                }
            }
        }

        if (dimension.getSubterrainFeatures() != null) {
            for (IrisSubterrainFeature feature : dimension.getSubterrainFeatures()) {
                if (feature != null && feature.isEnabled()) {
                    addBiomeKey(pending, feature.getBiome());
                }
            }
        }
        return pending;
    }

    private static void walkBiomeTree(IrisData data, Deque<String> pending,
                                      Map<String, IrisDimensionCarvingEntry> carvingEntryIndex, KMap<String, IrisBiome> biomes) {
        Set<String> visited = new HashSet<>();
        while (!pending.isEmpty()) {
            String biomeKey = pending.removeFirst();
            if (!visited.add(biomeKey)) {
                continue;
            }

            IrisBiome biome = data.getBiomeLoader().load(biomeKey);
            if (biome == null || biome.isCompatExcluded()) {
                continue;
            }

            String loadKey = biome.getLoadKey();
            if (loadKey == null || loadKey.isBlank() || biomes.containsKey(loadKey)) {
                continue;
            }

            visited.add(loadKey);
            biomes.put(loadKey, biome);
            addBiomeKeys(pending, biome.getChildren());
            addBiomeKey(pending, biome.getCarvingBiome());
            addFloatingChildKeys(pending, biome.getFloatingChildBiomes(), carvingEntryIndex);
        }
    }

    private static void addFloatingChildKeys(Deque<String> pending, KList<IrisFloatingChildBiomes> floatingChildren,
                                             Map<String, IrisDimensionCarvingEntry> carvingEntryIndex) {
        if (floatingChildren == null) {
            return;
        }
        for (IrisFloatingChildBiomes floatingChild : floatingChildren) {
            if (floatingChild != null) {
                addBiomeKey(pending, floatingChild.getBiome());
                String carvingReference = floatingChild.getCarving();
                IrisDimensionCarvingEntry carvingEntry = carvingEntryIndex.get(carvingReference);
                addBiomeKey(pending, carvingEntry == null ? carvingReference : carvingEntry.getBiome());
            }
        }
    }

    static KList<IrisBiome> reachableCaveBiomes(IrisDimension dimension, DataProvider provider) {
        IrisData data = provider == null ? null : provider.getData();
        if (data == null || data.getBiomeLoader() == null) {
            return new KList<>();
        }
        Map<String, IrisBiome> biomes = new LinkedHashMap<>();
        for (IrisRegion region : dimension.getAllRegions(provider)) {
            for (IrisBiome biome : region.getRealCaveBiomes(provider)) {
                biomes.putIfAbsent(biome.getLoadKey(), biome);
            }
        }
        KList<IrisDimensionCarvingEntry> carvingEntries = dimension.getCarving();
        if (carvingEntries != null) {
            for (IrisDimensionCarvingEntry entry : carvingEntries) {
                IrisBiome biome = entry == null || !entry.isEnabled() ? null : entry.getRealBiome(data);
                if (biome != null) {
                    biomes.putIfAbsent(biome.getLoadKey(), biome);
                }
            }
        }
        return new KList<>(biomes.values());
    }

    static Set<String> imageMapBiomeKeys(IrisDimension dimension, DataProvider provider) {
        Set<String> keys = new LinkedHashSet<>();
        IrisData data = provider == null ? null : provider.getData();
        if (data == null) {
            return keys;
        }
        for (IrisImageMapBinding binding : dimension.getImageMaps()) {
            if (binding == null || binding.getApplication() != IrisImageMapApplication.BIOME) {
                continue;
            }
            IrisImageMap map = data.getImageMapLoader().load(binding.getMap());
            if (map == null) {
                continue;
            }
            for (String target : imageMapTargets(map)) {
                keys.add(localImageMapTarget(target));
            }
        }
        return keys;
    }

    /** Whether the dimension, a region it places or a biome it reaches names a cave spawner. */
    static boolean hasUndergroundSpawners(IrisDimension dimension, DataProvider provider) {
        IrisData data = provider.getData();
        if (hasCaveSpawners(data, dimension.getEntitySpawners())) {
            return true;
        }
        for (IrisRegion region : dimension.getAllRegions(provider)) {
            if (region != null && hasCaveSpawners(data, region.getEntitySpawners())) {
                return true;
            }
        }
        for (IrisBiome biome : dimension.getReachableBiomes(provider)) {
            if (biome != null && hasCaveSpawners(data, biome.getEntitySpawners())) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasCaveSpawners(IrisData data, KList<String> keys) {
        if (keys == null || keys.isEmpty() || data.getSpawnerLoader() == null) {
            return false;
        }
        KList<IrisSpawner> spawners = data.getSpawnerLoader().loadAll(keys);
        for (IrisSpawner spawner : spawners) {
            if (spawner != null && !spawner.isCompatExcluded() && spawner.getGroup() == IrisSpawnGroup.CAVE) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> imageMapTargets(IrisImageMap map) {
        Set<String> targets = new LinkedHashSet<>();
        if (map.getColors() != null) {
            for (String target : map.getColors().values()) {
                if (target != null && !target.isBlank()) {
                    targets.add(target);
                }
            }
        }
        if (map.getFallbackTarget() != null && !map.getFallbackTarget().isBlank()) {
            targets.add(map.getFallbackTarget());
        }
        return targets;
    }

    private static String localImageMapTarget(String target) {
        return target.startsWith(IRIS_NAMESPACE) ? target.substring(IRIS_NAMESPACE.length()) : target;
    }

    private static void addBiomeKeys(Deque<String> pending, Iterable<String> biomeKeys) {
        if (biomeKeys == null) {
            return;
        }
        for (String biomeKey : biomeKeys) {
            addBiomeKey(pending, biomeKey);
        }
    }

    private static void addBiomeKey(Deque<String> pending, String biomeKey) {
        if (biomeKey != null && !biomeKey.isBlank()) {
            pending.addLast(biomeKey);
        }
    }
}
