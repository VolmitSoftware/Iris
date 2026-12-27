package art.arcane.iris.probe;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class StudioRegistriesTest {
    private static final Set<String> NAMES = Set.of("block", "default_state", "occluding_block", "stack_size", "item", "entity_type", "mob_effect", "attribute", "particle_type",
            "sound_event", "enchantment", "loot_table", "dimension_type", "worldgen/biome", "worldgen/structure",
            "worldgen/structure_set", "worldgen/template_pool", "worldgen/placed_feature", "tags/block", "tags/worldgen/biome");

    @ClassRule
    public static final PaperRegistryIsolation registryIsolation = new PaperRegistryIsolation();

    private static JsonObject registries;
    private static JsonObject joins;

    @BeforeClass
    public static void export() throws Exception {
        try (HeadlessNativeRegistries loaded = HeadlessNativeRegistries.load(Map.of())) {
            registries = StudioRegistries.export(loaded);
            joins = StudioRegistries.blockJoins(loaded);
        }
    }

    @Test
    public void everyRegistryIsExportedWithSortedFullKeys() {
        assertEquals(new TreeSet<>(NAMES), new TreeSet<>(registries.keySet()));
        for (String name : registries.keySet()) {
            List<String> ids = ids(name);
            assertFalse(name, ids.isEmpty());
            assertEquals(name, new ArrayList<>(new TreeSet<>(ids)), ids);
            for (String id : ids) {
                assertTrue(name + " " + id, id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"));
            }
        }
    }

    @Test
    public void blocksCarryTheirPropertiesInMinecraftOrder() {
        JsonObject blocks = registries.getAsJsonObject("block");
        assertEquals("{\"axis\":[\"x\",\"y\",\"z\"]}", blocks.get("minecraft:oak_log").toString());
        assertEquals("{}", blocks.get("minecraft:stone").toString());
        assertEquals("[\"0\",\"1\",\"2\",\"3\",\"4\",\"5\",\"6\",\"7\",\"8\",\"9\",\"10\",\"11\",\"12\",\"13\",\"14\",\"15\"]",
                blocks.getAsJsonObject("minecraft:water").get("level").toString());
    }

    @Test
    public void everyPropertyHasADefault() {
        JsonObject states = registries.getAsJsonObject("default_state");
        assertEquals("{\"facing\":\"north\",\"half\":\"bottom\",\"shape\":\"straight\",\"waterlogged\":\"false\"}",
                states.get("minecraft:oak_stairs").toString());
        for (Map.Entry<String, JsonElement> block : registries.getAsJsonObject("block").entrySet()) {
            JsonObject properties = block.getValue().getAsJsonObject();
            assertEquals(block.getKey(), !properties.isEmpty(), states.has(block.getKey()));
            for (String property : properties.keySet()) {
                assertTrue(block.getKey(), properties.getAsJsonArray(property).contains(states.getAsJsonObject(block.getKey()).get(property)));
            }
        }
    }

    @Test
    public void itemsThatDoNotStackTo64SayHowFarTheyDo() {
        JsonObject sizes = registries.getAsJsonObject("stack_size");
        assertEquals(1, sizes.get("minecraft:diamond_sword").getAsInt());
        assertEquals(16, sizes.get("minecraft:ender_pearl").getAsInt());
        assertFalse(sizes.has("minecraft:bread"));
        assertTrue(ids("item").containsAll(sizes.keySet()));
    }

    @Test
    public void onlyBlocksThatFillTheirSpaceAreOccluding() {
        List<String> occluding = ids("occluding_block");
        assertTrue(ids("block").containsAll(occluding));
        assertTrue(occluding.containsAll(List.of("minecraft:stone", "minecraft:oak_log", "minecraft:moss_block", "minecraft:bookshelf")));
        List<String> open = List.of("minecraft:air", "minecraft:water", "minecraft:glass", "minecraft:oak_leaves", "minecraft:oak_slab", "minecraft:rail",
                "minecraft:activator_rail", "minecraft:azalea", "minecraft:flowering_azalea", "minecraft:bamboo", "minecraft:chest");
        assertEquals(List.of(), open.stream().filter(occluding::contains).toList());
    }

    @Test
    public void whatFencesAndWallsJoinComesFromTheGame() {
        assertEquals(List.of("joinRefusingBlocks", "wallPostBlocks", "wallSideBlocks", "chorusSoilBlocks", "woodenFences"), List.copyOf(joins.keySet()));
        for (String name : joins.keySet()) {
            List<String> blocks = strings(joins.getAsJsonArray(name));
            assertEquals(name, List.copyOf(new TreeSet<>(blocks)), blocks);
            assertTrue(name, ids("block").containsAll(blocks));
        }
        List<String> refusing = strings(joins.getAsJsonArray("joinRefusingBlocks"));
        assertTrue(refusing.containsAll(List.of("minecraft:oak_leaves", "minecraft:barrier", "minecraft:melon", "minecraft:pumpkin",
                "minecraft:carved_pumpkin", "minecraft:jack_o_lantern", "minecraft:shulker_box", "minecraft:red_shulker_box")));
        assertEquals(List.of(), List.of("minecraft:stone", "minecraft:glass", "minecraft:oak_fence").stream().filter(refusing::contains).toList());
        List<String> posts = strings(joins.getAsJsonArray("wallPostBlocks"));
        assertTrue(posts.containsAll(List.of("minecraft:torch", "minecraft:tripwire", "minecraft:oak_sign", "minecraft:white_banner", "minecraft:stone_pressure_plate")));
        assertFalse(posts.contains("minecraft:lantern"));
        assertEquals(List.of("minecraft:honey_block"), strings(joins.getAsJsonArray("wallSideBlocks")));
        assertEquals(List.of("minecraft:end_stone"), strings(joins.getAsJsonArray("chorusSoilBlocks")));
        List<String> fences = strings(joins.getAsJsonArray("woodenFences"));
        assertTrue(fences.containsAll(List.of("minecraft:oak_fence", "minecraft:crimson_fence", "minecraft:bamboo_fence")));
        assertFalse(fences.contains("minecraft:nether_brick_fence"));
    }

    @Test
    public void dataRegistriesHoldTheVanillaEntries() {
        assertTrue(ids("dimension_type").contains("minecraft:overworld"));
        assertTrue(ids("worldgen/placed_feature").contains("minecraft:trees_plains"));
        assertTrue(ids("tags/worldgen/biome").contains("minecraft:has_structure/swamp_hut"));
        assertTrue(ids("tags/block").contains("minecraft:logs"));
        assertTrue(ids("loot_table").contains("minecraft:chests/simple_dungeon"));
        assertTrue(ids("worldgen/structure").contains("minecraft:mineshaft"));
    }

    @Test
    public void anotherMinecraftVersionIsRefused() {
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> StudioRegistries.requireVersion("1.0"));
        assertTrue(failure.getMessage(), failure.getMessage().contains("1.0"));
    }

    private static List<String> ids(String name) {
        JsonElement registry = registries.get(name);
        if (registry instanceof JsonObject entries) {
            return List.copyOf(entries.keySet());
        }
        return strings((JsonArray) registry);
    }

    private static List<String> strings(JsonArray values) {
        return values.asList().stream().map(JsonElement::getAsString).toList();
    }
}
