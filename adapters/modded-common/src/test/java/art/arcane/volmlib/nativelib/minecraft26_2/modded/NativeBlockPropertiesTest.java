package art.arcane.volmlib.nativelib.minecraft26_2.modded;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/** Packs are validated while the game starts, before a server has loaded any tags. */
public class NativeBlockPropertiesTest {
    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        // Forge works these out only when it closes its registries.
        for (Block block : BuiltInRegistries.BLOCK) {
            block.getStateDefinition().getPossibleStates().forEach(BlockState::initCache);
        }
    }

    @Test
    public void solidBlocksAreKnownBeforeTagsAreLoaded() {
        for (Block block : new Block[]{Blocks.STONE, Blocks.CLAY, Blocks.MOSS_BLOCK, Blocks.MUD, Blocks.SMOOTH_BASALT, Blocks.OAK_LEAVES, Blocks.OAK_FENCE}) {
            assertTrue(block.toString(), NativeBlockProperties.isSolid(block.defaultBlockState()));
        }
        for (Block block : new Block[]{Blocks.AIR, Blocks.WATER, Blocks.SHORT_GRASS, Blocks.COBWEB, Blocks.BAMBOO_SAPLING}) {
            assertFalse(block.toString(), NativeBlockProperties.isSolid(block.defaultBlockState()));
        }
    }

    @Test
    public void solidBlocksAreTheOnesTheGameTags() throws IOException {
        assumeTrue("the tag came with 26.3", resource("blocks_motion") != null);
        Set<String> tagged = new TreeSet<>();
        collect("blocks_motion", tagged);
        Set<String> solid = new TreeSet<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            if (NativeBlockProperties.isSolid(block.defaultBlockState())) {
                solid.add(BuiltInRegistries.BLOCK.getKey(block).toString());
            }
        }
        assertEquals(tagged, solid);
    }

    private static void collect(String tag, Set<String> blocks) throws IOException {
        try (InputStream input = resource(tag)) {
            JsonObject definition = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
            for (JsonElement value : definition.getAsJsonArray("values")) {
                String name = value.getAsString();
                if (name.startsWith("#minecraft:")) {
                    collect(name.substring("#minecraft:".length()), blocks);
                } else {
                    blocks.add(name);
                }
            }
        }
    }

    private static InputStream resource(String tag) {
        return Block.class.getResourceAsStream("/data/minecraft/tags/block/" + tag + ".json");
    }
}
