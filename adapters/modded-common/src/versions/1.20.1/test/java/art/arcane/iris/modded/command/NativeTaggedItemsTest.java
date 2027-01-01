package art.arcane.iris.modded.command;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeCommandText;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeItemStack;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeTaggedItems;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import art.arcane.iris.testsupport.Bootstrap;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Items;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class NativeTaggedItemsTest {
    @BeforeClass
    public static void bootstrapRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    public void toolRetainsNameLoreFlagsAndHiddenUnbreakableMarker() {
        NativeItemStack item = NativeTaggedItems.create(new NativeTaggedItems.Options("minecraft:blaze_rod",
                NativeCommandText.literal("Selection"), List.of(NativeCommandText.literal("First corner")),
                "selection_tool", true, true));

        assertSame(Items.BLAZE_ROD, item.stack().getItem());
        assertEquals("Selection", item.stack().getHoverName().getString());
        assertEquals("First corner", net.minecraft.network.chat.Component.Serializer.fromJson(item.stack().getTagElement("display").getList("Lore", 8).getString(0)).getString());
        assertTrue(item.stack().getTag().getBoolean("selection_tool"));
        assertTrue(item.stack().hasFoil());
        assertTrue(item.stack().getTag().getBoolean("Unbreakable"));
        assertEquals(false, (item.stack().getTag().getInt("HideFlags") & 4) == 0);
    }

    @Test
    public void editingSoundKeysResolveToTheOriginalEvents() {
        assertSame(SoundEvents.END_PORTAL_FRAME_FILL, BuiltInRegistries.SOUND_EVENT.get(new ResourceLocation("minecraft:block.end_portal_frame.fill")));
        assertSame(SoundEvents.LODESTONE_COMPASS_LOCK, BuiltInRegistries.SOUND_EVENT.get(new ResourceLocation("minecraft:item.lodestone_compass.lock")));
        assertSame(SoundEvents.AMETHYST_BLOCK_CHIME, BuiltInRegistries.SOUND_EVENT.get(new ResourceLocation("minecraft:block.amethyst_block.chime")));
    }
}
