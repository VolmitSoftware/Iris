package art.arcane.iris.world.loot;

import art.arcane.iris.integration.ExternalDataSVC;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.generation.EngineBukkitOps;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.testsupport.CapturedLog;
import art.arcane.iris.testsupport.ChestSamples;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.math.RNG;
import com.google.gson.Gson;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

public class LootDrawTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    private final Map<String, ItemStack> items = new HashMap<>();
    private final List<String> drawn = new ArrayList<>();
    private CapturedLog log;

    @Before
    public void sellMockItems() {
        log = CapturedLog.bind();
        ExternalDataSVC external = mock(ExternalDataSVC.class, withSettings().stubOnly());
        when(external.getItemStack(any(), any())).thenAnswer(invocation -> {
            Identifier id = invocation.getArgument(0);
            return id.namespace().equals("chest")
                    ? Optional.of(items.computeIfAbsent(id.key(), this::item)) : Optional.empty();
        });
        IrisServices.register(ExternalDataSVC.class, external);
    }

    @After
    public void release() {
        IrisServices.remove(ExternalDataSVC.class);
        log.close();
    }

    @Test
    public void aChestKeepsItsContent() {
        try (MockedStatic<BukkitPlatform> platform = mockStatic(BukkitPlatform.class, withSettings().stubOnly())) {
            platform.when(() -> BukkitPlatform.applyCustomNbt(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
            Map<String, String> content = new HashMap<>();
            ChestSamples.tables().forEach((name, json) -> {
                IrisLootTable table = table(json);
                content.put(name, ChestSamples.digest((seed, x, y, z) -> bukkit(table, seed, x, y, z)));
            });

            assertEquals(ChestSamples.content(), content);
            assertEquals("4*2/22 4*1/32 4*1/12 4*1/35 4*1/39 4*2/25",
                    bukkit(table(ChestSamples.tables().get("rare")), 417L, 4, 64, -9));
        }
    }

    @Test
    public void aChestKeepsItsSlots() {
        assertEquals("0*1 - - - - - - - - 3*4 1*8 - - - - 0*1 2*1 - 1*3 0*1 - - 1*1 3*1 - 3*59 -", spread(27, 5L, 3, 12, 1, 64));
        assertEquals("- - - 0*1 - - - - - - - - - - - - - - - - - - - - - - -", spread(27, -8L, 1));
        assertEquals("- - - - - - - - - - - - - - - - - - - - - - - - - - -", spread(27, 5L));
        assertEquals("1*2 3*5 0*3 0*3 2*64", spread(5, 91L, 6, 2, 64, 5));
        assertEquals("2*64 1*2 0*6", spread(3, 91L, 6, 2, 64));
        assertEquals("- 12*4 9*1 2*1 3*3 8*1 1*12 10*1 0*6 4*1 - - 0*1 - 3*3 0*56 - - 3*1 2*12 1*1 2*1 7*1 1*50 - 0*1 1*1"
                        + " - - - - 3*9 5*1 2*37 6*1 3*17 - 12*1 5*1 - - 12*2 - 8*1 - 12*2 11*1 2*4 7*1 2*3 6*1 - 2*6 4*1",
                spread(54, 7_777L, 64, 64, 64, 33, 2, 2, 2, 2, 2, 1, 1, 1, 9));
    }

    @Test
    public void inclusiveRollCanReachBothConfiguredBounds() {
        RNG rng = new RNG(417L);
        Set<Integer> results = new HashSet<>();

        for (int i = 0; i < 256; i++) {
            results.add(LootDraw.inclusive(rng, 1, 3));
        }

        assertEquals(Set.of(1, 2, 3), results);
    }

    @Test
    public void inclusiveRollNormalizesReversedBounds() {
        RNG rng = new RNG(912L);

        for (int i = 0; i < 64; i++) {
            int value = LootDraw.inclusive(rng, 7, 3);
            assertTrue(value >= 3 && value <= 7);
        }
    }

    @Test
    public void spatialSeedsIncludeWorldTableAndAbsolutePosition() {
        IrisLootTable first = new IrisLootTable().setName("first");
        IrisLootTable second = new IrisLootTable().setName("second");

        long baseline = LootDraw.tableSeed(41L, first, 0, 64, 0);

        assertEquals(baseline, LootDraw.tableSeed(41L, first, 0, 64, 0));
        assertNotEquals(baseline, LootDraw.tableSeed(42L, first, 0, 64, 0));
        assertNotEquals(baseline, LootDraw.tableSeed(41L, second, 0, 64, 0));
        assertNotEquals(baseline, LootDraw.tableSeed(41L, first, 16, 64, 0));
    }

    @Test
    public void spatialRarityIsStableAndDistributed() {
        IrisLootTable table = new IrisLootTable().setName("distribution");
        int successes = 0;

        for (int x = 0; x < 65_536; x++) {
            if (LootDraw.spatialOneIn(91L, table, 3, x, 40, x * 31, 8L)) {
                successes++;
            }
        }

        assertTrue(successes > 7_600);
        assertTrue(successes < 8_800);
        assertEquals(
                LootDraw.spatialOneIn(91L, table, 3, 112, 40, 992, 8L),
                LootDraw.spatialOneIn(91L, table, 3, 112, 40, 992, 8L)
        );
    }

    private static String spread(int size, long seed, int... amounts) {
        ItemStack[] slots = new ItemStack[size];
        for (int place = 0; place < amounts.length; place++) {
            slots[place] = stack(place, amounts[place]);
        }
        AtomicReference<ItemStack[]> contents = new AtomicReference<>(slots);
        Inventory inventory = mock(Inventory.class, withSettings().stubOnly());
        when(inventory.getSize()).thenReturn(size);
        when(inventory.getContents()).thenReturn(slots);
        doAnswer(invocation -> {
            contents.set(invocation.getArgument(0));
            return null;
        }).when(inventory).setContents(any(ItemStack[].class));

        EngineBukkitOps.scramble(inventory, new RNG(seed));

        List<String> text = new ArrayList<>();
        for (ItemStack stack : contents.get()) {
            text.add(stack == null ? "-" : stack.toString());
        }
        return String.join(" ", text);
    }

    private static ItemStack stack(int place, int amount) {
        ItemStack stack = mock(ItemStack.class, withSettings().stubOnly());
        AtomicReference<Integer> count = new AtomicReference<>(amount);
        when(stack.getAmount()).thenAnswer(invocation -> count.get());
        when(stack.clone()).thenAnswer(invocation -> stack(place, count.get()));
        when(stack.toString()).thenAnswer(invocation -> place + "*" + count.get());
        doAnswer(invocation -> {
            count.set(invocation.getArgument(0));
            return null;
        }).when(stack).setAmount(anyInt());
        return stack;
    }

    private static IrisLootTable table(String json) {
        return new Gson().fromJson(json, IrisLootTable.class);
    }

    private String bukkit(IrisLootTable table, long seed, int x, int y, int z) {
        drawn.clear();
        List<ItemStack> content = table.getLoot(false, seed, InventorySlotType.STORAGE, null, x, y, z);
        assertEquals(content.size(), drawn.size());
        return String.join(" ", drawn);
    }

    private ItemStack item(String place) {
        Material material = mock(Material.class, withSettings().stubOnly());
        when(material.getMaxDurability()).thenReturn((short) ChestSamples.DURABILITY);
        Damageable meta = mock(Damageable.class, withSettings().stubOnly());
        doAnswer(invocation -> {
            drawn.set(drawn.size() - 1, drawn.getLast() + "/" + invocation.getArgument(0));
            return null;
        }).when(meta).setDamage(anyInt());
        ItemStack item = mock(ItemStack.class, withSettings().stubOnly());
        when(item.getType()).thenReturn(material);
        when(item.getItemMeta()).thenReturn(meta);
        doAnswer(invocation -> {
            drawn.add(place + "*" + invocation.getArgument(0));
            return null;
        }).when(item).setAmount(anyInt());
        return item;
    }
}
