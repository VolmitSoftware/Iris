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

package art.arcane.iris.probe.studio;

import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.probe.StudioPreview;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.studio.render.IrisRenderer;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Runs the engine's main classes the way Studio does: the installed libraries, their own process, in the folder that holds {@code input}. */
public final class StudioBridgeTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    private Path folder;
    private Path input;

    @Before
    public void createPack() throws IOException {
        folder = temporary.getRoot().toPath();
        input = Files.createDirectories(folder.resolve("input"));
        Files.createDirectories(input.resolve("dimensions"));
        Files.writeString(input.resolve("dimensions/input.json"), "{\"name\":\"Bridge\"}");
    }

    @Test
    public void anObjectIsWrittenAsOneLinePerBlock() throws Exception {
        StudioPlatform.bind(folder.resolve("writer"));
        try {
            IrisObject object = new IrisObject(3, 3, 3);
            object.setUnsigned(1, 0, 1, IrisPlatforms.get().registries().blockOrNull("minecraft:oak_log[axis=y]"));
            object.setUnsigned(1, 1, 1, IrisPlatforms.get().registries().blockOrNull("minecraft:oak_leaves[distance=1]"));
            Files.createDirectories(input.resolve("objects"));
            object.write(input.resolve("objects/tree.iob").toFile());
        } finally {
            StudioPlatform.unbind();
        }
        Result result = run("", StudioObjects.class, input.toString(), "tree", folder.resolve("preview.bin").toString());
        assertEquals(result.output(), 0, result.code());
        assertEquals(List.of("variant", "0 -1 0 minecraft:oak_log[axis=y]", "0 0 0 minecraft:oak_leaves[distance=1,persistent=false,waterlogged=false]"),
                Files.readAllLines(folder.resolve("preview.bin")));
    }

    @Test
    public void aMissingObjectEndsWithAnError() throws Exception {
        Result result = run("", StudioObjects.class, input.toString(), "absent", folder.resolve("preview.bin").toString());
        assertEquals(1, result.code());
        assertTrue(result.output(), result.output().contains("No loadable model for absent"));
    }

    @Test
    public void aFieldRequestAnswersReadyWithBigEndianFloats() throws Exception {
        Files.createDirectories(input.resolve("expressions"));
        Files.writeString(input.resolve("expressions/step.json"), "{\"expression\":\"if(x > 0, 1, 0)\"}");
        String key = Base64.getUrlEncoder().withoutPadding().encodeToString("step".getBytes(StandardCharsets.UTF_8));
        Result result = run("noise 0 0 " + key + " 8 4 expression 1337\nquit\n", StudioNoise.class);
        assertEquals(result.output(), 0, result.code());
        assertEquals(List.of("STUDIO_PROGRESS Sampling step", "STUDIO_READY"), result.protocol());
        ByteBuffer samples = ByteBuffer.wrap(Files.readAllBytes(folder.resolve("preview.bin")));
        assertEquals(4 * 4 * Float.BYTES, samples.remaining());
        float[] row = new float[4];
        samples.asFloatBuffer().get(row);
        assertArrayEquals(new float[]{0F, 0F, 0F, 1F}, row, 0F);
    }

    @Test
    public void validationReportsThePackErrorsAsJson() throws Exception {
        Files.writeString(input.resolve("dimensions/input.json"), "{\"name\":\"Bridge\",\"logicalHeight\":-1}");
        Result result = run("", StudioExport.class, "input", "validate");
        assertEquals(result.output(), 0, result.code());
        assertFalse(result.protocol().isEmpty());
        String report = Files.readString(folder.resolve("preview.bin"));
        assertTrue(report, report.contains("logicalHeight is -1; it cannot be negative."));
    }

    @Test
    public void aRegionIsWrittenAsColumnsOfRuns() throws Exception {
        Result result = preview("region 1 1 4\nquit\n");
        assertEquals("STUDIO_READY", result.protocol().getLast());
        assertTrue(result.output(), result.protocol().contains("STUDIO_PROGRESS Generated 16 of 16 chunks"));
        try (DataInputStream region = new DataInputStream(new BufferedInputStream(Files.newInputStream(folder.resolve("preview.bin"))))) {
            assertEquals(0x49525331, region.readInt());
            assertEquals("chunk X", 0, region.readInt());
            assertEquals("chunk Z", 0, region.readInt());
            assertEquals("bottom", 0, region.readInt());
            assertEquals("height", 64, region.readUnsignedShort());
            assertEquals("chunks across", 4, region.readUnsignedShort());
            List<String> palette = new ArrayList<>();
            int blocks = region.readInt();
            for (int block = 0; block < blocks; block++) {
                palette.add(region.readUTF());
            }
            assertTrue(palette.toString(), palette.containsAll(List.of("minecraft:stone", "minecraft:andesite", "minecraft:air")));
            int columns = 0;
            while (region.available() > 0) {
                int run = Integer.reverseBytes(region.readInt());
                assertTrue(palette.size() + " blocks, run of " + (run >>> 16), run >>> 16 < palette.size());
                if ((run & 65535) == 0) {
                    assertTrue(palette.get(run >>> 16), palette.get(run >>> 16).endsWith("bedrock"));
                    columns++;
                }
            }
            assertEquals(4 * 4 * 256, columns);
        }
    }

    @Test
    public void aLayoutComesWithTheBlocksOfItsObjectsAndItsGround() throws Exception {
        Files.createDirectories(input.resolve("procedural"));
        Files.createDirectories(input.resolve("structures"));
        Files.writeString(input.resolve("procedural/hut.json"), """
                {"variants":1,"materials":[{"role":"wall","block":"minecraft:stone_bricks"}],
                "parts":[{"box":{"width":5,"height":3,"depth":5},"children":[{"roof":{}}]}]}""");
        Files.writeString(input.resolve("structures/ring.json"), """
                {"layout":{"site":{"count":4,"objects":[{"place":["procedural/hut"]}],"floor":{"palette":[{"block":"minecraft:gravel"}]}}}}""");
        String key = Base64.getUrlEncoder().withoutPadding().encodeToString("ring".getBytes(StandardCharsets.UTF_8));
        preview("assemble 0 0 " + key + " 7 -\nquit\n");
        JsonObject layout = JsonParser.parseString(Files.readString(folder.resolve("preview.bin"))).getAsJsonObject();
        JsonArray transforms = layout.getAsJsonArray("transforms");
        assertEquals(4, transforms.size());
        assertEquals("a pooled object is written once", 1, layout.getAsJsonArray("models").size());
        JsonObject hut = layout.getAsJsonArray("models").get(transforms.get(0).getAsJsonObject().get("model").getAsInt()).getAsJsonObject();
        assertTrue("walls and a roof of stairs: " + hut.get("palette"), hut.get("palette").toString().contains("minecraft:stone_brick_stairs[")
                && hut.get("palette").toString().contains("minecraft:stone_bricks\""));
        assertEquals(0, hut.getAsJsonArray("voxels").size() % 4);
        assertTrue(layout.get("ground").toString(), layout.getAsJsonObject("ground").getAsJsonArray("palette").toString().contains("minecraft:gravel"));
        assertTrue("nothing to look into", layout.getAsJsonArray("floors").isEmpty());
        assertTrue(layout.get("land").toString(), layout.getAsJsonObject("land").getAsJsonArray("palette").toString().contains("minecraft:grass_block"));
    }

    @Test
    public void aDungeonTellsTheHeightsOfItsFloors() throws Exception {
        Files.createDirectories(input.resolve("structures"));
        Files.writeString(input.resolve("structures/crypt.json"), """
                {"layout":{"themes":[{"name":"crypt","materials":[{"role":"wall","block":"minecraft:stone_bricks"}]}],
                "dungeon":{"count":8,"levels":2,"depth":14}}}""");
        String key = Base64.getUrlEncoder().withoutPadding().encodeToString("crypt".getBytes(StandardCharsets.UTF_8));
        preview("assemble 0 0 " + key + " 7 -\nquit\n");
        JsonObject layout = JsonParser.parseString(Files.readString(folder.resolve("preview.bin"))).getAsJsonObject();
        assertEquals("COMPLETE · 1 piece", layout.getAsJsonObject("replay").get("outcome").getAsString());
        JsonArray floors = layout.getAsJsonArray("floors");
        assertEquals(floors.toString(), 2, floors.size());
        assertEquals("the first level lies where the layout says", -14, floors.get(0).getAsInt());
        assertTrue("from the top down: " + floors, floors.get(1).getAsInt() < floors.get(0).getAsInt());
    }

    @Test
    public void mapsWriteAnImageWithItsSubjectsHeightsAndCoverage() throws Exception {
        preview("map 0 0 HEIGHT 4 32 false false false PICKS\nquit\n");
        BufferedImage image = ImageIO.read(folder.resolve("preview.bin").toFile());
        assertEquals(32, image.getWidth());
        assertEquals(32, image.getHeight());
        assertEquals(32 * 32 * Short.BYTES, Files.size(folder.resolve("labels.bin")));
        ByteBuffer heights = ByteBuffer.wrap(Files.readAllBytes(folder.resolve("heights.bin")));
        assertEquals(32 * 32 * Short.BYTES, heights.remaining());
        while (heights.hasRemaining()) {
            int height = heights.getShort();
            assertTrue("surface at " + height, height >= 30 && height <= 40);
        }
        String subjects = Files.readString(folder.resolve("labels.json"));
        assertTrue(subjects, subjects.contains("\"key\":\"terrain\""));
        String coverage = Files.readString(folder.resolve("coverage.json"));
        assertTrue(coverage, coverage.contains("\"complete\":true"));
    }

    @Test
    public void theWaterMapNamesEveryWaterType() throws Exception {
        preview("map 0 0 RIVER 1 32 false false false PICKS\nquit\n");
        String subjects = Files.readString(folder.resolve("labels.json"));
        for (HydrologyFeatureType type : IrisRenderer.mapWaterTypes()) {
            assertTrue(subjects, subjects.contains("\"key\":\"" + type.key() + "\""));
        }
    }

    private Result preview(String requests) throws Exception {
        Files.delete(input.resolve("dimensions/input.json"));
        Path pack = Path.of(StudioBridgeTest.class.getResource("/engine-release").toURI());
        try (Stream<Path> files = Files.walk(pack)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                Path copy = input.resolve(pack.relativize(file).toString());
                Files.createDirectories(copy.getParent());
                Files.copy(file, copy);
            }
        }
        Result result = run(requests, StudioPreview.class, "release", "1337");
        assertEquals(result.output(), 0, result.code());
        return result;
    }

    private Result run(String requests, Class<?> main, String... arguments) throws Exception {
        List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--add-modules", "jdk.incubator.vector", "--enable-native-access=ALL-UNNAMED", "-Djava.awt.headless=true",
                "-Diris.studio.registries=" + System.getProperty("iris.studio.registries"), "-Duser.home=" + folder, "-Djava.io.tmpdir=" + folder, "-cp", System.getProperty("iris.studio.engineClasspath"), main.getName()));
        command.addAll(List.of(arguments));
        Path output = folder.resolve("output.txt");
        Process process = new ProcessBuilder(command).directory(folder.toFile()).redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            process.outputWriter(StandardCharsets.UTF_8).append(requests).close();
            assertTrue("The engine did not finish", process.waitFor(2, TimeUnit.MINUTES));
        } finally {
            process.destroyForcibly();
        }
        return new Result(process.exitValue(), Files.readString(output));
    }

    private record Result(int code, String output) {
        List<String> protocol() {
            return output.lines().filter(line -> line.startsWith("STUDIO_")).toList();
        }
    }
}
