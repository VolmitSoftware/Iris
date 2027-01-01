package art.arcane.iris.modded;

import art.arcane.iris.world.loot.IrisLoot;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeItemContext;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeItemStack;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeItemTranslator;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.math.RNG;
import net.minecraft.SharedConstants;
import art.arcane.iris.testsupport.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class NativeItemTranslatorTest {
    @BeforeClass
    public static void bootstrapMinecraftRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    public void componentsPreserveAuthoredValuesAndDurability() {
        IrisLoot loot = new IrisLoot().setType("leather_helmet").setMinAmount(2).setMaxAmount(2)
                .setMinDurability(0.5).setMaxDurability(0.5).setUnbreakable(true)
                .setCustomModel(73).setLeatherColor("0x12ab34").setDisplayName("&aExplorer")
                .setLore(new KList<>("&bFirst line", "Second line"))
                .setCustomNbt(new KMap<String, Object>().qput("marker", "terrain"));
        List<String> warnings = new ArrayList<>();
        NativeItemContext context = new NativeItemContext(null,
                new NativeItemContext.Options("example", (key, message) -> warnings.add(message)));

        NativeItemStack result = NativeItemTranslator.stack(new IrisItemRecipe(loot, new RNG(41)), context);

        assertNotNull(result);
        ItemStack stack = result.stack();
        assertTrue(stack.is(Items.LEATHER_HELMET));
        assertEquals(2, stack.getCount());
        assertEquals((int) Math.round(stack.getMaxDamage() * 0.5), stack.getDamageValue());
        assertEquals(true, stack.getTag().getBoolean("Unbreakable"));
        assertEquals(73, stack.getTag().getInt("CustomModelData"));
        assertEquals(0x12ab34, stack.getTagElement("display").getInt("color"));
        assertEquals("§aExplorer", stack.getHoverName().getString());
        assertEquals("§bFirst line", net.minecraft.network.chat.Component.Serializer.fromJson(stack.getTagElement("display").getList("Lore", 8).getString(0)).getString());
        assertEquals("terrain", stack.getTag().getString("marker"));
        assertTrue(warnings.isEmpty());
    }

    @Test
    public void unknownItemDoesNotConsumeLootRandomness() {
        RNG random = new RNG(83);
        RNG expected = new RNG(83);
        List<String> warnings = new ArrayList<>();
        NativeItemContext context = new NativeItemContext(null,
                new NativeItemContext.Options("example", (key, message) -> warnings.add(key)));

        NativeItemStack result = NativeItemTranslator.stack(new IrisItemRecipe(
                new IrisLoot().setType("example:unknown_item").setMinAmount(1).setMaxAmount(64), random), context);

        assertNull(result);
        assertEquals(expected.nextLong(), random.nextLong());
        assertEquals(List.of("item:example:unknown_item"), warnings);
    }
}
