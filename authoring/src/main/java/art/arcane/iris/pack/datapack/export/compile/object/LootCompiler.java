package art.arcane.iris.pack.datapack.export.compile.object;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.datapack.export.VanillaBlockState;
import art.arcane.iris.pack.datapack.export.VanillaResourceIdentifier;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.datapack.export.ir.JsonResource;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.structure.object.IObjectLoot;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.ObjectFixture;
import art.arcane.iris.world.loot.IrisLoot;
import art.arcane.iris.world.loot.IrisLootMode;
import art.arcane.iris.world.loot.IrisLootReference;
import art.arcane.iris.world.loot.IrisLootTable;
import art.arcane.iris.world.loot.MinecraftLootTable;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

public final class LootCompiler {
    private static final String TABLE_FOLDER = "iris/";
    private static final String BINDING_FOLDER = "object_loot/";
    private static final Set<String> CONTAINERS = Set.of("minecraft:chest", "minecraft:trapped_chest", "minecraft:barrel",
            "minecraft:dispenser", "minecraft:dropper", "minecraft:hopper");

    private final String namespace;
    private final IrisData data;
    private final Map<String, JsonObject> tables = new TreeMap<>();
    private final Map<String, String> tableIds = new TreeMap<>();

    public LootCompiler(String namespace, IrisData data) {
        this.namespace = VanillaResourceIdentifier.requireNamespace(namespace, "loot namespace");
        this.data = data;
    }

    public static boolean container(VanillaBlockState state) {
        return CONTAINERS.contains(state.name()) || state.name().endsWith("shulker_box");
    }

    public Optional<String> binding(IrisObjectPlacement placement, String containerBlock, LootScope scope, List<ExportDiagnostic> diagnostics) {
        List<JsonObject> pools = new ArrayList<>();
        JsonObject objectPool = objectPool(placement, containerBlock, diagnostics);
        if (objectPool != null) {
            pools.add(objectPool);
        }
        if (objectPool == null || !placement.isOverrideGlobalLoot()) {
            boolean objectDefined = !placement.getLoot().isEmpty() || !placement.getVanillaLoot().isEmpty();
            for (IrisLootTable table : environment(scope, objectDefined)) {
                JsonObject pool = new JsonObject();
                pool.add("entries", single(reference(table, diagnostics)));
                pool.addProperty("rolls", 1);
                pools.add(pool);
            }
        }
        if (pools.isEmpty()) {
            return Optional.empty();
        }
        JsonObject binding = MinecraftLootTable.chest(pools);
        String id = namespace + ":" + BINDING_FOLDER + ContentIds.hash(binding);
        tables.put(id, binding);
        return Optional.of(id);
    }

    /** One table that fills a container from one of {@code keys}, the game's own among them; empty when there is none. */
    public Optional<String> oneOf(List<String> keys, String resource, List<ExportDiagnostic> diagnostics) {
        List<JsonObject> choices = new ArrayList<>();
        String only = null;
        for (String key : keys) {
            String id;
            if (ObjectFixture.isGameTable(key)) {
                id = MinecraftLootTable.identifier(key).orElse(null);
            } else {
                IrisLootTable table = data == null ? null : data.getLootLoader().load(key, false);
                id = table == null ? null : reference(table, diagnostics);
            }
            if (id == null) {
                diagnostics.add(new ExportDiagnostic(ExportLimit.OBJECT_CONTENTS, resource,
                        "Loot table '" + key + "' does not exist and is not exported"));
                continue;
            }
            JsonObject entry = new JsonObject();
            entry.addProperty("type", "minecraft:loot_table");
            entry.addProperty("value", id);
            choices.add(entry);
            only = id;
        }
        if (choices.size() < 2) {
            return Optional.ofNullable(only);
        }
        JsonObject pool = new JsonObject();
        pool.add("entries", list(choices));
        pool.addProperty("rolls", 1);
        JsonObject binding = MinecraftLootTable.chest(List.of(pool));
        String id = namespace + ":" + BINDING_FOLDER + ContentIds.hash(binding);
        tables.put(id, binding);
        return Optional.of(id);
    }

    public JsonObject table(IrisLootTable table, List<ExportDiagnostic> diagnostics) {
        String resource = "loot/" + table.getLoadKey();
        for (IrisLoot loot : table.getLoot()) {
            if (loot != null && MinecraftLootTable.identifier(loot.getTypeKey()).filter(LootCompiler::inGame).isEmpty()) {
                diagnostics.add(new ExportDiagnostic(ExportLimit.CUSTOM_ITEM, resource,
                        "Loot item '" + loot.getTypeKey() + "' is not a Minecraft item and is not exported"));
            }
        }
        diagnostics.add(new ExportDiagnostic(ExportLimit.LOOT_RARITY, resource,
                "Loot rarity exports as proportional entry weight"));
        return MinecraftLootTable.write(table, LootCompiler::inGame);
    }

    JsonObject appendLoot(Map<VanillaBlockState, String> bindings, FeatureJson json) {
        JsonArray rules = new JsonArray(bindings.size());
        for (Map.Entry<VanillaBlockState, String> binding : bindings.entrySet()) {
            JsonObject modifier = new JsonObject();
            modifier.addProperty("type", "minecraft:append_loot");
            modifier.addProperty("loot_table", binding.getValue());
            JsonObject input = new JsonObject();
            input.addProperty("predicate_type", "minecraft:blockstate_match");
            input.add("block_state", json.syntax().blockState(binding.getKey()));
            JsonObject location = new JsonObject();
            location.addProperty("predicate_type", "minecraft:always_true");
            JsonObject rule = new JsonObject();
            rule.add("block_entity_modifier", modifier);
            rule.add("input_predicate", input);
            rule.add("location_predicate", location);
            rule.add("output_state", json.syntax().blockState(binding.getKey()));
            rules.add(rule);
        }
        JsonObject processor = new JsonObject();
        processor.addProperty("processor_type", "minecraft:rule");
        processor.add("rules", rules);
        return processor;
    }

    public List<JsonResource> resources() {
        List<JsonResource> resources = new ArrayList<>(tables.size());
        for (Map.Entry<String, JsonObject> table : tables.entrySet()) {
            String path = table.getKey().substring(namespace.length() + 1);
            resources.add(new JsonResource("data/" + namespace + "/loot_table/" + path + ".json", table.getValue()));
        }
        return resources;
    }

    private JsonObject objectPool(IrisObjectPlacement placement, String containerBlock, List<ExportDiagnostic> diagnostics) {
        List<JsonObject> global = new ArrayList<>();
        List<JsonObject> filtered = new ArrayList<>();
        List<IObjectLoot> sources = new ArrayList<>();
        sources.addAll(placement.getVanillaLoot());
        sources.addAll(placement.getLoot());
        int vanillaCount = placement.getVanillaLoot().size();
        for (int index = 0; index < sources.size(); index++) {
            IObjectLoot loot = sources.get(index);
            if (loot == null || loot.getWeight() <= 0 || loot.getName() == null) {
                continue;
            }
            String id;
            if (index < vanillaCount) {
                id = MinecraftLootTable.identifier(loot.getName()).orElse(null);
            } else {
                IrisLootTable table = data == null ? null : data.getLootLoader().load(loot.getName(), false);
                id = table == null ? null : reference(table, diagnostics);
            }
            if (id == null) {
                continue;
            }
            JsonObject entry = new JsonObject();
            entry.addProperty("type", "minecraft:loot_table");
            entry.addProperty("value", id);
            entry.addProperty("weight", loot.getWeight());
            if (loot.getFilter().isEmpty()) {
                global.add(entry);
            } else if (filterMatches(loot, containerBlock)) {
                filtered.add(entry);
            }
        }
        List<JsonObject> chosen = filtered.isEmpty() ? global : filtered;
        if (chosen.isEmpty()) {
            return null;
        }
        JsonObject pool = new JsonObject();
        pool.add("entries", list(chosen));
        pool.addProperty("rolls", 1);
        return pool;
    }

    private List<IrisLootTable> environment(LootScope scope, boolean objectDefined) {
        List<IrisLootTable> sources = new ArrayList<>();
        double multiplier = 1;
        List<IrisLootReference> references = new ArrayList<>(3);
        if (scope.dimension() != null) {
            references.add(scope.dimension().getLoot());
        }
        if (scope.region() != null) {
            references.add(scope.region().getLoot());
        }
        if (scope.biome() != null) {
            references.add(scope.biome().getLoot());
        }
        for (IrisLootReference reference : references) {
            if (reference == null) {
                continue;
            }
            multiplier *= reference.getMultiplier();
            inject(sources, load(reference), reference.getMode(), !objectDefined);
        }
        int target = (int) Math.round(sources.size() * multiplier);
        if (target == sources.size() || sources.isEmpty()) {
            return sources;
        }
        List<IrisLootTable> scaled = new ArrayList<>(Math.max(0, target));
        for (int index = 0; index < target; index++) {
            scaled.add(sources.get(index % sources.size()));
        }
        return scaled;
    }

    private static void inject(List<IrisLootTable> sources, List<IrisLootTable> additions, IrisLootMode mode, boolean fallback) {
        if (mode == IrisLootMode.FALLBACK && !fallback) {
            return;
        }
        if (mode == IrisLootMode.CLEAR) {
            sources.clear();
            return;
        }
        if (mode == IrisLootMode.REPLACE) {
            sources.clear();
        }
        sources.addAll(additions);
    }

    private List<IrisLootTable> load(IrisLootReference reference) {
        List<IrisLootTable> loaded = new ArrayList<>();
        if (data == null || reference.getMode() == IrisLootMode.CLEAR) {
            return loaded;
        }
        for (String key : reference.getTables()) {
            IrisLootTable table = key == null ? null : data.getLootLoader().load(key, false);
            if (table != null) {
                loaded.add(table);
            }
        }
        return loaded;
    }

    private String reference(IrisLootTable table, List<ExportDiagnostic> diagnostics) {
        String key = table.getLoadKey();
        String existing = tableIds.get(key);
        if (existing != null) {
            return existing;
        }
        String id = namespace + ":" + TABLE_FOLDER + VanillaResourceIdentifier.sanitizePath(key);
        tableIds.put(key, id);
        tables.put(id, table(table, diagnostics));
        return id;
    }

    private static boolean filterMatches(IObjectLoot loot, String containerBlock) {
        for (IrisBlockData filter : loot.getFilter()) {
            String state = ContentGate.normalizeState(filter.stateKey());
            if (state != null && ContentGate.baseKey(state).equals(containerBlock)) {
                return true;
            }
        }
        return false;
    }

    private static JsonArray single(String id) {
        JsonObject entry = new JsonObject();
        entry.addProperty("type", "minecraft:loot_table");
        entry.addProperty("value", id);
        return list(List.of(entry));
    }

    private static JsonArray list(List<JsonObject> values) {
        JsonArray array = new JsonArray(values.size());
        for (JsonObject value : values) {
            array.add(value);
        }
        return array;
    }

    private static boolean inGame(String item) {
        return item.startsWith("minecraft:");
    }

    public record LootScope(IrisDimension dimension, IrisRegion region, IrisBiome biome) {
    }
}
