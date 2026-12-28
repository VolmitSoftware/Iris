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

import com.dfsek.paralithic.node.Node;
import com.dfsek.paralithic.node.Statefulness;
import org.objectweb.asm.MethodVisitor;

/** The original does not say which variable it reads. */
public class InvocationVariableNode implements Node {
    private final int index;

    public InvocationVariableNode(int index) {
        this.index = index;
    }

    public int index() {
        return index;
    }

    @Override
    public void apply(MethodVisitor visitor, String className) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Statefulness statefulness() {
        return Statefulness.STATELESS;
    }

    @Override
    public double eval(double[] locals, double... inputs) {
        return inputs[index];
    }
}
