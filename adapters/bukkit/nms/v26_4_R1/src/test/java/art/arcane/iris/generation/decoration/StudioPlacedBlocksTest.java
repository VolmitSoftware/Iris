package art.arcane.iris.generation.decoration;

import art.arcane.iris.generation.hydrology.underground.CavePolicyChecks;
import art.arcane.iris.probe.HeadlessNativeBootstrap;
import art.arcane.iris.probe.PaperRegistryIsolation;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeBlockResolver;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class StudioPlacedBlocksTest {
    @ClassRule
    public static final PaperRegistryIsolation registryIsolation = new PaperRegistryIsolation();

    private static JsonObject placed;

    @BeforeClass
    public static void export() {
        HeadlessNativeBootstrap.initialize();
        placed = StudioPlacedBlocks.export();
    }

    @Test
    public void wallPiecesFaceAwayFromTheirWall() {
        assertEquals("{\"facing\":\"south\"}", side("minecraft:ice_crystal", "north"));
        assertEquals("{\"facing\":\"west\"}", side("minecraft:shelf_mushroom", "east"));
        assertEquals("{\"facing\":\"north\"}", side("minecraft:soul_wall_torch", "south"));
        assertEquals("{\"face\":\"wall\",\"facing\":\"east\"}", side("minecraft:lever", "west"));
        assertEquals("stairs turn their back to the room", "{\"facing\":\"north\"}", side("minecraft:stone_stairs", "north"));
    }

    @Test
    public void vinesClingToEverySideThatCarriesThem() {
        JsonObject vine = groupOf("minecraft:vine");
        assertEquals(true, vine.get("manySided").getAsBoolean());
        assertEquals("{\"east\":\"false\",\"north\":\"true\",\"south\":\"false\",\"up\":\"false\",\"west\":\"false\"}", side("minecraft:vine", "north"));
        assertEquals(true, groupOf("minecraft:glow_lichen").get("manySided").getAsBoolean());
    }

    @Test
    public void blocksThatNeedNoTurningKeepTheirState() {
        assertEquals("{}", side("minecraft:packed_ice", "north"));
        assertEquals("{\"axis\":\"z\"}", side("minecraft:iron_chain", "north"));
        assertEquals("{\"axis\":\"x\"}", side("minecraft:iron_chain", "east"));
    }

    @Test
    public void uprightBlocksHaveNoWallState() {
        for (String block : new String[]{"minecraft:icicle", "minecraft:sulfur_spike", "minecraft:pointed_dripstone", "minecraft:torch", "minecraft:sand"}) {
            assertNull(block, groupOf(block));
        }
    }

    @Test
    public void shapedStacksAndTallPlantsAreNamed() {
        assertEquals("[\"minecraft:icicle\",\"minecraft:pointed_dripstone\",\"minecraft:sulfur_spike\"]", placed.get("spikes").toString());
        assertTrue(placed.getAsJsonArray("doubles").contains(new JsonPrimitive("minecraft:tall_grass")));
        assertFalse(placed.getAsJsonArray("doubles").contains(new JsonPrimitive("minecraft:stone_stairs")));
        assertEquals("minecraft:weeping_vines_plant", placed.getAsJsonObject("stems").get("minecraft:weeping_vines").getAsString());
        assertNull(placed.getAsJsonObject("stems").get("minecraft:cave_vines"));
    }

    @Test
    public void everyBlockStateThatHoldsNoWaterIsNamed() {
        assertAllIn("loose", "minecraft:poppy", "minecraft:water", "minecraft:sand", "minecraft:pink_concrete_powder", "[waterlogged=true]");
        for (Block block : BuiltInRegistries.BLOCK) {
            String id = BuiltInRegistries.BLOCK.getKey(block).toString();
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                String key = BlockStateParser.serialize(state);
                boolean named = named(id) || StudioPlacedBlocks.values(key).stream().anyMatch(StudioPlacedBlocksTest::named);
                assertEquals(key, state.isAir() || CavePolicyChecks.holds(NativeBlockResolver.strictParse(key)), !named);
            }
        }
        assertAllIn("flowing", "minecraft:lava", "minecraft:water", "minecraft:gravel");
        assertNoneIn("flowing", "minecraft:poppy", "minecraft:packed_ice", "minecraft:air");
    }

    private static boolean named(String entry) {
        return placed.getAsJsonArray("loose").contains(new JsonPrimitive(entry));
    }

    @Test
    public void blocksThatReachDownToTheGroundAreSortedByKind() {
        assertAllIn("seatRock", "minecraft:packed_ice", "minecraft:tuff", "minecraft:deepslate_tiles", "minecraft:grass_block");
        assertAllIn("seatTrunks", "minecraft:mushroom_stem", "minecraft:oak_log", "minecraft:crimson_hyphae");
        assertAllIn("seatOthers", "minecraft:red_mushroom_block", "minecraft:glass");
        assertNoneIn("seatOthers", "minecraft:tuff", "minecraft:oak_log", "minecraft:stone_slab", "minecraft:poppy", "minecraft:dirt_path", "minecraft:barrel");
        assertEquals("minecraft:dirt", placed.getAsJsonObject("under").get("minecraft:grass_block").getAsString());
        assertNull(placed.getAsJsonObject("under").get("minecraft:tuff"));
    }

    private static void assertAllIn(String list, String... blocks) {
        for (String block : blocks) {
            assertTrue(list + " has " + block, placed.getAsJsonArray(list).contains(new JsonPrimitive(block)));
        }
    }

    private static void assertNoneIn(String list, String... blocks) {
        for (String block : blocks) {
            assertFalse(list + " lacks " + block, placed.getAsJsonArray(list).contains(new JsonPrimitive(block)));
        }
    }

    private static String side(String block, String side) {
        return groupOf(block).getAsJsonObject("sides").get(side).toString();
    }

    private static JsonObject groupOf(String block) {
        for (JsonElement group : placed.getAsJsonArray("walls")) {
            if (group.getAsJsonObject().getAsJsonArray("blocks").contains(new JsonPrimitive(block))) {
                return group.getAsJsonObject();
            }
        }
        return null;
    }
}
