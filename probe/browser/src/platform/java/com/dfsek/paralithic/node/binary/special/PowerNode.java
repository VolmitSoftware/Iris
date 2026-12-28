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

package com.dfsek.paralithic.node.binary.special;

import com.dfsek.paralithic.functions.natives.NativeFunction;
import com.dfsek.paralithic.functions.natives.NativeMath;
import com.dfsek.paralithic.node.Constant;
import com.dfsek.paralithic.node.Node;
import com.dfsek.paralithic.node.binary.BinaryNode;
import com.dfsek.paralithic.node.special.function.NativeFunctionNode;
import org.objectweb.asm.MethodVisitor;

import java.util.List;

/** The original loses the variables when it is not compiled. */
public class PowerNode extends BinaryNode {
    public PowerNode(Node left, Node right) {
        super(left, right);
    }

    @Override
    public void applyOperand(MethodVisitor visitor, String className) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Op getOp() {
        return Op.POWER;
    }

    @Override
    public Node finalSimplify() {
        if (!(right instanceof Constant constant)) {
            return this;
        }
        double exponent = constant.getValue();
        if (exponent == 0D) {
            return Constant.of(1D);
        }
        if (exponent == 1D) {
            return left;
        }
        if (exponent == 2D) {
            return call(NativeMath.POW2, left);
        }
        if (exponent == 0.5D) {
            return call(NativeMath.SQRT, left);
        }
        return exponent > 0D && Math.floor(exponent) == exponent ? call(NativeMath.INT_POW, left, right) : this;
    }

    private static Node call(NativeFunction function, Node... arguments) {
        return new NativeFunctionNode(function, List.of(arguments));
    }

    @Override
    public Node constantSimplify() {
        return Constant.of(Math.pow(((Constant) left).getValue(), ((Constant) right).getValue()));
    }

    @Override
    public double eval(double[] locals, double... inputs) {
        return Math.pow(left.eval(locals, inputs), right.eval(locals, inputs));
    }
}
