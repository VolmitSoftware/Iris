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

import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.schema.annotation.ColorValue;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.LocalReference;
import art.arcane.iris.pack.schema.annotation.MapKeys;
import art.arcane.iris.pack.schema.annotation.ProviderKey;
import art.arcane.iris.pack.schema.annotation.RegistryKey;
import art.arcane.iris.pack.schema.annotation.RegistryListBiome;
import art.arcane.iris.pack.schema.annotation.RegistryListBlockFilter;
import art.arcane.iris.pack.schema.annotation.RegistryListBlockType;
import art.arcane.iris.pack.schema.annotation.RegistryListEnchantment;
import art.arcane.iris.pack.schema.annotation.RegistryListEntityType;
import art.arcane.iris.pack.schema.annotation.RegistryListItemType;
import art.arcane.iris.pack.schema.annotation.RegistryListNativeJigsawPool;
import art.arcane.iris.pack.schema.annotation.RegistryListPotionEffect;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.RegistryListSpecialEntity;
import art.arcane.iris.pack.schema.annotation.RegistryListStructure;
import art.arcane.iris.pack.schema.annotation.RegistryListVanillaStructure;
import art.arcane.iris.pack.schema.annotation.RegistryListVanillaStructureSet;
import art.arcane.iris.pack.schema.annotation.StringOptions;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;

import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** States where the values of a string setting come from, as the keys Iris Studio reads. */
public final class SchemaOptions {
    private static final String VALUES = "x-options";
    private static final String KEYS = "x-key-options";
    private static final String FREE_TEXT = "x-free-text";
    private static final String BLOCK = "block";
    private static final Map<Class<? extends Annotation>, String> REGISTRIES = registries();
    private static final Set<String> FULL_KEYS = Set.of("worldgen/structure_set", "worldgen/template_pool");

    private SchemaOptions() {
    }

    /** Describes the value of a string setting, of one entry of a string list, or of a map. */
    static void describe(JSONObject target, Field field, Class<?> type) {
        if (field.isAnnotationPresent(FreeText.class)) {
            target.put(FREE_TEXT, true);
            return;
        }
        putSources(target, VALUES, sources(field, type));
    }

    static void describeKeys(JSONObject target, Field field) {
        MapKeys keys = field.getAnnotation(MapKeys.class);
        if (keys == null) {
            return;
        }
        switch (keys.value()) {
            case BLOCK -> putSources(target, KEYS, List.of(block()));
            case COLOR -> putSources(target, KEYS, List.of(color()));
            case FREE_TEXT -> target.put(FREE_TEXT, true);
        }
    }

    /** Whether a value can only be the key of one resource type, so a key without a file is a broken reference. */
    public static boolean namesOneResourceType(Field field) {
        RegistryListResource resource = field.getAnnotation(RegistryListResource.class);
        return resource != null && resource.value().length == 1
                && !field.isAnnotationPresent(RegistryListBlockType.class)
                && !field.isAnnotationPresent(RegistryKey.class)
                && !field.isAnnotationPresent(LocalReference.class);
    }

    static void describeClosedValues(JSONObject target, String[] values) {
        putSources(target, VALUES, List.of(values(values, false)));
    }

    static void describeLocal(JSONObject target, String path) {
        putSources(target, VALUES, List.of(new Source(source("local").put("path", path), false)));
    }

    static void describeSnippet(JSONObject target, String snippet) {
        putSources(target, VALUES, List.of(resource("snippet/" + snippet)));
    }

    private static void putSources(JSONObject target, String key, List<Source> sources) {
        if (sources.isEmpty()) {
            return;
        }
        JSONArray described = new JSONArray();
        boolean open = false;
        for (Source source : sources) {
            described.put(source.json());
            open |= source.open();
        }
        target.put(key, new JSONObject().put("open", open).put("sources", described));
    }

    private static List<Source> sources(Field field, Class<?> type) {
        List<Source> sources = new ArrayList<>();
        StringOptions values = field.getAnnotation(StringOptions.class);
        if (values != null) {
            sources.add(values(values.value(), values.open()));
        } else if (type == NoiseStyle.class) {
            sources.add(new Source(source("noise"), false));
        } else if (type.isEnum()) {
            sources.add(values(SchemaEnums.enumNames(type), false));
        } else if (SchemaKeyedTypes.isKeyed(type)) {
            sources.add(values(SchemaKeyedTypes.values(type), true));
        }
        if (field.isAnnotationPresent(RegistryListBlockType.class) || field.isAnnotationPresent(RegistryListBlockFilter.class)) {
            sources.add(block());
        }
        RegistryListResource resource = field.getAnnotation(RegistryListResource.class);
        if (resource != null) {
            for (Class<? extends IrisRegistrant> registrant : resource.value()) {
                sources.add(resource(folderOf(registrant)));
            }
        }
        if (field.isAnnotationPresent(RegistryListStructure.class)) {
            sources.add(resource(folderOf(IrisStructure.class)));
        }
        LocalReference local = field.getAnnotation(LocalReference.class);
        if (local != null) {
            sources.add(new Source(source("local").put("path", local.value()), local.open()));
        }
        if (field.isAnnotationPresent(ColorValue.class)) {
            sources.add(color());
        }
        addRegistrySources(field, sources);
        return sources;
    }

    private static void addRegistrySources(Field field, List<Source> sources) {
        if (field.isAnnotationPresent(RegistryListBlockFilter.class)) {
            sources.add(registry(BLOCK, false, false, true, true));
        }
        REGISTRIES.forEach((Class<? extends Annotation> annotation, String key) -> {
            if (field.isAnnotationPresent(annotation)) {
                sources.add(registry(key, false, false, !FULL_KEYS.contains(key), false));
            }
        });
        RegistryListVanillaStructure structure = field.getAnnotation(RegistryListVanillaStructure.class);
        if (structure != null) {
            sources.add(registry("worldgen/structure", structure.prefixes(), structure.prefixes(), false, false));
        }
        RegistryKey registry = field.getAnnotation(RegistryKey.class);
        if (registry != null) {
            sources.add(registry.value().equals(BLOCK)
                    ? block() : registry(registry.value(), registry.prefixes(), registry.prefixes() || registry.namespaces(),
                    registry.shortNames(), registry.tags()));
        }
        if (field.isAnnotationPresent(RegistryListSpecialEntity.class)) {
            sources.add(provider("special-entity"));
        }
        ProviderKey provider = field.getAnnotation(ProviderKey.class);
        if (provider != null) {
            sources.add(provider(provider.value()));
        }
    }

    private static Map<Class<? extends Annotation>, String> registries() {
        Map<Class<? extends Annotation>, String> registries = new LinkedHashMap<>();
        registries.put(RegistryListItemType.class, "item");
        registries.put(RegistryListEntityType.class, "entity_type");
        registries.put(RegistryListEnchantment.class, "enchantment");
        registries.put(RegistryListPotionEffect.class, "mob_effect");
        registries.put(RegistryListBiome.class, "worldgen/biome");
        registries.put(RegistryListVanillaStructureSet.class, "worldgen/structure_set");
        registries.put(RegistryListNativeJigsawPool.class, "worldgen/template_pool");
        return registries;
    }

    private static Source values(String[] values, boolean open) {
        return new Source(source("values").put("values", new JSONArray(values)), open);
    }

    private static Source block() {
        return new Source(source(BLOCK), true);
    }

    private static Source color() {
        return new Source(source("color"), false);
    }

    private static Source resource(String folder) {
        return new Source(source("resource").put("type", folder), false);
    }

    private static Source registry(String key, boolean prefixes, boolean namespaces, boolean shortNames, boolean tags) {
        return new Source(source("registry").put("key", key).put("prefixes", prefixes).put("namespaces", namespaces)
                .put("shortNames", shortNames).put("tags", tags), true);
    }

    private static Source provider(String key) {
        return new Source(source("provider").put("key", key), true);
    }

    private static JSONObject source(String kind) {
        return new JSONObject().put("kind", kind);
    }

    private static String folderOf(Class<? extends IrisRegistrant> registrant) {
        try {
            return registrant.getConstructor().newInstance().getFolderName();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Resource type " + registrant.getName() + " cannot name its folder", e);
        }
    }

    private record Source(JSONObject json, boolean open) {
    }
}
