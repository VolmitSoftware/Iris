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
import art.arcane.iris.generation.procedural.part.ProceduralObject;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.volmlib.util.documentation.Description;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Set;

/** Finds the first number of a recipe outside the limits of its setting. A number from a param has none until a variant is drawn. */
final class RecipeLimits {
    private static final Set<String> PACKAGES = Set.of(ProceduralObject.class.getPackageName(), BuiltPart.class.getPackageName());

    private RecipeLimits() {
    }

    /** Throws an {@link IllegalArgumentException} that says where the number is and what it must be. */
    static void check(ProceduralObject recipe) {
        settings(recipe, "");
    }

    private static void settings(Object holder, String path) {
        for (Field field : holder.getClass().getDeclaredFields()) {
            if (field.isAnnotationPresent(Description.class)) {
                value(read(holder, field), field, path.isEmpty() ? field.getName() : path + "." + field.getName());
            }
        }
    }

    private static void value(Object value, Field field, String path) {
        switch (value) {
            case null -> {
            }
            case ProceduralValue rolled -> {
                if (rolled.params().isEmpty()) {
                    require(path, NumberLimits.problem(field, rolled.lowest(), rolled.highest()));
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
            field.setAccessible(true);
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
