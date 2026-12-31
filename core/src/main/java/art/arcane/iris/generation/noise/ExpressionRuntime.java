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

package art.arcane.iris.generation.noise;

import art.arcane.iris.generation.runtime.SeedTable;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import com.dfsek.paralithic.Expression;
import com.dfsek.paralithic.functions.dynamic.Context;
import com.dfsek.paralithic.functions.dynamic.DynamicFunction;
import com.dfsek.paralithic.node.Statefulness;
import lombok.NonNull;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * An {@link IrisExpression} parsed for one runtime scope: its functions and variables read that scope's engine
 * streams and seeded styles, so the parsed expression belongs to the scope and not to the pack object.
 */
public final class ExpressionRuntime {
    private static final int SEED_CAPACITY = 8;
    // A palette expression can alternate between depth seeds on every column.
    private static final int RECENT_SEEDS = 8;
    private static final int MAX_RETAINED_EVALUATION_DEPTH = 8;
    private static final int MAX_RETAINED_ARGUMENTS = 256;
    private static final ThreadLocal<EvaluationScratch> EVALUATION_SCRATCH =
            ThreadLocal.withInitial(EvaluationScratch::new);
    private static final AtomicLong IDS = new AtomicLong();
    private static final RNG ANY_SEED = new RNG(0L);

    private final long id = IDS.incrementAndGet();
    private final IrisExpression expression;
    private final NoiseRuntime runtime;
    private final VariableRuntime[] variables;
    private final Expression parsed;
    private final SeedTable<ProceduralStream<Double>> streams;
    private volatile ExpressionTraits traits;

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

    private double evaluate(RNG caller, boolean planar, double x, double y, double z) {
        ExpressionTraits traits = traits();
        RNG rng = traits.seedFree() ? ANY_SEED : caller;
        EvaluationScratch scratch = EVALUATION_SCRATCH.get();
        if (!traits.repeatable() || isPlainFormula()) {
            return compute(scratch, rng, planar, x, y, z);
        }
        long owner = planar ? -id : id;
        long seed = rng.getSeed();
        long keyX = Double.doubleToRawLongBits(x);
        long keyY = traits.ignoresY() ? 0L : Double.doubleToRawLongBits(y);
        long keyZ = Double.doubleToRawLongBits(z);
        long[] past = scratch.past();
        int entry = EvaluationScratch.pastEntry(owner, seed, keyX, keyY, keyZ);
        if (past[entry] == owner && past[entry + 1] == seed && past[entry + 2] == keyX && past[entry + 3] == keyY
                && past[entry + 4] == keyZ) {
            return Double.longBitsToDouble(past[entry + 5]);
        }
        double value = compute(scratch, rng, planar, x, y, z);
        past[entry] = owner;
        past[entry + 1] = seed;
        past[entry + 2] = keyX;
        past[entry + 3] = keyY;
        past[entry + 4] = keyZ;
        past[entry + 5] = Double.doubleToRawLongBits(value);
        return value;
    }

    /** A planar sample hands its two coordinates to x and y, and -1 to z. */
    private double compute(EvaluationScratch scratch, RNG rng, boolean planar, double x, double y, double z) {
        double[] arguments = scratch.acquire(3 + variables.length);
        try {
            int index = 0;
            for (VariableRuntime variable : variables) {
                arguments[index++] = planar ? variable.value(rng, x, y) : variable.value(rng, x, y, z);
            }
            arguments[index++] = x;
            arguments[index++] = y;
            arguments[index] = z;
            return parsed.evaluate(new FunctionContext(rng), arguments);
        } finally {
            scratch.release();
        }
    }

    // Read with the first sample, since the files an expression names are not loaded before.
    private ExpressionTraits traits() {
        ExpressionTraits known = traits;
        if (known == null) {
            known = ExpressionTraits.of(expression, runtime);
            traits = known;
        }
        return known;
    }

    // Arithmetic on the coordinates alone is cheaper than a look at past values.
    private boolean isPlainFormula() {
        return variables.length == 0 && expression.getFunctions().isEmpty();
    }

    public record FunctionContext(@NonNull RNG rng) implements Context {
        @Override
        public boolean equals(Object o) {
            if (o == null || getClass() != o.getClass()) return false;
            FunctionContext that = (FunctionContext) o;
            return rng.getSeed() == that.rng.getSeed();
        }

        @Override
        public int hashCode() {
            return Long.hashCode(rng.getSeed());
        }
    }

    private static final class FunctionRuntime implements DynamicFunction {
        private final IrisExpressionFunction function;
        private final NoiseRuntime runtime;
        private final SeedTable<Provider> providers;

        private FunctionRuntime(IrisExpressionFunction function, NoiseRuntime runtime) {
            this.function = function;
            this.runtime = runtime;
            this.providers = new SeedTable<>(SEED_CAPACITY, RECENT_SEEDS, this::createProvider);
        }

        @Override
        public int getArgNumber() {
            return function.argumentCount();
        }

        @NotNull
        @Override
        public Statefulness statefulness() {
            return Statefulness.STATEFUL;
        }

        @Override
        public double eval(double... doubles) {
            return 0;
        }

        @Override
        public double eval(@Nullable Context raw, double... args) {
            FunctionContext context = Objects.requireNonNull((FunctionContext) raw, "Expression context");
            return providers.get(context.rng().getSeed()).eval(args);
        }

        private Provider createProvider(long seed) {
            if (function.getEngineStreamValue() != null) {
                ProceduralStream<Double> stream = runtime.engineStream(function.getEngineStreamValue(),
                        "function '" + function.getName() + "'");
                return coordinates -> stream.get(coordinates[0], coordinates[1]);
            }
            if (function.getStyleValue() != null) {
                return function.getStyleValue().create(seed, runtime)::noise;
            }
            return coordinates -> Double.NaN;
        }
    }

    @FunctionalInterface
    private interface Provider {
        double eval(double... args);
    }

    private static final class VariableRuntime {
        private final IrisExpressionLoad variable;
        private final NoiseRuntime runtime;
        private final SeedTable<CNG> styles;
        private volatile ProceduralStream<Double> engineStream;
        private volatile Double engineValue;

        private VariableRuntime(IrisExpressionLoad variable, NoiseRuntime runtime) {
            this.variable = variable;
            this.runtime = runtime;
            this.styles = new SeedTable<>(SEED_CAPACITY, RECENT_SEEDS,
                    seed -> variable.getStyleValue().createNoCache(new RNG(seed), runtime));
        }

        private double value(RNG rng, double x, double z) {
            if (variable.getEngineValue() != null) {
                return engineValue();
            }
            if (variable.getEngineStreamValue() != null) {
                return engineStream().get(x, z);
            }
            if (variable.getStyleValue() != null) {
                return styles.get(rng.getSeed()).noise(x, z);
            }
            return variable.getStaticValue();
        }

        private double value(RNG rng, double x, double y, double z) {
            if (variable.getEngineValue() != null) {
                return engineValue();
            }
            if (variable.getEngineStreamValue() != null) {
                return engineStream().get(x, z);
            }
            if (variable.getStyleValue() != null) {
                return styles.get(rng.getSeed()).noise(x, y, z);
            }
            return variable.getStaticValue();
        }

        private double engineValue() {
            Double value = engineValue;
            if (value == null) {
                value = runtime.engineValue(variable.getEngineValue(), user());
                engineValue = value;
            }
            return value;
        }

        private ProceduralStream<Double> engineStream() {
            ProceduralStream<Double> stream = engineStream;
            if (stream == null) {
                stream = runtime.engineStream(variable.getEngineStreamValue(), user());
                engineStream = stream;
            }
            return stream;
        }

        private String user() {
            return "variable '" + variable.getName() + "'";
        }
    }

    private static final class EvaluationScratch {
        private static final int PAST_VALUE_BITS = 10;
        private static final int LONGS_PER_PAST_VALUE = 6;
        private final double[][] retained = new double[MAX_RETAINED_EVALUATION_DEPTH][];
        private long[] past;
        private int depth;

        private double[] acquire(int length) {
            double[] arguments;
            if (depth >= retained.length || length > MAX_RETAINED_ARGUMENTS) {
                arguments = new double[length];
            } else {
                arguments = retained[depth];
                if (arguments == null || arguments.length != length) {
                    arguments = new double[length];
                    retained[depth] = arguments;
                }
            }
            depth++;
            return arguments;
        }

        private void release() {
            depth--;
        }

        /** Per past value the expression, seed and point it was read for, then the value. No expression has the number 0. */
        private long[] past() {
            if (past == null) {
                past = new long[LONGS_PER_PAST_VALUE << PAST_VALUE_BITS];
            }
            return past;
        }

        private static int pastEntry(long owner, long seed, long x, long y, long z) {
            long hash = owner * 0x9E3779B97F4A7C15L ^ seed;
            hash = (hash ^ x) * 0xC2B2AE3D27D4EB4FL;
            hash = (hash ^ (hash >>> 32) ^ y) * 0x165667B19E3779F9L;
            hash = (hash ^ (hash >>> 32) ^ z) * 0xFF51AFD7ED558CCDL;
            return (int) (hash >>> (Long.SIZE - PAST_VALUE_BITS)) * LONGS_PER_PAST_VALUE;
        }
    }
}
