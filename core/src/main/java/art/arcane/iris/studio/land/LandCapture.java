package art.arcane.iris.studio.land;

import art.arcane.iris.generation.datapack.pack.FixedNames;
import art.arcane.iris.generation.datapack.pack.PackFormat;
import art.arcane.iris.generation.datapack.upgrade.FormatSteps;
import art.arcane.iris.spi.PlatformLand;
import art.arcane.volmlib.nativelib.terrain.land.NativeLandDimension;
import art.arcane.volmlib.nativelib.terrain.land.LandFormat;
import art.arcane.volmlib.nativelib.terrain.land.LandLoss;
import art.arcane.volmlib.nativelib.terrain.land.LandPart;
import art.arcane.volmlib.nativelib.terrain.land.LandTerrain;
import art.arcane.volmlib.nativelib.terrain.land.NativeLand;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** The files that describe one dimension: its own and every one that they name. */
public final class LandCapture {
    private static final String DIMENSION_TYPE = "dimension_type";
    private static final String NOISE_SETTINGS = "worldgen/noise_settings";
    private static final String NOISE = "worldgen/noise";
    private static final String BIOME = "worldgen/biome";
    private static final String PLACED = "worldgen/placed_feature";
    private static final List<String> FEATURES = List.of(PLACED, "worldgen/feature", "worldgen/configured_feature");
    private static final List<String> CARVERS = List.of("worldgen/carver", "worldgen/configured_carver");
    /** What land is made of in any game version. Structures are not part of it. */
    private static final List<String> GROUND = List.of("worldgen/density_function", NOISE, "worldgen/material_rule",
            "worldgen/material_condition", "worldgen/block_state_provider", BIOME, CARVERS.get(0), CARVERS.get(1), PLACED,
            FEATURES.get(1), FEATURES.get(2), "worldgen/processor_list");
    /** Kept apart from the ground: minecraft:overworld names a clock, a dimension type and a material rule. */
    private static final List<String> TIME = List.of("timeline", "world_clock");
    private static final List<String> REGISTRIES = Stream.of(List.of(DIMENSION_TYPE, NOISE_SETTINGS), GROUND, TIME)
            .flatMap(List::stream).toList();
    /** Nothing of these shapes the ground. A server takes them from its own registries. */
    private static final List<String> GROWTH = Stream.of(FEATURES, TIME, List.of("worldgen/block_state_provider", "worldgen/processor_list"))
            .flatMap(List::stream).toList();
    private static final String DIMENSION = "dimension";
    private static final String BLOCK = "block";
    private static final List<String> TAGGED = List.of(BLOCK, "fluid");

    private final PlatformLand platform;
    private final NativeLand game;
    private final PackFormat format;
    private final SortedMap<String, JsonElement> files = new TreeMap<>();
    private final Set<LandLoss> missing = new LinkedHashSet<>();
    private final SortedSet<String> biomes = new TreeSet<>();
    private final Map<String, Set<String>> keys = new LinkedHashMap<>();
    private final Map<Entry, JsonElement> entries = new LinkedHashMap<>();
    private final Map<Entry, LandLoss> lost = new LinkedHashMap<>();
    private final Set<Entry> seen = new HashSet<>();
    private final Set<String> tags = new HashSet<>();
    private final Deque<Entry> open = new ArrayDeque<>();
    private LandPart settings;

    private record Entry(String registry, String key) {
        String part() {
            return registry + '/' + key;
        }
    }

    private LandCapture(PlatformLand platform) {
        this.platform = platform;
        this.game = platform.game();
        LandFormat version = game.format();
        this.format = new PackFormat(version.major(), version.minor());
    }

    /** Never fails for what a mod does: whatever cannot be read is named in {@link #missing()}. */
    public static LandCapture of(PlatformLand platform, NativeLandDimension dimension) {
        LandCapture capture = new LandCapture(platform);
        capture.collect(dimension);
        return capture;
    }

    /** A complete datapack: path to content. */
    public SortedMap<String, JsonElement> files() {
        return Collections.unmodifiableSortedMap(files);
    }

    /** The biomes the dimension can have. The files may hold more, because rules name biomes of other dimensions too. */
    public SortedSet<String> biomes() {
        return Collections.unmodifiableSortedSet(biomes);
    }

    public List<LandLoss> missing() {
        return List.copyOf(missing);
    }

    /** The losses that would give the ground another shape. */
    public List<LandLoss> lostGround() {
        return missing.stream().filter(loss -> !loss.part().equals(DIMENSION) && GROWTH.stream().noneMatch(registry ->
                loss.part().equals(registry) || loss.part().startsWith(registry + '/'))).toList();
    }

    /** Why this may not be the dimension that Iris took the place of. */
    public List<String> doubts() {
        return missing.stream().filter(loss -> loss.part().equals(DIMENSION)).map(LandLoss::reason).toList();
    }

    private void collect(NativeLandDimension dimension) {
        files.put(LandMeta.FILE, LandMeta.json(game.format()));
        for (String registry : REGISTRIES) {
            keys.put(registry, guarded(registry, Set.of(), () -> game.keys(registry)));
        }
        LandTerrain terrain = guarded("generator", null, () -> game.terrain(dimension));
        if (terrain == null) {
            return;
        }
        missing.addAll(terrain.losses());
        settings = terrain.settings();
        add(DIMENSION, dimension.id(), terrain.json(), "generator");
        add("iris/biome_placement", dimension.id(), terrain.placement(), "biome_placement");
        biomes.addAll(terrain.biomes());
        biomes.forEach(biome -> want(BIOME, biome));
        if (terrain.json() != null) {
            // Badlands, icebergs and aquifers take their noises by name in code, so no file names them.
            keys.get(NOISE).stream().filter(noise -> noise.startsWith("minecraft:")).forEach(noise -> want(NOISE, noise));
            need(BLOCK, FixedNames.blockTags(format));
            need(BIOME, FixedNames.biomeTags());
        }
        for (Entry entry = open.poll(); entry != null; entry = open.poll()) {
            read(entry);
        }
        dropWhatNeedsTheLost();
        entries.forEach((entry, json) -> files.put(path(entry.registry(), entry.key()),
                entry.registry().equals(BIOME) ? withoutLost(json) : json));
    }

    private void add(String folder, String id, String text, String part) {
        JsonElement json = text == null ? null : guarded(part, null, () -> parse(text));
        if (json instanceof JsonObject object) {
            files.put(path(folder, id), object);
            if (folder.equals(DIMENSION)) {
                followDimension(object);
            } else {
                strings(object, name -> {
                    if (keys.get(BIOME).contains(name)) {
                        biomes.add(name);
                    }
                });
            }
        }
    }

    private JsonElement parse(String text) {
        return LandRules.vanilla(JsonParser.parseString(text), keys.getOrDefault(BIOME, Set.of()));
    }

    private void want(String registry, String key) {
        if (keys.get(registry).contains(key)) {
            Entry entry = new Entry(registry, key);
            if (seen.add(entry)) {
                open.add(entry);
            }
        }
    }

    private void read(Entry entry) {
        LandPart part = settings != null && entry.registry().equals(NOISE_SETTINGS) ? settings
                : guarded(entry.part(), null, () -> game.element(entry.registry(), entry.key()));
        if (part != null) {
            missing.addAll(part.losses());
        }
        JsonElement json = part == null || part.json() == null ? null : guarded(entry.part(), null, () -> parse(part.json()));
        if (json == null) {
            lost.put(entry, part == null || part.losses().isEmpty() ? new LandLoss(entry.part(), "", "", "") : part.losses().get(0));
            return;
        }
        if (entry.registry().equals(BIOME) && json instanceof JsonObject biome) {
            PlatformLand.LiveBiome live = guarded(entry.part(), null, () -> platform.biome(entry.key()));
            if (live != null) {
                update(biome, live);
            }
        }
        entries.put(entry, json);
        follow(json, entry.registry().equals(DIMENSION_TYPE) || TIME.contains(entry.registry()) ? TIME : GROUND);
    }

    private static void update(JsonObject biome, PlatformLand.LiveBiome live) {
        if (!biome.has("temperature") || biome.get("temperature").getAsFloat() != live.temperature()) {
            biome.addProperty("temperature", live.temperature());
        }
        biome.addProperty("has_precipitation", live.hasPrecipitation());
        JsonArray steps = new JsonArray(live.features().size());
        for (List<String> step : live.features()) {
            JsonArray features = new JsonArray(step.size());
            step.forEach(features::add);
            steps.add(features);
        }
        biome.add("features", steps);
    }

    private void followDimension(JsonObject dimension) {
        follow(dimension.get("type"), DIMENSION_TYPE, TIME);
        if (dimension.get("generator") instanceof JsonObject generator) {
            generator.asMap().forEach((name, value) ->
                    follow(value, name.equals("settings") ? NOISE_SETTINGS : "", GROUND));
        }
    }

    /** A name on its own belongs to {@code registry}, one inside an object to any of {@code inside}. */
    private void follow(JsonElement json, String registry, List<String> inside) {
        if (json instanceof JsonPrimitive && keys.containsKey(registry)) {
            want(registry, json.getAsString());
        } else {
            follow(json, inside);
        }
    }

    // The JSON does not say which registry a name belongs to. A file too many does no harm.
    private void follow(JsonElement json, List<String> registries) {
        strings(json, text -> {
            if (text.startsWith("#")) {
                tag(text.substring(1));
            } else {
                registries.forEach(registry -> want(registry, text));
            }
        });
    }

    private void tag(String tag) {
        if (!tags.add(tag)) {
            return;
        }
        List<String> registries = new ArrayList<>(TAGGED);
        registries.addAll(REGISTRIES);
        for (String registry : registries) {
            List<String> members = write(registry, tag);
            if (keys.containsKey(registry)) {
                members.forEach(member -> want(registry, member));
            }
        }
    }

    /** Tags that only program code asks for. What they hold can belong to other dimensions, so nothing follows from it. */
    private void need(String registry, List<String> tags) {
        for (String tag : tags) {
            write(registry, tag);
            if (!files.containsKey(path("tags/" + FormatSteps.folder(format, registry), tag))) {
                missing.add(new LandLoss("tags/" + registry + '/' + tag, "", "", "The game does not give this tag."));
            }
        }
    }

    /** The members of the tag, none when the game does not have it. */
    private List<String> write(String registry, String tag) {
        List<String> members = guarded("tags/" + registry + '/' + tag, null, () -> game.tag(registry, tag));
        if (members == null) {
            return List.of();
        }
        JsonArray values = new JsonArray(members.size());
        members.forEach(values::add);
        JsonObject json = new JsonObject();
        json.addProperty("replace", true);
        json.add("values", values);
        files.put(path("tags/" + FormatSteps.folder(format, registry), tag), json);
        return members;
    }

    private void dropWhatNeedsTheLost() {
        Map<String, Entry> names = new HashMap<>();
        lost.keySet().stream().filter(entry -> FEATURES.contains(entry.registry())).forEach(entry -> names.put(entry.key(), entry));
        for (boolean changed = !names.isEmpty(); changed; ) {
            changed = false;
            for (Entry entry : List.copyOf(entries.keySet())) {
                if (!FEATURES.contains(entry.registry())) {
                    continue;
                }
                Entry[] cause = new Entry[1];
                strings(entries.get(entry), text -> cause[0] = cause[0] == null ? names.get(text) : cause[0]);
                if (cause[0] != null) {
                    LandLoss first = lost.get(cause[0]);
                    LandLoss loss = new LandLoss(entry.part(), first.type(), first.owner(), "It needs " + cause[0].part() + ".");
                    entries.remove(entry);
                    lost.put(entry, loss);
                    missing.add(loss);
                    names.putIfAbsent(entry.key(), entry);
                    changed = true;
                }
            }
        }
    }

    private JsonElement withoutLost(JsonElement json) {
        if (json instanceof JsonObject biome) {
            if (biome.get("carvers") instanceof JsonArray carvers) {
                biome.add("carvers", kept(carvers, CARVERS));
            } else if (biome.get("carvers") instanceof JsonObject steps) {
                steps.entrySet().forEach(step -> step.setValue(kept(step.getValue().getAsJsonArray(), CARVERS)));
            }
            if (biome.get("features") instanceof JsonArray steps) {
                JsonArray kept = new JsonArray(steps.size());
                steps.forEach(step -> kept.add(step instanceof JsonArray features ? kept(features, List.of(PLACED)) : step));
                biome.add("features", kept);
            }
        }
        return json;
    }

    private JsonArray kept(JsonArray names, List<String> registries) {
        JsonArray kept = new JsonArray(names.size());
        for (JsonElement name : names) {
            boolean gone = name.isJsonPrimitive()
                    && registries.stream().anyMatch(registry -> lost.containsKey(new Entry(registry, name.getAsString())));
            if (!gone) {
                kept.add(name);
            }
        }
        return kept;
    }

    private <T> T guarded(String part, T otherwise, Read<T> read) {
        try {
            return read.read();
        } catch (RuntimeException | LinkageError | StackOverflowError failure) {
            missing.add(new LandLoss(part, failure.getClass().getName(), "", String.valueOf(failure.getMessage())));
            return otherwise;
        }
    }

    @FunctionalInterface
    private interface Read<T> {
        T read();
    }

    // "Name" is the block of a block state, and blocks often share their key with a feature.
    private static void strings(JsonElement json, Consumer<String> found) {
        if (json instanceof JsonArray list) {
            list.forEach(element -> strings(element, found));
        } else if (json instanceof JsonObject object) {
            for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
                if (entry.getKey().equals("tag") && entry.getValue() instanceof JsonPrimitive tag && tag.isString()) {
                    found.accept('#' + tag.getAsString());
                } else if (!entry.getKey().equals("Name")) {
                    strings(entry.getValue(), found);
                }
            }
        } else if (json instanceof JsonPrimitive primitive && primitive.isString()) {
            found.accept(primitive.getAsString());
        }
    }

    private static String path(String folder, String id) {
        int colon = id.indexOf(':');
        return "data/" + id.substring(0, colon) + '/' + folder + '/' + id.substring(colon + 1) + ".json";
    }
}
