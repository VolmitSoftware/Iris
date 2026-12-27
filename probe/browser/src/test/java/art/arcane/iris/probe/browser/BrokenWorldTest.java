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

package art.arcane.iris.probe.browser;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** A world that cannot be shown as Iris generates it says why, and where in the pack. */
public final class BrokenWorldTest {
    @Rule
    public final TemporaryFolder work = new TemporaryFolder();

    private final JsonObject files = new JsonObject();
    private final JsonArray requests = new JsonArray();
    private final List<Consumer<JsonObject>> expected = new ArrayList<>();

    @Before
    public void writePack() {
        put(files, "dimensions/world.json", "{'regions': ['plain']}");
        put(files, "regions/plain.json", "{'landBiomes': ['meadow']}");
        put(files, "biomes/meadow.json", "{}");
    }

    @After
    public void askTheModule() throws IOException, InterruptedException {
        for (String build : BuiltModule.BUILDS) {
            JsonArray answers = BuiltModule.ask(build, files, requests, work.newFolder().toPath()).getAsJsonArray("answers");
            for (int index = 0; index < expected.size(); index++) {
                expected.get(index).accept(answers.get(index).getAsJsonObject());
            }
        }
    }

    @Test
    public void aMissingFileIsReportedWhereItIsNamed() {
        refused("dimensions/world.json", "{'regions': ['plain', 'gone']}", "$.regions[1]", "no file regions/gone.json");
        refused("regions/plain.json", "{'landBiomes': ['meadow'], 'seaBiomes': [{'biome': 'gone', 'weight': 2}]}", "$.seaBiomes[0]", "no file biomes/gone.json");
        refused("biomes/meadow.json", "{'children': ['meadow', 'gone']}", "$.children[1]", "no file biomes/gone.json");
        refused("biomes/meadow.json", "{'generators': [{}, {'generator': 'gone', 'max': 2}]}", "$.generators[1].generator", "no file generators/gone.json");
        refused("biomes/meadow.json", "{'childStyle': {'fracture': {'expression': 'gone'}}}", "$.childStyle.fracture.expression", "no file expressions/gone.json");
        refused("dimensions/world.json", "{'regions': ['plain'], 'focus': 'gone'}", "$.focus", "no file biomes/gone.json");
        refused("dimensions/world.json", "{'regions': ['plain'], 'focusRegion': 'gone'}", "$.focusRegion", "no file regions/gone.json");
        ask("nowhere", new JsonObject(), answer -> assertProblem(answer, "dimensions/nowhere.json", "", "no file dimensions/nowhere.json"));
    }

    @Test
    public void aSettingThatIrisRefusesIsReported() {
        refused("dimensions/world.json", "{'regions': []}", "$.regions", "no region");
        refused("dimensions/world.json", "{'regions': ['plain'], 'continentalStyle': {'zoom': 0}}", "$.continentalStyle", "zoom");
        refused("regions/plain.json", "{'seaBiomes': ['meadow']}", "$.landBiomes", "needs a land biome");
        refused("biomes/meadow.json", "{'rarity': 'often'}", "$.rarity", "often");
    }

    @Test
    public void whatAPreviewCannotShowIsReported() {
        limited("dimensions/world.json", "{'regions': ['plain'], 'landmarks': [{}]}", "$.landmarks", "landmarks");
        limited("dimensions/world.json", "{'regions': ['plain'], 'imageMaps': [{'key': 'a'}, {'application': 'BIOME'}]}", "$.imageMaps[1]", "sets the biome");
        limited("dimensions/world.json", "{'regions': ['plain'], 'imageMaps': [{'application': 'REGION'}]}", "$.imageMaps[0]", "sets the region");
        limited("dimensions/world.json", "{'regions': ['plain'], 'imageMaps': [{'application': 'TERRAIN_HEIGHT'}]}", "$.imageMaps[0]", "sets the terrain height");
        limited("dimensions/world.json", "{'regions': ['plain'], 'regionStyle': {'imageMap': 'map'}}", "$.regionStyle.imageMap", "needs the engine");
    }

    @Test
    public void aBrokenShoreOrCaveLeavesTheRestAsItIs() {
        String shore = "{'landBiomes': ['meadow'], 'shoreBiomes': ['meadow', 'gone']}";
        String cave = "{'landBiomes': ['meadow'], 'caveBiomes': ['gone']}";
        refused("regions/plain.json", shore, "$.shoreBiomes[1]", "no file biomes/gone.json");
        refused("regions/plain.json", cave, "$.caveBiomes[0]", "no file biomes/gone.json");
        JsonObject broken = new JsonObject();
        put(broken, "regions/plain.json", cave);
        for (String target : new String[]{"shore", "cave", "surface"}) {
            ask("world", broken, answer -> assertProblem(answer, "regions/plain.json", "$.caveBiomes[0]", "gone"), "height", target);
        }
        ask("world", broken, answer -> {
            assertTrue(answer.toString(), answer.has("values"));
            assertEquals("[\"meadow\",\"meadow\",\"meadow\",\"meadow\"]", answer.get("land").toString());
        }, "region", "biome", "height", "land", "sea");
    }

    @Test
    public void whatAPreviewLeavesOutIsListed() {
        ask("world", new JsonObject(), answer -> assertEquals("[]", answer.get("missing").toString()));
        JsonObject everything = new JsonObject();
        put(everything, "dimensions/world.json", "{'regions': ['plain'], 'hydrology': {'enabled': true}, 'terrainTransform': {},"
                + "'imageMaps': [{'application': 'SURFACE_BLOCK'}]}");
        put(everything, "regions/plain.json", "{'landBiomes': ['meadow'], 'shoreBiomes': ['meadow']}");
        put(everything, "biomes/meadow.json", "{'terrain3D': {}}");
        ask("world", everything, answer -> assertEquals("[\"rivers\",\"terrain3D\",\"terrainTransform\"]", answer.get("missing").toString()));
        JsonObject disabled = new JsonObject();
        put(disabled, "dimensions/world.json", "{'regions': ['plain'], 'hydrology': {}}");
        put(disabled, "biomes/meadow.json", "{'terrain3D': {'enabled': false}}");
        ask("world", disabled, answer -> assertEquals("[]", answer.get("missing").toString()));
    }

    /** The world opens again when the file is as it was. */
    private void refused(String path, String text, String at, String message) {
        refused(path, text, at, message, false);
    }

    private void limited(String path, String text, String at, String message) {
        refused(path, text, at, message, true);
    }

    private void refused(String path, String text, String at, String message, boolean limit) {
        JsonObject broken = new JsonObject();
        put(broken, path, text);
        ask("world", broken, answer -> {
            assertProblem(answer, path, at, message);
            assertEquals(answer.toString(), limit, answer.get("limit").getAsBoolean());
        });
        JsonObject mended = new JsonObject();
        mended.add(path, files.get(path));
        ask("world", mended, answer -> assertTrue(answer.toString(), answer.has("values")));
    }

    private static void assertProblem(JsonObject answer, String file, String at, String message) {
        assertTrue(message + " is not reported", answer.has("message"));
        assertEquals(answer.toString(), file, answer.get("file").getAsString());
        assertEquals(answer.toString(), at, answer.get("at").getAsString());
        assertTrue(answer.toString(), answer.get("message").getAsString().contains(message));
    }

    private void ask(String dimension, JsonObject change, Consumer<JsonObject> answer, String... targets) {
        JsonObject world = new JsonObject();
        world.addProperty("dimension", dimension);
        JsonObject grid = new JsonObject();
        for (String size : new String[]{"width", "height", "step"}) {
            grid.addProperty(size, 2);
        }
        grid.addProperty("x", 0);
        grid.addProperty("z", 0);
        JsonObject request = new JsonObject();
        request.add("change", change);
        request.add("world", world);
        request.add("grid", grid);
        if (targets.length > 0) {
            JsonArray asked = new JsonArray();
            List.of(targets).forEach(asked::add);
            request.add("targets", asked);
        }
        requests.add(request);
        expected.add(answer);
    }

    private static void put(JsonObject files, String path, String text) {
        files.addProperty(path, text.replace('\'', '"'));
    }
}
