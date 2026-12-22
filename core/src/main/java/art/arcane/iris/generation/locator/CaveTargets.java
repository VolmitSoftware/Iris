package art.arcane.iris.generation.locator;

import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.subterrain.IrisSubterrainFamily;
import art.arcane.iris.generation.subterrain.IrisSubterrainFeature;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** The player-facing cave names for one active pack. Only explicit design searches bypass biome identity. */
public final class CaveTargets {
    private final Set<String> biomes = new HashSet<>();
    private final Map<String, IrisCave> designs;
    private final Map<String, String> features = new HashMap<>();
    private final Set<String> roomBiomes = new HashSet<>();
    private final Set<IrisSubterrainFamily> families = new HashSet<>();

    public static CaveTargets from(Engine engine) {
        var designs = CaveCatalog.designs(engine);
        var names = CaveCatalog.biomes(engine, true, designs).stream().map(b -> b.getLoadKey()).toList();
        var dimension = engine.getDimension();
        return new CaveTargets(names, designs, dimension.allowsSubterrainFeatures()
                ? dimension.getSubterrainFeatures() : Set.of());
    }

    CaveTargets(Collection<String> biomes, Map<String, IrisCave> designs, Collection<IrisSubterrainFeature> rooms) {
        this.biomes.addAll(biomes);
        this.designs = designs;
        for (var room : rooms) {
            if (!room.isEnabled()) continue;
            features.put(room.getId(), room.getBiome());
            families.add(room.getFamily());
            roomBiomes.add(room.getBiome());
        }
    }

    public Set<String> suggestions() {
        var names = new TreeSet<>(features.keySet());
        families.forEach(family -> names.add(family.name().toLowerCase(Locale.ROOT)));
        for (String key : biomes) names.add(shortKey(biomes, key));
        for (String key : designs.keySet()) {
            String name = shortKey(designs.keySet(), key);
            names.add(names.contains(name) ? key : name);
        }
        return names;
    }

    private static String shortKey(Set<String> keys, String key) {
        String leaf = key.substring(key.lastIndexOf('/') + 1);
        return key.equals(CaveCatalog.resolve(keys, leaf)) ? leaf : key;
    }

    public record Selection(String biome, IrisCave design, Set<SubterrainLocator.Query> rooms) {}

    public Selection resolve(String input, String type) {
        String name = input.trim();
        boolean auto = type.equalsIgnoreCase("auto");
        boolean biome = type.equalsIgnoreCase("biome");
        boolean design = type.equalsIgnoreCase("design");
        boolean feature = type.equalsIgnoreCase("feature");
        if (!auto && !biome && !design && !feature) {
            throw new IllegalArgumentException("Choose type=biome, type=feature or type=design, or omit type.");
        }
        String key = auto || biome ? CaveCatalog.resolve(biomes, name) : null;
        var queries = new LinkedHashSet<SubterrainLocator.Query>();
        if (auto || feature) {
            String id = CaveCatalog.resolve(features.keySet(), name);
            if (id != null) {
                // A room matching its own biome is already covered by the biome query below.
                if (key == null || !key.equals(features.get(id))) {
                    queries.add(new SubterrainLocator.Query(id, null, ""));
                }
            } else {
                for (var family : families) {
                    if (family.name().equalsIgnoreCase(name.replace('-', '_'))) {
                        queries.add(new SubterrainLocator.Query("", family, ""));
                    }
                }
            }
        }
        if (auto && key != null && roomBiomes.contains(key)) {
            queries.add(new SubterrainLocator.Query("", null, key));
        }
        IrisCave shape = null;
        if (design || auto && key == null && queries.isEmpty()) {
            String path = CaveCatalog.resolve(designs.keySet(), name);
            if (path != null) shape = designs.get(path);
        }
        if (key == null && queries.isEmpty() && shape == null) {
            throw new IllegalArgumentException("Unknown or ambiguous cave. Choose a name or full path from /iris goto cave.");
        }
        return new Selection(key, shape, queries);
    }
}
