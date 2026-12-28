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

package com.dfsek.paralithic.node.special;

import com.dfsek.paralithic.node.Constant;
import com.dfsek.paralithic.node.Node;
import com.dfsek.paralithic.node.NodeUtils;
import com.dfsek.paralithic.node.Simplifiable;
import com.dfsek.paralithic.node.Statefulness;
import org.objectweb.asm.MethodVisitor;

/** The original keeps its parts to itself. */
public class TernaryIfNode implements Simplifiable {
    private Node predicate;
    private Node left;
    private Node right;

    public TernaryIfNode(Node predicate, Node left, Node right) {
        this.predicate = predicate;
        this.left = left;
        this.right = right;
    }

    public Node predicate() {
        return predicate;
    }

    public Node left() {
        return left;
    }

    public Node right() {
        return right;
    }

    @Override
    public Node simplify() {
        predicate = NodeUtils.simplify(predicate);
        left = NodeUtils.simplify(left);
        right = NodeUtils.simplify(right);
        if (predicate instanceof Constant constant) {
            return constant.getValue() != 0D ? left : right;
        }
        return this;
    }

    @Override
    public void apply(MethodVisitor visitor, String className) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Statefulness statefulness() {
        return Statefulness.combine(predicate.statefulness(), left.statefulness(), right.statefulness());
    }

    @Override
    public double eval(double[] locals, double... inputs) {
        return predicate.eval(locals, inputs) != 0D ? left.eval(locals, inputs) : right.eval(locals, inputs);
    }
}
