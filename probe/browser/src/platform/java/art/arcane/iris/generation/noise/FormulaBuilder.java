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

import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import com.dfsek.paralithic.functions.natives.NativeFunction;
import com.dfsek.paralithic.functions.natives.NativeMath;
import com.dfsek.paralithic.node.Constant;
import com.dfsek.paralithic.node.Node;
import com.dfsek.paralithic.node.binary.BinaryNode;
import com.dfsek.paralithic.node.special.InvocationVariableNode;
import com.dfsek.paralithic.node.special.TernaryIfNode;
import com.dfsek.paralithic.node.special.function.FunctionNode;
import com.dfsek.paralithic.node.special.function.NativeFunctionNode;
import com.dfsek.paralithic.node.unary.AbsoluteValueNode;
import com.dfsek.paralithic.node.unary.NegationNode;
import com.dfsek.paralithic.node.unary.Operand;
import com.dfsek.paralithic.node.unary.UnaryNode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes the {@link Formula} of an expression. The expressions it reads become part of it, so what several of them
 * need is worked out once.
 */
final class FormulaBuilder {
    private static final int MOST_PARTS = 20_000;
    private static final int NONE = -1;
    private static final int INPUT = -1;
    private static final int CONSTANT = -2;
    private static final int CHOICE = -3;

    private final Map<Part, Integer> known = new HashMap<>();
    private final List<Part> parts = new ArrayList<>();
    private final List<Boolean> rising = new ArrayList<>();
    private final Map<Object, Integer> sourceNumbers = new IdentityHashMap<>();
    private final List<Object> sources = new ArrayList<>();
    private final List<Branch> branches = new ArrayList<>();
    private int[] branchOf;
    private int[] steps = new int[256];
    private int size;
    private int marks;

    private FormulaBuilder() {
    }

    /** Throws {@link Unsuited} where only the expression itself knows its value. */
    static Formula of(ExpressionRuntime expression, RNG rng) {
        FormulaBuilder builder = new FormulaBuilder();
        int x = builder.input(0);
        int y = builder.input(1);
        int z = builder.input(2);
        builder.constant(1D);
        return builder.write(expression.addTo(builder, rng, false, x, y, z));
    }

    int constant(double value) {
        return add(new Part(CONSTANT, NONE, NONE, NONE, NONE, Double.doubleToRawLongBits(value)));
    }

    /** What a node of an expression stands for, given the expression's variables, coordinates and seed. */
    int node(Node node, int[] inputs, RNG rng) {
        return switch (node) {
            case Constant constant -> constant(constant.getValue());
            case InvocationVariableNode variable -> inputs[variable.index()];
            case AbsoluteValueNode absolute -> unary(Formula.ABSOLUTE, absolute, inputs, rng);
            case NegationNode negation -> unary(Formula.NEGATE, negation, inputs, rng);
            case BinaryNode binary -> binary(code(binary.getOp()), node(binary.getLeft(), inputs, rng), node(binary.getRight(), inputs, rng));
            case TernaryIfNode choice -> add(new Part(CHOICE, node(choice.predicate(), inputs, rng), node(choice.left(), inputs, rng),
                    node(choice.right(), inputs, rng), NONE, 0L));
            case NativeFunctionNode call -> call(call, nodes(call.arguments(), inputs, rng));
            case FunctionNode call when call.function() instanceof ExpressionRuntime.FunctionRuntime function ->
                    noise(function.style(rng), nodes(call.arguments(), inputs, rng));
            default -> throw new Unsuited();
        };
    }

    /** One value of a noise at a point of two or three coordinates. */
    int noise(CNG noise, int... point) {
        if (!(noise.getGenerator() instanceof ExpressionNoise(RNG rng, ExpressionRuntime expression)) || !isPlain(noise)) {
            return switch (point.length) {
                case 2 -> add(new Part(Formula.NOISE_PLANE, point[0], point[1], NONE, source(noise), 0L));
                case 3 -> add(new Part(Formula.NOISE_SPACE, point[0], point[1], point[2], source(noise), 0L));
                default -> throw new Unsuited();
            };
        }
        int[] scaled = new int[point.length];
        for (int index = 0; index < scaled.length; index++) {
            scaled[index] = times(point[index], noise.getEffectiveScale());
        }
        int value = switch (scaled.length) {
            case 2 -> expression.addTo(this, rng, true, scaled[0], scaled[1], constant(-1D));
            case 3 -> expression.addTo(this, rng, false, scaled[0], scaled[1], scaled[2]);
            default -> throw new Unsuited();
        };
        int moved = binary(Formula.SUBTRACT, times(value, noise.getOpacity()), constant(noise.getDown()));
        return times(binary(Formula.ADD, moved, constant(noise.getUp())), noise.getPatch());
    }

    /** Whether nothing but the settings read in {@link #noise} comes between this noise and its generator. */
    private static boolean isPlain(CNG noise) {
        return noise.getClass() == CNG.class && noise.getFracture() == null && noise.getChildren() == null
                && noise.getCache() == null && noise.getPower() == 1D;
    }

    private int times(int value, double factor) {
        return factor == 1D ? value : binary(Formula.MULTIPLY, value, constant(factor));
    }

    private int input(int index) {
        return add(new Part(INPUT, NONE, NONE, NONE, NONE, index));
    }

    private int unary(int code, UnaryNode node, int[] inputs, RNG rng) {
        return add(new Part(code, node(Operand.of(node), inputs, rng), NONE, NONE, NONE, 0L));
    }

    private int binary(int code, int left, int right) {
        return add(new Part(code, left, right, NONE, NONE, 0L));
    }

    private int[] nodes(Node[] nodes, int[] inputs, RNG rng) {
        int[] values = new int[nodes.length];
        for (int index = 0; index < values.length; index++) {
            values[index] = node(nodes[index], inputs, rng);
        }
        return values;
    }

    private int call(NativeFunctionNode call, int[] values) {
        NativeFunction function = call.function();
        if (values.length == 2) {
            if (function == NativeMath.MIN) {
                return binary(Formula.MIN, values[0], values[1]);
            }
            if (function == NativeMath.MAX) {
                return binary(Formula.MAX, values[0], values[1]);
            }
            return add(new Part(Formula.CALL_TWO, values[0], values[1], NONE, source(call.call()), 0L));
        }
        if (values.length != 1) {
            throw new Unsuited();
        }
        if (function == NativeMath.POW2) {
            return binary(Formula.MULTIPLY, values[0], values[0]);
        }
        int code = function == NativeMath.ABS ? Formula.ABSOLUTE
                : function == NativeMath.FLOOR ? Formula.FLOOR
                : function == NativeMath.SQRT ? Formula.ROOT
                : function == NativeMath.SIN ? Formula.SINE
                : function == NativeMath.COS ? Formula.COSINE : Formula.CALL_ONE;
        return add(new Part(code, values[0], NONE, NONE, code == Formula.CALL_ONE ? source(call.call()) : NONE, 0L));
    }

    private static int code(BinaryNode.Op operation) {
        return switch (operation) {
            case ADD -> Formula.ADD;
            case SUBTRACT -> Formula.SUBTRACT;
            case MULTIPLY -> Formula.MULTIPLY;
            case DIVIDE -> Formula.DIVIDE;
            case MODULO -> Formula.REMAINDER;
            case POWER -> Formula.POWER;
            case LT -> Formula.LESS;
            case LT_EQ -> Formula.AT_MOST;
            case EQ -> Formula.EQUAL;
            case NEQ -> Formula.DIFFERENT;
            case GT_EQ -> Formula.AT_LEAST;
            case GT -> Formula.MORE;
            case AND -> Formula.AND;
            case OR -> Formula.OR;
        };
    }

    private int source(Object source) {
        return sourceNumbers.computeIfAbsent(source, added -> {
            sources.add(added);
            return sources.size() - 1;
        });
    }

    /** The number of an equal part, or of this one as the newest. A part always comes after what it reads. */
    private int add(Part part) {
        Integer number = known.get(part);
        if (number != null) {
            return number;
        }
        if (parts.size() == MOST_PARTS) {
            throw new Unsuited();
        }
        boolean rises = part.code == INPUT && part.bits == 1L;
        for (int operand : part.operands()) {
            rises |= rising.get(operand);
        }
        parts.add(part);
        rising.add(rises);
        known.put(part, parts.size() - 1);
        return parts.size() - 1;
    }

    private Formula write(int result) {
        assignBranches(result);
        write(branches.getFirst(), false);
        step(Formula.END, result, 0, 0);
        return new Formula(Arrays.copyOf(steps, size), sources.toArray(), values(), marks);
    }

    /** Puts every part that is needed in the innermost branch that holds all of its readers. */
    private void assignBranches(int result) {
        branchOf = new int[parts.size()];
        Arrays.fill(branchOf, NONE);
        branches.add(new Branch(NONE, 0));
        branchOf[result] = 0;
        for (int number = result; number >= 0; number--) {
            int branch = branchOf[number];
            if (branch == NONE) {
                continue;
            }
            branches.get(branch).parts.add(number);
            Part part = parts.get(number);
            if (part.code == CHOICE) {
                read(part.first, branch);
                read(part.second, open(number, branch));
                read(part.third, open(number, branch));
            } else {
                for (int operand : part.operands()) {
                    read(operand, branch);
                }
            }
        }
    }

    private int open(int choice, int parent) {
        branches.add(new Branch(parent, branches.get(parent).depth + 1));
        branches.get(parent).inner.computeIfAbsent(choice, added -> new ArrayList<>()).add(branches.getLast());
        return branches.size() - 1;
    }

    private void read(int part, int branch) {
        int shared = branchOf[part] == NONE ? branch : branchOf[part];
        int other = branch;
        while (shared != other) {
            if (branches.get(shared).depth >= branches.get(other).depth) {
                shared = branches.get(shared).parent;
            } else {
                other = branches.get(other).parent;
            }
        }
        branchOf[part] = shared;
    }

    /** Every part has the place of its number, behind them the marks of what is worked out once per column. */
    private double[] values() {
        double[] values = new double[parts.size() + marks];
        for (int number = 0; number < parts.size(); number++) {
            if (parts.get(number).code == CONSTANT) {
                values[number] = Double.longBitsToDouble(parts.get(number).bits);
            }
        }
        return values;
    }

    private void write(Branch branch, boolean inColumn) {
        List<Integer> level = new ArrayList<>();
        List<Integer> upright = new ArrayList<>();
        for (int index = branch.parts.size() - 1; index >= 0; index--) {
            int number = branch.parts.get(index);
            if (parts.get(number).code != INPUT && parts.get(number).code != CONSTANT) {
                (inColumn || rising.get(number) ? upright : level).add(number);
            }
        }
        if (!level.isEmpty()) {
            int mark = parts.size() + marks++;
            int skip = step(Formula.ONCE_PER_COLUMN, 0, mark, 0);
            level.forEach(number -> write(branch, number, true));
            step(Formula.COPY, mark, constant(1D), 0);
            steps[skip + 1] = size;
        }
        upright.forEach(number -> write(branch, number, inColumn));
    }

    private void write(Branch branch, int number, boolean inColumn) {
        Part part = parts.get(number);
        switch (part.code) {
            case CHOICE -> {
                List<Branch> ways = branch.inner.get(number);
                int skip = step(Formula.JUMP_UNLESS, 0, part.first, 0);
                write(ways.getFirst(), inColumn);
                step(Formula.COPY, number, part.second, 0);
                int leave = step(Formula.JUMP, 0, 0, 0);
                steps[skip + 1] = size;
                write(ways.getLast(), inColumn);
                step(Formula.COPY, number, part.third, 0);
                steps[leave + 1] = size;
            }
            case Formula.CALL_ONE -> step(part.code, number, part.first, part.source);
            case Formula.CALL_TWO, Formula.NOISE_PLANE -> {
                step(part.code, number, part.first, part.second);
                append(part.source);
            }
            case Formula.NOISE_SPACE -> {
                step(part.code, number, part.first, part.second);
                append(part.third);
                append(part.source);
            }
            default -> step(part.code, number, part.first, part.second == NONE ? 0 : part.second);
        }
    }

    private int step(int code, int target, int first, int second) {
        int start = size;
        append(code);
        append(target);
        append(first);
        append(second);
        return start;
    }

    private void append(int value) {
        if (size == steps.length) {
            steps = Arrays.copyOf(steps, size * 2);
        }
        steps[size++] = value;
    }

    /** An expression that has to be worked out the long way. */
    static final class Unsuited extends RuntimeException {
        Unsuited() {
            super(null, null, false, false);
        }
    }

    private record Part(int code, int first, int second, int third, int source, long bits) {
        private int[] operands() {
            return first == NONE ? new int[0] : second == NONE ? new int[]{first}
                    : third == NONE ? new int[]{first, second} : new int[]{first, second, third};
        }
    }

    private static final class Branch {
        private final int parent;
        private final int depth;
        // The last one comes first.
        private final List<Integer> parts = new ArrayList<>();
        private final Map<Integer, List<Branch>> inner = new HashMap<>();

        private Branch(int parent, int depth) {
            this.parent = parent;
            this.depth = depth;
        }
    }
}
