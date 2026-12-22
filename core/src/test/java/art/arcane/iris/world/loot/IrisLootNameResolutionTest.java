package art.arcane.iris.world.loot;

import art.arcane.iris.platform.bukkit.BukkitBlockResolution;
import art.arcane.iris.platform.registry.RegistryUtil;
import art.arcane.iris.testsupport.BukkitTestServer;
import art.arcane.iris.testsupport.CapturedLog;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.collection.KList;
import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.mockStatic;

public class IrisLootNameResolutionTest {
    private static final String UNKNOWN_DYE = "Unknown dye color";
    private static final String UNKNOWN_FLAG = "Unknown item flag";

    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    private CapturedLog log;

    @BeforeClass
    public static void loadBlockResolution() {
        BukkitTestServer.install();
        try (MockedStatic<RegistryUtil> registry = mockStatic(RegistryUtil.class)) {
            registry.when(() -> RegistryUtil.find(Material.class, "grass", "short_grass")).thenReturn(Material.SHORT_GRASS);
            BukkitBlockResolution.getAir();
        }
    }

    @Before
    public void captureLog() {
        log = CapturedLog.bind();
    }

    @After
    public void release() {
        log.close();
    }

    @Test
    public void itemKeysAndMaterialNamesResolveAlike() {
        for (String bread : List.of("minecraft:bread", "bread", "BREAD")) {
            IrisLoot loot = new IrisLoot();
            loot.setType(bread);

            assertSame(bread, Material.BREAD, loot.getType());
        }
    }

    @Test
    public void dyeColorsIgnoreCase() {
        assertEquals(DyeColor.LIGHT_BLUE, dyed("LIGHT_BLUE").resolveDyeColor(null));
        assertEquals(DyeColor.LIGHT_BLUE, dyed(" light_blue ").resolveDyeColor(null));
        assertNull(dyed(null).resolveDyeColor(null));
        assertNull(dyed("").resolveDyeColor(null));
        assertEquals(List.of(), log.warnings(UNKNOWN_DYE));
    }

    @Test
    public void anUnknownDyeColorWarnsOnce() {
        assertNull(dyed("teal").resolveDyeColor(null));
        assertNull(dyed("teal").resolveDyeColor(null));
        assertNull(dyed("crimson").resolveDyeColor(null));

        assertEquals(2, log.warnings(UNKNOWN_DYE).size());
    }

    @Test
    public void itemFlagsIgnoreCase() {
        assertEquals(List.of(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_DYE),
                flagged("hide_enchants", null, " HIDE_DYE ").resolveItemFlags(null));
        assertEquals(List.of(), log.warnings(UNKNOWN_FLAG));
    }

    @Test
    public void anUnknownItemFlagIsSkippedAndWarnsOnce() {
        assertEquals(List.of(ItemFlag.HIDE_DYE), flagged("HIDE_NOTHING", "HIDE_DYE").resolveItemFlags(null));
        assertEquals(List.of(), flagged("HIDE_NOTHING").resolveItemFlags(null));

        assertEquals(1, log.warnings(UNKNOWN_FLAG).size());
    }

    private static IrisLoot dyed(String color) {
        IrisLoot loot = new IrisLoot();
        loot.setDyeColor(color);
        return loot;
    }

    private static IrisLoot flagged(String... flags) {
        IrisLoot loot = new IrisLoot();
        loot.setItemFlags(new KList<>(flags));
        return loot;
    }
}
