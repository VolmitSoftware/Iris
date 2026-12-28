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

import com.dfsek.paralithic.functions.natives.MathCall;
import com.dfsek.paralithic.functions.natives.NativeFunction;
import com.dfsek.paralithic.node.Constant;
import com.dfsek.paralithic.node.Node;
import com.dfsek.paralithic.node.NodeUtils;
import com.dfsek.paralithic.node.Simplifiable;
import com.dfsek.paralithic.node.Statefulness;
import org.objectweb.asm.MethodVisitor;

import java.util.List;

/** The original calls the method by reflection when it is not compiled. */
public class NativeFunctionNode implements Simplifiable {
    private final NativeFunction function;
    private final MathCall call;
    private final Node[] arguments;

    public NativeFunctionNode(NativeFunction function, List<Node> arguments) {
        this.function = function;
        this.call = MathCall.of(function);
        this.arguments = arguments.toArray(new Node[0]);
    }

    public NativeFunction function() {
        return function;
    }

    public MathCall call() {
        return call;
    }

    public Node[] arguments() {
        return arguments;
    }

    @Override
    public Node simplify() {
        boolean constant = true;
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
        return call.apply(values);
    }
}
