/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.pack.schema;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class StringSettingCoverageTest {
    private static final Set<String> REGISTRY_KEYS = Set.of(
            "block", "item", "entity_type", "mob_effect", "attribute", "particle_type", "sound_event", "enchantment",
            "loot_table", "dimension_type", "worldgen/biome", "worldgen/structure", "worldgen/structure_set",
            "worldgen/template_pool", "worldgen/placed_feature", "tags/worldgen/biome");
    private static final Set<String> PROVIDER_KEYS = Set.of(
            "special-entity", "terrain-transform", "terrain-transform/version");
    private static final Set<String> REGISTRY_SOURCE = Set.of("kind", "key", "namespaces", "prefixes", "shortNames", "tags");

    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public final EmptySchemaPack pack = new EmptySchemaPack();

    private final Set<String> problems = new TreeSet<>();
    private final Map<String, Class<?>> resourceTypes = new LinkedHashMap<>();
    private final Set<Class<?>> settingTypes = new LinkedHashSet<>();
    private final Map<String, JSONObject> schemas = new LinkedHashMap<>();

    @Before
    public void buildSchemas() {
        IrisData data = pack.data();
        for (ResourceLoader<? extends IrisRegistrant> loader : data.getLoaders().values()) {
            resourceTypes.put(loader.getFolderName(), loader.getObjectClass());
            if (loader.supportsSchemas()) {
                schemas.put(loader.getFolderName(), new SchemaBuilder(loader.getObjectClass(), data).construct());
            }
        }
        collectSettingTypes();
        for (Class<?> type : settingTypes) {
            if (type.isAnnotationPresent(Snippet.class)) {
                schemas.put("snippet " + type.getSimpleName(), new SchemaBuilder(type, data).construct());
            }
        }
    }

    @Test
    public void everyStringSettingNamesItsOptionsOrIsFreeText() {
        assertTrue(schemas.keySet().toString(), schemas.keySet().containsAll(List.of("biomes", "dimensions", "snippet IrisLoot")));
        forEachNode(this::checkStringNode);

        assertEquals("Annotate these settings with their option source, or with @FreeText when only the author can choose the value",
                "", String.join("\n", problems));
    }

    @Test
    public void everySourceIsOneTheContractDefines() {
        forEachNode((String path, JSONObject node) -> {
            for (String key : List.of("x-options", "x-key-options")) {
                if (node.has(key)) {
                    checkSources(path, node.getJSONObject(key));
                }
            }
        });

        assertEquals("", String.join("\n", problems));
    }

    @Test
    public void everyClosedValueListContainsItsDefault() {
        forEachNode((String path, JSONObject node) -> {
            JSONObject options = node.optJSONObject("x-options");
            if (options == null || options.getBoolean("open") || !(node.opt("default") instanceof String value) || value.isBlank()) {
                return;
            }
            JSONObject source = options.getJSONArray("sources").getJSONObject(0);
            if (source.getString("kind").equals("values") && !strings(source.getJSONArray("values")).contains(value)) {
                problems.add(path + " defaults to " + value);
            }
        });

        assertEquals("", String.join("\n", problems));
    }

    @Test
    public void everyPropertyHasItsPlainDescription() {
        forEachNode((String path, JSONObject node) -> {
            JSONObject children = node.optJSONObject("properties");
            if (children == null) {
                return;
            }
            for (String name : children.keySet()) {
                String doc = children.getJSONObject(name).optString("x-doc", "");
                if (doc.isBlank() || doc.contains("Default Value")) {
                    problems.add(path + "." + name + " has no plain description");
                }
            }
        });

        assertEquals("", String.join("\n", problems));
    }

    private void checkStringNode(String path, JSONObject node) {
        Object type = node.opt("type");
        boolean options = node.has("x-options");
        boolean free = node.has("x-free-text");
        if ("string".equals(type) && options == free) {
            problems.add(path + (options ? " is marked free and has options" : " has no options"));
        }
        if ("array".equals(type) && !node.has("items")) {
            problems.add(path + " does not describe its items");
        }
        if (node.has("additionalProperties")) {
            if (node.has("x-key-options") == free) {
                problems.add(path + " has no options for its keys");
            }
            JSONObject values = node.getJSONObject("additionalProperties");
            if (!values.has("type") && !values.has("x-free-text")) {
                problems.add(path + "{} has no options for its values");
            }
        }
        if ("object".equals(type) && !node.has("$ref") && !node.has("properties") && !node.has("additionalProperties")
                && !node.has("anyOf") && !node.has("oneOf") && !node.has("x-states")) {
            problems.add(path + " describes neither properties nor values");
        }
    }

    private void checkSources(String path, JSONObject options) {
        JSONArray sources = options.getJSONArray("sources");
        if (sources.length() == 0) {
            problems.add(path + " lists no source");
        }
        for (int index = 0; index < sources.length(); index++) {
            JSONObject source = sources.getJSONObject(index);
            boolean known = switch (source.getString("kind")) {
                case "block", "color", "noise" -> source.length() == 1;
                case "values" -> source.getJSONArray("values").length() > 0;
                case "registry" -> REGISTRY_KEYS.contains(source.getString("key"))
                        && source.keySet().equals(REGISTRY_SOURCE) && options.getBoolean("open");
                case "provider" -> PROVIDER_KEYS.contains(source.getString("key")) && options.getBoolean("open");
                case "resource" -> resourceTypes.containsKey(source.getString("type"))
                        || source.getString("type").startsWith("snippet/");
                case "local" -> localPathExists(source.getString("path"));
                default -> false;
            };
            if (!known) {
                problems.add(path + " names an unknown source " + source);
            }
        }
    }

    private boolean localPathExists(String path) {
        int slash = path.indexOf('/');
        if (slash >= 0) {
            Class<?> resource = resourceTypes.get(path.substring(0, slash));
            return resource != null && resolves(resource, path.substring(slash + 1));
        }
        return settingTypes.stream().anyMatch((Class<?> type) -> resolves(type, path));
    }

    private static boolean resolves(Class<?> type, String path) {
        Class<?> current = type;
        for (String segment : path.split("\\.")) {
            Field field = settings(current).get(segment.replace("[]", ""));
            if (field == null || segment.endsWith("[]") != field.isAnnotationPresent(ArrayType.class)) {
                return false;
            }
            current = valueType(field);
        }
        return current == String.class;
    }

    private void collectSettingTypes() {
        Deque<Class<?>> queue = new ArrayDeque<>(resourceTypes.values());
        while (!queue.isEmpty()) {
            Class<?> type = queue.remove();
            if (!type.getName().startsWith("art.arcane.iris.") || type.isEnum() || !settingTypes.add(type)) {
                continue;
            }
            for (Field field : settings(type).values()) {
                queue.add(valueType(field));
            }
        }
    }

    private static Map<String, Field> settings(Class<?> type) {
        Map<String, Field> found = new LinkedHashMap<>();
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && !Modifier.isTransient(field.getModifiers())) {
                    found.putIfAbsent(field.getName(), field);
                }
            }
        }
        return found;
    }

    private static Class<?> valueType(Field field) {
        ArrayType list = field.getAnnotation(ArrayType.class);
        return list == null ? field.getType() : list.type();
    }

    private void forEachNode(NodeCheck check) {
        for (Map.Entry<String, JSONObject> schema : schemas.entrySet()) {
            visit(schema.getKey(), schema.getValue(), check);
            JSONObject definitions = schema.getValue().getJSONObject("definitions");
            for (String name : definitions.keySet()) {
                if (name.startsWith("obj-") && !name.startsWith("obj-block-state-")) {
                    visit(name.substring(name.lastIndexOf('-') + 1), definitions.getJSONObject(name), check);
                }
            }
        }
    }

    private static void visit(String path, JSONObject node, NodeCheck check) {
        if (node.has("if")) {
            return;
        }
        check.accept(path, node);
        JSONObject properties = node.optJSONObject("properties");
        if (properties != null) {
            for (String name : properties.keySet()) {
                visit(path + "." + name, properties.getJSONObject(name), check);
            }
        }
        JSONObject items = node.optJSONObject("items");
        if (items != null) {
            visit(path + "[]", items, check);
        }
        JSONObject values = node.optJSONObject("additionalProperties");
        if (values != null) {
            visit(path + "{}", values, check);
        }
        for (String key : List.of("anyOf", "oneOf", "allOf")) {
            JSONArray alternatives = node.optJSONArray(key);
            for (int index = 0; alternatives != null && index < alternatives.length(); index++) {
                visit(path, alternatives.getJSONObject(index), check);
            }
        }
    }

    private static List<String> strings(JSONArray array) {
        List<String> values = new ArrayList<>(array.length());
        for (int index = 0; index < array.length(); index++) {
            values.add(array.getString(index));
        }
        return values;
    }

    @FunctionalInterface
    private interface NodeCheck {
        void accept(String path, JSONObject node);
    }
}
