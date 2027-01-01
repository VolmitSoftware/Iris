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
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.probe.StudioServer;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.studio.map.components.WaterTile;
import art.arcane.volmlib.util.io.IO;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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
    public void standaloneEngineOmitsBukkitInstrumentation() throws IOException {
        for (String entry : System.getProperty("iris.studio.engineClasspath").split(File.pathSeparator)) {
            Path path = Path.of(entry);
            if (Files.isDirectory(path)) {
                assertFalse(entry, Files.exists(path.resolve("agent.jar")));
            } else if (entry.endsWith(".jar")) {
                try (ZipFile jar = new ZipFile(entry)) {
                    assertNull(entry, jar.getEntry("agent.jar"));
                    assertNull(entry, jar.getEntry("net/bytebuddy/ByteBuddy.class"));
                    assertNull(entry, jar.getEntry("net/bytebuddy/agent/ByteBuddyAgent.class"));
                }
            }
        }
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
        preview("model " + encode("tree") + " - -");
        assertEquals(List.of("variant", "0 -1 0 minecraft:oak_log[axis=y]", "0 0 0 minecraft:oak_leaves[distance=1,persistent=false,waterlogged=false]"),
                Files.readAllLines(folder.resolve("preview.bin")));
    }

    @Test
    public void aFieldRequestAnswersReadyWithBigEndianFloats() throws Exception {
        Files.createDirectories(input.resolve("expressions"));
        Files.writeString(input.resolve("expressions/step.json"), "{\"expression\":\"if(x > 0, 1, 0)\"}");
        Result result = preview("noise 0 0 " + encode("step") + " 8 4 expression");
        assertTrue(result.output(), result.protocol().contains("STUDIO_PROGRESS v1 Sampling step"));
        ByteBuffer samples = ByteBuffer.wrap(Files.readAllBytes(folder.resolve("preview.bin")));
        assertEquals(4 * 4 * Float.BYTES, samples.remaining());
        float[] row = new float[4];
        samples.asFloatBuffer().get(row);
        assertArrayEquals(new float[]{0F, 0F, 0F, 1F}, row, 0F);
    }

    @Test
    public void validationReportsThePackErrorsAsJson() throws Exception {
        Files.writeString(input.resolve("dimensions/input.json"), "{\"name\":\"Bridge\",\"logicalHeight\":-1}");
        Result result = run(StudioExport.class, "input", "validate");
        assertEquals(result.output(), 0, result.code());
        assertFalse(result.protocol().isEmpty());
        String report = Files.readString(folder.resolve("preview.bin"));
        assertTrue(report, report.contains("logicalHeight is -1; it cannot be negative."));
    }

    @Test
    public void theLimitsOfADatapackAreListedByTopicWithoutBuildingIt() throws Exception {
        useEnginePack();
        Result result = run(StudioExport.class, "release", "limits", "26.3", "overworld", "bridge", "true");
        assertEquals(result.output(), 0, result.code());
        JsonObject report = JsonParser.parseString(Files.readString(folder.resolve("preview.bin"))).getAsJsonObject();
        assertTrue(report.toString(), report.getAsJsonArray("errors").isEmpty());
        assertFalse(report.toString(), report.getAsJsonArray("limits").isEmpty());
        int topic = 0;
        for (JsonElement element : report.getAsJsonArray("limits")) {
            JsonObject limit = element.getAsJsonObject();
            ExportLimit id = ExportLimit.valueOf(limit.get("id").getAsString());
            assertEquals(id.topic().name(), limit.get("topic").getAsString());
            assertEquals(id.text(), limit.get("text").getAsString());
            assertTrue(report.toString(), id.topic().ordinal() >= topic);
            topic = id.topic().ordinal();
            JsonObject place = limit.getAsJsonArray("places").get(0).getAsJsonObject();
            assertFalse(place.toString(), place.get("message").getAsString().isBlank());
            assertTrue(place.toString(), place.has("resource"));
        }
        assertFalse(Files.exists(folder.resolve("product")));
        assertFalse(Files.exists(folder.resolve("datapacks")));
    }

    @Test
    public void aDatapackTurnsOffDisabledStructuresAndMovesAdjustedOnes() throws Exception {
        useEnginePack();
        Path dimension = input.resolve("dimensions/release.json");
        JsonObject settings = JsonParser.parseString(Files.readString(dimension)).getAsJsonObject();
        settings.add("importedStructures", JsonParser.parseString("""
                {"disabled": ["minecraft:village_plains"], "adjustments": [{"match": ["minecraft:trial_chambers"], "yShift": 12}]}"""));
        Files.writeString(dimension, settings.toString());
        for (String version : List.of("26.3", "26.4.1")) {
            Result result = run(StudioExport.class, "release", "datapack", version, "overworld", "bridge", "true");
            assertEquals(result.output(), 0, result.code());
            JsonObject report = JsonParser.parseString(Files.readString(folder.resolve("preview.bin"))).getAsJsonObject();
            assertTrue(report.toString(), report.getAsJsonArray("errors").isEmpty());
            Path product = folder.resolve("product");
            try (ZipFile datapack = new ZipFile(product.toFile())) {
                JsonObject village = json(datapack, "data/minecraft/worldgen/structure/village_plains.json");
                assertEquals("#bridge:structure/disabled", village.get("biomes").getAsString());
                assertEquals("minecraft:village/plains/town_centers", village.get("start_pool").getAsString());
                assertTrue(json(datapack, "data/bridge/tags/worldgen/biome/structure/disabled.json").getAsJsonArray("values").isEmpty());
                JsonObject chambers = json(datapack, "data/minecraft/worldgen/structure/trial_chambers.json").getAsJsonObject("start_height");
                assertEquals(-40 + 12, chambers.getAsJsonObject("min_inclusive").get("absolute").getAsInt());
                assertEquals(-20 + 12, chambers.getAsJsonObject("max_inclusive").get("absolute").getAsInt());
                assertNull(datapack.getEntry("data/minecraft/worldgen/structure/village_desert.json"));
            }
            Files.delete(product);
        }
    }

    @Test
    public void aDatapackBuildsWithBlocksOfTheGame() throws Exception {
        useEnginePack();
        Path dimension = input.resolve("dimensions/release.json");
        JsonObject settings = JsonParser.parseString(Files.readString(dimension)).getAsJsonObject();
        settings.add("structures", JsonParser.parseString("""
                [{"structures": ["ring"], "spacing": 8, "separation": 4}]"""));
        Files.writeString(dimension, settings.toString());
        Files.createDirectories(input.resolve("procedural"));
        Files.createDirectories(input.resolve("structures"));
        Files.writeString(input.resolve("procedural/hut.json"), """
                {"variants":1,"wear":{"decay":1},"materials":[{"role":"wall","block":"minecraft:andesite"}],
                "parts":[{"box":{"width":5,"height":3,"depth":5},"children":[{"roof":{}}]}]}""");
        Files.writeString(input.resolve("structures/ring.json"), """
                {"layout":{"site":{"count":4,"objects":[{"place":["procedural/hut"]}]}}}""");
        Result result = run(StudioExport.class, "release", "datapack", "26.4.1", "overworld", "bridge", "true");
        assertEquals(result.output(), 0, result.code());
        String report = Files.readString(folder.resolve("preview.bin"));
        assertTrue(report, report.contains(ExportLimit.LAYOUT_STRUCTURE.name()));
        assertFalse("no cracked or mossy andesite: " + report, report.contains(ExportLimit.BLOCK_STATE.name()));
    }

    @Test
    public void anIrisFileHoldsTheWholePackAndLoadsAgain() throws Exception {
        useEnginePack();
        writePlacedObjects();
        for (boolean minify : new boolean[]{false, true}) {
            long started = System.currentTimeMillis();
            Result result = run(StudioExport.class, "release", "package", Boolean.toString(minify));
            assertEquals(result.output(), 0, result.code());
            JsonObject report = JsonParser.parseString(Files.readString(folder.resolve("preview.bin"))).getAsJsonObject();
            assertTrue(report.toString(), report.getAsJsonArray("errors").isEmpty());

            Path unpacked = Files.createDirectories(folder.resolve("unpacked-" + minify).resolve("release"));
            unpack(folder.resolve("product"), unpacked);
            assertEquals(List.of("biomes/terrain.json", "dimensions/release.json", "generators/terrain.json", "loot/hut.json",
                    "objects/trees/post.iob", "package.json", "procedural/hut.json", "regions/terrain.json"), files(unpacked));
            assertEquals("only minified JSON is one line", minify, Files.readAllLines(unpacked.resolve("dimensions/release.json")).size() == 1);
            assertPackageMetadata(unpacked, minify, started);
            assertPackLoads(unpacked);

            assertFalse(Files.exists(folder.resolve("stage")));
            deleteTree(folder.resolve("verify"));
            Files.delete(folder.resolve("product"));
        }
    }

    private void writePlacedObjects() throws IOException {
        Path biome = input.resolve("biomes/terrain.json");
        JsonObject settings = JsonParser.parseString(Files.readString(biome)).getAsJsonObject();
        settings.add("objects", JsonParser.parseString("[{\"place\":[\"trees/post\",\"procedural/hut\"],\"chance\":0.5}]"));
        Files.writeString(biome, settings.toString());
        for (String directory : List.of("objects/trees", "procedural", "loot", ".iris")) {
            Files.createDirectories(input.resolve(directory));
        }
        Files.writeString(input.resolve("procedural/hut.json"), """
                {"variants":1,"materials":[{"role":"wall","block":"minecraft:stone"}],"parts":[{"box":{"width":5,"height":3,"depth":5}}],
                 "decorations":[{"at":"GROUND","block":"minecraft:chest","loot":["hut"]}]}""");
        Files.writeString(input.resolve("loot/hut.json"), "{\"name\":\"Hut\",\"loot\":[{\"type\":\"DIAMOND\"}]}");
        Files.writeString(input.resolve(".iris/editor.json"), "{}");
        Files.writeString(input.resolve("notes.txt"), "Files beside the folders stay out of the package.");
        StudioPlatform.bind(folder.resolve("writer"));
        try {
            IrisObject object = new IrisObject(1, 2, 1);
            object.setUnsigned(0, 0, 0, IrisPlatforms.get().registries().blockOrNull("minecraft:oak_log[axis=y]"));
            object.setUnsigned(0, 1, 0, IrisPlatforms.get().registries().blockOrNull("minecraft:oak_log[axis=y]"));
            object.write(input.resolve("objects/trees/post.iob").toFile());
        } finally {
            StudioPlatform.unbind();
        }
    }

    private static void assertPackageMetadata(Path unpacked, boolean minify, long started) throws IOException {
        JsonObject metadata = JsonParser.parseString(Files.readString(unpacked.resolve("package.json"))).getAsJsonObject();
        assertEquals("the version of the dimension", 1, metadata.get("version").getAsInt());
        StringBuilder hashes = new StringBuilder();
        for (String name : files(unpacked)) {
            Path file = unpacked.resolve(name);
            if (!name.equals("package.json")) {
                hashes.append(minify && name.endsWith(".json") ? IO.hash(Files.readString(file)) : IO.hash(file.toFile()));
            }
        }
        assertEquals(IO.hash(hashes.toString()), metadata.get("hash").getAsString());
        long time = metadata.get("time").getAsLong();
        assertTrue("packaged at " + time, time >= started && time <= System.currentTimeMillis());
    }

    private void assertPackLoads(Path unpacked) throws IOException {
        StudioPlatform.bind(folder.resolve("reader"));
        try {
            assertEquals(List.of(), PackValidator.validateForPackaging(unpacked.toFile()).getBlockingErrors());
            IrisData data = IrisData.openRuntime(unpacked.toFile());
            try {
                IrisDimension dimension = data.getDimensionLoader().load("release");
                assertEquals("Engine release fixture", dimension.getName());
                assertEquals(1, dimension.getAllRegions(() -> data).size());
                assertEquals(1, dimension.getReachableBiomes(() -> data).size());
                assertEquals(2, data.getObjectLoader().load("trees/post").getBlocks().size());
                assertEquals("Hut", data.getLootLoader().load("hut").getName());
                assertNotNull(data.getObjectLoader().load("procedural/hut#0"));
            } finally {
                data.close();
            }
        } finally {
            StudioPlatform.unbind();
        }
    }

    private static void unpack(Path archive, Path target) throws IOException {
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            for (ZipEntry entry : zip.stream().filter(entry -> !entry.isDirectory()).toList()) {
                Path file = target.resolve(entry.getName());
                Files.createDirectories(file.getParent());
                try (InputStream content = zip.getInputStream(entry)) {
                    Files.copy(content, file);
                }
            }
        }
    }

    private static List<String> files(Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(Files::isRegularFile).sorted().map(file -> root.relativize(file).toString().replace(File.separatorChar, '/')).toList();
        }
    }

    private static void deleteTree(Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        }
    }

    private static JsonObject json(ZipFile archive, String path) throws IOException {
        ZipEntry entry = archive.getEntry(path);
        assertNotNull(path, entry);
        try (InputStream file = archive.getInputStream(entry)) {
            return JsonParser.parseString(new String(file.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    public void aRegionIsWrittenAsColumnsOfRuns() throws Exception {
        Result result = preview("region 1 1 4");
        assertTrue(result.output(), result.protocol().contains("STUDIO_PROGRESS v1 Generated 16 of 16 chunks"));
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
        preview("assemble 0 0 " + encode("ring") + " 7 -");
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
        preview("assemble 0 0 " + encode("crypt") + " 7 -");
        JsonObject layout = JsonParser.parseString(Files.readString(folder.resolve("preview.bin"))).getAsJsonObject();
        assertEquals("COMPLETE · 1 piece", layout.getAsJsonObject("replay").get("outcome").getAsString());
        JsonArray floors = layout.getAsJsonArray("floors");
        assertEquals(floors.toString(), 2, floors.size());
        assertEquals("the first level lies where the layout says", -14, floors.get(0).getAsInt());
        assertTrue("from the top down: " + floors, floors.get(1).getAsInt() < floors.get(0).getAsInt());
    }

    @Test
    public void mapsWriteAnImageWithItsSubjectsHeightsAndCoverage() throws Exception {
        preview("map 0 0 HEIGHT 4 32 false false false PICKS");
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
        preview("map 0 0 RIVER 1 32 false false false PICKS");
        String subjects = Files.readString(folder.resolve("labels.json"));
        for (HydrologyFeatureType type : WaterTile.types()) {
            assertTrue(subjects, subjects.contains("\"key\":\"" + type.key() + "\""));
        }
    }

    /** Asks a world of the pack in the test resources and puts the files of the answer into the folder. */
    private Result preview(String request) throws Exception {
        useEnginePack();
        Path server = Files.createDirectory(folder.resolve("server"));
        Files.createDirectory(server.resolve("home"));
        Process process = start(StudioServer.class, server.toString()).start();
        CompletableFuture.delayedExecutor(2, TimeUnit.MINUTES).execute(process::destroyForcibly);
        StringBuilder output = new StringBuilder();
        try (BufferedReader lines = process.inputReader(StandardCharsets.UTF_8); Writer requests = process.outputWriter(StandardCharsets.UTF_8)) {
            readUntil(lines, output, "STUDIO_STARTED");
            copy(input, server.resolve("w1/input"));
            requests.append("open w1 ").append(encode("release")).append(" 1337\n");
            requests.append("run v1 ").append(request).append('\n').flush();
            readUntil(lines, output, "STUDIO_READY v1");
            copy(server.resolve("v1"), folder);
        } finally {
            process.destroyForcibly();
        }
        return new Result(0, output.toString());
    }

    private static String encode(String text) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private void useEnginePack() throws Exception {
        Files.delete(input.resolve("dimensions/input.json"));
        copy(Path.of(StudioBridgeTest.class.getResource("/engine-release").toURI()), input);
    }

    private static void readUntil(BufferedReader lines, StringBuilder output, String last) throws IOException {
        for (String line = lines.readLine(); !last.equals(line); line = lines.readLine()) {
            assertTrue("The engine ended: " + output, line != null);
            output.append(line).append('\n');
            assertFalse(output.toString(), line.startsWith("STUDIO_FAILED"));
        }
    }

    private static void copy(Path from, Path to) throws IOException {
        try (Stream<Path> files = Files.walk(from)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                Path copy = to.resolve(from.relativize(file).toString());
                Files.createDirectories(copy.getParent());
                Files.copy(file, copy);
            }
        }
    }

    private Result run(Class<?> main, String... arguments) throws Exception {
        Path output = folder.resolve("output.txt");
        Process process = start(main, arguments).redirectOutput(output.toFile()).start();
        try {
            assertTrue("The engine did not finish", process.waitFor(2, TimeUnit.MINUTES));
        } finally {
            process.destroyForcibly();
        }
        return new Result(process.exitValue(), Files.readString(output));
    }

    private ProcessBuilder start(Class<?> main, String... arguments) {
        List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--enable-native-access=ALL-UNNAMED", "-Djava.awt.headless=true", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
                "-Diris.studio.registries=" + System.getProperty("iris.studio.registries"), "-Duser.home=" + folder, "-Djava.io.tmpdir=" + folder, "-cp", System.getProperty("iris.studio.engineClasspath"), main.getName()));
        command.addAll(List.of(arguments));
        return new ProcessBuilder(command).directory(folder.toFile()).redirectErrorStream(true);
    }

    private record Result(int code, String output) {
        List<String> protocol() {
            return output.lines().filter(line -> line.startsWith("STUDIO_")).toList();
        }
    }
}
