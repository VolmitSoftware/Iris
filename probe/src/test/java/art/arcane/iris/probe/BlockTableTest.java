package art.arcane.iris.probe;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public final class BlockTableTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void bareBlocksGetTheStateTheGameGivesThem() throws IOException {
        BlockTable blocks = table("""
                {"minecraft:oak_stairs": {"facing": ["north", "south"], "half": ["top", "bottom"], "shape": ["straight", "inner_left"]},
                "minecraft:oak_log": {"axis": ["x", "y", "z"]},
                "minecraft:stone_brick_wall": {"north": ["none", "low", "tall"], "up": ["true", "false"]},
                "minecraft:amethyst_cluster": {"facing": ["north", "up", "down"]},
                "minecraft:ice_crystal": {"facing": ["north", "up", "down"]},
                "minecraft:campfire": {"facing": ["north", "south"], "lit": ["true", "false"]},
                "minecraft:redstone_wall_torch": {"facing": ["north", "south"], "lit": ["true", "false"]},
                "minecraft:furnace": {"facing": ["north", "south"], "lit": ["true", "false"]},
                "minecraft:mushroom_stem": {"down": ["true", "false"], "north": ["true", "false"], "up": ["true", "false"]},
                "minecraft:vine": {"north": ["true", "false"], "up": ["true", "false"]},
                "minecraft:pale_moss_carpet": {"bottom": ["true", "false"], "north": ["none", "low", "tall"]},
                "minecraft:scaffolding": {"bottom": ["true", "false"]},
                "minecraft:hopper": {"facing": ["down", "north", "south"]},
                "minecraft:red_shulker_box": {"facing": ["north", "up", "down"]},
                "minecraft:lever": {"face": ["floor", "wall", "ceiling"], "facing": ["north", "south"]},
                "minecraft:grindstone": {"face": ["floor", "wall", "ceiling"], "facing": ["north", "south"]},
                "minecraft:oak_sign": {"rotation": ["0", "4", "8", "12"]},
                "minecraft:white_banner": {"rotation": ["0", "4", "8", "12"]},
                "minecraft:crafter": {"orientation": ["down_east", "north_up"]},
                "minecraft:oak_shelf": {"side_chain": ["unconnected", "right", "center", "left"]},
                "minecraft:icicle": {"thickness": ["tip_merge", "tip", "base"], "vertical_direction": ["up", "down"]}}""");

        assertEquals(Map.of("facing", "north", "half", "bottom", "shape", "straight"), blocks.defaults("minecraft:oak_stairs"));
        assertEquals(Map.of("axis", "y"), blocks.defaults("minecraft:oak_log"));
        assertEquals(Map.of("north", "none", "up", "true"), blocks.defaults("minecraft:stone_brick_wall"));
        assertEquals(Map.of("facing", "up"), blocks.defaults("minecraft:amethyst_cluster"));
        assertEquals(Map.of("facing", "up"), blocks.defaults("minecraft:ice_crystal"));
        assertEquals(Map.of("facing", "north", "lit", "true"), blocks.defaults("minecraft:campfire"));
        assertEquals(Map.of("facing", "north", "lit", "true"), blocks.defaults("minecraft:redstone_wall_torch"));
        assertEquals(Map.of("facing", "north", "lit", "false"), blocks.defaults("minecraft:furnace"));
        assertEquals(Map.of("down", "true", "north", "true", "up", "true"), blocks.defaults("minecraft:mushroom_stem"));
        assertEquals(Map.of("north", "false", "up", "false"), blocks.defaults("minecraft:vine"));
        assertEquals(Map.of("bottom", "true", "north", "none"), blocks.defaults("minecraft:pale_moss_carpet"));
        assertEquals(Map.of("bottom", "false"), blocks.defaults("minecraft:scaffolding"));
        assertEquals(Map.of("facing", "down"), blocks.defaults("minecraft:hopper"));
        assertEquals(Map.of("facing", "up"), blocks.defaults("minecraft:red_shulker_box"));
        assertEquals(Map.of("face", "wall", "facing", "north"), blocks.defaults("minecraft:lever"));
        assertEquals(Map.of("face", "wall", "facing", "north"), blocks.defaults("minecraft:grindstone"));
        assertEquals(Map.of("rotation", "8"), blocks.defaults("minecraft:oak_sign"));
        assertEquals(Map.of("rotation", "8"), blocks.defaults("minecraft:white_banner"));
        assertEquals(Map.of("orientation", "north_up"), blocks.defaults("minecraft:crafter"));
        assertEquals(Map.of("side_chain", "unconnected"), blocks.defaults("minecraft:oak_shelf"));
        assertEquals(Map.of("thickness", "tip", "vertical_direction", "up"), blocks.defaults("minecraft:icicle"));
    }

    private BlockTable table(String blocks) throws IOException {
        Path registries = folder.newFile("registries.json").toPath();
        Files.writeString(registries, "{\"block\": " + blocks + ", \"occluding_block\": []}");
        return BlockTable.read(registries);
    }
}
