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

package art.arcane.iris.pack.schema;

import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.generation.procedural.part.ProceduralValue.CurveShape;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;

/** The ways to write a {@link ProceduralValue}, each with a name and, unless it is a plain number, an example. */
final class SchemaProceduralValue {
    static final String KEY = "procedural-value";

    private SchemaProceduralValue() {
    }

    static JSONObject definition() {
        JSONArray forms = new JSONArray();
        forms.put(number().put("x-label", "Constant"));
        forms.put(form("Range", pair(), new JSONArray("[0, 1]")));
        forms.put(form("Keyframes", new JSONObject().put("type", "array").put("minItems", 1)
                .put("items", pair().put("x-example", new JSONArray("[1, 1]"))), new JSONArray("[[0, 0], [1, 1]]")));
        forms.put(form("Min and max", object(new JSONObject().put("min", numberOrParam()).put("max", numberOrParam()), "min", "max"),
                new JSONObject().put("min", 0).put("max", 1)));
        forms.put(form("Param", param(), new JSONObject().put("param", "size").put("times", 1).put("plus", 0)));
        forms.put(form("Curve", object(curve(), "shape"),
                new JSONObject().put("shape", CurveShape.LINEAR.key()).put("from", 0).put("to", 1)));
        return new JSONObject().put("anyOf", forms);
    }

    private static JSONObject form(String label, JSONObject schema, Object example) {
        return schema.put("x-label", label).put("x-example", example);
    }

    private static JSONObject number() {
        return new JSONObject().put("type", "number");
    }

    private static JSONObject numberOrParam() {
        return new JSONObject().put("anyOf", new JSONArray().put(number()).put(param()));
    }

    private static JSONObject param() {
        JSONObject name = new JSONObject().put("type", "string");
        SchemaOptions.describeLocal(name, "params[].name");
        return object(new JSONObject().put("param", name).put("times", anyValue(ProceduralValue.DEFAULT_TIMES))
                .put("plus", anyValue(ProceduralValue.DEFAULT_PLUS)), "param").put("additionalProperties", false);
    }

    private static JSONObject anyValue(double fallback) {
        return new JSONObject().put("$ref", "#/definitions/" + KEY).put("default", fallback);
    }

    private static JSONObject pair() {
        return new JSONObject().put("type", "array").put("items", numberOrParam()).put("minItems", 2).put("maxItems", 2);
    }

    private static JSONObject object(JSONObject properties, String... required) {
        return new JSONObject().put("type", "object").put("properties", properties).put("required", new JSONArray(required));
    }

    // The default of a curve parameter depends on the shape, so it stays with the shape in the options.
    private static JSONObject curve() {
        String[] shapes = new String[CurveShape.values().length];
        JSONObject properties = new JSONObject();
        for (CurveShape shape : CurveShape.values()) {
            shapes[shape.ordinal()] = shape.key();
            shape.parameters().forEach((CurveShape.Parameter parameter) -> properties.put(parameter.name(), numberOrParam()));
        }
        JSONObject shape = new JSONObject().put("type", "string").put("enum", new JSONArray(shapes));
        SchemaOptions.describeClosedValues(shape, shapes);
        return properties.put("shape", shape)
                .put("from", numberOrParam().put("default", ProceduralValue.DEFAULT_FROM))
                .put("to", numberOrParam().put("default", ProceduralValue.DEFAULT_TO));
    }
}
