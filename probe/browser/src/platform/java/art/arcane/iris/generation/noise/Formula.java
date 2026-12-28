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

import art.arcane.volmlib.util.noise.CNG;
import com.dfsek.paralithic.functions.natives.MathCall;

import java.util.Arrays;

/**
 * An expression as one list of steps over numbered values. What does not depend on the height is worked out once per
 * column, and a branch only when it is taken. {@link FormulaBuilder} writes it.
 */
final class Formula {
    static final int INPUTS = 3;
    static final int END = 0;
    static final int ADD = 1;
    static final int SUBTRACT = 2;
    static final int MULTIPLY = 3;
    static final int DIVIDE = 4;
    static final int REMAINDER = 5;
    static final int POWER = 6;
    static final int MIN = 7;
    static final int MAX = 8;
    static final int LESS = 9;
    static final int AT_MOST = 10;
    static final int EQUAL = 11;
    static final int DIFFERENT = 12;
    static final int AT_LEAST = 13;
    static final int MORE = 14;
    static final int AND = 15;
    static final int OR = 16;
    static final int ABSOLUTE = 17;
    static final int NEGATE = 18;
    static final int FLOOR = 19;
    static final int ROOT = 20;
    static final int SINE = 21;
    static final int COSINE = 22;
    static final int COPY = 23;
    static final int CALL_ONE = 24;
    static final int CALL_TWO = 25;
    static final int NOISE_PLANE = 26;
    static final int NOISE_SPACE = 27;
    static final int JUMP = 28;
    static final int JUMP_UNLESS = 29;
    static final int ONCE_PER_COLUMN = 30;
    // The corners between which 3D terrain interpolates take turns, height by height.
    private static final int KEPT_COLUMNS = 4;

    private final int[] steps;
    private final Object[] sources;
    private final int marks;
    private final Column[] columns = new Column[KEPT_COLUMNS];
    private final double[] one = new double[1];
    private final double[] two = new double[2];
    private Column latest;
    private int oldest;

    /**
     * @param values the values before the first step: three for x, y and z, the constants, and one last group of zeros
     *               that marks which parts of a column are done
     */
    Formula(int[] steps, Object[] sources, double[] values, int marks) {
        this.steps = steps;
        this.sources = sources;
        this.marks = marks;
        for (int index = 0; index < KEPT_COLUMNS; index++) {
            columns[index] = new Column(values.clone());
        }
        latest = columns[0];
    }

    double evaluate(double x, double y, double z) {
        double[] values = column(x, z).values;
        values[1] = y;
        int at = 0;
        while (true) {
            int target = steps[at + 1];
            switch (steps[at]) {
                case ADD -> values[target] = values[steps[at + 2]] + values[steps[at + 3]];
                case SUBTRACT -> values[target] = values[steps[at + 2]] - values[steps[at + 3]];
                case MULTIPLY -> values[target] = values[steps[at + 2]] * values[steps[at + 3]];
                case DIVIDE -> values[target] = values[steps[at + 2]] / values[steps[at + 3]];
                case REMAINDER -> values[target] = values[steps[at + 2]] % values[steps[at + 3]];
                case POWER -> values[target] = Math.pow(values[steps[at + 2]], values[steps[at + 3]]);
                case MIN -> values[target] = Math.min(values[steps[at + 2]], values[steps[at + 3]]);
                case MAX -> values[target] = Math.max(values[steps[at + 2]], values[steps[at + 3]]);
                case LESS -> values[target] = values[steps[at + 2]] < values[steps[at + 3]] ? 1D : 0D;
                case AT_MOST -> values[target] = values[steps[at + 2]] <= values[steps[at + 3]] ? 1D : 0D;
                case EQUAL -> values[target] = values[steps[at + 2]] == values[steps[at + 3]] ? 1D : 0D;
                case DIFFERENT -> values[target] = values[steps[at + 2]] != values[steps[at + 3]] ? 1D : 0D;
                case AT_LEAST -> values[target] = values[steps[at + 2]] >= values[steps[at + 3]] ? 1D : 0D;
                case MORE -> values[target] = values[steps[at + 2]] > values[steps[at + 3]] ? 1D : 0D;
                case AND -> values[target] = values[steps[at + 2]] != 0D && values[steps[at + 3]] != 0D ? 1D : 0D;
                case OR -> values[target] = values[steps[at + 2]] == 0D && values[steps[at + 3]] == 0D ? 0D : 1D;
                case ABSOLUTE -> values[target] = Math.abs(values[steps[at + 2]]);
                case NEGATE -> values[target] = -values[steps[at + 2]];
                case FLOOR -> values[target] = Math.floor(values[steps[at + 2]]);
                case ROOT -> values[target] = Math.sqrt(values[steps[at + 2]]);
                case SINE -> values[target] = Math.sin(values[steps[at + 2]]);
                case COSINE -> values[target] = Math.cos(values[steps[at + 2]]);
                case COPY -> values[target] = values[steps[at + 2]];
                case CALL_ONE -> {
                    one[0] = values[steps[at + 2]];
                    values[target] = ((MathCall) sources[steps[at + 3]]).apply(one);
                }
                case CALL_TWO -> {
                    two[0] = values[steps[at + 2]];
                    two[1] = values[steps[at + 3]];
                    values[target] = ((MathCall) sources[steps[at + 4]]).apply(two);
                    at++;
                }
                case NOISE_PLANE -> {
                    values[target] = ((CNG) sources[steps[at + 4]]).noise(values[steps[at + 2]], values[steps[at + 3]]);
                    at++;
                }
                case NOISE_SPACE -> {
                    values[target] = ((CNG) sources[steps[at + 5]])
                            .noise(values[steps[at + 2]], values[steps[at + 3]], values[steps[at + 4]]);
                    at += 2;
                }
                case JUMP -> {
                    at = target;
                    continue;
                }
                case JUMP_UNLESS -> {
                    if (!(values[steps[at + 2]] != 0D)) {
                        at = target;
                        continue;
                    }
                }
                case ONCE_PER_COLUMN -> {
                    if (values[steps[at + 2]] != 0D) {
                        at = target;
                        continue;
                    }
                }
                default -> {
                    return values[target];
                }
            }
            at += 4;
        }
    }

    private Column column(double x, double z) {
        long keyX = Double.doubleToRawLongBits(x);
        long keyZ = Double.doubleToRawLongBits(z);
        if (latest.is(keyX, keyZ)) {
            return latest;
        }
        for (Column column : columns) {
            if (column.is(keyX, keyZ)) {
                latest = column;
                return column;
            }
        }
        latest = columns[oldest];
        oldest = (oldest + 1) % KEPT_COLUMNS;
        double[] values = latest.values;
        Arrays.fill(values, values.length - marks, values.length, 0D);
        values[0] = x;
        values[2] = z;
        latest.x = keyX;
        latest.z = keyZ;
        latest.used = true;
        return latest;
    }

    private static final class Column {
        private final double[] values;
        private boolean used;
        private long x;
        private long z;

        private Column(double[] values) {
            this.values = values;
        }

        private boolean is(long keyX, long keyZ) {
            return used && x == keyX && z == keyZ;
        }
    }
}
