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

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.decoration.OreBandsRuntime;
import art.arcane.iris.generation.land.SampleHills;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.iris.probe.EngineMaps;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.RNG;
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
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Compares 3D terrain and the ores on it with the engine. */
public final class BrowserTerrainTest {
    private static final long SEED = -6_273_188_232_032_513_096L;
    private static final int X = -37;
    private static final int Z = 90;
    private static final int WIDTH = 70;
    private static final int DEPTH = 45;
    private static final String CLIFFS = "'terrain3D': {'seed': 3, 'amplitude': 40, 'horizontalScale': 40, 'verticalScale': 20, 'crackDepth': 30, "
            + "'crackWidth': 6, 'crackScale': 40, 'minimumSlope': 0, 'fluidClearance': 0, 'fluidFade': 4, 'crackStyle': {'expression': 'crack'}}";
    private static final String ORES = "[{'generateSurface': true, 'threshold': 0.45, 'range': {'min': 60, 'max': 150}, 'chanceStyle': {'style': 'SIMPLEX', 'zoom': 0.2}, "
            + "'palette': {'palette': [{'block': 'minecraft:gold_block'}]}}, "
            + "{'generateSurface': true, 'threshold': 0.2, 'range': {'min': 0, 'max': 200}, 'palette': {'palette': [{'block': 'minecraft:obsidian'}]}}, "
            + "{'generateSurface': true, 'threshold': 1, 'range': {'min': 0, 'max': 4}, 'chanceStyle': {'style': 'FLAT'}, "
            + "'palette': {'palette': [{'block': 'minecraft:purpur_block'}]}}]";
    private static final List<String> BLOCKS = List.of("minecraft:gold_block", "minecraft:obsidian", "minecraft:purpur_block");

    @Rule
    public final TemporaryFolder work = new TemporaryFolder();

    @Test
    public void theRunsOfEveryColumnMatchTheEngine() throws Exception {
        JsonObject files = pack("['steep', 'flat']");
        List<Integer> engine = engine(files, BrowserTerrainTest::solids);
        assertTrue("Columns with overhangs: " + engine, overhangs(engine) > 50);
        assertSolids(files, engine);
    }

    @Test
    public void terrainBesideTheLandOfAnotherDimensionKeepsToTheEngine() throws Exception {
        JsonObject files = pack("['borrowed']");
        put(files, "regions/borrowed.json", "{'name': 'Borrowed', 'land': {'dimension': '" + SampleHills.DIMENSION + "'}}");
        put(files, SampleLandFile.PATH, SampleLandFile.text());
        assertSolids(files, engine(files, BrowserTerrainTest::solids));
    }

    @Test
    public void oresLieWhereTheEngineHasThem() throws Exception {
        JsonObject files = pack("['steep']");
        JsonArray blocks = new JsonArray();
        List<int[]> places = new ArrayList<>();
        for (int x = 0; x < 12; x++) {
            for (int y = 0; y < 210; y += x % 3 + 1) {
                places.add(new int[]{x * 3, y, x - 5});
                List.of(x * 3, x - 5, y).forEach(blocks::add);
            }
        }
        List<Integer> engine = engine(files, running -> {
            RNG rng = new RNG(running.getSeedManager().getTerrain());
            OreBandsRuntime ores = running.getPackRuntime().oreBands(running.getData().getBiomeLoader().load("steep").getSurfaceOreBands(), rng.getSeed());
            return places.stream().map(place -> {
                NativeBlockState ore = ores.contains(place[1]) ? ores.generate(place[0], place[1], place[2], rng) : null;
                return ore == null ? PreviewOres.NONE : BLOCKS.indexOf(ore.key());
            }).toList();
        });
        assertTrue(engine.containsAll(List.of(-1, 0, 1, 2)));
        JsonObject ores = new JsonObject();
        ores.add("ores", JsonParser.parseString(ORES.replace('\'', '"')));
        ores.addProperty("seed", Long.toString(SEED));
        JsonObject request = new JsonObject();
        request.add("ores", ores);
        request.add("blocks", blocks);
        assertAnswers(files, request, engine);
    }

    @Test
    public void terrainThatIrisRefusesIsReportedAtItsBiome() throws Exception {
        JsonObject files = pack("['steep']");
        put(files, "biomes/steep.json", "{'name': 'Steep', 'terrain3D': {'amplitude': 900}}");
        for (String build : BuiltModule.BUILDS) {
            JsonObject answer = ask(build, files, request()).getAsJsonObject();
            assertEquals("biomes/steep.json", answer.get("file").getAsString());
            assertEquals("$.terrain3D", answer.get("at").getAsString());
        }
    }

    private void assertSolids(JsonObject files, List<Integer> engine) throws Exception {
        assertAnswers(files, request(), engine);
    }

    private void assertAnswers(JsonObject files, JsonObject request, List<Integer> engine) throws Exception {
        for (String build : BuiltModule.BUILDS) {
            List<Integer> found = new ArrayList<>();
            ask(build, files, request).getAsJsonArray().forEach(number -> found.add(number.getAsInt()));
            assertEquals(build, engine, found);
        }
    }

    private JsonElement ask(String build, JsonObject files, JsonObject request) throws Exception {
        JsonArray requests = new JsonArray();
        requests.add(request);
        return BuiltModule.ask(build, files, requests, work.newFolder().toPath()).getAsJsonArray("answers").get(0);
    }

    private static JsonObject request() {
        JsonObject world = new JsonObject();
        world.addProperty("dimension", "world");
        world.addProperty("seed", Long.toString(SEED));
        JsonArray columns = new JsonArray();
        List.of(X, Z, WIDTH, DEPTH).forEach(columns::add);
        JsonObject request = new JsonObject();
        request.add("world", world);
        request.add("solids", columns);
        return request;
    }

    private static List<Integer> solids(Engine engine) {
        IrisComplex complex = engine.getComplex();
        List<Integer> runs = new ArrayList<>();
        for (int z = Z; z < Z + DEPTH; z++) {
            for (int x = X; x < X + WIDTH; x++) {
                Terrain3DColumn shaped = complex.naturalTerrainColumn(x, z);
                Terrain3DColumn column = shaped != null ? shaped
                        : Terrain3DColumn.unshaped(complex.getNaturalHeightStream().getDouble(x, z), engine.getHeight());
                runs.add(column.spanCount());
                for (int span = 0; span < column.spanCount(); span++) {
                    runs.add(column.ceiling(span));
                    runs.add(column.floor(span));
                }
            }
        }
        return runs;
    }

    private static int overhangs(List<Integer> runs) {
        int overhangs = 0;
        for (int at = 0; at < runs.size(); at += 1 + runs.get(at) * 2) {
            overhangs += runs.get(at) > 1 ? 1 : 0;
        }
        return overhangs;
    }

    private <T> T engine(JsonObject files, EngineMaps.Question<T> question) throws Exception {
        Path pack = work.newFolder().toPath().resolve("pack");
        for (Map.Entry<String, JsonElement> file : files.entrySet()) {
            Path target = pack.resolve(file.getKey());
            Files.createDirectories(target.getParent());
            Files.writeString(target, file.getValue().getAsString());
        }
        return EngineMaps.ask(pack, "world", SEED, question);
    }

    private static JsonObject pack(String regions) throws IOException {
        JsonObject files = new JsonObject();
        put(files, "dimensions/world.json", "{'name': 'World', 'regions': " + regions + ", 'regionZoom': 0.05, 'fluidHeight': 60, "
                + "'dimensionHeight': {'min': -64, 'max': 320}, 'logicalHeight': 384}");
        put(files, "regions/steep.json", "{'name': 'Steep', 'landBiomes': ['steep'], 'seaBiomes': ['steep'], 'shoreBiomes': ['steep']}");
        put(files, "regions/flat.json", "{'name': 'Flat', 'landBiomes': ['flat'], 'seaBiomes': ['flat'], 'shoreBiomes': ['flat']}");
        put(files, "biomes/steep.json", "{'name': 'Steep', 'derivative': 'minecraft:plains', 'ores': " + ORES + ", " + CLIFFS
                + ", 'generators': [{'generator': 'low', 'min': 40, 'max': 80}]}");
        put(files, "biomes/flat.json", "{'name': 'Flat', 'derivative': 'minecraft:plains', 'generators': [{'generator': 'low', 'min': 5, 'max': 30}]}");
        put(files, "generators/low.json", "{'zoom': 0.5, 'composite': [{'style': {'style': 'SIMPLEX'}}]}");
        put(files, "expressions/crack.json", "{'variables': [{'name': 'n', 'styleValue': {'style': 'SIMPLEX', 'zoom': 0.6}}], 'expression': 'n - 0.5 + y / 4000'}");
        return files;
    }

    private static void put(JsonObject files, String path, String text) {
        files.addProperty(path, text.replace('\'', '"'));
    }
}
