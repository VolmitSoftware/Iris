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

package com.dfsek.paralithic.node.special.function;

import com.dfsek.paralithic.eval.TreeExpression;
import com.dfsek.paralithic.functions.dynamic.DynamicFunction;
import com.dfsek.paralithic.node.Constant;
import com.dfsek.paralithic.node.Node;
import com.dfsek.paralithic.node.NodeUtils;
import com.dfsek.paralithic.node.Simplifiable;
import com.dfsek.paralithic.node.Statefulness;
import org.objectweb.asm.MethodVisitor;

import java.util.List;

/** The original drops the context when it is not compiled. */
public class FunctionNode implements Simplifiable {
    private final DynamicFunction function;
    private final Node[] arguments;

    public FunctionNode(List<Node> arguments, DynamicFunction function, String name) {
        this.function = function;
        this.arguments = arguments.toArray(new Node[0]);
    }

    public DynamicFunction function() {
        return function;
    }

    public Node[] arguments() {
        return arguments;
    }

    @Override
    public Node simplify() {
        boolean constant = function.statefulness() == Statefulness.STATELESS;
        for (int index = 0; index < arguments.length; index++) {
            arguments[index] = NodeUtils.simplify(arguments[index]);
            constant &= arguments[index] instanceof Constant;
        }
        return constant ? Constant.of(eval(null)) : this;
    }

    @Override
    public void apply(MethodVisitor visitor, String className) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Statefulness statefulness() {
        Statefulness result = function.statefulness();
        for (Node argument : arguments) {
            result = Statefulness.combine(result, argument.statefulness());
        }
        return result;
    }

    @Override
    public double eval(double[] locals, double... inputs) {
        double[] values = new double[arguments.length];
        for (int index = 0; index < values.length; index++) {
            values[index] = arguments[index].eval(locals, inputs);
        }
        return function.eval(TreeExpression.context(), values);
    }
}
