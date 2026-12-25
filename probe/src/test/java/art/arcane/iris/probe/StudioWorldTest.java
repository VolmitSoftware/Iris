package art.arcane.iris.probe;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Edits a pack behind the back of its world, the way Studio does. */
public final class StudioWorldTest {
    private static final String MAP = "map 0 0 BIOME 4 16 false false false PICKS";
    private static final String CHUNK = "chunk 0 0";

    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();
    private final BlockingQueue<String> answers = new LinkedBlockingQueue<>();
    private final List<String> log = new ArrayList<>();
    private Path pack;
    private StudioServer server;
    private int worlds;

    @Before
    public void start() throws Exception {
        pack = temporary.newFolder("author").toPath();
        Path source = Path.of(StudioWorldTest.class.getResource("/engine-release").toURI());
        try (Stream<Path> files = Files.walk(source)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                write(source.relativize(file).toString(), Files.readString(file));
            }
        }
        Path root = temporary.newFolder("server").toPath();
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
        server.accept("open w99 " + encode("release") + " 1");
        await("STUDIO_FAILED w99");
    }

    private void write(String name, String text) throws IOException {
        Path file = pack.resolve(name);
        Files.createDirectories(file.getParent());
        Files.deleteIfExists(file);
        Files.writeString(file, text);
    }

    private void edit(String name, String setting, String value) throws IOException {
        JsonObject resource = JsonParser.parseString(Files.readString(pack.resolve(name))).getAsJsonObject();
        resource.add(setting, JsonParser.parseString(value));
        write(name, resource.toString());
    }

    private void open() throws Exception {
        String name = "w" + ++worlds;
        Path place = Files.createDirectory(temporary.getRoot().toPath().resolve("server").resolve(name));
        Files.createSymbolicLink(place.resolve("input"), pack);
        server.accept("open " + name + " " + encode("release") + " 1337");
        await("STUDIO_LOADED " + name);
    }

    private static String encode(String text) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private String await(String start) throws InterruptedException {
        while (true) {
            String line = answers.poll(2, TimeUnit.MINUTES);
            assertNotNull("No " + start + " after " + log, line);
            log.add(line);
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
        assertEquals(line.startsWith("STUDIO_FAILED") ? problem(line) : line, "STUDIO_READY v1", line);
        return Files.readAllBytes(view("preview.bin"));
    }

    private Path view(String file) {
        return temporary.getRoot().toPath().resolve("server/v1").resolve(file);
    }

    private static String problem(String line) {
        return new String(Base64.getDecoder().decode(line.split(" ")[2]), StandardCharsets.UTF_8);
    }

    private long engines() {
        return log.stream().filter(line -> line.endsWith("Loading release and its generators")).count();
    }

    @Test
    public void anEditOfANameOrAColorShowsOnTheLandThatIsThere() throws Exception {
        open();
        ask(MAP);
        assertTrue(Files.readString(view("labels.json")).contains("\"name\":\"Terrain\""));
        byte[] blocks = ask(CHUNK);

        edit("biomes/terrain.json", "name", "\"Meadows\"");
        edit("biomes/terrain.json", "color", "\"#123456\"");
        write("markers/den.json", "{}");
        open();
        ask(MAP);

        String labels = Files.readString(view("labels.json"));
        assertTrue(labels, labels.contains("\"name\":\"Meadows\"") && labels.contains("\"color\":" + 0x123456));
        assertArrayEquals(blocks, ask(CHUNK));
        assertEquals("one engine for both revisions", 1, engines());
    }

    @Test
    public void anEditOfTheLandMakesAnotherWorld() throws Exception {
        open();
        byte[] blocks = ask(CHUNK);
        edit("generators/terrain.json", "seed", "311");
        open();
        byte[] edited = ask(CHUNK);
        assertFalse(Arrays.equals(blocks, edited));
        assertEquals(2, engines());
    }

    @Test
    public void aLongerNameKeepsTheLandAndPicksItsMinecraftBiomesAnew() throws Exception {
        edit("biomes/terrain.json", "biomeScatter", "[\"minecraft:plains\",\"minecraft:desert\",\"minecraft:savanna\"]");
        edit("biomes/terrain.json", "biomeStyle", "{\"style\":\"SIMPLEX\",\"zoom\":0.05}");
        open();
        byte[] before = ask(CHUNK);

        edit("biomes/terrain.json", "name", "\"Wide green meadows\"");
        edit("dimensions/release.json", "name", "\"Another release\"");
        open();
        byte[] renamed = ask(CHUNK);
        ask(MAP);
        assertTrue(Files.readString(view("labels.json")).contains("\"name\":\"Wide green meadows\""));
        assertEquals(1, engines());

        server.accept("close");
        open();
        assertArrayEquals(ask(CHUNK), renamed);
        assertEquals(2, engines());
        assertFalse("the length of the name picks the Minecraft biomes", Arrays.equals(before, renamed));
    }

    @Test
    public void aBiomeThatIrisCannotReadIsNotTheMendedOne() throws Exception {
        write("biomes/dunes.json", "{\"name\":\"Dunes\",\"layers\":[{\"palette\":[{\"block\":\"minecraft:sand\"}]}],"
                + "\"generators\":[{\"generator\":\"terrain\",\"min\":20,\"max\":30}]}");
        edit("regions/terrain.json", "landBiomes", "[\"terrain\",\"dunes\"]");
        edit("regions/terrain.json", "landBiomeZoom", "0.05");
        open();
        byte[] mended = ask(CHUNK);

        for (String color : List.of("{\"r\":1}", "[\"#ffffff\"]")) {
            edit("biomes/dunes.json", "color", color);
            open();
            assertFalse(color, Arrays.equals(mended, ask(CHUNK)));
            edit("biomes/dunes.json", "color", "\"#ffffff\"");
            open();
            assertArrayEquals(color, mended, ask(CHUNK));
        }
        assertEquals(5, engines());
    }

    @Test
    public void aResourceThatAViewAskedForMakesAnotherWorldAsWell() throws Exception {
        write("biomes/lonely.json", "{\"name\":\"Lonely\",\"caveProfile\":{\"enabled\":true}}");
        String request = "cave 0 0 20 " + encode("biomes/lonely") + " 0";
        open();
        ask(request);
        edit("biomes/lonely.json", "caveProfile", "{\"enabled\":true,\"densityThreshold\":{\"min\":0.9,\"max\":0.9}}");
        open();
        ask(request);
        assertEquals(2, engines());
    }

    @Test
    public void aResourceThatChangedBeforeAViewAskedForItIsReadAgain() throws Exception {
        write("biomes/lonely.json", "{\"name\":\"Lonely\",\"caveProfile\":{\"enabled\":true}}");
        String biome = "cave 0 0 20 " + encode("biomes/lonely") + " 0";
        String cave = "cave 0 0 20 " + encode("caves/hollow") + " 0";
        open();
        // The first chunk looks through every biome of the pack.
        ask(CHUNK);
        edit("biomes/lonely.json", "caveProfile", "{\"enabled\":true,\"densityThreshold\":{\"min\":0.9,\"max\":0.9}}");
        write("caves/hollow.json", "{\"noise\":{\"enabled\":true,\"densityThreshold\":{\"min\":0.5,\"max\":0.5}}}");
        open();
        byte[] kept = ask(biome);
        byte[] added = ask(cave);
        assertEquals(1, engines());

        server.accept("close");
        open();
        assertArrayEquals(ask(biome), kept);
        assertArrayEquals(ask(cave), added);
    }

    @Test
    public void aFieldAndAModelNeedNoLandAndFollowEveryEdit() throws Exception {
        write("expressions/step.json", "{\"expression\":\"if(x > 0, 1, 0)\"}");
        write("procedural/hut.json", """
                {"variants":2,"materials":[{"role":"wall","block":"minecraft:stone"}],"parts":[{"box":{"width":3,"height":3,"depth":3}}]}""");
        open();
        String field = "noise 0 0 " + encode("step") + " 8 4 expression";
        String model = "model " + encode("procedural/hut") + " - -";
        byte[] step = ask(field);
        assertEquals(4 * 4 * Float.BYTES, step.length);
        String hut = new String(ask(model), StandardCharsets.UTF_8);
        assertTrue(hut, hut.startsWith("variant\n") && hut.contains(" minecraft:stone\n"));
        assertEquals(2, hut.split("variant\n", -1).length - 1);

        write("expressions/step.json", "{\"expression\":\"if(x > 0, 0, 1)\"}");
        edit("procedural/hut.json", "variants", "1");
        open();
        assertFalse(Arrays.equals(step, ask(field)));
        assertEquals(1, new String(ask(model), StandardCharsets.UTF_8).split("variant\n", -1).length - 1);
        assertEquals(0, engines());
    }

    @Test
    public void aBrokenPackFailsLandWithItsOwnMessageUntilItIsMended() throws Exception {
        edit("dimensions/release.json", "logicalHeight", "-1");
        open();
        server.accept("run v1 " + MAP);
        assertTrue(problem(await("STUDIO_FAILED v1")).contains("Pack validation blocked generation."));
        server.accept("run v1 terrain 0 0");
        assertTrue(problem(await("STUDIO_FAILED v1")).contains("Pack validation blocked generation."));
        server.accept("run v1 model " + encode("absent") + " - -");
        assertTrue(problem(await("STUDIO_FAILED v1")).contains("No loadable model for absent"));

        edit("dimensions/release.json", "logicalHeight", "64");
        open();
        ask(MAP);
    }

    private static long tiles(Path cache) throws IOException {
        long count = 0;
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(cache, Files::isDirectory)) {
            for (Path entry : entries) {
                try (DirectoryStream<Path> tiles = Files.newDirectoryStream(entry, "*[0-9].*[0-9].[0-9]")) {
                    for (Path ignored : tiles) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    private void awaitTiles(int count) throws Exception {
        Path cache = temporary.getRoot().toPath().resolve("cache");
        for (int wait = 0; wait < 1000 && tiles(cache) < count; wait++) {
            Thread.sleep(10);
        }
        assertEquals(count, tiles(cache));
    }

    /** Takes every part of a terrain and returns the answer after the last one. */
    private String terrain() throws Exception {
        server.accept("run v1 terrain 0 0");
        while (true) {
            String line = await("STUDIO_");
            if (line.startsWith("STUDIO_PART")) {
                server.accept("more v1");
            } else if (!line.startsWith("STUDIO_PROGRESS")) {
                return line;
            }
        }
    }

    @Test
    public void aKeptTileNeedsNoEngine() throws Exception {
        edit("generators/terrain.json", "seed", "310");
        open();
        byte[] region = ask("region 0 0 4");
        assertEquals(1, engines());
        awaitTiles(1);
        edit("generators/terrain.json", "seed", "311");
        open();
        ask("region 0 0 4");
        assertEquals(2, engines());
        edit("generators/terrain.json", "seed", "310");
        open();
        assertArrayEquals(region, ask("region 0 0 4"));
        assertEquals(2, engines());
    }

    @Test
    public void aKeptTileOfABrokenPackFailsWithTheMessageOfItsCheck() throws Exception {
        open();
        byte[] region = ask("region 0 0 4");
        awaitTiles(1);
        for (boolean another : new boolean[]{false, true}) {
            if (another) {
                server.accept("close");
            }
            edit("dimensions/release.json", "loot", "{\"tables\":[\"nope\"]}");
            open();
            for (int time = 0; time < 2; time++) {
                server.accept("run v1 region 0 0 4");
                assertTrue(problem(await("STUDIO_FAILED v1")).contains("Pack validation blocked generation."));
            }

            edit("dimensions/release.json", "loot", "{\"tables\":[]}");
            open();
            assertArrayEquals(region, ask("region 0 0 4"));
        }
        assertEquals("the tile answers in a new world as well", 1, engines());
    }

    @Test
    public void aKeptTerrainOfABrokenPackFailsWithTheMessageOfItsCheck() throws Exception {
        open();
        assertEquals("STUDIO_READY v1", terrain());
        awaitTiles(16);
        server.accept("close");
        // The check has to take longer than the tiles.
        String biome = Files.readString(pack.resolve("biomes/terrain.json"));
        for (int file = 0; file < 2000; file++) {
            write("biomes/unused" + file + ".json", biome);
        }
        edit("dimensions/release.json", "loot", "{\"tables\":[\"nope\"]}");
        open();
        for (int time = 0; time < 2; time++) {
            assertTrue(problem(terrain()).contains("Pack validation blocked generation."));
        }

        edit("dimensions/release.json", "loot", "{\"tables\":[]}");
        open();
        assertEquals("STUDIO_READY v1", terrain());
        assertEquals("the tiles answer in a new world as well", 1, engines());
    }
}
