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

package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.procedural.ProceduralVariants;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Puts the numbers a variant's params came to into a recipe. Only what leads to a param is copied; all variants share the rest. */
final class ParamFiller {
    private static final String RECIPE_PACKAGE = ProceduralVariants.class.getPackageName() + ".";
    private static final ClassValue<List<Field>> SETTINGS = new ClassValue<>() {
        @Override
        protected List<Field> computeValue(Class<?> type) {
            List<Field> settings = new ArrayList<>();
            for (Class<?> declaring = type; declaring != Object.class; declaring = declaring.getSuperclass()) {
                for (Field field : declaring.getDeclaredFields()) {
                    if (!Modifier.isStatic(field.getModifiers()) && !Modifier.isTransient(field.getModifiers())) {
                        field.setAccessible(true);
                        settings.add(field);
                    }
                }
            }
            return List.copyOf(settings);
        }
    };

    /** One setting that leads to a param. */
    private interface Slot {
        Object filled(Map<String, Double> params);
    }

    private final ProceduralObject recipe;
    private final Slot slot;

    ParamFiller(ProceduralObject recipe) {
        this.recipe = recipe;
        this.slot = slotOf(recipe);
    }

    /** The recipe itself when none of its settings names a param. */
    ProceduralObject filled(Map<String, Double> params) {
        return slot == null ? recipe : (ProceduralObject) slot.filled(params);
    }

    /** Null when nothing in the setting names a param. */
    private static Slot slotOf(Object setting) {
        if (setting instanceof ProceduralValue value) {
            return value.params().isEmpty() ? null : value::with;
        }
        if (setting instanceof List<?> list) {
            return slotOf(list);
        }
        if (setting == null || setting instanceof Enum<?> || !setting.getClass().getName().startsWith(RECIPE_PACKAGE)) {
            return null;
        }
        List<Field> fields = new ArrayList<>();
        List<Slot> slots = new ArrayList<>();
        for (Field field : SETTINGS.get(setting.getClass())) {
            Slot slot = field.getType().isPrimitive() ? null : slotOf(read(field, setting));
            if (slot != null) {
                fields.add(field);
                slots.add(slot);
            }
        }
        if (slots.isEmpty()) {
            return null;
        }
        Constructor<?> constructor = constructorOf(setting.getClass());
        Field[] filled = fields.toArray(Field[]::new);
        Slot[] with = slots.toArray(Slot[]::new);
        Field[] shared = SETTINGS.get(setting.getClass()).stream().filter(field -> !fields.contains(field)).toArray(Field[]::new);
        return params -> copy(setting, constructor, shared, filled, with, params);
    }

    private static Constructor<?> constructorOf(Class<?> type) {
        try {
            Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor;
        } catch (NoSuchMethodException missing) {
            throw new IllegalStateException("Can not copy " + type.getName(), missing);
        }
    }

    private static Slot slotOf(List<?> list) {
        Slot[] slots = list.stream().map(ParamFiller::slotOf).toArray(Slot[]::new);
        return Arrays.stream(slots).allMatch(Objects::isNull) ? null : params -> {
            List<Object> copy = new ArrayList<>(list);
            for (int index = 0; index < slots.length; index++) {
                if (slots[index] != null) {
                    copy.set(index, slots[index].filled(params));
                }
            }
            return copy;
        };
    }

    private static Object copy(Object setting, Constructor<?> constructor, Field[] shared, Field[] filled, Slot[] slots, Map<String, Double> params) {
        try {
            Object copy = constructor.newInstance();
            for (Field field : shared) {
                field.set(copy, field.get(setting));
            }
            for (int index = 0; index < filled.length; index++) {
                filled[index].set(copy, slots[index].filled(params));
            }
            return copy;
        } catch (ReflectiveOperationException unreadable) {
            throw new IllegalStateException("Can not copy " + setting.getClass().getName(), unreadable);
        }
    }

    private static Object read(Field field, Object owner) {
        try {
            return field.get(owner);
        } catch (IllegalAccessException unreadable) {
            throw new IllegalStateException("Can not read " + field, unreadable);
        }
    }
}
