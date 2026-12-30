package art.arcane.iris.world.entity;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class EntityColorTest {
    @Test
    public void theSurfaceGivesItsDye() {
        assertEquals("red", of("SURFACE", "minecraft:red_carpet", "minecraft:oak_planks"));
        assertEquals("light_blue", of("SURFACE", "minecraft:air", "minecraft:light_blue_wool"));
        assertEquals("the block itself counts before the one below", "white", of("surface", "minecraft:white_carpet", "minecraft:blue_wool"));
        assertNull(of("SURFACE", "minecraft:air", "minecraft:redstone_block"));
    }

    @Test
    public void aNamedDyeCountsAnywhere() {
        assertEquals("light_gray", of("LIGHT_GRAY", "minecraft:red_carpet"));
        assertNull(of("CRIMSON", "minecraft:red_carpet"));
        assertNull(of(null, "minecraft:red_carpet"));
        assertNull(of(" ", "minecraft:red_carpet"));
    }

    private static String of(String setting, String... blocks) {
        return EntityColor.of(setting, List.of(blocks));
    }
}
