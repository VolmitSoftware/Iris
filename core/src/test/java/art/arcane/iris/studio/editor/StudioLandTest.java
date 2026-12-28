package art.arcane.iris.studio.editor;

import art.arcane.iris.studio.land.FakeLand;
import art.arcane.volmlib.nativelib.terrain.land.LandLoss;
import art.arcane.volmlib.nativelib.terrain.land.LandTerrain;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.junit.Before;
import org.junit.Test;

import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.when;

public class StudioLandTest {
    private static final String FLAT = "{\"type\":\"minecraft:overworld\",\"generator\":{\"type\":\"minecraft:flat\"}}";
    private static final String OCEAN = "{\"type\":\"minecraft:overworld\",\"generator\":{\"type\":\"mod:ocean\"}}";
    private final CatalogPlatform server = new CatalogPlatform();
    private final FakeLand game = new FakeLand().dimension("minecraft:overworld", FLAT).dimension("mod:moon/far", FLAT)
            .dimension("iris:world", FLAT);
    private final StudioLand land = new StudioLand(() -> server.platform);

    @Before
    public void prepare() {
        game.irisWorlds.add("iris:world");
        game.terrains.put("mod:moon/far", new LandTerrain(FLAT, null, null, List.of("mod:dust"),
                List.of(new LandLoss("generator", "mod.Moon", "mod", "code"), new LandLoss("biome_source", "other.Sky", "", "why"))));
        when(server.platform.land()).thenReturn(Optional.of(game));
    }

    private JsonObject list() throws Exception {
        return land.list().get(20, TimeUnit.SECONDS);
    }

    private byte[] archive(String id) throws Exception {
        return land.archive(id).get(20, TimeUnit.SECONDS);
    }

    private static <T extends Throwable> T failure(Class<T> type, CompletableFuture<?> answer) {
        Throwable failure = assertThrows(ExecutionException.class, () -> answer.get(20, TimeUnit.SECONDS)).getCause();
        return type.cast(failure);
    }

    @Test
    public void list_namesEveryOtherWorldAndWhatIsMissing() throws Exception {
        JsonObject body = list();
        assertEquals(129, body.get("format").getAsInt());
        assertEquals(64, body.get("digest").getAsString().length());
        JsonArray dimensions = body.getAsJsonArray("dimensions");
        assertEquals(JsonParser.parseString("[{\"id\":\"minecraft:overworld\",\"biomes\":[],\"missing\":[]},{\"id\":\"mod:moon/far\",\"biomes\":[\"mod:dust\"],\"missing\":["
                + "{\"part\":\"generator\",\"class\":\"mod.Moon\",\"mod\":\"mod\",\"reason\":\"code\",\"ground\":true},"
                + "{\"part\":\"biome_source\",\"class\":\"other.Sky\",\"mod\":\"\",\"reason\":\"why\",\"ground\":true}]}]"), dimensions);
    }

    @Test
    public void archive_holdsTheFilesOfTheDimension() throws Exception {
        assertEquals(List.of("data/minecraft/tags/block/blocks_motion_in_heightmap.json", "data/minecraft/tags/block/uncarvable.json",
                "data/minecraft/tags/worldgen/biome/is_beach.json", "data/minecraft/tags/worldgen/biome/is_deep_ocean.json",
                "data/minecraft/tags/worldgen/biome/is_ocean.json", "data/minecraft/tags/worldgen/biome/is_river.json",
                "data/mod/dimension/moon/far.json", "pack.mcmeta"), List.copyOf(ZipFiles.read(archive("mod:moon/far")).keySet()));
        failure(NoSuchElementException.class, land.archive("iris:world"));
    }

    @Test
    public void answer_isKeptUntilDatapacksAreLoadedAgain() throws Exception {
        String digest = list().get("digest").getAsString();
        assertEquals(digest, list().get("digest").getAsString());
        archive("minecraft:overworld");
        assertEquals(2, game.captured.size());
        game.dimension("mod:new", FLAT);
        assertNotEquals(digest, list().get("digest").getAsString());
        assertEquals(List.of("minecraft:overworld", "mod:moon/far", "mod:new"), game.captured);
        game.datapacks = new Object();
        list();
        assertEquals(6, game.captured.size());
    }

    @Test
    public void answer_everyWorldMadeByIris_givesTheDimensionsOfTheRegistry() throws Exception {
        game.terrains.clear();
        game.dimension("minecraft:overworld", FLAT).dimension("iris:world", FLAT)
                .stem("minecraft:overworld", "registry overworld", OCEAN).stem("minecraft:the_nether", "registry nether", FLAT);
        game.irisWorlds.add("minecraft:overworld");
        assertEquals(List.of("minecraft:overworld", "minecraft:the_nether"), list().getAsJsonArray("dimensions").asList()
                .stream().map(dimension -> dimension.getAsJsonObject().get("id").getAsString()).toList());
        assertEquals(OCEAN, new String(ZipFiles.read(archive("minecraft:overworld")).get("data/minecraft/dimension/overworld.json"), StandardCharsets.UTF_8));
        assertEquals(List.of("registry overworld", "registry nether"), game.captured);
    }

    @Test
    public void answer_worldLoadedAgain_isReadAgain() throws Exception {
        list();
        game.worlds.put("mod:moon/far", new Object());
        list();
        assertEquals(List.of("minecraft:overworld", "mod:moon/far", "mod:moon/far"), game.captured);
    }

    @Test
    public void answer_unloadedWorld_isNotHeld() throws Exception {
        list();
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
    public void answer_readsNothingBeforeSomebodyAsks() {
        assertEquals(List.of(), game.captured);
    }

    @Test
    public void answer_brokenDimension_leavesTheOthers() throws Exception {
        game.terrains.put("mod:moon/far", null);
        assertEquals(2, list().getAsJsonArray("dimensions").size());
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
    public void answer_platformThatCannotTell_fails() {
        when(server.platform.land()).thenReturn(Optional.empty());
        assertEquals("Iris cannot read the land of this Minecraft version.", failure(IllegalStateException.class, land.list()).getMessage());
        when(server.platform.land()).thenThrow(new IllegalStateException("stopping"));
        assertEquals("stopping", failure(IllegalStateException.class, land.list()).getMessage());
    }
}
