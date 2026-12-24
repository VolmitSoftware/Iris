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

package com.dfsek.paralithic.eval;

import com.dfsek.paralithic.Expression;
import com.dfsek.paralithic.functions.dynamic.Context;
import com.dfsek.paralithic.functions.dynamic.DynamicFunction;
import com.dfsek.paralithic.node.Node;
import com.dfsek.paralithic.node.NodeUtils;

import java.util.Map;

/** Evaluates the parsed tree. The original compiles it to a class, which a browser module cannot define. */
public class ExpressionBuilder {
    private static final int LOCAL_VARIABLES = 256;
    private static Context context;

    public ExpressionBuilder(Map<String, DynamicFunction> functions) {
    }

    public Expression get(Node parsed) {
        Node node = NodeUtils.simplify(parsed);
        double[] locals = new double[LOCAL_VARIABLES];
        return (Context given, double... inputs) -> {
            Context outer = context;
            context = given;
            try {
                return node.eval(locals, inputs);
            } finally {
                context = outer;
            }
        };
    }

    /** The context of the expression being evaluated, which the tree does not hand down. */
    public static Context context() {
        return context;
    }
}
