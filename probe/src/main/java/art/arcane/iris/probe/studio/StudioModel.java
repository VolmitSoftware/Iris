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

package art.arcane.iris.probe.studio;

import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * The classes and enums a pack file can hold, found the way {@code SchemaBuilder} walks them. Both are keyed by simple name,
 * which is also the last part of their schema definition name.
 */
record StudioModel(SortedMap<String, Class<?>> objects, SortedMap<String, Class<?>> enums) {
    private static final Set<Class<?>> WITHOUT_SETTINGS = Set.of(KList.class, KMap.class, ProceduralValue.class);

    static StudioModel of(IrisData pack) {
        StudioModel model = new StudioModel(new TreeMap<>(), new TreeMap<>());
        for (ResourceLoader<?> loader : loaders(pack)) {
            if (loader.supportsSchemas()) {
                model.add(loader.getObjectClass());
            }
        }
        return model;
    }

    static List<ResourceLoader<?>> loaders(IrisData pack) {
        List<ResourceLoader<?>> loaders = new ArrayList<>(pack.getLoaders().values());
        loaders.sort(Comparator.comparing(ResourceLoader::getFolderName));
        return loaders;
    }

    /** The settings of a class in schema order: those of its registrant parents first, then its own. */
    static List<Field> properties(Class<?> type) {
        List<Field> properties = new ArrayList<>();
        Class<?> parent = type.getSuperclass();
        while (parent != null && IrisRegistrant.class.isAssignableFrom(parent)) {
            addProperties(parent, properties);
            parent = parent.getSuperclass();
        }
        addProperties(type, properties);
        return properties;
    }

    private static void addProperties(Class<?> type, List<Field> properties) {
        for (Field field : type.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            if (!Modifier.isStatic(modifiers) && !Modifier.isFinal(modifiers) && !Modifier.isTransient(modifiers)) {
                field.setAccessible(true);
                properties.add(field);
            }
        }
    }

    private void add(Class<?> type) {
        if (type.isEnum()) {
            put(enums, type);
        } else if (type.getName().startsWith("art.arcane.") && !WITHOUT_SETTINGS.contains(type) && put(objects, type)) {
            for (Field field : properties(type)) {
                ArrayType list = field.getAnnotation(ArrayType.class);
                add(list == null ? field.getType() : list.type());
            }
        }
    }

    private static boolean put(SortedMap<String, Class<?>> types, Class<?> type) {
        Class<?> known = types.putIfAbsent(type.getSimpleName(), type);
        if (known != null && known != type) {
            throw new IllegalStateException("Two pack types are called " + type.getSimpleName() + ": " + known.getName() + " and " + type.getName());
        }
        return known == null;
    }
}
