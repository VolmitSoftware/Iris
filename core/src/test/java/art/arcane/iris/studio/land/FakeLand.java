package art.arcane.iris.studio.land;

import art.arcane.iris.generation.datapack.pack.FixedNames;
import art.arcane.iris.generation.datapack.pack.PackFormat;
import art.arcane.iris.spi.PlatformLand;
import art.arcane.volmlib.nativelib.terrain.land.NativeLandDimension;
import art.arcane.volmlib.nativelib.terrain.land.LandFormat;
import art.arcane.volmlib.nativelib.terrain.land.LandLoss;
import art.arcane.volmlib.nativelib.terrain.land.LandPart;
import art.arcane.volmlib.nativelib.terrain.land.LandTerrain;
import art.arcane.volmlib.nativelib.terrain.land.NativeLand;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * A small game: one loaded dimension per entry of {@link #terrains}, registries and tags as maps. The world of a loaded
 * dimension is its id.
 */
public final class FakeLand implements NativeLand, PlatformLand {
    public final Map<String, LandTerrain> terrains = new LinkedHashMap<>();
    public final Map<String, Map<String, LandPart>> registries = new HashMap<>();
    public final Map<String, List<String>> tags = new HashMap<>();
    public final Map<String, LiveBiome> biomes = new HashMap<>();
    public final Map<String, Object> worlds = new HashMap<>();
    public final Map<String, String> datapackOf = new HashMap<>();
    public final List<String> irisWorlds = new ArrayList<>();
    public final List<String> captured = new ArrayList<>();
    private final Map<String, LandTerrain> unloaded = new HashMap<>();
    private final List<NativeLandDimension> stems = new ArrayList<>();
    private final Map<String, List<NativeLandDimension>> originals = new HashMap<>();
    public Object datapacks = new Object();
    public LandFormat format = new LandFormat(129, 0);
    public RuntimeException failure;

    /** The tags that Iris asks every game for hold nothing. */
    public FakeLand() {
        FixedNames.biomeTags().forEach(tag -> tags.put("worldgen/biome#" + tag, List.of()));
        Stream.of(PackFormat.of(48), PackFormat.CURRENT).flatMap(game -> FixedNames.blockTags(game).stream())
                .forEach(tag -> tags.put("block#" + tag, List.of()));
    }

    public FakeLand put(String registry, String key, String json, LandLoss... losses) {
        registries.computeIfAbsent(registry, ignored -> new TreeMap<>()).put(key, new LandPart(json, List.of(losses)));
        return this;
    }

    public FakeLand dimension(String id, String json, String... biomes) {
        terrains.put(id, new LandTerrain(json, null, null, List.of(biomes), List.of()));
        return this;
    }

    /** A dimension of the registry, whether it is loaded or not. */
    public FakeLand stem(String id, String world, String json) {
        unloaded.put(world, new LandTerrain(json, null, null, List.of(), List.of()));
        stems.add(new NativeLandDimension(id, world));
        return this;
    }

    /** What would be there without the generator that took the place of a dimension. */
    public FakeLand original(String id, String world, String json) {
        unloaded.put(world, new LandTerrain(json, null, null, List.of(), List.of()));
        originals.computeIfAbsent(id, ignored -> new ArrayList<>()).add(new NativeLandDimension(id, world));
        return this;
    }

    @Override
    public List<NativeLandDimension> dimensions() {
        return Stream.concat(terrains.keySet().stream()
                .map(id -> new NativeLandDimension(id, id, worlds.computeIfAbsent(id, ignored -> new Object()))), stems.stream()).toList();
    }

    @Override
    public List<NativeLandDimension> dimensions(String id) {
        return dimensions().stream().filter(dimension -> dimension.id().equals(id)).toList();
    }

    @Override
    public String datapack(String registry, String key) {
        return datapackOf.getOrDefault(registry + '/' + key, "");
    }

    @Override
    public List<NativeLandDimension> originals(String id) {
        return originals.getOrDefault(id, List.of());
    }

    @Override
    public Object datapacks() {
        return datapacks;
    }

    @Override
    public LandFormat format() {
        return format;
    }

    @Override
    public LandTerrain terrain(NativeLandDimension dimension) {
        if (failure != null) {
            throw failure;
        }
        synchronized (captured) {
            captured.add((String) dimension.world());
        }
        return unloaded.getOrDefault(dimension.world(), terrains.get(dimension.id()));
    }

    @Override
    public Set<String> keys(String registry) {
        return registries.getOrDefault(registry, Map.of()).keySet();
    }

    @Override
    public LandPart element(String registry, String key) {
        return registries.getOrDefault(registry, Map.of()).get(key);
    }

    @Override
    public List<String> tag(String registry, String tag) {
        return tags.get(registry + "#" + tag);
    }

    @Override
    public NativeLand game() {
        return this;
    }

    @Override
    public boolean madeByIris(NativeLandDimension dimension) {
        return irisWorlds.contains(dimension.world());
    }

    @Override
    public LiveBiome biome(String key) {
        return biomes.get(key);
    }
}
