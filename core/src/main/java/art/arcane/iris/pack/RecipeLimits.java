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

package art.arcane.iris.pack;

import art.arcane.iris.generation.procedural.built.BuiltPart;
import art.arcane.iris.generation.procedural.part.ProceduralCondition;
import art.arcane.iris.generation.procedural.part.ProceduralObject;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.volmlib.util.documentation.Description;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Finds the first number of a recipe outside the limits of its setting. A number from a param has none until a variant is drawn. */
final class RecipeLimits {
    private static final Set<String> PACKAGES = Set.of(ProceduralObject.class.getPackageName(), BuiltPart.class.getPackageName());

    private static final ClassValue<Field[]> SETTINGS = new ClassValue<>() {
        @Override
        protected Field[] computeValue(Class<?> type) {
            Field[] fields = Arrays.stream(type.getDeclaredFields())
                    .filter(field -> field.isAnnotationPresent(Description.class))
                    .filter(field -> field.getType() != String.class && field.getType() != boolean.class
                            && field.getType() != Boolean.class && !field.getType().isEnum())
                    .toArray(Field[]::new);
            for (Field field : fields) {
                field.setAccessible(true);
            }
            return fields;
        }
    };

    private final Set<String> params = new HashSet<>();
    private final Set<String> themes = new HashSet<>();

    private RecipeLimits() {
    }

    /** Collect names on the same walk that checks numeric limits. */
    static RecipeLimits check(ProceduralObject recipe) {
        RecipeLimits limits = new RecipeLimits();
        limits.settings(recipe, "");
        return limits;
    }

    boolean namesKnown(Set<String> declaredParams, Set<String> declaredThemes) {
        return declaredParams.containsAll(params) && declaredThemes.containsAll(themes);
    }

    private void settings(Object holder, String path) {
        if (holder instanceof ProceduralCondition when) {
            if (!when.param().isBlank()) {
                params.add(when.param());
            }
            if (!when.theme().isBlank()) {
                themes.add(when.theme());
            }
        }
        for (Field field : SETTINGS.get(holder.getClass())) {
            Object setting = read(holder, field);
            if (setting != null && !(setting instanceof List<?> list && list.isEmpty())) {
                value(setting, field, path.isEmpty() ? field.getName() : path + "." + field.getName());
            }
        }
    }

    private void value(Object value, Field field, String path) {
        switch (value) {
            case null -> {
            }
            case ProceduralValue rolled -> {
                Set<String> names = rolled.params();
                if (names.isEmpty()) {
                    require(path, NumberLimits.problem(field, rolled.lowest(), rolled.highest()));
                } else {
                    params.addAll(names);
                }
            }
            case Number number -> require(path, NumberLimits.problem(field, number.doubleValue(), number.doubleValue()));
            case List<?> list -> {
                for (int index = 0; index < list.size(); index++) {
                    value(list.get(index), field, path + "[" + index + "]");
                }
            }
            default -> {
                if (!(value instanceof Enum<?>) && PACKAGES.contains(value.getClass().getPackageName())) {
                    settings(value, path);
                }
            }
        }
    }

    private static Object read(Object holder, Field field) {
        try {
            return field.get(holder);
        } catch (IllegalAccessException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static void require(String path, String problem) {
        if (problem != null) {
            throw new IllegalArgumentException(path + " " + problem);
        }
    }
}
