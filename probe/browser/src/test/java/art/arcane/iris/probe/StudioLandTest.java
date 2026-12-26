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

package art.arcane.iris.probe;

import art.arcane.iris.generation.land.SampleHills;
import art.arcane.iris.probe.browser.SampleLandFile;
import art.arcane.iris.studio.map.components.TileType;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Shows a world with the land of another dimension in every view of the desktop app. */
public final class StudioLandTest {
    private static final String WORLD = encode("world");

    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();
    private final BlockingQueue<String> answers = new LinkedBlockingQueue<>();
    private Path pack;
    private Path root;
    private StudioServer server;
    private int worlds;

    @Before
    public void start() throws IOException {
        pack = temporary.newFolder("author").toPath();
        write("dimensions/world.json", "{'name': 'World', 'regions': ['plain', 'borrowed'], 'regionZoom': 0.05, 'fluidHeight': 130, "
                + "'dimensionHeight': {'min': -64, 'max': 448}, 'logicalHeight': 384}");
        write("regions/plain.json", "{'name': 'Plain', 'landBiomes': ['dunes'], 'seaBiomes': ['dunes'], 'shoreBiomes': ['dunes']}");
        write("regions/borrowed.json", "{'name': 'Borrowed', 'land': {'dimension': '" + SampleHills.DIMENSION + "'}}");
        write("biomes/dunes.json", "{'name': 'Dunes', 'derivative': 'minecraft:desert', 'layers': [{'palette': [{'block': 'minecraft:sand'}]}], "
                + "'generators': [{'generator': 'low', 'min': 5, 'max': 30}]}");
        write("generators/low.json", "{'zoom': 0.5, 'composite': [{'style': {'style': 'SIMPLEX'}}]}");
        Files.createDirectories(pack.resolve(SampleLandFile.PATH).getParent());
        Files.writeString(pack.resolve(SampleLandFile.PATH), SampleLandFile.text());
        root = temporary.newFolder("server").toPath();
        Files.createDirectory(root.resolve("home"));
        StudioSources sources = new StudioSources();
        StudioCache cache = new StudioCache(temporary.newFolder("cache").toPath());
        server = new StudioServer(new StudioFolder(root),
                (place, dimension, seed) -> new StudioWorld(place, dimension, seed, sources, cache, CompletableFuture.completedFuture("test")), answers::add);
    }

    @After
    public void close() throws Exception {
        server.accept("close");
        // A world without a pack fails once the one before it is gone.
        server.accept("open w99 " + WORLD + " 1");
        await("STUDIO_FAILED w99");
    }

    @Test
    public void everyMapShowsIt() throws Exception {
        open();
        for (TileType type : TileType.values()) {
            for (String display : type.drawsPickNoise() ? new String[]{"PICKS", "NOISE"} : new String[]{"PICKS"}) {
                ask("map 0 0 " + type + " 4 32 true true false " + display + (type == TileType.REGION_PREVIEW ? " " + encode("borrowed") : ""));
            }
            if (type == TileType.BIOME || type == TileType.BIOME_LAND || type == TileType.REGION) {
                String labels = Files.readString(root.resolve("v1/labels.json"));
                String wanted = type == TileType.REGION ? "Borrowed" : SampleHills.MEADOW;
                assertTrue(type + ": " + labels, labels.contains(wanted));
            }
        }
    }

    @Test
    public void otherLandMakesOtherBlocks() throws Exception {
        write("dimensions/world.json", "{'name': 'World', 'regions': ['borrowed'], 'fluidHeight': 130, 'dimensionHeight': {'min': -64, 'max': 448}, "
                + "'logicalHeight': 384}");
        open();
        byte[] blocks = ask("chunk 0 0");
        ask("region 0 0 4");
        Files.writeString(pack.resolve(SampleLandFile.PATH), SampleLandFile.text().replace("minecraft:grass_block", "minecraft:podzol"));
        open();
        assertFalse(Arrays.equals(blocks, ask("chunk 0 0")));
        Files.delete(pack.resolve(SampleLandFile.PATH));
        open();
        server.accept("run v1 chunk 0 0");
        String failed = await("STUDIO_FAILED v1");
        String problem = new String(Base64.getDecoder().decode(failed.split(" ")[2]), StandardCharsets.UTF_8);
        assertTrue(problem, problem.contains(SampleHills.DIMENSION));
    }

    private static String encode(String text) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private void write(String name, String text) throws IOException {
        Path file = pack.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text.replace('\'', '"'));
    }

    private void open() throws Exception {
        String name = "w" + ++worlds;
        Path place = Files.createDirectory(root.resolve(name));
        Files.createSymbolicLink(place.resolve("input"), pack);
        server.accept("open " + name + " " + WORLD + " 4242");
        await("STUDIO_LOADED " + name);
    }

    private String await(String start) throws InterruptedException {
        while (true) {
            String line = answers.poll(2, TimeUnit.MINUTES);
            assertNotNull("No " + start, line);
            if (line.startsWith(start)) {
                return line;
            }
        }
    }

    private byte[] ask(String request) throws Exception {
        server.accept("run v1 " + request);
        String line = await("STUDIO_");
        while (line.startsWith("STUDIO_PROGRESS")) {
            line = await("STUDIO_");
        }
        String problem = line.startsWith("STUDIO_FAILED") ? new String(Base64.getDecoder().decode(line.split(" ")[2]), StandardCharsets.UTF_8) : line;
        assertEquals(request + ": " + problem, "STUDIO_READY v1", line);
        return Files.readAllBytes(root.resolve("v1/preview.bin"));
    }
}
