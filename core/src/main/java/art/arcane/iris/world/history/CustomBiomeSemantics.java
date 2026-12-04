package art.arcane.iris.world.history;

import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.biome.IrisBiomeCustomCategory;
import art.arcane.iris.generation.biome.IrisBiomeCustomParticle;
import art.arcane.iris.generation.biome.IrisBiomeCustomPrecipType;
import art.arcane.iris.generation.biome.IrisBiomeCustomSpawn;
import art.arcane.iris.generation.biome.IrisBiomeCustomSpawnType;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.pack.validation.KeyStatus;
import art.arcane.iris.world.history.GenerationRegistryContract.PhysicalResourceKey;
import art.arcane.volmlib.util.collection.KList;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.awt.Color;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

import static art.arcane.iris.world.history.GenerationManifest.JsonSchema.requireDouble;
import static art.arcane.iris.world.history.GenerationManifest.JsonSchema.requireFields;
import static art.arcane.iris.world.history.GenerationManifest.JsonSchema.requireInt;
import static art.arcane.iris.world.history.GenerationManifest.JsonSchema.requireObject;
import static art.arcane.iris.world.history.GenerationManifest.JsonSchema.requireString;

/**
 * The authored semantics of a custom biome as the JSON a registry contract records, and the biome rebuilt from that
 * JSON when a historical contract is rendered again.
 */
final class CustomBiomeSemantics {
    private static final String SOURCE_CONTEXT = "custom biome semantic source";
    private static final String PARTICLE_CONTEXT = SOURCE_CONTEXT + ".ambientParticle";
    private static final String SPAWN_CONTEXT = SOURCE_CONTEXT + " spawn";
    private static final int MAX_RGB = 0xFFFFFF;
    private static final Set<String> REQUIRED_FIELDS = Set.of(
            "temperature",
            "humidity",
            "downfallType",
            "category",
            "spawnRarity",
            "skyColor",
            "fogColor",
            "waterColor",
            "waterFogColor",
            "spawners"
    );
    private static final Set<String> OPTIONAL_FIELDS = Set.of("grassColor", "foliageColor", "ambientParticle");

    private CustomBiomeSemantics() {
    }

    static String effectiveJson(IrisBiomeCustom customBiome, ContentGate contentGate) {
        return toJson(
                customBiome,
                entityKey -> contentGate == null || contentGate.entity(entityKey) != KeyStatus.MISSING
        );
    }

    static String toJson(IrisBiomeCustom customBiome, Predicate<String> includeEntity) {
        IrisBiomeCustom biome = Objects.requireNonNull(customBiome, "customBiome");
        JsonObject authored = new JsonObject();
        authored.addProperty("temperature", biome.getTemperature());
        authored.addProperty("humidity", biome.getHumidity());
        authored.addProperty("downfallType", Objects.requireNonNull(
                biome.getDownfallType(),
                "Custom biome downfall type"
        ).name());
        authored.addProperty("category", Objects.requireNonNull(
                biome.getCategory(),
                "Custom biome category"
        ).name());
        authored.addProperty("spawnRarity", biome.getSpawnRarity());
        authored.addProperty("skyColor", rgb(biome.getSkyColor()));
        authored.addProperty("fogColor", rgb(biome.getFogColor()));
        authored.addProperty("waterColor", rgb(biome.getWaterColor()));
        authored.addProperty("waterFogColor", rgb(biome.getWaterFogColor()));
        addOptionalColor(authored, "grassColor", biome.getGrassColor());
        addOptionalColor(authored, "foliageColor", biome.getFoliageColor());
        addAmbientParticle(authored, biome.getAmbientParticle());
        authored.add("spawners", spawnersJson(biome.getSpawns(), includeEntity));
        return authored.toString();
    }

    static IrisBiomeCustom fromJson(PhysicalResourceKey key, String semanticJson) {
        JsonObject semantic = RegistryArguments.requireJsonObject(semanticJson, "Custom biome semantic source");
        requireKnownFields(semantic);
        IrisBiomeCustom biome = new IrisBiomeCustom()
                .setId(key.resourceKey())
                .setTemperature(requireDouble(semantic, "temperature", SOURCE_CONTEXT))
                .setHumidity(requireDouble(semantic, "humidity", SOURCE_CONTEXT))
                .setDownfallType(IrisBiomeCustomPrecipType.valueOf(
                        requireString(semantic, "downfallType", SOURCE_CONTEXT)
                ))
                .setCategory(IrisBiomeCustomCategory.valueOf(
                        requireString(semantic, "category", SOURCE_CONTEXT)
                ))
                .setSpawnRarity(requireInt(semantic, "spawnRarity", SOURCE_CONTEXT))
                .setSkyColor(requireColor(semantic, "skyColor"))
                .setFogColor(requireColor(semantic, "fogColor"))
                .setWaterColor(requireColor(semantic, "waterColor"))
                .setWaterFogColor(requireColor(semantic, "waterFogColor"))
                .setGrassColor(optionalColor(semantic, "grassColor"))
                .setFoliageColor(optionalColor(semantic, "foliageColor"))
                .setSpawns(spawnsFromJson(semantic));
        JsonElement particle = semantic.get("ambientParticle");
        if (particle != null) {
            biome.setAmbientParticle(particleFromJson(particle));
        }
        return biome;
    }

    private static void addOptionalColor(JsonObject authored, String field, String color) {
        if (color == null || color.isEmpty()) {
            return;
        }
        authored.addProperty(field, rgb(color));
    }

    private static void addAmbientParticle(JsonObject authored, IrisBiomeCustomParticle particle) {
        if (particle == null || particle.getParticleKey() == null) {
            return;
        }
        JsonObject authoredParticle = new JsonObject();
        authoredParticle.addProperty("type", particle.getParticleKey());
        authoredParticle.addProperty("rarity", particle.getRarity());
        authored.add("ambientParticle", authoredParticle);
    }

    private static JsonObject spawnersJson(List<IrisBiomeCustomSpawn> spawns, Predicate<String> includeEntity) {
        Map<String, JsonArray> spawnGroups = new TreeMap<>();
        if (spawns != null) {
            for (IrisBiomeCustomSpawn spawn : spawns) {
                addSpawn(spawnGroups, spawn, includeEntity);
            }
        }
        JsonObject authoredSpawns = new JsonObject();
        for (Map.Entry<String, JsonArray> entry : spawnGroups.entrySet()) {
            authoredSpawns.add(entry.getKey(), entry.getValue());
        }
        return authoredSpawns;
    }

    private static void addSpawn(
            Map<String, JsonArray> spawnGroups,
            IrisBiomeCustomSpawn spawn,
            Predicate<String> includeEntity
    ) {
        if (spawn == null || spawn.getTypeKey() == null || !includeEntity.test(spawn.getTypeKey())) {
            return;
        }
        IrisBiomeCustomSpawnType group = spawn.getGroup() == null
                ? IrisBiomeCustomSpawnType.MISC
                : spawn.getGroup();
        JsonObject authoredSpawn = new JsonObject();
        authoredSpawn.addProperty("type", spawn.getTypeKey());
        authoredSpawn.addProperty("weight", spawn.getWeight());
        authoredSpawn.addProperty("minCount", spawn.getMinCount());
        authoredSpawn.addProperty("maxCount", spawn.getMaxCount());
        spawnGroups.computeIfAbsent(
                group.name().toLowerCase(Locale.ROOT),
                ignored -> new JsonArray()
        ).add(authoredSpawn);
    }

    private static IrisBiomeCustomParticle particleFromJson(JsonElement element) {
        JsonObject particle = requireObject(element, PARTICLE_CONTEXT);
        requireFields(particle, PARTICLE_CONTEXT, "type", "rarity");
        return new IrisBiomeCustomParticle()
                .setParticle(requireString(particle, "type", PARTICLE_CONTEXT))
                .setRarity(requireInt(particle, "rarity", PARTICLE_CONTEXT));
    }

    private static KList<IrisBiomeCustomSpawn> spawnsFromJson(JsonObject semantic) {
        JsonObject spawners = requireObject(semantic, "spawners", SOURCE_CONTEXT);
        KList<IrisBiomeCustomSpawn> result = new KList<>();
        for (Map.Entry<String, JsonElement> groupEntry : spawners.entrySet()) {
            IrisBiomeCustomSpawnType group = IrisBiomeCustomSpawnType.valueOf(
                    groupEntry.getKey().toUpperCase(Locale.ROOT)
            );
            if (!groupEntry.getValue().isJsonArray()) {
                throw new IllegalArgumentException(SOURCE_CONTEXT + ".spawners."
                        + groupEntry.getKey() + " must be an array.");
            }
            for (JsonElement spawnElement : groupEntry.getValue().getAsJsonArray()) {
                result.add(spawnFromJson(spawnElement, group));
            }
        }
        return result;
    }

    private static IrisBiomeCustomSpawn spawnFromJson(JsonElement element, IrisBiomeCustomSpawnType group) {
        JsonObject spawn = requireObject(element, SPAWN_CONTEXT);
        requireFields(spawn, SPAWN_CONTEXT, "type", "weight", "minCount", "maxCount");
        return new IrisBiomeCustomSpawn()
                .setType(requireString(spawn, "type", SPAWN_CONTEXT))
                .setWeight(requireInt(spawn, "weight", SPAWN_CONTEXT))
                .setMinCount(requireInt(spawn, "minCount", SPAWN_CONTEXT))
                .setMaxCount(requireInt(spawn, "maxCount", SPAWN_CONTEXT))
                .setGroup(group);
    }

    private static String requireColor(JsonObject semantic, String field) {
        int color = requireInt(semantic, field, SOURCE_CONTEXT);
        if (color < 0 || color > MAX_RGB) {
            throw new IllegalArgumentException(SOURCE_CONTEXT + "." + field + " must be an RGB color.");
        }
        return String.format(Locale.ROOT, "#%06x", color);
    }

    private static String optionalColor(JsonObject semantic, String field) {
        return semantic.has(field) ? requireColor(semantic, field) : "";
    }

    private static void requireKnownFields(JsonObject semantic) {
        Set<String> missing = new TreeSet<>(REQUIRED_FIELDS);
        missing.removeAll(semantic.keySet());
        Set<String> unknown = new TreeSet<>(semantic.keySet());
        unknown.removeAll(REQUIRED_FIELDS);
        unknown.removeAll(OPTIONAL_FIELDS);
        if (!missing.isEmpty() || !unknown.isEmpty()) {
            throw new IllegalArgumentException(
                    "Invalid " + SOURCE_CONTEXT + " fields. Missing=" + missing + ", unknown=" + unknown + "."
            );
        }
    }

    private static int rgb(String value) {
        String required = Objects.requireNonNull(value, "Custom biome color");
        String normalized = (required.startsWith("#") ? required : "#" + required).trim();
        try {
            return Color.decode(normalized).getRGB() & MAX_RGB;
        } catch (NumberFormatException exception) {
            return 0;
        }
    }
}
