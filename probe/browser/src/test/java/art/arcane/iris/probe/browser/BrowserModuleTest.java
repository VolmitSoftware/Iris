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

import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.probe.InertPreservation;
import art.arcane.iris.probe.StubPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.studio.map.PackGeneratorSampler;
import art.arcane.volmlib.util.function.NoiseProvider;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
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

/** Compares both builds of the module with Iris itself, which reads the same pack from disk. */
public final class BrowserModuleTest {
    @ClassRule
    public static final TemporaryFolder WORK = new TemporaryFolder();

    private static final long SEED = -6_273_188_232_032_513_096L;
    private static final int SIZE = 6;
    private static final Grid NEAR = new Grid(-1234.5D, 8765.25D, 3.7D, null);
    private static final Grid FAR = new Grid(300_000.1D, -70_000D, 0.013D, null);
    private static final Grid CUT = new Grid(11D, -19D, 1.7D, 40.5D);
    private static final Path PACK = Path.of("src/test/pack").toAbsolutePath();
    private static IrisData data;
    private static PackRuntime runtime;

    private final JsonArray requests = new JsonArray();
    private final List<Expected> expected = new ArrayList<>();

    @BeforeClass
    public static void openPack() throws IOException {
        IrisPlatforms.bind(new StubPlatform(WORK.newFolder("platform")));
        IrisServices.register(PreservationRegistry.class, new InertPreservation());
        // Iris keeps caches in the folder of a pack.
        Path copy = WORK.newFolder("pack").toPath();
        for (Map.Entry<String, JsonElement> file : files().entrySet()) {
            Path target = copy.resolve(file.getKey());
            Files.createDirectories(target.getParent());
            Files.writeString(target, file.getValue().getAsString());
        }
        data = IrisData.openRuntime(copy.toFile());
        runtime = data.standalonePackRuntime();
    }

    @AfterClass
    public static void closePack() {
        data.close();
        IrisServices.remove(PreservationRegistry.class);
        IrisPlatforms.unbind();
    }

    @Test
    public void everyStyleMatchesIris() throws IOException, InterruptedException {
        for (NoiseStyle style : NoiseStyle.values()) {
            JsonObject open = new JsonObject();
            open.addProperty("style", style.name());
            CNG noise = style.create(new RNG(SEED));
            expect(style.name(), open, NEAR, noise::noise);
            expect(style.name() + " far", open, FAR, noise::noise);
            expect(style.name() + " at y", open, CUT, (x, z) -> noise.noise(x, CUT.y(), z));
        }
        compare();
    }

    /** Static noise hashes every bit of its coordinate, so this shows a difference in the last digit of any style. */
    @Test
    public void staticNoiseFracturedByEveryStyleMatchesIris() throws IOException, InterruptedException {
        for (NoiseStyle style : NoiseStyle.values()) {
            IrisGeneratorStyle fractured = new IrisGeneratorStyle(NoiseStyle.STATIC).setZoom(1.8D)
                    .setFracture(new IrisGeneratorStyle(style).setZoom(2.8D).setMultiplier(3D));
            JsonObject open = new JsonObject();
            open.add("style", data.getGson().toJsonTree(fractured));
            CNG noise = fractured.create(SEED, runtime);
            expect("static in " + style, open, NEAR, noise::noise);
            expect("static in " + style + " at y", open, CUT, (x, z) -> noise.noise(x, CUT.y(), z));
        }
        compare();
    }

    @Test
    public void packFilesMatchIris() throws IOException, InterruptedException {
        for (String key : keys("generators")) {
            JsonObject open = new JsonObject();
            open.addProperty("generator", key);
            NoiseProvider heights = PackGeneratorSampler.of(data.getGeneratorLoader().load(key), runtime, SEED);
            expect(key, open, NEAR, heights);
            expect(key + " far", open, FAR, heights);
        }
        for (String key : keys("expressions")) {
            JsonObject open = new JsonObject();
            open.addProperty("expression", key);
            CNG noise = new IrisGeneratorStyle().setExpression(key).create(SEED, runtime);
            expect(key, open, NEAR, noise::noise);
            expect(key + " at y", open, CUT, (x, z) -> noise.noise(x, CUT.y(), z));
        }
        compare();
    }

    /** 3D terrain reads several columns by turns, one height after the other. */
    @Test
    public void expressionsReadUpSeveralColumnsMatchIris() throws IOException, InterruptedException {
        for (String key : keys("expressions")) {
            JsonObject open = new JsonObject();
            open.addProperty("expression", key);
            open.addProperty("seed", Long.toString(SEED));
            CNG noise = new IrisGeneratorStyle().setExpression(key).create(SEED, runtime);
            for (int columns : new int[]{1, 4, 7}) {
                JsonArray places = new JsonArray();
                List<Double> values = new ArrayList<>();
                for (int y = 0; y < 60; y += 3) {
                    for (int column = 0; column < columns; column++) {
                        double x = 3D - column * 13.5D;
                        double z = column * 29D - 40D;
                        List.of(x, z, (double) y).forEach(places::add);
                        values.add(noise.noise(x, y, z));
                    }
                }
                JsonObject request = new JsonObject();
                request.add("open", open);
                request.add("places", places);
                requests.add(request);
                expected.add(new Expected(key + " in " + columns + " columns", values.stream().mapToDouble(Double::doubleValue).toArray()));
            }
        }
        compare();
    }

    @Test
    public void randomGeneratorsMatchIris() throws IOException, InterruptedException {
        for (JsonObject generator : RandomGenerators.of(20L, 60)) {
            JsonObject open = new JsonObject();
            open.add("generator", generator);
            expect(generator.toString(), open, NEAR, PackGeneratorSampler.of(data.getGson().fromJson(generator, IrisGenerator.class), runtime, SEED));
        }
        compare();
    }

    @Test
    public void stylesHaveTheOrderOfIris() throws IOException, InterruptedException {
        List<String> names = Stream.of(NoiseStyle.values()).map(NoiseStyle::name).toList();
        for (String build : BuiltModule.BUILDS) {
            JsonArray styles = BuiltModule.ask(build, new JsonObject(), new JsonArray(), WORK.newFolder().toPath()).getAsJsonArray("styles");
            assertEquals(names, styles.asList().stream().map(name -> name.getAsString()).toList());
        }
    }

    @Test
    public void theLoaderFillsAndStops() throws IOException, InterruptedException {
        BuiltModule.test("loader.cjs");
    }

    @Test
    public void aNameWorksAgainAfterTheMemoryWasCleaned() throws IOException, InterruptedException {
        BuiltModule.test("memory.cjs");
    }

    private void expect(String name, JsonObject open, Grid grid, NoiseProvider iris) {
        JsonObject request = new JsonObject();
        open.addProperty("seed", Long.toString(SEED));
        request.add("open", open);
        request.add("grid", grid.json());
        requests.add(request);
        double[] values = new double[SIZE * SIZE];
        for (int index = 0; index < values.length; index++) {
            values[index] = iris.noise(grid.x() + (index % SIZE - SIZE / 2) * grid.step(), grid.z() + (index / SIZE - SIZE / 2) * grid.step());
        }
        expected.add(new Expected(name, values));
        if (grid.y() != null || open.has("generator")) {
            JsonObject scattered = new JsonObject();
            scattered.add("open", open);
            scattered.add("places", grid.places());
            requests.add(scattered);
            expected.add(new Expected(name + " in places", values));
        }
    }

    private void compare() throws IOException, InterruptedException {
        for (String build : BuiltModule.BUILDS) {
            JsonArray answers = BuiltModule.ask(build, files(), requests, WORK.newFolder().toPath()).getAsJsonArray("answers");
            List<String> different = new ArrayList<>();
            for (int index = 0; index < expected.size(); index++) {
                double difference = difference(build, expected.get(index).values(), BuiltModule.values(answers.get(index)));
                if (difference != 0D) {
                    different.add(expected.get(index).name() + " by " + difference);
                }
            }
            assertTrue("The " + build + " build differs from Iris: " + String.join("\n", different), different.isEmpty());
        }
    }

    private static double difference(String build, double[] iris, double[] module) {
        double largest = 0D;
        for (int index = 0; index < iris.length; index++) {
            if (!BuiltModule.matches(build, iris[index], module[index])) {
                largest = Math.max(largest, Math.abs(iris[index] - module[index]));
            }
        }
        return largest;
    }

    private static JsonObject files() throws IOException {
        JsonObject files = new JsonObject();
        try (Stream<Path> found = Files.walk(PACK)) {
            for (Path file : found.filter(Files::isRegularFile).toList()) {
                files.addProperty(PACK.relativize(file).toString().replace('\\', '/'), Files.readString(file));
            }
        }
        return files;
    }

    private static List<String> keys(String folder) throws IOException {
        try (Stream<Path> found = Files.list(PACK.resolve(folder))) {
            return found.map(file -> file.getFileName().toString().replace(".json", "")).sorted().toList();
        }
    }

    private record Expected(String name, double[] values) {
    }

    private record Grid(double x, double z, double step, Double y) {
        /** The cells one by one. What has no y must ignore this one. */
        private JsonArray places() {
            JsonArray places = new JsonArray();
            for (int index = 0; index < SIZE * SIZE; index++) {
                places.add(x + (index % SIZE - SIZE / 2) * step);
                places.add(z + (index / SIZE - SIZE / 2) * step);
                places.add(y == null ? 99D : y);
            }
            return places;
        }

        private JsonObject json() {
            JsonObject grid = new JsonObject();
            grid.addProperty("x", x);
            grid.addProperty("z", z);
            grid.addProperty("step", step);
            grid.addProperty("y", y);
            grid.addProperty("width", SIZE);
            grid.addProperty("height", SIZE);
            grid.addProperty("column", SIZE / 2);
            grid.addProperty("row", SIZE / 2);
            return grid;
        }
    }
}
