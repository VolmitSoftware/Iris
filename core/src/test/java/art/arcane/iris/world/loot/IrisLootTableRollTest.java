package art.arcane.iris.world.loot;

import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class IrisLootTableRollTest {
    private static final LootMaterializer<String> TYPE_KEYS = new LootMaterializer<>() {
        @Override
        public String materialize(IrisItemRecipe recipe) {
            return recipe.typeKey();
        }

        @Override
        public boolean isEmpty(String item) {
            return item.isEmpty();
        }
    };

    @Test
    public void theSameSeedAndPositionPickTheSameEntries() {
        IrisLootTable table = table(entry("minecraft:diamond"), entry("minecraft:emerald"), entry("minecraft:gold_ingot"));

        KList<String> first = table.roll(42L, InventorySlotType.STORAGE, 3, 64, -7, TYPE_KEYS);

        assertEquals(first, table.roll(42L, InventorySlotType.STORAGE, 3, 64, -7, TYPE_KEYS));
        assertEquals(5, first.size());
    }

    @Test
    public void entriesForAnotherSlotAndEmptyItemsNeverCount() {
        IrisLoot otherSlot = entry("minecraft:diamond").setSlotTypes(InventorySlotType.FUEL);
        IrisLootTable table = table(otherSlot, entry(""));

        assertTrue(table.roll(42L, InventorySlotType.STORAGE, 3, 64, -7, TYPE_KEYS).isEmpty());
    }

    @Test
    public void aTableWithoutTriesRollsNothing() {
        IrisLootTable table = table(entry("minecraft:diamond")).setMaxTries(0);

        assertTrue(table.roll(42L, InventorySlotType.STORAGE, 0, 0, 0, TYPE_KEYS).isEmpty());
    }

    private static IrisLoot entry(String type) {
        return new IrisLoot().setType(type);
    }

    private static IrisLootTable table(IrisLoot... entries) {
        return new IrisLootTable().setName("test").setMinPicked(5).setMaxPicked(5).setMaxTries(64)
                .setLoot(new KList<>(List.of(entries)));
    }
}
