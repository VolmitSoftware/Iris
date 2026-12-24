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

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.schema.annotation.AcceptsPlainNumber;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.IntegerOptions;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.RegistryMapBlockState;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.pack.schema.annotation.StringOptions;
import art.arcane.iris.pack.schema.annotation.Unset;
import art.arcane.iris.pack.value.WeightedReference;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.json.JSONObject;
import art.arcane.volmlib.util.json.JSONArray;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

final class SchemaPropertyBuilder {
    private final SchemaBuilder builder;
    private final SchemaEnums enums;
    private final SchemaBlockStates blockStates;
    private final SchemaRegistryProperties registryProperties;

    SchemaPropertyBuilder(SchemaBuilder builder) {
        this.builder = builder;
        SchemaRegistryCatalog catalog = new SchemaRegistryCatalog(builder);
        this.enums = new SchemaEnums(builder);
        this.blockStates = new SchemaBlockStates(builder);
        this.registryProperties = new SchemaRegistryProperties(builder, catalog);
    }

    JSONObject buildProperty(Field k, Class<?> cl) {
        JSONObject prop = new JSONObject();
        String type = builder.getType(k.getType());
        KList<String> description = new KList<>();
        prop.put("!required", k.isAnnotationPresent(Required.class));
        prop.put("type", type);

        String fancyType = switch (type) {
            case "boolean" -> "Boolean";
            case "integer" -> integerProperty(k, prop, description);
            case "number" -> numberProperty(k, prop, description);
            case "string" -> stringProperty(k, prop, description);
            case "object" -> k.getType() == KMap.class ? mapProperty(k, prop) : objectProperty(k, prop, description);
            case "array" -> arrayProperty(k, cl, prop, description);
            default -> unexpectedType(type, k, cl);
        };

        JSONObject described = describeProperty(k, cl, prop, type, fancyType, description);
        if (k.getType().isAnnotationPresent(AcceptsPlainNumber.class)) {
            acceptPlainNumber(k, described);
        }
        return described;
    }

    private void acceptPlainNumber(Field k, JSONObject prop) {
        JSONObject number = new JSONObject();
        number.put("type", "number");
        if (k.isAnnotationPresent(MinNumber.class)) {
            number.put("minimum", k.getDeclaredAnnotation(MinNumber.class).value());
        }
        if (k.isAnnotationPresent(MaxNumber.class)) {
            number.put("maximum", k.getDeclaredAnnotation(MaxNumber.class).value());
        }
        JSONObject object = new JSONObject();
        object.put("$ref", prop.remove("$ref"));
        prop.remove("type");
        JSONArray alternatives = new JSONArray();
        alternatives.put(number);
        alternatives.put(object);
        prop.put("oneOf", alternatives);
    }

    private String integerProperty(Field k, JSONObject prop, KList<String> description) {
        if (k.isAnnotationPresent(IntegerOptions.class)) {
            JSONArray options = new JSONArray();
            for (int value : k.getDeclaredAnnotation(IntegerOptions.class).value()) {
                options.put(value);
            }
            prop.put("enum", options);
        }
        if (k.isAnnotationPresent(MinNumber.class)) {
            int min = (int) k.getDeclaredAnnotation(MinNumber.class).value();
            prop.put("minimum", min);
            description.add(SchemaBuilder.SYMBOL_LIMIT__N + " Minimum allowed is " + min);
        }
        if (k.isAnnotationPresent(MaxNumber.class)) {
            int max = (int) k.getDeclaredAnnotation(MaxNumber.class).value();
            prop.put("maximum", max);
            description.add(SchemaBuilder.SYMBOL_LIMIT__N + " Maximum allowed is " + max);
        }
        return "Integer";
    }

    private String numberProperty(Field k, JSONObject prop, KList<String> description) {
        if (k.isAnnotationPresent(MinNumber.class)) {
            double min = k.getDeclaredAnnotation(MinNumber.class).value();
            prop.put("minimum", min);
            description.add(SchemaBuilder.SYMBOL_LIMIT__N + " Minimum allowed is " + min);
        }
        if (k.isAnnotationPresent(MaxNumber.class)) {
            double max = k.getDeclaredAnnotation(MaxNumber.class).value();
            prop.put("maximum", max);
            description.add(SchemaBuilder.SYMBOL_LIMIT__N + " Maximum allowed is " + max);
        }
        return "Number";
    }

    private String stringProperty(Field k, JSONObject prop, KList<String> description) {
        if (k.isAnnotationPresent(MinNumber.class)) {
            int min = (int) k.getDeclaredAnnotation(MinNumber.class).value();
            prop.put("minLength", min);
            description.add(SchemaBuilder.SYMBOL_LIMIT__N + " Minimum Length allowed is " + min);
        }
        if (k.isAnnotationPresent(MaxNumber.class)) {
            int max = (int) k.getDeclaredAnnotation(MaxNumber.class).value();
            prop.put("maxLength", max);
            description.add(SchemaBuilder.SYMBOL_LIMIT__N + " Maximum Length allowed is " + max);
        }

        SchemaOptions.describe(prop, k, k.getType());
        if (k.isAnnotationPresent(StringOptions.class)) {
            putClosedValues(k, prop);
            return "Text";
        }
        String registryType = registryProperties.stringRegistryType(k, prop, description);
        if (registryType != null) {
            return registryType;
        }
        if (SchemaKeyedTypes.isKeyed(k.getType())) {
            return enums.addEnum(k.getType(), prop, description, SchemaKeyedTypes.values(k.getType()), Function.identity());
        }
        if (k.getType().isEnum()) {
            return enums.addEnum(k.getType(), prop, description, SchemaEnums.enumNames(k.getType()), Function.identity());
        }
        return "Text";
    }

    private static void putClosedValues(Field k, JSONObject target) {
        StringOptions options = k.getDeclaredAnnotation(StringOptions.class);
        if (!options.open()) {
            target.put("enum", new JSONArray(options.value()));
        }
    }

    private String mapProperty(Field k, JSONObject prop) {
        if (k.isAnnotationPresent(RegistryMapBlockState.class)) {
            blockStates.applyBlockStateMap(prop, k, k.getDeclaredAnnotation(RegistryMapBlockState.class).value());
            return "Block State";
        }

        SchemaOptions.describeKeys(prop, k);
        JSONObject values = new JSONObject();
        if (((ParameterizedType) k.getGenericType()).getActualTypeArguments()[1] == String.class) {
            values.put("type", "string");
        }
        SchemaOptions.describe(values, k, String.class);
        prop.put("additionalProperties", values);
        return "Map";
    }

    private String objectProperty(Field k, JSONObject prop, KList<String> description) {
        if (k.getType() == ProceduralValue.class) {
            if (!builder.definitions.containsKey(SchemaProceduralValue.KEY)) {
                builder.definitions.put(SchemaProceduralValue.KEY, SchemaProceduralValue.definition());
            }
            prop.put("$ref", "#/definitions/" + SchemaProceduralValue.KEY);
            numberProperty(k, prop, description);
            return "Number, range, curve or param";
        }

        String key = "obj-" + k.getType().getCanonicalName().replaceAll("\\Q.\\E", "-").toLowerCase(Locale.ROOT);
        if (!builder.definitions.containsKey(key)) {
            builder.definitions.put(key, new JSONObject());
            builder.definitions.put(key, builder.buildProperties(k.getType()));
        }
        prop.put("$ref", "#/definitions/" + key);
        return k.getType().getSimpleName().replaceAll("\\QIris\\E", "") + " (Object)";
    }

    private String arrayProperty(Field k, Class<?> cl, JSONObject prop, KList<String> description) {
        ArrayType t = k.getDeclaredAnnotation(ArrayType.class);
        if (t == null) {
            builder.warnings.add("Undefined array type for field " + k.getName() + " (" + k.getType().getSimpleName() + ") in class " + cl.getSimpleName());
            return "List of Something...?";
        }

        if (t.min() > 0) {
            prop.put("minItems", t.min());
            if (t.min() == 1) {
                description.add(SchemaBuilder.SYMBOL_LIMIT__N + " At least one entry must be defined, or just remove this list.");
            } else {
                description.add(SchemaBuilder.SYMBOL_LIMIT__N + " Requires at least " + t.min() + " entries.");
            }
        }

        if (IrisData.snippetTypeListedBy(TypeToken.get(k.getGenericType())) != null) {
            prop.put("x-snippet-lists", true);
        }

        return switch (builder.getType(t.type())) {
            case "integer" -> plainArrayProperty(prop, "integer", "List of Integers");
            case "number" -> plainArrayProperty(prop, "number", "List of Numbers");
            case "object" -> objectArrayProperty(t, prop, description);
            case "string" -> stringArrayProperty(k, t, prop, description);
            default -> "List of Something...?";
        };
    }

    private static String plainArrayProperty(JSONObject prop, String itemType, String fancyType) {
        prop.put("items", new JSONObject().put("type", itemType));
        return fancyType;
    }

    private String objectArrayProperty(ArrayType t, JSONObject prop, KList<String> description) {
        String key = "obj-" + t.type().getCanonicalName().replaceAll("\\Q.\\E", "-").toLowerCase(Locale.ROOT);
        if (!builder.definitions.containsKey(key)) {
            builder.definitions.put(key, new JSONObject());
            builder.definitions.put(key, builder.buildProperties(t.type()));
        }
        JSONObject items = new JSONObject();
        items.put("$ref", "#/definitions/" + key);
        if (WeightedReference.class.isAssignableFrom(t.type())) {
            return weightedReferenceArrayProperty(t.type(), items, prop, description);
        }
        prop.put("items", items);
        return "List of " + t.type().getSimpleName().replaceAll("\\QIris\\E", "") + "s (Objects)";
    }

    private String weightedReferenceArrayProperty(Class<?> entryType, JSONObject objectItem, JSONObject prop, KList<String> description) {
        JSONObject keyItem = new JSONObject();
        keyItem.put("type", "string");
        for (Field field : entryType.getDeclaredFields()) {
            if (field.isAnnotationPresent(RegistryListResource.class)) {
                SchemaOptions.describe(keyItem, field, field.getType());
                registryProperties.stringRegistryType(field, keyItem, description);
            }
        }
        JSONArray alternatives = new JSONArray();
        alternatives.put(keyItem);
        alternatives.put(objectItem);
        JSONObject items = new JSONObject();
        items.put("anyOf", alternatives);
        prop.put("items", items);
        return "List of " + entryType.getSimpleName().replaceAll("\\QIris\\E|\\QEntry\\E", "") + "s (names or weighted objects)";
    }

    private String stringArrayProperty(Field k, ArrayType t, JSONObject prop, KList<String> description) {
        String fancyType = stringArrayType(k, t, prop, description);
        JSONObject items = prop.has("items") ? prop.getJSONObject("items") : new JSONObject();
        items.put("type", "string");
        SchemaOptions.describe(items, k, t.type());
        if (k.isAnnotationPresent(StringOptions.class)) {
            putClosedValues(k, items);
        }
        prop.put("items", items);
        return fancyType;
    }

    private String stringArrayType(Field k, ArrayType t, JSONObject prop, KList<String> description) {
        String registryType = registryProperties.stringArrayRegistryType(k, prop, description);
        if (registryType != null) {
            return registryType;
        }
        if (SchemaKeyedTypes.isKeyed(t.type())) {
            return enums.addEnumList(prop, description, t, SchemaKeyedTypes.values(t.type()), Function.identity());
        }
        if (t.type().isEnum()) {
            return enums.addEnumList(prop, description, t, SchemaEnums.enumNames(t.type()), Function.identity());
        }
        return "List of Text";
    }

    private String unexpectedType(String type, Field k, Class<?> cl) {
        builder.warnings.add("Unexpected Schema Type: " + type + " for field " + k.getName() + " (" + k.getType().getSimpleName() + ") in class " + cl.getSimpleName());
        return "Unknown Type";
    }

    private JSONObject describeProperty(Field k, Class<?> cl, JSONObject prop, String type, String fancyType, KList<String> description) {
        KList<String> d = new KList<>();
        d.add("<h>" + k.getName() + "</h>");
        d.add(builder.getFieldDescription(k) + "<hr></hr>");
        d.add("<h>" + fancyType + "</h>");
        String typeDesc = builder.getDescription(k.getType());
        boolean present = !typeDesc.isBlank();
        if (present) {
            d.add(typeDesc);
        }

        present = appendSnippetHint(k, d, present);
        putDefaultValue(k, cl, prop, d, present);

        description.forEach((g) -> d.add(g.trim()));
        String desc = d.toString("\n")
                .replace("<hr></hr>", "\n")
                .replace("<h>", "")
                .replace("</h>", "");
        String hDesc = d.toString("<br>");
        prop.put("type", k.getType() == ProceduralValue.class
                ? new JSONArray().put("number").put("array").put("object") : type);
        prop.put("description", desc);
        prop.put("x-intellij-html-description", hDesc);
        prop.put("x-doc", builder.getFieldDescription(k));
        putUnset(k, prop);
        return builder.buildSnippet(prop, k.getType());
    }

    private static void putUnset(Field k, JSONObject prop) {
        Unset unset = k.getDeclaredAnnotation(Unset.class);
        if (unset != null) {
            prop.put("x-unset", switch (unset.value()) {
                case NUMBER -> unset.number();
                case SETTING -> new JSONObject().put("setting", unset.setting());
                default -> unset.value().key();
            });
        }
    }

    private boolean appendSnippetHint(Field k, KList<String> d, boolean present) {
        Snippet snippet = k.getType().getDeclaredAnnotation(Snippet.class);
        if (snippet == null) {
            ArrayType array = k.getType().getDeclaredAnnotation(ArrayType.class);
            if (array != null) {
                snippet = array.type().getDeclaredAnnotation(Snippet.class);
            }
        }

        if (snippet == null) {
            return present;
        }

        String sm = snippet.value();
        if (present) {
            d.add("    ");
        }
        d.add("You can instead specify \"snippet/" + sm + "/some-name.json\" to use a snippet file instead of specifying it here.");
        return false;
    }

    private void putDefaultValue(Field k, Class<?> cl, JSONObject prop, KList<String> d, boolean present) {
        Object instance;
        try {
            instance = cl.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException | LinkageError e) {
            return;
        }

        try {
            k.setAccessible(true);
            Object value = k.get(instance);

            if (value != null) {
                if (present) {
                    d.add("    ");
                }
                if (value instanceof List) {
                    d.add(SchemaBuilder.SYMBOL_LIMIT__N + " Default Value is an empty list");
                } else if (k.getType().isAnnotationPresent(AcceptsPlainNumber.class)) {
                    d.add(SchemaBuilder.SYMBOL_LIMIT__N + " Default Value is " + value);
                } else if (!k.getType().isPrimitive() && !(value instanceof Number) && !(value instanceof String) && !(value instanceof Enum<?>) && !SchemaKeyedTypes.isKeyed(k.getType())) {
                    d.add(SchemaBuilder.SYMBOL_LIMIT__N + " Default Value is a default object (create this object to see default properties)");
                } else {
                    d.add(SchemaBuilder.SYMBOL_LIMIT__N + " Default Value is " + value);
                }
                prop.put("default", SchemaDefaults.json(value));
            }
        } catch (Throwable e) {
            IrisLogging.reportError("Schema default value unavailable for "
                    + cl.getCanonicalName() + "." + k.getName(), e);
        }
    }
}
