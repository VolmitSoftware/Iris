package art.arcane.iris.generation.locator;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.CaveHost;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.land.LandBiomes;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.ShoreBiomeLineages;
import art.arcane.iris.world.history.GenerationFindCatalog;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public final class CaveCatalog {
    private CaveCatalog() {}

    public static Map<String, IrisCave> designs(Engine engine) {
        Map<String, IrisCave> caves = new TreeMap<>();
        var dimension = engine.getDimension();
        if (!dimension.isUseMantle() || !dimension.isCarvingEnabled() || dimension.getDisabledComponents().contains(ReservedFlag.CARVED)) return caves;
        add(caves, engine, dimension);
        for (var region : dimension.getAllRegions(engine)) add(caves, engine, region);
        // A room can borrow a biome's palette without running that biome's carvers.
        var all = engine.getAllBiomes();
        var hosts = roots(engine, all, true);
        hosts.addAll(roots(engine, all, false));
        for (var biome : all) {
            if (hosts.contains(biome.getLoadKey())) add(caves, engine, biome);
        }
        return caves;
    }

    private static void add(Map<String, IrisCave> caves, Engine engine, CaveHost host) {
        var bindings = host.getCaveBindings();
        if (host.getCaveMode() != CaveHost.Mode.DISABLE) {
            for (var shape : bindings.shapes()) caves.putIfAbsent(shape.getLoadKey(), shape);
        }
        if (bindings.noise() != null && bindings.noise().isEnabled()) {
            for (String key : host.getCaves()) {
                var cave = engine.getData().getCaveLoader().load(key);
                if (cave != null && cave.noise() == bindings.noise()) caves.putIfAbsent(key, cave);
            }
        }
    }

    public static KList<IrisBiome> biomes(Engine engine, boolean underground) {
        return biomes(engine, underground, underground && engine.getDimension() != null ? designs(engine) : Map.of());
    }

    static KList<IrisBiome> biomes(Engine engine, boolean underground, Map<String, IrisCave> designs) {
        var all = GenerationFindCatalog.biomes(engine);
        var dimension = engine.getDimension();
        if (dimension == null) return all;
        var roots = roots(engine, all, underground);
        if (underground) {
            if (dimension.allowsSubterrainFeatures()) {
                for (var feature : dimension.getSubterrainFeatures()) if (feature.isEnabled()) roots.add(feature.getBiome());
            }
            for (var cave : designs.values()) roots.addAll(cave.biomes());
        }
        all.removeIf(b -> !roots.contains(b.getLoadKey()) && !(!underground && LandBiomes.isLand(b)) && !(underground
                ? GenerationFindCatalog.hasRetainedCaveBiome(engine, b.getLoadKey())
                : GenerationFindCatalog.hasRetainedSurfaceBiome(engine, b.getLoadKey())));
        return all;
    }

    private static Set<String> roots(Engine engine, KList<IrisBiome> all, boolean underground) {
        var dimension = engine.getDimension();
        Map<String, IrisBiome> byKey = new LinkedHashMap<>();
        for (var biome : all) byKey.put(biome.getLoadKey(), biome);
        Set<String> roots = new HashSet<>();
        var regions = dimension.getAllRegions(engine);
        for (var region : regions) {
            if (underground) {
                roots.addAll(region.getCaveBiomeKeys());
            } else {
                roots.addAll(region.getLandBiomeKeys());
                roots.addAll(region.getSeaBiomeKeys());
                roots.addAll(region.getShoreBiomeKeys());
            }
        }
        if (underground) {
            for (var entry : dimension.getCarving()) if (entry.isEnabled()) roots.add(entry.getBiome());
            for (var biome : all) roots.add(biome.getCarvingBiome());
        } else {
            roots.add(dimension.getFocus());
            roots.addAll(dimension.getImageMapBiomeKeys(engine));
            roots.addAll(ShoreBiomeLineages.placed(dimension, regions, engine));
        }
        roots.remove(null);
        roots.remove("");
        var pending = new ArrayDeque<>(roots);
        while (!pending.isEmpty()) {
            var biome = byKey.get(pending.removeFirst());
            if (biome == null) continue;
            for (var child : biome.getChildKeys()) if (roots.add(child)) pending.add(child);
            if (biome.getFloatingChildBiomes() == null) continue;
            for (var child : biome.getFloatingChildBiomes()) {
                if (child != null && child.getBiome() != null && roots.add(child.getBiome())) pending.add(child.getBiome());
            }
        }
        return roots;
    }

    /** Exact keys take precedence. Short names are valid only if they identify one resource. */
    public static String resolve(Iterable<String> keys, String value) {
        String match = null;
        boolean ambiguous = false;
        for (String key : keys) {
            if (key.equalsIgnoreCase(value)) return key;
            if (key.substring(key.lastIndexOf('/') + 1).equalsIgnoreCase(value)) {
                if (match != null) ambiguous = true;
                match = key;
            }
        }
        return ambiguous ? null : match;
    }
}
