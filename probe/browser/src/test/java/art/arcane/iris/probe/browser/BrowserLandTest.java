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

import art.arcane.iris.generation.land.LandBiomes;
import art.arcane.iris.generation.land.SampleHills;
import art.arcane.iris.probe.EngineMaps;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Compares worlds with the land of another dimension with the engine. */
public final class BrowserLandTest {
    private static final long SEED = 4242L;
    private static final int SIZE = 40;
    private static final String OTHER = "regions/other.json";

    @Rule
    public final TemporaryFolder work = new TemporaryFolder();

    @Test
    public void landBesideARegionOfIrisMatchesTheEngine() throws Exception {
        JsonObject files = pack("['plain', 'borrowed']");
        for (double step : new double[]{1D, 3D, 4D, 0.5D}) {
            assertEquals("Step " + step, Set.of("borrowed", "plain"), compare(files, step));
        }
    }

    @Test
    public void aDimensionOfLandAloneMatchesTheEngine() throws Exception {
        assertEquals(Set.of("borrowed"), compare(pack("['borrowed']"), 5D));
    }

    @Test
    public void theGroundOfABiomeHasItsBlocksOnLandAndUnderWater() throws Exception {
        JsonObject request = request(1D);
        JsonArray grounds = new JsonArray();
        for (int x = -480; x < 480; x += 40) {
            JsonArray place = new JsonArray();
            place.add(x);
            place.add(0);
            grounds.add(place);
        }
        request.add("grounds", grounds);
        JsonArray requests = new JsonArray();
        requests.add(request);
        for (String build : BuiltModule.BUILDS) {
            JsonObject answer = BuiltModule.ask(build, pack("['plain', 'borrowed']"), requests, work.newFolder().toPath()).getAsJsonArray("answers").get(0).getAsJsonObject();
            Set<String> found = new TreeSet<>();
            for (JsonElement ground : answer.getAsJsonArray("ground")) {
                List<String> blocks = new ArrayList<>();
                ground.getAsJsonArray().forEach(block -> blocks.add(block.getAsString().replace("minecraft:", "")));
                found.add(String.join(" ", blocks.subList(0, Math.min(blocks.size(), 6))));
            }
            assertEquals(build, Set.of("", " grass_block dirt dirt dirt stone", "water gravel dirt dirt dirt stone"), found);
        }
    }

    @Test
    public void landThatIsNotThereIsReportedWhereItIsNamed() throws Exception {
        JsonObject files = pack("['borrowed']");
        files.remove(SampleLandFile.PATH);
        for (JsonObject answer : answers(files)) {
            assertEquals("regions/borrowed.json", answer.get("file").getAsString());
            assertEquals("$.land.dimension", answer.get("at").getAsString());
            assertEquals("There is no land of " + SampleHills.DIMENSION, answer.get("message").getAsString());
        }
    }

    @Test
    public void aProblemWithALandIsReportedAtTheRegionThatNamesIt() throws Exception {
        JsonObject files = pack("['borrowed', 'other']");
        put(files, OTHER, "{'name': 'Other', 'land': {'dimension': 'test:broken'}}");
        put(files, "land/test/broken.land", "{'packs': []}");
        for (JsonObject answer : answers(files)) {
            assertEquals(OTHER, answer.get("file").getAsString());
            assertEquals("$.land.dimension", answer.get("at").getAsString());
        }
    }

    @Test
    public void aMapOfDistantCellsLeavesOutTheBendWhereLandMeetsOtherGround() throws Exception {
        assertEquals(Set.of(4), bendSteps(pack("['plain', 'borrowed']")));
        assertEquals(Set.of(0), bendSteps(pack("['borrowed']")));
        assertEquals(Set.of(0), bendSteps(pack("['plain']")));
        JsonObject same = pack("['borrowed', 'other']");
        put(same, OTHER, "{'name': 'Other', 'land': {'dimension': '" + SampleHills.DIMENSION + "'}}");
        assertEquals(Set.of(0), bendSteps(same));
    }

    private Set<Integer> bendSteps(JsonObject files) throws Exception {
        Set<Integer> steps = new TreeSet<>();
        for (JsonObject answer : answers(files)) {
            steps.add(answer.get("bendStep").getAsInt());
        }
        return steps;
    }

    /** What each build says about the same map. */
    private List<JsonObject> answers(JsonObject files) throws Exception {
        JsonArray requests = new JsonArray();
        requests.add(request(1D));
        List<JsonObject> answers = new ArrayList<>();
        for (String build : BuiltModule.BUILDS) {
            answers.add(BuiltModule.ask(build, files, requests, work.newFolder().toPath()).getAsJsonArray("answers").get(0).getAsJsonObject());
        }
        return answers;
    }

    private Set<String> compare(JsonObject files, double step) throws Exception {
        Path pack = work.newFolder().toPath().resolve("pack");
        for (Map.Entry<String, JsonElement> file : files.entrySet()) {
            Path target = pack.resolve(file.getKey());
            Files.createDirectories(target.getParent());
            Files.writeString(target, file.getValue().getAsString());
        }
        List<int[]> places = new ArrayList<>();
        for (int index = 0; index < SIZE * SIZE; index++) {
            places.add(new int[]{(int) Math.floor((index % SIZE - SIZE / 2) * step), (int) Math.floor((index / SIZE - SIZE / 2) * step)});
        }
        List<EngineMaps.Column> engine = EngineMaps.of(pack, "world", new long[]{SEED}, places).getFirst();
        JsonArray requests = new JsonArray();
        requests.add(request(step));
        Set<String> regions = new TreeSet<>();
        for (String build : BuiltModule.BUILDS) {
            JsonObject module = BuiltModule.ask(build, files, requests, work.newFolder().toPath()).getAsJsonArray("answers").get(0).getAsJsonObject();
            JsonObject colors = module.getAsJsonObject("colors");
            assertNotNull(build + ": " + module, colors);
            assertEquals(Set.of(SampleHills.MEADOW, SampleHills.HEATH), colors.keySet());
            colors.entrySet().forEach(color -> assertEquals("#%06x".formatted(LandBiomes.color(color.getKey())), color.getValue().getAsString()));
            double[] heights = BuiltModule.values(module);
            for (int index = 0; index < heights.length; index++) {
                EngineMaps.Column column = engine.get(index);
                String cell = build + ", step " + step + ", block " + places.get(index)[0] + " " + places.get(index)[1];
                assertEquals(cell, column.region(), module.getAsJsonArray("region").get(index).getAsString());
                for (Map.Entry<String, String> biome : column.biomes().entrySet()) {
                    assertEquals(biome.getKey() + ", " + cell, biome.getValue(), module.getAsJsonArray(biome.getKey()).get(index).getAsString());
                }
                assertTrue(cell + ": " + column.height() + " in Iris, " + heights[index], BuiltModule.matches(build, column.height(), heights[index]));
                regions.add(column.region());
            }
        }
        return regions;
    }

    private static JsonObject request(double step) {
        JsonObject world = new JsonObject();
        world.addProperty("dimension", "world");
        world.addProperty("seed", Long.toString(SEED));
        JsonObject grid = new JsonObject();
        grid.addProperty("x", 0);
        grid.addProperty("z", 0);
        grid.addProperty("step", step);
        for (String size : new String[]{"width", "height"}) {
            grid.addProperty(size, SIZE);
        }
        for (String middle : new String[]{"column", "row"}) {
            grid.addProperty(middle, SIZE / 2);
        }
        JsonObject request = new JsonObject();
        request.add("world", world);
        request.add("grid", grid);
        return request;
    }

    private static JsonObject pack(String regions) {
        JsonObject files = new JsonObject();
        put(files, "dimensions/world.json", "{'regions': " + regions + ", 'regionZoom': 0.05, 'fluidHeight': 130, 'dimensionHeight': {'min': -64, 'max': 448}}");
        put(files, "regions/plain.json", "{'name': 'Plain', 'landBiomes': ['meadow'], 'seaBiomes': ['meadow'], 'shoreBiomes': ['meadow']}");
        put(files, "regions/borrowed.json", "{'name': 'Borrowed', 'land': {'dimension': '" + SampleHills.DIMENSION + "'}}");
        put(files, "biomes/meadow.json", "{'name': 'Meadow', 'generators': [{'generator': 'low', 'min': 5, 'max': 30}]}");
        put(files, "generators/low.json", "{'zoom': 0.5, 'composite': [{'style': {'style': 'SIMPLEX'}}]}");
        files.addProperty(SampleLandFile.PATH, SampleLandFile.text());
        return files;
    }

    private static void put(JsonObject files, String path, String text) {
        files.addProperty(path, text.replace('\'', '"'));
    }
}
