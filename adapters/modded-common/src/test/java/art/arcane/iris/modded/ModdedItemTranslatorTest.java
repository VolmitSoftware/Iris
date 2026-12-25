package art.arcane.iris.modded;

import art.arcane.iris.testsupport.ChestSamples;
import art.arcane.iris.world.loot.InventorySlotType;
import art.arcane.iris.world.loot.IrisLoot;
import art.arcane.iris.world.loot.IrisLootTable;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeItemContext;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeItemStack;
import com.google.gson.Gson;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

import static org.junit.Assert.assertEquals;

public class ModdedItemTranslatorTest {
    private static final List<String> KEYS = List.of("leather_helmet", "leather_chestplate", "leather_leggings",
            "leather_boots", "iron_helmet");
    private static List<Item> sold;

    @BeforeClass
    public static void bootstrapMinecraftRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        sold = List.of(Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS,
                Items.IRON_HELMET);
        for (Item item : sold) {
            item.builtInRegistryHolder().bindComponents(DataComponentMap.builder()
                    .set(DataComponents.MAX_STACK_SIZE, 64)
                    .set(DataComponents.MAX_DAMAGE, ChestSamples.DURABILITY)
                    .set(DataComponents.DAMAGE, 0)
                    .build());
        }
    }

    @Test
    public void aChestKeepsItsContentAndMatchesBukkit() {
        Map<String, String> content = new HashMap<>();
        ChestSamples.tables().forEach((name, json) -> {
            IrisLootTable table = new Gson().fromJson(json, IrisLootTable.class);
            for (IrisLoot entry : table.getLoot()) {
                if (entry != null && entry.getTypeKey().startsWith("chest:")) {
                    entry.setType(KEYS.get(Integer.parseInt(entry.getTypeKey().substring(6))));
                }
            }
            content.put(name, ChestSamples.digest((seed, x, y, z) -> chest(table, seed, x, y, z)));
        });

        assertEquals(ChestSamples.content(), content);
    }

    private static String chest(IrisLootTable table, long seed, int x, int y, int z) {
        StringJoiner text = new StringJoiner(" ");
        NativeItemContext context = new NativeItemContext(null, new NativeItemContext.Options("example", (key, message) -> { }));
        for (NativeItemStack item : ModdedItemTranslator.loot(table, seed, InventorySlotType.STORAGE, context, x, y, z)) {
            ItemStack stack = item.stack();
            text.add(sold.indexOf(stack.getItem()) + "*" + stack.getCount() + "/" + stack.getDamageValue());
        }
        return text.toString();
    }
}
