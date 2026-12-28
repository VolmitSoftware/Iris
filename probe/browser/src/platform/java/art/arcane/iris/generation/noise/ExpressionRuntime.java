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

package art.arcane.iris.generation.noise;

import art.arcane.iris.generation.runtime.SeedTable;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import com.dfsek.paralithic.Expression;
import com.dfsek.paralithic.eval.TreeExpression;
import com.dfsek.paralithic.functions.dynamic.Context;
import com.dfsek.paralithic.functions.dynamic.DynamicFunction;
import com.dfsek.paralithic.node.Statefulness;

import java.util.Optional;

/**
 * The original has every expression compiled to a class. Here a tree stands in for that class on the plane, and a
 * {@link Formula} in space, where the same expressions are read at every height.
 */
public final class ExpressionRuntime {
    private static final int SEED_CAPACITY = 8;
    private static final int PAST_VALUE_BITS = 10;
    private static final RNG ANY_SEED = new RNG(0L);
    /** Per past value the expression, seed and point it was read for. No expression has the number 0. */
    private static final long[] PAST_KEYS = new long[5 << PAST_VALUE_BITS];
    private static final double[] PAST_VALUES = new double[1 << PAST_VALUE_BITS];
    private static long expressions;

    private final long id = ++expressions;
    private final IrisExpression expression;
    private final NoiseRuntime runtime;
    private final VariableRuntime[] variables;
    private final Expression parsed;
    private final SeedTable<ProceduralStream<Double>> streams;
    private final SeedTable<Optional<Formula>> formulas;
    private ExpressionTraits traits;

    public ExpressionRuntime(IrisExpression expression, NoiseRuntime runtime) {
        this.expression = expression;
        this.runtime = runtime;
        this.variables = expression.getVariables().stream()
                .map(variable -> new VariableRuntime(variable, runtime))
                .toArray(VariableRuntime[]::new);
        this.parsed = expression.parse(function -> new FunctionRuntime(function, runtime));
        this.streams = new SeedTable<>(SEED_CAPACITY, seed -> {
            RNG streamRng = new RNG(seed);
            return ProceduralStream.of((x, z) -> evaluate(streamRng, x, z),
                    (x, y, z) -> evaluate(streamRng, x, y, z), Interpolated.DOUBLE);
        });
        this.formulas = new SeedTable<>(SEED_CAPACITY, this::formula);
    }

    public ProceduralStream<Double> stream(RNG rng) {
        return streams.get(rng.getSeed());
    }

    public double evaluate(RNG rng, double x, double z) {
        return evaluate(rng, true, x, z, -1D);
    }

    public double evaluate(RNG rng, double x, double y, double z) {
        return evaluate(rng, false, x, y, z);
    }

    /** What this expression is at a point, as a part of the formula of another. */
    int addTo(FormulaBuilder formula, RNG caller, boolean planar, int x, int y, int z) {
        if (!traits().repeatable() || !(parsed instanceof TreeExpression tree)) {
            throw new FormulaBuilder.Unsuited();
        }
        RNG rng = traits().seedFree() ? ANY_SEED : caller;
        int[] inputs = new int[variables.length + 3];
        for (int index = 0; index < variables.length; index++) {
            inputs[index] = variables[index].addTo(formula, rng, planar, x, y, z);
        }
        inputs[variables.length] = x;
        inputs[variables.length + 1] = y;
        inputs[variables.length + 2] = z;
        return formula.node(tree.root(), inputs, rng);
    }

    private double evaluate(RNG caller, boolean planar, double x, double y, double z) {
        ExpressionTraits known = traits();
        RNG rng = known.seedFree() ? ANY_SEED : caller;
        if (!known.repeatable() || isPlainFormula()) {
            return compute(rng, planar, x, y, z);
        }
        long owner = planar ? -id : id;
        long seed = rng.getSeed();
        long keyX = Double.doubleToRawLongBits(x);
        long keyY = known.ignoresY() ? 0L : Double.doubleToRawLongBits(y);
        long keyZ = Double.doubleToRawLongBits(z);
        int entry = pastEntry(owner, seed, keyX, keyY, keyZ);
        int key = entry * 5;
        if (PAST_KEYS[key] == owner && PAST_KEYS[key + 1] == seed && PAST_KEYS[key + 2] == keyX && PAST_KEYS[key + 3] == keyY
                && PAST_KEYS[key + 4] == keyZ) {
            return PAST_VALUES[entry];
        }
        double value = compute(rng, planar, x, y, z);
        PAST_KEYS[key] = owner;
        PAST_KEYS[key + 1] = seed;
        PAST_KEYS[key + 2] = keyX;
        PAST_KEYS[key + 3] = keyY;
        PAST_KEYS[key + 4] = keyZ;
        PAST_VALUES[entry] = value;
        return value;
    }

    /** A planar sample hands its two coordinates to x and y, and -1 to z. */
    private double compute(RNG rng, boolean planar, double x, double y, double z) {
        if (!planar) {
            Optional<Formula> formula = formulas.get(rng.getSeed());
            if (formula.isPresent()) {
                return formula.get().evaluate(x, y, z);
            }
        }
        double[] arguments = new double[3 + variables.length];
        int index = 0;
        for (VariableRuntime variable : variables) {
            arguments[index++] = planar ? variable.value(rng, x, y) : variable.value(rng, x, y, z);
        }
        arguments[index++] = x;
        arguments[index++] = y;
        arguments[index] = z;
        return parsed.evaluate(new FunctionContext(rng), arguments);
    }

    // Whatever goes wrong here goes wrong again, with its own message, where the value is asked for.
    private Optional<Formula> formula(long seed) {
        try {
            return Optional.of(FormulaBuilder.of(this, new RNG(seed)));
        } catch (RuntimeException unsuited) {
            return Optional.empty();
        }
    }

    // Read with the first sample, since the files an expression names are not loaded before.
    private ExpressionTraits traits() {
        if (traits == null) {
            traits = ExpressionTraits.of(expression, runtime);
        }
        return traits;
    }

    // Arithmetic on the coordinates alone is cheaper than a look at past values.
    private boolean isPlainFormula() {
        return variables.length == 0 && expression.getFunctions().isEmpty();
    }

    private static int pastEntry(long owner, long seed, long x, long y, long z) {
        long hash = owner * 0x9E3779B97F4A7C15L ^ seed;
        hash = (hash ^ x) * 0xC2B2AE3D27D4EB4FL;
        hash = (hash ^ (hash >>> 32) ^ y) * 0x165667B19E3779F9L;
        hash = (hash ^ (hash >>> 32) ^ z) * 0xFF51AFD7ED558CCDL;
        return (int) (hash >>> (Long.SIZE - PAST_VALUE_BITS));
    }

    private record FunctionContext(RNG rng) implements Context {
    }

    static final class FunctionRuntime implements DynamicFunction {
        private final IrisExpressionFunction function;
        private final NoiseRuntime runtime;
        private final SeedTable<CNG> styles;
        private ProceduralStream<Double> engineStream;

        private FunctionRuntime(IrisExpressionFunction function, NoiseRuntime runtime) {
            this.function = function;
            this.runtime = runtime;
            this.styles = new SeedTable<>(SEED_CAPACITY, seed -> function.getStyleValue().create(seed, runtime));
        }

        CNG style(RNG rng) {
            if (function.getEngineStreamValue() != null || function.getStyleValue() == null) {
                throw new FormulaBuilder.Unsuited();
            }
            return styles.get(rng.getSeed());
        }

        @Override
        public int getArgNumber() {
            return function.argumentCount();
        }

        @Override
        public Statefulness statefulness() {
            return Statefulness.STATEFUL;
        }

        @Override
        public double eval(double... arguments) {
            return 0D;
        }

        @Override
        public double eval(Context context, double... arguments) {
            if (function.getEngineStreamValue() != null) {
                if (engineStream == null) {
                    engineStream = runtime.engineStream(function.getEngineStreamValue(), "function '" + function.getName() + "'");
                }
                return engineStream.get(arguments[0], arguments[1]);
            }
            return function.getStyleValue() == null ? Double.NaN
                    : styles.get(((FunctionContext) context).rng().getSeed()).noise(arguments);
        }
    }

    private static final class VariableRuntime {
        private final IrisExpressionLoad variable;
        private final NoiseRuntime runtime;
        private final SeedTable<CNG> styles;
        private ProceduralStream<Double> engineStream;
        private Double engineValue;

        private VariableRuntime(IrisExpressionLoad variable, NoiseRuntime runtime) {
            this.variable = variable;
            this.runtime = runtime;
            this.styles = new SeedTable<>(SEED_CAPACITY,
                    seed -> variable.getStyleValue().createNoCache(new RNG(seed), runtime));
        }

        private int addTo(FormulaBuilder formula, RNG rng, boolean planar, int x, int y, int z) {
            if (isRead()) {
                throw new FormulaBuilder.Unsuited();
            }
            if (variable.getStyleValue() == null) {
                return formula.constant(variable.getStaticValue());
            }
            CNG style = styles.get(rng.getSeed());
            return planar ? formula.noise(style, x, y) : formula.noise(style, x, y, z);
        }

        private boolean isRead() {
            return variable.getEngineValue() != null || variable.getEngineStreamValue() != null;
        }

        private double value(RNG rng, double x, double z) {
            return isRead() ? read(x, z)
                    : variable.getStyleValue() == null ? variable.getStaticValue() : styles.get(rng.getSeed()).noise(x, z);
        }

        private double value(RNG rng, double x, double y, double z) {
            return isRead() ? read(x, z)
                    : variable.getStyleValue() == null ? variable.getStaticValue() : styles.get(rng.getSeed()).noise(x, y, z);
        }

        private double read(double x, double z) {
            if (variable.getEngineValue() != null) {
                if (engineValue == null) {
                    engineValue = runtime.engineValue(variable.getEngineValue(), user());
                }
                return engineValue;
            }
            if (engineStream == null) {
                engineStream = runtime.engineStream(variable.getEngineStreamValue(), user());
            }
            return engineStream.get(x, z);
        }

        private String user() {
            return "variable '" + variable.getName() + "'";
        }
    }
}
