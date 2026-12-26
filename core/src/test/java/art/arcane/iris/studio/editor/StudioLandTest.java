package art.arcane.iris.studio.editor;

import art.arcane.iris.studio.land.FakeLand;
import art.arcane.volmlib.nativelib.terrain.land.LandLoss;
import art.arcane.volmlib.nativelib.terrain.land.LandTerrain;
import art.arcane.volmlib.util.editor.transport.EditorRequest;
import art.arcane.volmlib.util.editor.transport.EditorResponse;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.when;

public class StudioLandTest {
    private static final String FLAT = "{\"type\":\"minecraft:overworld\",\"generator\":{\"type\":\"minecraft:flat\"}}";
    private static final String OCEAN = "{\"type\":\"minecraft:overworld\",\"generator\":{\"type\":\"mod:ocean\"}}";
    private final CatalogPlatform server = new CatalogPlatform();
    private final FakeLand game = new FakeLand().dimension("minecraft:overworld", FLAT).dimension("mod:moon/far", FLAT)
            .dimension("iris:world", FLAT);
    private final StudioLand land = new StudioLand(() -> server.platform);
    private boolean paired = true;

    @Before
    public void prepare() {
        game.irisWorlds.add("iris:world");
        game.terrains.put("mod:moon/far", new LandTerrain(FLAT, null, null, List.of("mod:dust"),
                List.of(new LandLoss("generator", "mod.Moon", "mod", "code"), new LandLoss("biome_source", "other.Sky", "", "why"))));
        when(server.platform.land()).thenReturn(Optional.of(game));
    }

    private CompletableFuture<EditorResponse> ask(String path) {
        EditorRequest request = new EditorRequest(EditorRequest.Transport.DIRECT, "GET", path, Map.of(), Optional.empty());
        assertTrue(StudioLand.serves(request));
        return land.answer(request, () -> paired);
    }

    private JsonObject get(int status, String path) throws Exception {
        EditorResponse response = ask(path).get(20, TimeUnit.SECONDS);
        assertEquals(status, response.status());
        return response.body().orElseThrow().getAsJsonObject();
    }

    @Test
    public void serves_onlyItsOwnPaths() {
        assertFalse(StudioLand.serves(new EditorRequest(EditorRequest.Transport.DIRECT, "GET", "/v1/landscape", Map.of(), Optional.empty())));
        assertFalse(StudioLand.serves(new EditorRequest(EditorRequest.Transport.DIRECT, "POST", "/v1/land", Map.of(), Optional.empty())));
    }

    @Test
    public void answer_list_namesEveryOtherWorldAndWhatIsMissing() throws Exception {
        JsonObject body = get(200, "/v1/land");
        assertEquals(129, body.get("format").getAsInt());
        assertEquals(64, body.get("digest").getAsString().length());
        JsonArray dimensions = body.getAsJsonArray("dimensions");
        assertEquals(JsonParser.parseString("[{\"id\":\"minecraft:overworld\",\"biomes\":[],\"missing\":[]},{\"id\":\"mod:moon/far\",\"biomes\":[\"mod:dust\"],\"missing\":["
                + "{\"part\":\"generator\",\"class\":\"mod.Moon\",\"mod\":\"mod\",\"reason\":\"code\",\"ground\":true},"
                + "{\"part\":\"biome_source\",\"class\":\"other.Sky\",\"mod\":\"\",\"reason\":\"why\",\"ground\":true}]}]"), dimensions);
    }

    @Test
    public void answer_dimension_isTheArchiveOfItsFiles() throws Exception {
        for (String path : List.of("/v1/land/mod:moon/far", "/v1/land/mod%3Amoon%2Ffar")) {
            JsonObject body = get(200, path);
            assertEquals("mod:moon/far", body.get("id").getAsString());
            byte[] archive = Base64.getDecoder().decode(body.get("archive").getAsString());
            assertEquals(EditorSnapshot.digest(archive), body.get("sha256").getAsString());
            assertEquals(List.of("data/minecraft/tags/block/blocks_motion_in_heightmap.json", "data/minecraft/tags/block/uncarvable.json",
                    "data/minecraft/tags/worldgen/biome/is_beach.json", "data/minecraft/tags/worldgen/biome/is_deep_ocean.json",
                    "data/minecraft/tags/worldgen/biome/is_ocean.json", "data/minecraft/tags/worldgen/biome/is_river.json",
                    "data/mod/dimension/moon/far.json", "pack.mcmeta"), names(archive));
        }
        assertEquals("dimension", get(404, "/v1/land/iris:world").getAsJsonObject("error").get("code").getAsString());
        assertEquals("dimension", get(404, "/v1/land/%zz").getAsJsonObject("error").get("code").getAsString());
    }

    private static byte[] file(JsonObject answer, String path) throws IOException {
        byte[] archive = Base64.getDecoder().decode(answer.get("archive").getAsString());
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (entry.getName().equals(path)) {
                    return zip.readAllBytes();
                }
            }
        }
        throw new IOException("No " + path);
    }

    private static List<String> names(byte[] archive) throws IOException {
        List<String> names = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                names.add(entry.getName());
            }
        }
        return names;
    }

    @Test
    public void answer_isKeptUntilDatapacksAreLoadedAgain() throws Exception {
        String digest = get(200, "/v1/land").get("digest").getAsString();
        assertEquals(digest, get(200, "/v1/land").get("digest").getAsString());
        get(200, "/v1/land/minecraft:overworld");
        assertEquals(2, game.captured.size());
        game.dimension("mod:new", FLAT);
        assertNotEquals(digest, get(200, "/v1/land").get("digest").getAsString());
        assertEquals(List.of("minecraft:overworld", "mod:moon/far", "mod:new"), game.captured);
        game.datapacks = new Object();
        get(200, "/v1/land");
        assertEquals(6, game.captured.size());
    }

    @Test
    public void answer_everyWorldMadeByIris_givesTheDimensionsOfTheRegistry() throws Exception {
        game.terrains.clear();
        game.dimension("minecraft:overworld", FLAT).dimension("iris:world", FLAT)
                .stem("minecraft:overworld", "registry overworld", OCEAN).stem("minecraft:the_nether", "registry nether", FLAT);
        game.irisWorlds.add("minecraft:overworld");
        assertEquals(List.of("minecraft:overworld", "minecraft:the_nether"), get(200, "/v1/land").getAsJsonArray("dimensions").asList()
                .stream().map(dimension -> dimension.getAsJsonObject().get("id").getAsString()).toList());
        assertEquals(OCEAN, new String(file(get(200, "/v1/land/minecraft:overworld"), "data/minecraft/dimension/overworld.json"),
                StandardCharsets.UTF_8));
        assertEquals(List.of("registry overworld", "registry nether"), game.captured);
    }

    @Test
    public void answer_worldLoadedAgain_isReadAgain() throws Exception {
        get(200, "/v1/land");
        game.worlds.put("mod:moon/far", new Object());
        get(200, "/v1/land");
        assertEquals(List.of("minecraft:overworld", "mod:moon/far", "mod:moon/far"), game.captured);
    }

    @Test
    public void answer_unloadedWorld_isNotHeld() throws Exception {
        get(200, "/v1/land");
        // The mocked scheduler remembers the tasks it was given.
        server.platform.scheduler().global(() -> { });
        clearInvocations(server.platform.scheduler());
        WeakReference<Object> world = new WeakReference<>(game.worlds.remove("mod:moon/far"));
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (world.get() != null && System.nanoTime() < end) {
            System.gc();
            Thread.sleep(10L);
        }
        assertNull("The answers must not keep an unloaded world in memory", world.get());
    }

    @Test
    public void answer_readsNothingBeforeSomebodyAsks() throws Exception {
        assertEquals(List.of(), game.captured);
        paired = false;
        assertEquals("unauthorized", get(401, "/v1/land").getAsJsonObject("error").get("code").getAsString());
        assertEquals(List.of(), game.captured);
    }

    @Test
    public void answer_grantEndedMeanwhile_givesNothingAway() throws Exception {
        server.hold = true;
        CompletableFuture<EditorResponse> waiting = ask("/v1/land");
        assertFalse(waiting.isDone());
        paired = false;
        server.run(server.held);
        assertEquals(401, waiting.get(20, TimeUnit.SECONDS).status());
    }

    @Test
    public void answer_brokenDimension_leavesTheOthers() throws Exception {
        game.terrains.put("mod:moon/far", null);
        assertEquals(2, get(200, "/v1/land").getAsJsonArray("dimensions").size());
    }

    @Test
    public void archive_moreThanTheLinkCarries_isRefused() {
        JsonElement large = new JsonPrimitive("x".repeat(1 << 20));
        SortedMap<String, JsonElement> files = new TreeMap<>();
        for (int index = 0; index < 257; index++) {
            files.put("data/a/" + index + ".json", large);
        }
        assertThrows(LinkArchive.TooLarge.class, () -> StudioLand.archive(files));
    }

    @Test
    public void answer_platformThatCannotTell_isUnavailable() throws Exception {
        when(server.platform.land()).thenReturn(Optional.empty());
        assertEquals("unavailable", get(503, "/v1/land").getAsJsonObject("error").get("code").getAsString());
        when(server.platform.land()).thenThrow(new IllegalStateException("stopping"));
        assertEquals("unavailable", get(503, "/v1/land").getAsJsonObject("error").get("code").getAsString());
    }
}
