package art.arcane.iris.pack.datapack.export.compile.object;

import art.arcane.iris.pack.datapack.export.VanillaBlockState;
import art.arcane.volmlib.util.nbt.tag.CompoundTag;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class CushionsTest {
    @Test
    public void aCushionLiesOnItsBlockAndAMobStandsAboveIt() {
        assertEquals(0.0625, height("minecraft:cushion", "minecraft:red_carpet"), 0);
        assertEquals(0.5, height("minecraft:cushion", "minecraft:oak_stairs[facing=north,half=bottom,shape=straight]"), 0);
        assertEquals(1, height("minecraft:cushion", "minecraft:oak_stairs[facing=north,half=top,shape=straight]"), 0);
        assertEquals(0.5, height("minecraft:cushion", "minecraft:oak_slab[type=bottom]"), 0);
        assertEquals(1, height("minecraft:cushion", "minecraft:oak_planks"), 0);
        assertEquals(1, height("minecraft:cat", "minecraft:red_carpet"), 0);
    }

    @Test
    public void theDyeIsSavedTheWayTheGameReadsIt() {
        assertEquals("red", dyed("minecraft:cushion", "red").getString("color"));
        assertEquals(14, dyed("minecraft:sheep", "red").getByte("Color"));
        assertEquals(3, dyed("minecraft:cat", "light_blue").getByte("CollarColor"));
        assertFalse(dyed("minecraft:cushion", null).containsKey("color"));
    }

    private static double height(String entity, String block) {
        CompoundTag nbt = new CompoundTag();
        nbt.putString("id", entity);
        return Cushions.height(nbt, VanillaBlockState.parse(block));
    }

    private static CompoundTag dyed(String type, String dye) {
        CompoundTag nbt = new CompoundTag();
        EntityDyes.put(nbt, type, dye);
        return nbt;
    }
}
