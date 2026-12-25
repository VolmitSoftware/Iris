package art.arcane.iris.pack.schema;

import art.arcane.iris.generation.decoration.IrisDecorationStep;
import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyDelta;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.procedural.part.ProceduralPart;
import art.arcane.iris.generation.procedural.part.ProceduralValue.CurveShape;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.structure.nativegen.IrisImportedFeatureBiomeRule;
import art.arcane.iris.structure.nativegen.IrisImportedFeatureControl;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.json.JSONObject;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The schema offers a value exactly when the Iris code that reads the setting takes it. */
public class SchemaAcceptanceTest {
    private static final String VALUE_DEFINITION = "procedural-value";

    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public final EmptySchemaPack pack = new EmptySchemaPack();

    @Test
    public void biomeRulesOfferWhatTheyMatch() {
        JSONObject source = source(schema(IrisImportedFeatureBiomeRule.class), "biomes");

        assertEquals(biomeRule("minecraft:dark", "minecraft:dark_forest"), source.getBoolean("prefixes"));
        assertEquals(biomeRule("minecraft:", "minecraft:dark_forest"), source.getBoolean("namespaces"));
        assertEquals(biomeRule("#minecraft:is_forest", "minecraft:dark_forest"), source.getBoolean("tags"));
        assertEquals(biomeRule("dark_forest", "minecraft:dark_forest"), source.getBoolean("shortNames"));
        assertEquals(biomeRule("#is_forest", "minecraft:dark_forest"), source.getBoolean("shortNames"));
    }

    @Test
    public void featureListsOfferWhatTheyMatch() {
        JSONObject families = source(schema(IrisImportedFeatureControl.class), "disabled");
        assertEquals(denied("minecraft:ore"), families.getBoolean("prefixes"));
        assertEquals(denied("minecraft:"), families.getBoolean("namespaces"));
        assertEquals(denied("ore_iron"), families.getBoolean("shortNames"));

        JSONObject exact = source(schema(IrisImportedFeatureControl.class), "disabledExact");
        assertEquals(deniedExactly("minecraft:ore"), exact.getBoolean("prefixes"));
        assertEquals(deniedExactly("minecraft:"), exact.getBoolean("namespaces"));
        assertEquals(deniedExactly("ore_iron"), exact.getBoolean("shortNames"));

        JSONObject rules = schema(IrisImportedFeatureBiomeRule.class);
        assertEquals(families.toString(), source(rules, "disabled").toString());
        assertEquals(exact.toString(), source(rules, "disabledExact").toString());
    }

    @Test
    public void deltaChannelsOfferEveryAcceptedCount() {
        JSONObject channels = schema(IrisHydrologyDelta.class).getJSONObject("properties").getJSONObject("channels");
        Set<Integer> accepted = new TreeSet<>();
        for (int count = -1; count <= HydrologySettings.MAX_DELTA_CHANNELS + 1; count++) {
            if (acceptsChannels(count)) {
                accepted.add(count);
            }
        }

        assertEquals(new Gson().toJson(accepted), channels.getJSONArray("enum").toString());
    }

    @Test
    public void everyFormOfAProceduralValueIsReadable() {
        JSONObject schema = schema(ProceduralPart.class);
        JSONObject setting = schema.getJSONObject("properties").getJSONObject("at");
        assertEquals("#/definitions/" + VALUE_DEFINITION, setting.getString("$ref"));
        assertEquals("[\"number\",\"array\",\"object\"]", setting.getJSONArray("type").toString());

        JsonArray forms = forms(schema);
        List<String> labels = new ArrayList<>();
        for (JsonElement form : forms) {
            String label = form.getAsJsonObject().get("x-label").getAsString();
            JsonElement written = form.getAsJsonObject().get("x-example");
            String example = written == null ? "1" : written.toString();
            labels.add(label);
            assertTrue(example, readable(example));
            assertEquals(example, List.of(label), matching(forms, example));
        }
        assertEquals(List.of("Constant", "Range", "Keyframes", "Min and max", "Param", "Curve"), labels);
    }

    @Test
    public void theFormsTakeWhatIrisReadsAndNothingElse() {
        JsonArray forms = forms(schema(ProceduralPart.class));
        List<String> written = new ArrayList<>(List.of("5", "-2.5", "[3, 8]", "[[0, 1], [0.6, 0.8], [1, 0.2]]", "[[0, 1]]",
                "{\"min\": 3, \"max\": 8}", "{\"shape\": \"power\", \"exponent\": 3, \"from\": 0, \"to\": 1}",
                "\"5\"", "true", "[]", "[1]", "[1, 2, 3]", "[[0, 1], [1]]", "[[0, 1], 2]", "[1, \"a\"]", "{}", "{\"min\": 3}", "{\"max\": 3}",
                "{\"min\": \"a\", \"max\": 1}", "{\"shape\": \"missing\"}", "{\"shape\": \"linear\", \"from\": \"a\"}",
                "{\"param\": \"size\"}", "{\"param\": \"size\", \"times\": [1, 2], \"plus\": 3}", "{\"param\": \"size\", \"times\": \"a\"}", "{\"param\": \"size\", \"minus\": 1}",
                "[3, {\"param\": \"size\"}]", "[[0, 1], [1, {\"param\": \"size\", \"times\": 0.5}]]", "{\"min\": {\"param\": \"size\"}, \"max\": 9}",
                "{\"shape\": \"linear\", \"to\": {\"param\": \"size\"}}"));
        for (CurveShape shape : CurveShape.values()) {
            written.add("{\"shape\": \"" + shape.key() + "\"}");
        }
        for (String value : written) {
            assertEquals(value, readable(value), !matching(forms, value).isEmpty());
        }
    }

    @Test
    public void theCurveFormHoldsEveryShapeAndParameter() {
        JsonArray forms = forms(schema(ProceduralPart.class));
        JsonObject properties = forms.get(forms.size() - 1).getAsJsonObject().getAsJsonObject("properties");
        Set<String> expected = new TreeSet<>(Set.of("shape", "from", "to"));
        JsonArray shapes = new JsonArray();
        for (CurveShape shape : CurveShape.values()) {
            shapes.add(shape.key());
            shape.parameters().forEach((CurveShape.Parameter parameter) -> expected.add(parameter.name()));
        }

        assertEquals(expected, new TreeSet<>(properties.keySet()));
        JsonObject shape = properties.getAsJsonObject("shape");
        assertEquals(shapes, shape.getAsJsonArray("enum"));
        assertFalse(shape.getAsJsonObject("x-options").get("open").getAsBoolean());
        assertEquals(shapes, shape.getAsJsonObject("x-options").getAsJsonArray("sources").get(0).getAsJsonObject().getAsJsonArray("values"));
        assertEquals(ProceduralValue.DEFAULT_FROM, properties.getAsJsonObject("from").get("default").getAsDouble(), 0D);
        assertEquals(ProceduralValue.DEFAULT_TO, properties.getAsJsonObject("to").get("default").getAsDouble(), 0D);
    }

    @Test
    public void blockStatesAreANamedProperty() {
        JSONObject schema = schema(IrisBlockData.class);
        JSONObject data = schema.getJSONObject("properties").getJSONObject("data");

        assertEquals("object", data.getString("type"));
        assertTrue(data.getBoolean("x-states"));
        assertEquals("{}", data.getJSONObject("default").toString());
        assertEquals("Optional properties for this block data such as 'waterlogged': true", data.getString("x-doc"));
        assertFalse("there is no condition without known blocks", schema.has("allOf"));
        assertFalse(schema.toString().contains("\"!"));
    }

    private JSONObject schema(Class<?> type) {
        JSONObject schema = new SchemaBuilder(type, pack.data()).construct();
        if (!schema.has("anyOf")) {
            return schema;
        }
        JSONObject object = schema.getJSONArray("anyOf").getJSONObject(0);
        return object.put("definitions", schema.getJSONObject("definitions"));
    }

    private static JSONObject source(JSONObject schema, String property) {
        return schema.getJSONObject("properties").getJSONObject(property).getJSONObject("items")
                .getJSONObject("x-options").getJSONArray("sources").getJSONObject(0);
    }

    private static boolean biomeRule(String entry, String biome) {
        return new IrisImportedFeatureBiomeRule().setBiomes(new KList<>(entry)).appliesTo(biome, Set.of("minecraft:is_forest"));
    }

    private static boolean denied(String entry) {
        return !new IrisImportedFeatureControl().setEnabled(true).setDisabled(new KList<>(entry)).shouldGenerate("minecraft:ore_iron", IrisDecorationStep.UNDERGROUND_ORES.ordinal());
    }

    private static boolean deniedExactly(String entry) {
        return !new IrisImportedFeatureControl().setEnabled(true).setDisabledExact(new KList<>(entry)).shouldGenerate("minecraft:ore_iron", IrisDecorationStep.UNDERGROUND_ORES.ordinal());
    }

    private static boolean acceptsChannels(int count) {
        IrisHydrology config = new IrisHydrology();
        config.getTiers().getFirst().getDelta().setChannels(count);
        try {
            HydrologySettings.compile(config, 1337L, 62, -64, 320);
            return true;
        } catch (IllegalArgumentException refused) {
            return false;
        }
    }

    private static JsonArray forms(JSONObject schema) {
        return JsonParser.parseString(schema.getJSONObject("definitions").getJSONObject(VALUE_DEFINITION).toString())
                .getAsJsonObject().getAsJsonArray("anyOf");
    }

    private static boolean readable(String value) {
        try {
            new Gson().fromJson(value, ProceduralValue.class);
            return true;
        } catch (JsonParseException refused) {
            return false;
        }
    }

    private static List<String> matching(JsonArray forms, String written) {
        JsonElement value = JsonParser.parseString(written);
        List<String> labels = new ArrayList<>();
        for (JsonElement form : forms) {
            if (takes(form.getAsJsonObject(), value)) {
                labels.add(form.getAsJsonObject().get("x-label").getAsString());
            }
        }
        return labels;
    }

    private static boolean takes(JsonObject schema, JsonElement value) {
        if (schema.has("$ref")) {
            return readable(value.toString());
        }
        if (schema.has("anyOf")) {
            return schema.getAsJsonArray("anyOf").asList().stream().anyMatch((JsonElement form) -> takes(form.getAsJsonObject(), value));
        }
        return switch (schema.get("type").getAsString()) {
            case "number" -> value instanceof JsonPrimitive number && number.isNumber();
            case "string" -> !schema.has("enum") ? value instanceof JsonPrimitive text && text.isString() : schema.getAsJsonArray("enum").contains(value);
            case "array" -> value instanceof JsonArray list && list.size() >= schema.get("minItems").getAsInt()
                    && (!schema.has("maxItems") || list.size() <= schema.get("maxItems").getAsInt())
                    && list.asList().stream().allMatch((JsonElement item) -> takes(schema.getAsJsonObject("items"), item));
            case "object" -> value instanceof JsonObject object
                    && (!schema.has("additionalProperties") || schema.getAsJsonObject("properties").keySet().containsAll(object.keySet()))
                    && schema.getAsJsonArray("required").asList().stream().allMatch((JsonElement name) -> object.has(name.getAsString()))
                    && schema.getAsJsonObject("properties").entrySet().stream().allMatch((Map.Entry<String, JsonElement> property) ->
                    !object.has(property.getKey()) || takes(property.getValue().getAsJsonObject(), object.get(property.getKey())));
            default -> throw new AssertionError(schema);
        };
    }
}
