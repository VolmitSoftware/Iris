package art.arcane.iris.world.loot;

import org.bukkit.Location;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

public class BukkitLootTest {
    @Test
    public void emptyLootTableReturnsNoItems() {
        IrisLootTable table = new IrisLootTable().setName("empty");

        assertTrue(BukkitLoot.roll(table, false, 7L, InventorySlotType.STORAGE, new Location(null, 0, 64, 0)).isEmpty());
    }
}
