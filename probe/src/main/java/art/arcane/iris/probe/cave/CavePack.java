package art.arcane.iris.probe.cave;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.subterrain.IrisSubterrainFeature;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingEntry;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** What a loaded pack says about its caves. */
public final class CavePack {
    private static final String SHAPES = "shapes/";

    private final IrisDimension dimension;
    private final IrisData data;
    private final List<IrisRegion> regions;

    public CavePack(Engine engine) {
        dimension = engine.getDimension();
        data = engine.getData();
        regions = List.copyOf(dimension.getAllRegions(engine));
    }

    public CaveReferences references() {
        Map<String, List<String>> roots = new TreeMap<>();
        for (IrisRegion region : regions) {
            roots.put("region " + region.getLoadKey(), region.getCaveBiomeKeys());
        }
        Map<String, List<String>> direct = new TreeMap<>();
        Map<String, IrisDimensionCarvingEntry> entries = dimension.getCarvingEntryIndex();
        for (IrisDimensionCarvingEntry entry : dimension.getCarving()) {
            if (!entry.isEnabled()) {
                continue;
            }
            roots.put("carving entry " + entry.getId(), List.of(entry.getBiome()));
            for (String child : entry.getChildren()) {
                IrisDimensionCarvingEntry selected = entries.get(child.trim());
                if (selected != null && selected.isEnabled()) {
                    roots.put("carving entry " + selected.getId(), List.of(selected.getBiome()));
                }
            }
        }
        for (String key : shapes()) {
            IrisCave cave = data.getCaveLoader().load(key);
            if (cave != null && !cave.biome().isEmpty()) {
                direct.put("shape " + key, List.of(cave.biome()));
            }
        }
        if (dimension.allowsSubterrainFeatures()) {
            for (IrisSubterrainFeature feature : dimension.getSubterrainFeatures()) {
                if (feature.isEnabled()) {
                    direct.put("room " + feature.getId(), List.of(feature.getBiome()));
                    direct.put("room " + feature.getId() + " child", List.of(feature.getChildBiome()));
                }
            }
        }
        return CaveReferences.collect(roots, direct, this::children);
    }

    /** Every file under {@code caves/shapes}. */
    public List<String> shapes() {
        List<String> shapes = new ArrayList<>();
        for (String key : data.getCaveLoader().getPossibleKeys()) {
            if (key.startsWith(SHAPES)) {
                shapes.add(key);
            }
        }
        shapes.sort(String::compareTo);
        return shapes;
    }

    public IrisCave shape(String key) {
        return data.getCaveLoader().load(key);
    }

    /** The cave files listed by the dimension, each region and each biome, keyed by host. */
    public Map<String, Collection<String>> hosts() {
        Map<String, Collection<String>> hosts = new TreeMap<>();
        hosts.put(dimensionHost(), dimension.getCaves());
        for (IrisRegion region : regions) {
            hosts.put("region " + region.getLoadKey(), region.getCaves());
        }
        for (String key : data.getBiomeLoader().getPossibleKeys()) {
            IrisBiome biome = data.getBiomeLoader().load(key);
            if (biome != null && biome.getCaves() != null && !biome.getCaves().isEmpty()) {
                hosts.put("biome " + key, biome.getCaves());
            }
        }
        return hosts;
    }

    public String dimensionHost() {
        return "dimension " + dimension.getLoadKey();
    }

    private Collection<String> children(String key) {
        IrisBiome biome = data.getBiomeLoader().load(key);
        return biome == null ? List.of() : biome.getChildKeys();
    }
}
