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
package art.arcane.iris.generation.procedural.part;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

/** Filling a recipe's params gives the recipe that has those numbers written in its JSON. */
public class ParamFillerTest {
    private static final Gson GSON = new Gson();
    private static final String RECIPE = """
            {"variants":4,"seed":9,"params":[{"name":"tall","value":[4,9]},{"name":"wide","value":2}],
             "materials":[{"role":"rock","block":"minecraft:stone"}],
             "parts":[{"stem":{"length":{"param":"tall"},"radius":[{"param":"wide","times":0.5},{"param":"wide","plus":1}],"curve":4},
                       "children":[{"at":0.5,"blob":{"radius":{"param":"wide","times":[1,2]}}},{"at":1,"blob":{"radius":3}}]},
                      {"choose":[{"weight":1,"part":{"field":{"height":{"param":"tall","times":2},"radius":4}}},{"weight":2}]},
                      {"stem":{"length":7,"radius":[[0,2],[1,0.5]]}}],
             "decorations":[{"block":"minecraft:vine","on":["rock"],"at":"SIDE","chance":0.3,"length":{"shape":"power","exponent":{"param":"wide"},"from":1,"to":{"param":"tall"}}},
                            {"block":"minecraft:torch","on":["rock"],"at":"TOP","chance":0.1}]}""";

    @Test
    public void everyParamIsReplacedAndEverythingElseStays() {
        Map<String, Double> params = Map.of("tall", 6.5, "wide", 3D);
        ProceduralObject filled = new ParamFiller(GSON.fromJson(RECIPE, ProceduralObject.class)).filled(params);

        assertEquals(GSON.toJsonTree(GSON.fromJson(filled(JsonParser.parseString(RECIPE), params), ProceduralObject.class)), GSON.toJsonTree(filled));
    }

    @Test
    public void onlyWhatLeadsToAParamIsCopied() {
        ProceduralObject recipe = GSON.fromJson(RECIPE, ProceduralObject.class);
        ParamFiller filler = new ParamFiller(recipe);
        ProceduralObject filled = filler.filled(Map.of("tall", 6D, "wide", 3D));

        assertNotSame(recipe.parts().getFirst(), filled.parts().getFirst());
        assertSame(recipe.parts().get(2), filled.parts().get(2));
        assertSame(recipe.materials().getFirst(), filled.materials().getFirst());
        assertSame(recipe.parts().getFirst().children().get(1), filled.parts().getFirst().children().get(1));
        assertEquals("the recipe itself keeps its params", GSON.toJsonTree(GSON.fromJson(RECIPE, ProceduralObject.class)), GSON.toJsonTree(recipe));
    }

    @Test
    public void aRecipeWithoutParamsIsUsedAsItIs() {
        ProceduralObject recipe = GSON.fromJson("{\"parts\":[{\"stem\":{\"length\":[4,8]}}]}", ProceduralObject.class);

        assertSame(recipe, new ParamFiller(recipe).filled(Map.of("room", 4D)));
    }

    /** What the settings that name params are with these numbers, and all others as they are. */
    private static JsonElement filled(JsonElement json, Map<String, Double> params) {
        if (json instanceof JsonArray array) {
            JsonArray copy = new JsonArray();
            array.forEach(value -> copy.add(filled(value, params)));
            return copy;
        }
        if (!(json instanceof JsonObject object)) {
            return json;
        }
        if (object.has(ParamReference.PARAM)) {
            return GSON.toJsonTree(ParamReference.fill(GSON.fromJson(object, Object.class), params));
        }
        JsonObject copy = new JsonObject();
        object.entrySet().forEach(setting -> copy.add(setting.getKey(), filled(setting.getValue(), params)));
        return copy;
    }

    @Test
    public void aValueIsWrittenTheWayItWasRead() {
        for (String json : List.of("4.0", "0.0", "-0.0", "16.0", "17.0", "2.25", "-3.0", "[3.0,8.0]", "[8.0,3.0]", "{\"min\":1.0,\"max\":2.0}",
                "[[0.0,1.0],[0.6,0.8],[1.0,0.2]]", "[[1.0,1.0],[0.0,0.5]]", "{\"shape\":\"power\",\"exponent\":3.0,\"to\":4.0}",
                "{\"param\":\"tall\"}", "{\"param\":\"tall\",\"times\":0.5,\"plus\":-1.0}", "{\"plus\":2.0,\"param\":\"tall\"}", "{\"param\":\"tall\",\"times\":1.0}",
                "{\"param\":\"tall\",\"times\":[1.0,2.0]}", "[{\"param\":\"tall\"},8.0]")) {
            ProceduralValue value = GSON.fromJson(json, ProceduralValue.class);
            assertEquals(json, GSON.toJson(value));
            assertEquals(GSON.fromJson(json, Object.class).toString(), value.toString());
        }
    }

    @Test
    public void aParamAloneGivesTheNumberItsJsonDoes() {
        Random random = new Random(6L);
        for (int run = 0; run < 500; run++) {
            Map<String, Object> json = new LinkedHashMap<>(Map.of(ParamReference.PARAM, "tall"));
            if (random.nextBoolean()) {
                json.put(ParamReference.TIMES, random.nextInt(9) / 3D - 1);
            }
            if (random.nextBoolean()) {
                json.put(ParamReference.PLUS, random.nextGaussian());
            }
            Map<String, Double> params = Map.of("tall", random.nextGaussian() * 20);
            ProceduralValue value = GSON.fromJson(GSON.toJson(json), ProceduralValue.class);
            assertEquals(Set.of("tall"), value.params());
            assertEquals(((Number) ParamReference.fill(json, params)).doubleValue(), value.with(params).at(0.5), 0);
        }
        ProceduralValue unknown = GSON.fromJson("{\"param\":\"tall\"}", ProceduralValue.class);
        assertThrows(IllegalArgumentException.class, () -> unknown.with(Map.of("wide", 1D)));
        assertThrows(IllegalArgumentException.class, () -> unknown.at(0));
    }

    @Test
    public void theSmallWholeNumbersAreSharedAndKeepTheirValue() {
        for (int number = -2; number < 40; number++) {
            assertEquals(number, ProceduralValue.constant(number).at(0.5), 0);
            assertEquals(number + 0.5, ProceduralValue.constant(number + 0.5).at(0.5), 0);
        }
        assertSame(ProceduralValue.constant(3), GSON.fromJson("3", ProceduralValue.class));
        assertEquals("a negative zero stays one", Double.doubleToRawLongBits(-0D), Double.doubleToRawLongBits(ProceduralValue.constant(-0D).at(0)));
    }
}
