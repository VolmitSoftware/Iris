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

package art.arcane.iris.probe.studio;

import art.arcane.iris.generation.noise.IrisExpression;
import com.dfsek.paralithic.Expression;
import com.dfsek.paralithic.eval.parser.Parser;
import com.dfsek.paralithic.eval.parser.Scope;
import com.dfsek.paralithic.eval.tokenizer.ParseException;
import com.dfsek.paralithic.functions.Function;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * What an expression can call, and what Iris makes of a set of them.
 */
final class StudioExpressions {
    private static final double[][] INPUTS = {{0.75D, 0.25D}, {-0.5D, 0.625D}};
    // Iris passes -1 as z when it samples an expression in 2D.
    private static final double Z = -1D;
    private static final List<String> ARGUMENTS = List.of("abs(x)", "y", "x + y");
    private static final List<String> SYNTAX = List.of(
            "x + y * z", "2 + 3 * 4", "(2 + 3) * 4", "10 - 4 - 3", "100 / 10 / 5", "2 ^ 3 ^ 2", "2 ** 3", "-2 ^ 2", "-5 % 3",
            "2 * -3", "--x", "|x - 2|", ".5 + 1.5e-2", "1_000", "pi * euler",
            "x > y", "x < y", "x >= x", "x <= y", "1 = 1", "1 != 1", "x > 0 && y > 0", "x > 0 || y > 0", "if(x > y, 10, 20)",
            "3m", "5u", "4n", "2.5k", "2K", "2M", "2G",
            "0.5 + sin(sqrt(x*x + y*y) / 16) * 0.5", "floor((1 + sin(x/48) * cos(y/48)) * 5) / 10",
            "", "1 +", "(1 + 2", "+x", "2x", "!x", "missing + 1", "nothing(x)", "sin()", "sin(x, y)", "let a := 3 in a * a");

    private StudioExpressions() {
    }

    static JsonArray functions() {
        JsonArray functions = new JsonArray();
        for (Map.Entry<String, Function> function : builtIn().entrySet()) {
            JsonObject described = new JsonObject();
            described.addProperty("name", function.getKey());
            described.addProperty("arguments", function.getValue().getArgNumber());
            functions.add(described);
        }
        return functions;
    }

    static JsonArray constants() {
        Scope scope = new Scope();
        JsonArray constants = new JsonArray();
        for (String name : new TreeSet<>(scope.getNames())) {
            JsonObject described = new JsonObject();
            described.addProperty("name", name);
            described.addProperty("value", scope.find(name).getValue());
            constants.add(described);
        }
        return constants;
    }

    static JsonArray golden() {
        List<String> sources = new ArrayList<>(SYNTAX);
        for (Map.Entry<String, Function> function : builtIn().entrySet()) {
            sources.add(function.getKey() + "(" + String.join(", ", ARGUMENTS.subList(0, function.getValue().getArgNumber())) + ")");
        }
        JsonArray cases = new JsonArray();
        for (String source : sources) {
            IrisExpression definition = new IrisExpression();
            definition.setExpression(source);
            Expression parsed;
            try {
                parsed = definition.parseStrictly(function -> null);
            } catch (ParseException rejected) {
                JsonObject failed = new JsonObject();
                failed.addProperty("expression", source);
                failed.addProperty("error", true);
                cases.add(failed);
                continue;
            }
            for (double[] input : INPUTS) {
                JsonObject evaluated = new JsonObject();
                evaluated.addProperty("expression", source);
                evaluated.addProperty("x", input[0]);
                evaluated.addProperty("y", input[1]);
                evaluated.addProperty("z", Z);
                evaluated.addProperty("value", parsed.evaluate(input[0], input[1], Z));
                cases.add(evaluated);
            }
        }
        return cases;
    }

    // The parser has no accessor for its own functions.
    @SuppressWarnings("unchecked")
    private static Map<String, Function> builtIn() {
        try {
            Field table = Parser.class.getDeclaredField("functionTable");
            table.setAccessible(true);
            return new TreeMap<>((Map<String, Function>) table.get(new Parser()));
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("The expression parser keeps its functions elsewhere", failure);
        }
    }
}
