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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Params named inside a written {@link ProceduralValue}, as {@code {"param": "height", "times": 0.5, "plus": 1}}. */
final class ParamReference {
    static final String PARAM = "param";
    static final String TIMES = "times";
    static final String PLUS = "plus";
    private static final String SHAPE = "shape";
    private static final Set<String> SCALED_ENDS = Set.of("min", "max", "from", "to");

    private ParamReference() {
    }

    static Set<String> namesIn(Object json) {
        Set<String> names = new TreeSet<>();
        collect(json, names);
        return names;
    }

    private static void collect(Object json, Set<String> names) {
        if (json instanceof Map<?, ?> object) {
            if (object.containsKey(PARAM)) {
                names.add(String.valueOf(object.get(PARAM)));
            }
            object.values().forEach(value -> collect(value, names));
        } else if (json instanceof List<?> list) {
            list.forEach(value -> collect(value, names));
        }
    }

    /** Whether the value is a single param multiplied by and added to numbers. */
    static boolean isPlain(Object json) {
        return json instanceof Map<?, ?> object && object.containsKey(PARAM)
                && (!object.containsKey(TIMES) || object.get(TIMES) instanceof Number) && (!object.containsKey(PLUS) || object.get(PLUS) instanceof Number);
    }

    static double numberOf(String param, Map<String, Double> params) {
        Double value = params.get(param);
        if (value == null) {
            throw new IllegalArgumentException("Unknown param " + param);
        }
        return value;
    }

    /** {@code json} with every param it names replaced by its number. */
    static Object fill(Object json, Map<String, Double> params) {
        if (json instanceof List<?> list) {
            List<Object> filled = new ArrayList<>(list.size());
            list.forEach(value -> filled.add(fill(value, params)));
            return filled;
        }
        if (!(json instanceof Map<?, ?> object)) {
            return json;
        }
        if (object.containsKey(PARAM)) {
            return referenced(object, params);
        }
        Map<Object, Object> filled = new LinkedHashMap<>();
        object.forEach((key, value) -> filled.put(key, fill(value, params)));
        return filled;
    }

    private static Object referenced(Map<?, ?> reference, Map<String, Double> params) {
        for (Object key : reference.keySet()) {
            if (!Set.of(PARAM, TIMES, PLUS).contains(key)) {
                throw new IllegalArgumentException("A param takes times and plus, not " + key);
            }
        }
        double value = numberOf(String.valueOf(reference.get(PARAM)), params);
        Object times = reference.containsKey(TIMES) ? fill(reference.get(TIMES), params) : ProceduralValue.DEFAULT_TIMES;
        Object plus = reference.containsKey(PLUS) ? fill(reference.get(PLUS), params) : ProceduralValue.DEFAULT_PLUS;
        if (plus instanceof Number added) {
            return scaled(times, value, added.doubleValue());
        }
        if (times instanceof Number factor) {
            return scaled(plus, 1, factor.doubleValue() * value);
        }
        throw new IllegalArgumentException("Only one of times and plus may be a range or a curve: " + reference);
    }

    /** A value of any form with every number it gives multiplied by {@code factor}, then {@code added} to. */
    private static Object scaled(Object value, double factor, double added) {
        return switch (value) {
            case Number number -> number.doubleValue() * factor + added;
            case List<?> list when !list.isEmpty() && list.getFirst() instanceof List<?> -> scaledKeyframes(list, factor, added);
            case List<?> range -> range.stream().map(end -> scaled(end, factor, added)).toList();
            case Map<?, ?> object -> scaledEnds(object, factor, added);
            default -> throw new IllegalArgumentException("A param is multiplied by a value, not " + value);
        };
    }

    private static List<Object> scaledKeyframes(List<?> keyframes, double factor, double added) {
        List<Object> scaled = new ArrayList<>(keyframes.size());
        for (Object keyframe : keyframes) {
            scaled.add(keyframe instanceof List<?> pair && pair.size() == 2
                    ? List.of(pair.getFirst(), scaled(pair.getLast(), factor, added)) : keyframe);
        }
        return scaled;
    }

    private static Map<Object, Object> scaledEnds(Map<?, ?> object, double factor, double added) {
        Map<Object, Object> scaled = new LinkedHashMap<>(object);
        if (object.containsKey(SHAPE)) {
            scaled.putIfAbsent("from", ProceduralValue.DEFAULT_FROM);
            scaled.putIfAbsent("to", ProceduralValue.DEFAULT_TO);
        }
        scaled.replaceAll((key, value) -> SCALED_ENDS.contains(key) ? scaled(value, factor, added) : value);
        return scaled;
    }
}
