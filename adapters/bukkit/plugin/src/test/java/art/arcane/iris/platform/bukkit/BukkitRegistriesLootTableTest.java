package art.arcane.iris.platform.bukkit;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.loot.LootTable;
import org.bukkit.loot.LootTables;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

public class BukkitRegistriesLootTableTest {
    @Test
    public void lootTableKeysDoNotRequireLiveServerRegistryAccess() {
        List<String> expected = new ArrayList<>();
        for (LootTables table : LootTables.values()) {
            expected.add(table.getKey().toString());
        }

        assertEquals(expected, new BukkitRegistries(() -> null).lootTableKeys());
    }

    @Test
    public void lootTableKeyIsTheKeyOfTheTableTheServerFinds() {
        NamespacedKey key = new NamespacedKey("datapack", "chests/vault");
        LootTable table = mock(LootTable.class);
        when(table.getKey()).thenReturn(key);
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getLootTable(key)).thenReturn(table);

            assertEquals("datapack:chests/vault", new BukkitRegistries(() -> null).lootTableKeyOrNull("datapack:chests/vault"));
        }
    }

    @Test
    public void lootTableTheServerCannotFindHasNoKey() {
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getLootTable(any())).thenReturn(null);

            assertNull(new BukkitRegistries(() -> null).lootTableKeyOrNull("minecraft:chests/missing"));
        }
    }

    @Test
    public void unparseableLootTableKeyIsNotLookedUp() {
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            assertNull(new BukkitRegistries(() -> null).lootTableKeyOrNull("Not A Key"));

            bukkit.verify(() -> Bukkit.getLootTable(any()), never());
        }
    }
}
