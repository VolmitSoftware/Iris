/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.documentation.Description;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.TypeAdapter;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * A number a pack author may write as a constant ({@code 5}), a random range ({@code [3, 8]} or
 * {@code {"min": 3, "max": 8}}), a curve of keyframes ({@code [[0, 1], [0.6, 0.8], [1, 0.2]]}) or a named curve
 * ({@code {"shape": "power", "exponent": 3, "from": 0, "to": 1}}). Each field says what a curve runs over. Any of these
 * numbers may name one of the object's params instead ({@code {"param": "height", "times": 0.5, "plus": 1}}).
 */
@Description("A number, a [min, max] range rolled once per use, or a curve: [[t, value], ...] keyframes or {\"shape\": ..., \"from\": ..., \"to\": ...}. {\"param\": \"height\", \"times\": 0.5, \"plus\": 1} takes one of the object's params.")
@JsonAdapter(ProceduralValue.Adapter.class)
public final class ProceduralValue {
    /** Where a curve starts and ends unless it says so. */
    public static final double DEFAULT_FROM = 0;
    public static final double DEFAULT_TO = 1;
    /** What a param is multiplied by and what is added to it unless the value says so. */
    public static final double DEFAULT_TIMES = 1;
    public static final double DEFAULT_PLUS = 0;
    /** The constants most settings have; a pack holds hundreds of thousands of them. */
    private static final ProceduralValue[] WHOLE_NUMBERS = IntStream.rangeClosed(0, 16)
            .mapToObj(value -> new ProceduralValue(null, new Constant(value))).toArray(ProceduralValue[]::new);
    private static final ProceduralValue LINEAR = Forms.read(Map.of(Forms.SHAPE, CurveShape.LINEAR.key()));

    /** The JSON of a value that {@link #form} does not tell all about; null for the others. */
    private final Object written;
    private final Form form;

    private ProceduralValue(Object written, Form form) {
        this.written = written;
        this.form = form;
    }

    public static ProceduralValue constant(double value) {
        int whole = (int) value;
        return whole >= 0 && whole < WHOLE_NUMBERS.length && Double.compare(whole, value) == 0 ? WHOLE_NUMBERS[whole]
                : new ProceduralValue(null, new Constant(value));
    }

    public static ProceduralValue range(double min, double max) {
        return new ProceduralValue(null, new Range(min, max));
    }

    /** As much as the way along it: 0 at the start, 1 at the end. */
    static ProceduralValue linear() {
        return LINEAR;
    }

    /** This value with its params filled in. */
    ProceduralValue with(Map<String, Double> params) {
        return switch (form) {
            case Reference reference -> constant(reference.of(params));
            case Unbound ignored -> Forms.read(ParamReference.fill(written, params));
            default -> this;
        };
    }

    /** The params this value takes numbers from. */
    public Set<String> params() {
        return form instanceof WithParams open ? open.params() : Set.of();
    }

    /** This value with any range rolled once, so a curve or constant is all that is left. */
    public ProceduralValue fix(RNG rng) {
        if (form instanceof Range range) {
            return constant(range.roll(rng));
        }
        return this;
    }

    /** The value at {@code t}, from 0 to 1; a range gives its middle, so fix it first to roll it. */
    public double at(double t) {
        return form.at(Math.max(0, Math.min(1, t)));
    }

    /** What a roll of {@code roll}, from 0 to 1, gives: that far along a range or a curve. */
    double rolled(double roll) {
        return form instanceof Range range ? range.min() + (range.max() - range.min()) * roll : form.at(roll);
    }

    /** Like {@link #rolled}, with every whole number of a range as likely as the others. */
    double rolledWhole(double roll) {
        if (form instanceof Range range) {
            double least = Math.ceil(Math.min(range.min(), range.max()));
            double most = Math.max(least, Math.floor(Math.max(range.min(), range.max())));
            return Math.min(most, least + Math.floor(roll * (most - least + 1)));
        }
        return Math.round(form.at(roll));
    }

    /** Whether every number this value can give lies in the stretch; a value with params always may. */
    public boolean within(double lowest, double highest) {
        return switch (form) {
            case Constant constant -> constant.value() >= lowest && constant.value() <= highest;
            case Range range -> Math.min(range.min(), range.max()) >= lowest && Math.max(range.min(), range.max()) <= highest;
            case Keyframes keys -> Arrays.stream(keys.values()).allMatch(value -> value >= lowest && value <= highest);
            case Shape curve -> Math.min(curve.from(), curve.to()) >= lowest && Math.max(curve.from(), curve.to()) <= highest;
            case WithParams ignored -> true;
        };
    }

    /** The value at {@code t}, with a range rolled with {@code rng}. */
    public double sample(RNG rng, double t) {
        return fix(rng).at(t);
    }

    /** The highest value {@link #sample} can give at the start of a curve. */
    double highestAtStart() {
        return form instanceof Range range ? Math.max(range.min(), range.max()) : form.at(0);
    }

    public boolean isCurve() {
        return form instanceof Keyframes || form instanceof Shape;
    }

    /** The lowest value this can give; no bound for a value with params. */
    public double lowest() {
        return switch (form) {
            case Constant constant -> constant.value();
            case Range range -> Math.min(range.min(), range.max());
            case Keyframes keyframes -> Arrays.stream(keyframes.values()).min().orElse(0);
            case Shape shape -> Math.min(shape.from(), shape.to());
            case WithParams ignored -> Double.NEGATIVE_INFINITY;
        };
    }

    /** The highest value this can give; no bound for a value with params. */
    public double highest() {
        return switch (form) {
            case Constant constant -> constant.value();
            case Range range -> Math.max(range.min(), range.max());
            case Keyframes keyframes -> Arrays.stream(keyframes.values()).max().orElse(0);
            case Shape shape -> Math.max(shape.from(), shape.to());
            case WithParams ignored -> Double.POSITIVE_INFINITY;
        };
    }

    @Override
    public String toString() {
        return written().toString();
    }

    private Object written() {
        return written == null ? form.written() : written;
    }

    private sealed interface Form permits Constant, Range, Keyframes, Shape, WithParams {
        double at(double t);

        /** The shortest JSON for it; null when it can not tell. */
        default Object written() {
            return null;
        }
    }

    private record Constant(double value) implements Form {
        @Override
        public double at(double t) {
            return value;
        }

        @Override
        public Object written() {
            return value;
        }
    }

    private record Range(double min, double max) implements Form {
        double roll(RNG rng) {
            return min == max ? min : rng.d(Math.min(min, max), Math.max(min, max));
        }

        @Override
        public double at(double t) {
            return (min + max) / 2;
        }

        @Override
        public Object written() {
            return List.of(min, max);
        }
    }

    private record Keyframes(double[] times, double[] values) implements Form {
        @Override
        public double at(double t) {
            if (t <= times[0]) {
                return values[0];
            }
            for (int i = 1; i < times.length; i++) {
                if (t <= times[i]) {
                    double span = times[i] - times[i - 1];
                    double blend = span <= 0 ? 1 : (t - times[i - 1]) / span;
                    return values[i - 1] + (values[i] - values[i - 1]) * blend;
                }
            }
            return values[values.length - 1];
        }

        @Override
        public Object written() {
            return IntStream.range(0, times.length).mapToObj(key -> List.of(times[key], values[key])).toList();
        }
    }

    private record Shape(CurveShape shape, double from, double to, Map<?, ?> parameters) implements Form {
        @Override
        public double at(double t) {
            return from + (to - from) * shape.at(t, parameters);
        }
    }

    /** A value that has no number before its params have one. */
    private sealed interface WithParams extends Form permits Reference, Unbound {
        Set<String> params();

        @Override
        default double at(double t) {
            throw new IllegalArgumentException("Unknown param " + String.join(", ", params()));
        }
    }

    /** One param, multiplied and added to: what nearly every value with params is. */
    private record Reference(String param, double times, double plus) implements WithParams {
        double of(Map<String, Double> numbers) {
            return ParamReference.numberOf(param, numbers) * times + plus;
        }

        @Override
        public Set<String> params() {
            return Set.of(param);
        }

        @Override
        public Object written() {
            Map<String, Object> json = new LinkedHashMap<>();
            json.put(ParamReference.PARAM, param);
            if (times != DEFAULT_TIMES) {
                json.put(ParamReference.TIMES, times);
            }
            if (plus != DEFAULT_PLUS) {
                json.put(ParamReference.PLUS, plus);
            }
            return json;
        }
    }

    private record Unbound(Set<String> params) implements WithParams {
    }

    /** The named curves, each running from 0 at t = 0 toward 1, stretched between a value's from and to. */
    public enum CurveShape {
        LINEAR(List.of()) {
            @Override
            double at(double t, Map<?, ?> p) {
                return t;
            }
        },
        SMOOTH(List.of()) {
            @Override
            double at(double t, Map<?, ?> p) {
                return t * t * (3 - 2 * t);
            }
        },
        POWER(List.of(new Parameter("exponent", 2))) {
            @Override
            double at(double t, Map<?, ?> p) {
                return Math.pow(t, parameter(p, "exponent"));
            }
        },
        SIGMOID(List.of(new Parameter("steepness", 10), new Parameter("mid", 0.5))) {
            @Override
            double at(double t, Map<?, ?> p) {
                return 1 / (1 + Math.exp(-parameter(p, "steepness") * (t - parameter(p, "mid"))));
            }
        },
        BELL(List.of(new Parameter("mid", 0.5), new Parameter("width", 0.15))) {
            @Override
            double at(double t, Map<?, ?> p) {
                double spread = Math.max(1e-6, parameter(p, "width"));
                return Math.exp(-0.5 * Math.pow((t - parameter(p, "mid")) / spread, 2));
            }
        },
        PERIODIC(List.of(new Parameter("periods", 4), new Parameter("sharpness", 8))) {
            @Override
            double at(double t, Map<?, ?> p) {
                double wave = Math.max(0, Math.sin(2 * Math.PI * t * parameter(p, "periods")));
                return Math.pow(wave, parameter(p, "sharpness"));
            }
        },
        SINE(List.of(new Parameter("periods", 1))) {
            @Override
            double at(double t, Map<?, ?> p) {
                return 0.5 + 0.5 * Math.sin(2 * Math.PI * t * parameter(p, "periods"));
            }
        };

        private final List<Parameter> parameters;

        CurveShape(List<Parameter> parameters) {
            this.parameters = parameters;
        }

        abstract double at(double t, Map<?, ?> parameters);

        /** What shapes this curve beyond its from and to, each with the value it has unless the curve sets it. */
        public List<Parameter> parameters() {
            return parameters;
        }

        /** As a value writes it, like {@code power}. */
        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        final double parameter(Map<?, ?> written, String name) {
            if (written.containsKey(name)) {
                return Forms.number(written.get(name), name);
            }
            return parameters.stream().filter(parameter -> parameter.name().equals(name)).findFirst().orElseThrow().fallback();
        }

        public record Parameter(String name, double fallback) {
        }
    }

    /** Reads the forms a pack writes and writes a value back exactly as it was read. */
    static final class Adapter extends TypeAdapter<ProceduralValue> {
        private static final Gson PLAIN = new Gson();

        @Override
        public ProceduralValue read(JsonReader in) {
            Object json = PLAIN.fromJson(JsonParser.parseReader(in), Object.class);
            try {
                return Forms.read(json);
            } catch (IllegalArgumentException invalid) {
                throw new JsonParseException(invalid.getMessage(), invalid);
            }
        }

        @Override
        public void write(JsonWriter out, ProceduralValue value) throws IOException {
            JsonElement written = PLAIN.toJsonTree(value.written());
            PLAIN.toJson(written, out);
        }
    }

    static final class Forms {
        private static final String SHAPE = "shape";
        private static final String MIN = "min";
        private static final String MAX = "max";
        private static final String FROM = "from";
        private static final String TO = "to";

        static ProceduralValue read(Object json) {
            Set<String> params = ParamReference.namesIn(json);
            if (params.isEmpty()) {
                Form form = formOf(json);
                return form instanceof Constant constant ? constant(constant.value())
                        : new ProceduralValue(json.equals(form.written()) ? null : json, form);
            }
            Map<String, Double> anything = new HashMap<>();
            params.forEach(name -> anything.put(name, 1D));
            formOf(ParamReference.fill(json, anything));
            return ParamReference.isPlain(json) ? reference((Map<?, ?>) json) : new ProceduralValue(json, new Unbound(params));
        }

        private static ProceduralValue reference(Map<?, ?> json) {
            Reference reference = new Reference(String.valueOf(json.get(ParamReference.PARAM)).intern(),
                    json.containsKey(ParamReference.TIMES) ? number(json.get(ParamReference.TIMES), ParamReference.TIMES) : DEFAULT_TIMES,
                    json.containsKey(ParamReference.PLUS) ? number(json.get(ParamReference.PLUS), ParamReference.PLUS) : DEFAULT_PLUS);
            return new ProceduralValue(json.toString().equals(reference.written().toString()) ? null : json, reference);
        }

        private static Form formOf(Object json) {
            return switch (json) {
                case Number number -> new Constant(number.doubleValue());
                case List<?> list -> listForm(list);
                case Map<?, ?> object when object.containsKey(SHAPE) -> shapeForm(object);
                case Map<?, ?> object when object.containsKey(MIN) && object.containsKey(MAX) ->
                        new Range(number(object.get(MIN), MIN), number(object.get(MAX), MAX));
                case Map<?, ?> object -> throw new IllegalArgumentException("A value needs min and max, or a shape: " + object);
                default -> throw new IllegalArgumentException("A value is a number, a [min, max] range or a curve, not " + json);
            };
        }

        private static Form listForm(List<?> list) {
            if (list.isEmpty()) {
                throw new IllegalArgumentException("A value can not be an empty list");
            }
            if (list.getFirst() instanceof Number) {
                if (list.size() != 2) {
                    throw new IllegalArgumentException("A range is written [min, max]: " + list);
                }
                return new Range(number(list.get(0), MIN), number(list.get(1), MAX));
            }
            return keyframes(list);
        }

        private static Form keyframes(List<?> list) {
            List<double[]> keys = new ArrayList<>();
            for (Object key : list) {
                if (!(key instanceof List<?> pair) || pair.size() != 2) {
                    throw new IllegalArgumentException("A keyframe is written [t, value]: " + key);
                }
                keys.add(new double[]{number(pair.get(0), "t"), number(pair.get(1), "value")});
            }
            keys.sort((a, b) -> Double.compare(a[0], b[0]));
            double[] times = new double[keys.size()];
            double[] values = new double[keys.size()];
            for (int i = 0; i < keys.size(); i++) {
                times[i] = keys.get(i)[0];
                values[i] = keys.get(i)[1];
            }
            return new Keyframes(times, values);
        }

        private static Form shapeForm(Map<?, ?> object) {
            String name = String.valueOf(object.get(SHAPE)).toUpperCase(Locale.ROOT);
            CurveShape shape;
            try {
                shape = CurveShape.valueOf(name);
            } catch (IllegalArgumentException unknown) {
                throw new IllegalArgumentException("Unknown curve shape " + name.toLowerCase(Locale.ROOT));
            }
            double from = object.containsKey(FROM) ? number(object.get(FROM), FROM) : DEFAULT_FROM;
            double to = object.containsKey(TO) ? number(object.get(TO), TO) : DEFAULT_TO;
            return new Shape(shape, from, to, object);
        }

        static double number(Object written, String name) {
            if (written instanceof Number number) {
                return number.doubleValue();
            }
            throw new IllegalArgumentException(name + " needs a number, not " + written);
        }
    }
}
