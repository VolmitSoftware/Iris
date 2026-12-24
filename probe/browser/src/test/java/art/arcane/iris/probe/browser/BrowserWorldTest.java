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

import art.arcane.iris.probe.EngineMaps;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Compares the worlds of both builds with the engine, which reads the same pack from disk. */
public final class BrowserWorldTest {
    private static final long[] SEEDS = {1337L, -6_273_188_232_032_513_096L};
    private static final List<Grid> GRIDS = List.of(new Grid(0D, 0D, 3D, 24), new Grid(-4321D, 1234D, 41D, 24),
            new Grid(20_000.4D, -31_000.7D, 0.35D, 12), new Grid(-9D, 7D, 640D, 16));

    @Rule
    public final TemporaryFolder work = new TemporaryFolder();

    @Test
    public void randomWorldsMatchTheEngine() throws Exception {
        for (long seed = 1L; seed <= 8L; seed++) {
            compare("pack " + seed, RandomWorlds.of(seed), RandomWorlds.DIMENSION);
        }
    }

    @Test
    public void aDimensionWithAFocusMatchesTheEngine() throws Exception {
        for (long seed = 10L; seed <= 18L; seed++) {
            compare("focused pack " + seed, RandomWorlds.focused(seed), RandomWorlds.DIMENSION);
        }
    }

    /** The pack folder comes from the environment, as in IrisPackageCompilerTest. */
    @Test
    public void aFullPackMatchesTheEngine() throws Exception {
        String folder = System.getenv("IRIS_TEST_PACK");
        Assume.assumeTrue("IRIS_TEST_PACK is not set", folder != null && !folder.isBlank());
        Path pack = Path.of(folder);
        JsonObject files = new JsonObject();
        for (String part : new String[]{"dimensions", "regions", "biomes", "generators", "expressions", "snippet"}) {
            if (!Files.isDirectory(pack.resolve(part))) {
                continue;
            }
            try (Stream<Path> found = Files.walk(pack.resolve(part))) {
                for (Path file : found.filter(name -> name.toString().endsWith(".json")).toList()) {
                    files.addProperty(pack.relativize(file).toString().replace('\\', '/'), Files.readString(file));
                }
            }
        }
        compare(files, pack, "overworld");
    }

    /** A world opened after a change takes over what it can. It must not differ from one that takes over nothing. */
    @Test
    public void aChangedPackLooksLikeANewOne() throws Exception {
        for (long seed = 1L; seed <= 4L; seed++) {
            JsonObject files = RandomWorlds.of(seed);
            JsonObject changes = RandomWorlds.of(seed + 100L);
            JsonArray requests = new JsonArray();
            for (Map.Entry<String, JsonElement> change : changes.entrySet()) {
                JsonObject changed = new JsonObject();
                changed.add(change.getKey(), change.getValue());
                JsonObject request = request(RandomWorlds.DIMENSION, 5L, GRIDS.getFirst());
                request.add("change", changed);
                requests.add(request);
                JsonObject fresh = request(RandomWorlds.DIMENSION, 5L, GRIDS.getFirst());
                fresh.addProperty("fresh", true);
                requests.add(fresh);
            }
            for (String build : BuiltModule.BUILDS) {
                JsonArray answers = BuiltModule.ask(build, files, requests, work.newFolder().toPath()).getAsJsonArray("answers");
                for (int index = 0; index < answers.size(); index += 2) {
                    assertEquals("Pack " + seed + " after " + requests.get(index).getAsJsonObject().get("change"), answers.get(index + 1), answers.get(index));
                }
                assertTrue(answers.get(answers.size() - 1).getAsJsonObject().has("values"));
            }
        }
    }

    private void compare(String name, JsonObject files, String dimension) throws Exception {
        Path pack = work.newFolder().toPath().resolve(name.replace(' ', '-'));
        for (Map.Entry<String, JsonElement> file : files.entrySet()) {
            Path target = pack.resolve(file.getKey());
            Files.createDirectories(target.getParent());
            Files.writeString(target, file.getValue().getAsString());
        }
        compare(files, pack, dimension);
    }

    private void compare(JsonObject files, Path pack, String dimension) throws Exception {
        List<int[]> places = new ArrayList<>();
        GRIDS.forEach(grid -> grid.addTo(places));
        List<List<EngineMaps.Column>> maps = EngineMaps.of(pack, dimension, SEEDS, places);
        JsonArray requests = new JsonArray();
        for (long seed : SEEDS) {
            for (Grid grid : GRIDS) {
                requests.add(request(dimension, seed, grid));
            }
        }
        for (String build : BuiltModule.BUILDS) {
            JsonArray answers = BuiltModule.ask(build, files, requests, work.newFolder().toPath()).getAsJsonArray("answers");
            for (int index = 0; index < SEEDS.length; index++) {
                int first = 0;
                for (int grid = 0; grid < GRIDS.size(); grid++) {
                    int cells = GRIDS.get(grid).cells();
                    compare(build, pack + " in the " + build + " build, seed " + SEEDS[index] + ", " + GRIDS.get(grid),
                            maps.get(index).subList(first, first + cells), answers.get(index * GRIDS.size() + grid).getAsJsonObject());
                    first += cells;
                }
            }
        }
    }

    private static JsonObject request(String dimension, long seed, Grid grid) {
        JsonObject world = new JsonObject();
        world.addProperty("dimension", dimension);
        world.addProperty("seed", Long.toString(seed));
        JsonObject request = new JsonObject();
        request.add("world", world);
        request.add("grid", grid.json());
        return request;
    }

    private static void compare(String build, String where, List<EngineMaps.Column> engine, JsonObject module) throws IOException {
        double[] heights = BuiltModule.values(module);
        for (int index = 0; index < heights.length; index++) {
            EngineMaps.Column column = engine.get(index);
            String cell = where + ", cell " + index;
            assertEquals(cell, column.region(), module.getAsJsonArray("region").get(index).getAsString());
            for (Map.Entry<String, String> biome : column.biomes().entrySet()) {
                assertEquals(biome.getKey() + " in " + cell, biome.getValue(), module.getAsJsonArray(biome.getKey()).get(index).getAsString());
            }
            assertTrue(cell + ": " + column.height() + " in Iris, " + heights[index],
                    BuiltModule.matches(build, column.height(), heights[index]));
        }
    }

    private record Grid(double x, double z, double step, int size) {
        private int cells() {
            return size * size;
        }

        private void addTo(List<int[]> places) {
            for (int index = 0; index < cells(); index++) {
                places.add(new int[]{(int) Math.floor(x + (index % size - size / 2) * step), (int) Math.floor(z + (index / size - size / 2) * step)});
            }
        }

        private JsonObject json() {
            JsonObject grid = new JsonObject();
            grid.addProperty("x", x);
            grid.addProperty("z", z);
            grid.addProperty("step", step);
            grid.addProperty("width", size);
            grid.addProperty("height", size);
            grid.addProperty("column", size / 2);
            grid.addProperty("row", size / 2);
            return grid;
        }
    }
}
