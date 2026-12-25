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

import art.arcane.iris.generation.mantle.CavePreview;
import art.arcane.iris.generation.mantle.CaveSample;
import art.arcane.iris.generation.mantle.EngineCaves;
import art.arcane.iris.probe.EngineMaps;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Compares the caves of all builds with the ones that the carvers of an engine leave in its mantle. */
public final class BrowserCaveTest {
    private static final long SEED = -6_273_188_232_032_513_096L;
    private static final int GROUND = 54;
    // Single layers, which no loose rock is taken out of.
    private static final List<CaveSample.Box> BOXES = List.of(new CaveSample.Box(-37, -21, 5, 48, 1, 40, 1),
            new CaveSample.Box(100_003, 7, -70_009, 48, 1, 48, 1), new CaveSample.Box(-300, 44, 900, 40, 1, 40, 1),
            new CaveSample.Box(-25, -63, -25, 16, 90, 16, 4));
    private static final String DIMENSION = "{'regions': ['only'], 'dimensionHeight': {'min': -64, 'max': 192}, 'fluidHeight': 40,"
            + "'caveLavaHeight': 14, 'varyCaveWalls': %s, 'caveDensitySamplingStep': %d}";
    private static final Map<String, String> CAVES = new LinkedHashMap<>();

    static {
        CAVES.put("noise/plain", "{'biome': 'pale', 'noise': {'enabled': true, 'sampleStep': 1}}");
        CAVES.put("noise/pairs", "{'noise': {'enabled': true, 'sampleStep': 2, 'densityThreshold': 'snippet/style-range/wide',"
                + "'verticalRange': {'min': 0, 'max': 118}, 'verticalEdgeFade': 24, 'verticalEdgeFadeStrength': 0.3}}");
        CAVES.put("noise/thirds", "{'noise': {'enabled': true, 'sampleStep': 3, 'warpStrength': 9, 'warpStyle': {'style': 'SIMPLEX', 'zoom': 2},"
                + "'detailWeight': 0.6, 'thresholdBias': -0.1}}");
        CAVES.put("noise/layered", "{'noise': {'enabled': true, 'adaptiveSampling': false, 'allowSurfaceBreak': true, 'surfaceBreakNoiseThreshold': 0,"
                + "'surfaceBreakDepth': 20, 'surfaceBreakThresholdBoost': 0.3, 'surfaceClearance': 4,"
                + "'modules': [{'style': {'style': 'CELLULAR'}, 'weight': 0.7}, {'style': {'expression': 'waves'}, 'invert': true, 'verticalRange': {'min': 20, 'max': 90}}]}}");
        CAVES.put("noise/wet", "{'noise': {'enabled': true, 'allowFluid': true, 'fluidRequiresFloor': true, 'fluidMinDepthBelowSurface': 2, 'allowLava': false}}");
        CAVES.put("noise/flooded", "{'noise': {'enabled': true, 'allowFluid': true, 'fluidRequiresFloor': false, 'fluidMinDepthBelowSurface': 2}}");
        CAVES.put("shapes/tunnel", "{'biome': 'pale', 'depth': {'min': -60, 'max': {'min': 40, 'max': 70}}, 'opensToSurface': true, 'tunnel':"
                + "{'width': {'min': 6, 'max': 14}, 'height': 9, 'spacing': {'horizontal': 40, 'vertical': 24}, 'coverage': 0.8, 'warp': {'style': 'SIMPLEX', 'zoom': 3, 'multiplier': 20}}}");
        CAVES.put("shapes/patches", "{'depth': {'min': -60, 'max': 50}, 'tunnel': {'width': 12, 'spacing': {'horizontal': 30, 'vertical': 30},"
                + "'coverage': {'share': {'min': 0.2, 'max': 0.9}, 'softness': 0.6, 'style': {'expression': 'waves'}}}}");
        CAVES.put("shapes/halls", "{'biome': 'pale', 'seed': 77, 'fade': 4, 'surfaceClearance': 2, 'depth': {'min': -64, 'max': 60}, 'cavern': {'size': 40, 'height': 30,"
                + "'coverage': 0.5, 'roughness': 0.7, 'terraces': 5, 'pillars': {'spacing': 12, 'thickness': {'min': 2, 'max': 6}, 'biome': 'dark', 'ring': 3,"
                + "'forms': [{'shape': 'HOURGLASS', 'weight': 3}, {'shape': 'STALAGMITE', 'lean': 0.3}, {'shape': 'TIERED'}, {'shape': 'ARCH'}, {'shape': 'JAWS'}]}}}");
        CAVES.put("shapes/spires", "{'depth': {'min': -64, 'max': 60}, 'cavern': {'size': 40, 'height': 40, 'coverage': 0.55, 'style': {'style': 'CELLULAR'},"
                + "'pillars': {'spacing': 9, 'thickness': 4, 'vertical': 20, 'flare': 2}}}");
        CAVES.put("shapes/lakes", "{'biome': 'pale', 'allowFluid': true, 'fluid': 'WATER', 'fluidLevel': 30, 'fluidMinDepthBelowSurface': 0, 'lavaLevel': -50,"
                + "'depth': {'min': -64, 'max': 60}, 'cavern': {'size': 24, 'height': 24, 'coverage': 0.3, 'roughness': 1}}");
        CAVES.put("shapes/springs", "{'allowFluid': true, 'fluid': 'WATER', 'fluidRequiresFloor': false, 'allowLava': false,"
                + "'depth': {'min': -64, 'max': 60}, 'cavern': {'size': 32, 'coverage': 0.4}, 'tunnel': {}}");
    }

    @Rule
    public final TemporaryFolder work = new TemporaryFolder();

    @Test
    public void everyCaveMatchesTheEngine() throws Exception {
        compare(files(true, 4));
        compare(files(false, 1));
    }

    @Test
    public void aBrokenCaveNamesThePlace() throws Exception {
        broken("{'cavern': {'size': {'min': 3}}}", "$.cavern.size", "max is missing");
        broken("{'cavern': {'size': {'min': 3, 'max': 5, 'middle': 4}}}", "$.cavern.size.middle", "middle");
        broken("{'tunnel': {'width': 'wide'}}", "$.tunnel.width", "Expected an object");
        broken("{'cavern': {'style': {'style': 'NOPE'}}}", "$.cavern.style.style", "NOPE");
        broken("{'noise': {}}", "", "disabled");
        broken("{'biome': 'pale'}", "", "unavailable");
    }

    private void compare(JsonObject files) throws Exception {
        Path pack = work.newFolder().toPath();
        for (Map.Entry<String, JsonElement> file : files.entrySet()) {
            write(pack.resolve(file.getKey()), file.getValue().getAsString());
        }
        for (Map.Entry<String, String> cave : CAVES.entrySet()) {
            write(pack.resolve("caves/" + cave.getKey() + ".json"), json(cave.getValue()));
        }
        JsonArray requests = new JsonArray();
        CAVES.forEach((String key, String text) -> BOXES.forEach(box -> requests.add(request(key, text, box))));
        List<View> views = EngineMaps.ask(pack, "world", SEED, engine -> {
            List<View> found = new ArrayList<>();
            for (String key : CAVES.keySet()) {
                for (CaveSample.Box box : BOXES) {
                    found.add(new View(key + " " + box, EngineCaves.cells(engine, key, GROUND, box),
                            key.startsWith("noise/") ? EngineCaves.density(engine, key, box) : null));
                }
            }
            return found;
        });
        Set<Integer> kinds = new TreeSet<>();
        for (String build : BuiltModule.BUILDS) {
            JsonArray answers = BuiltModule.ask(build, files, requests, work.newFolder().toPath()).getAsJsonArray("answers");
            for (int index = 0; index < views.size(); index++) {
                views.get(index).check(build, answers.get(index).getAsJsonObject(), kinds);
            }
        }
        assertEquals("Every kind of block", CavePreview.Cell.values().length, kinds.size());
    }

    private void broken(String text, String at, String message) throws IOException, InterruptedException {
        JsonArray requests = new JsonArray();
        requests.add(request("broken", text, BOXES.getFirst()));
        for (String build : BuiltModule.BUILDS) {
            JsonObject problem = BuiltModule.ask(build, files(true, 4), requests, work.newFolder().toPath()).getAsJsonArray("answers").get(0).getAsJsonObject();
            assertTrue(build + " " + text + " " + problem.keySet(), problem.has("message"));
            assertEquals(problem.toString(), at, problem.get("at").getAsString());
            assertTrue(problem.toString(), problem.get("message").getAsString().contains(message));
        }
    }

    private static JsonObject files(boolean varied, int step) {
        JsonObject files = new JsonObject();
        files.addProperty("dimensions/world.json", json(DIMENSION.formatted(varied, step)));
        files.addProperty("regions/only.json", json("{'name': 'Only', 'landBiomes': ['pale'], 'seaBiomes': ['pale'], 'shoreBiomes': ['pale'], 'caveBiomes': ['pale']}"));
        files.addProperty("biomes/pale.json", json("{'name': 'Pale', 'generators': [{'generator': 'flat', 'min': 14, 'max': 20}]}"));
        files.addProperty("biomes/dark.json", json("{'name': 'Dark'}"));
        files.addProperty("generators/flat.json", json("{'composite': [{'style': {'style': 'SIMPLEX'}}]}"));
        files.addProperty("expressions/waves.json", json("{'expression': 'sin(x / 11) * cos(z / 7) / 2 + 0.5'}"));
        files.addProperty("snippet/style-range/wide.json", json("{'min': -0.1, 'max': 0.1, 'style': {'style': 'SIMPLEX', 'zoom': 4}}"));
        return files;
    }

    private static JsonObject request(String key, String text, CaveSample.Box view) {
        JsonObject cave = new JsonObject();
        cave.add("cave", JsonParser.parseString(json(text)));
        cave.addProperty("key", key);
        cave.addProperty("dimension", "world");
        cave.addProperty("seed", Long.toString(SEED));
        cave.addProperty("ground", GROUND);
        JsonObject box = new JsonObject();
        box.addProperty("x", view.x());
        box.addProperty("y", view.y());
        box.addProperty("z", view.z());
        box.addProperty("width", view.width());
        box.addProperty("height", view.height());
        box.addProperty("depth", view.depth());
        box.addProperty("step", view.step());
        JsonObject request = new JsonObject();
        request.add("cave", cave);
        request.add("box", box);
        return request;
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private static String json(String text) {
        return text.replace('\'', '"');
    }

    private record View(String name, byte[] cells, double[] density) {
        private void check(String build, JsonObject answer, Set<Integer> kinds) {
            assertTrue(build + " " + name + " " + answer, answer.has("cells"));
            byte[] found = Base64.getDecoder().decode(answer.get("cells").getAsString());
            for (int index = 0; index < found.length; index++) {
                found[index] &= 15;
                kinds.add((int) found[index]);
            }
            assertArrayEquals(build + " " + name, cells, found);
            assertEquals(density != null, answer.has("values"));
            if (density == null) {
                return;
            }
            double[] values = BuiltModule.values(answer);
            for (int index = 0; index < density.length; index++) {
                assertTrue(build + " density of " + name, BuiltModule.matches(build, density[index], values[index]));
            }
        }
    }
}
