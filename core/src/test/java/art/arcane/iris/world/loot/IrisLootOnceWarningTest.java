package art.arcane.iris.world.loot;

import art.arcane.iris.integration.ExternalDataSVC;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.testsupport.CapturedLog;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.ShieldMeta;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;

import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class IrisLootOnceWarningTest {
    private static final String UNKNOWN_MATERIAL = "Unknown Material: ";

    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    private CapturedLog log;
    private ExternalDataSVC external;

    @Before
    public void captureLogAndRegisterEmptyProvider() {
        log = CapturedLog.bind();
        external = mock(ExternalDataSVC.class);
        when(external.getItemStack(any(), any())).thenReturn(Optional.empty());
        IrisServices.register(ExternalDataSVC.class, external);
    }

    @After
    public void release() {
        IrisServices.remove(ExternalDataSVC.class);
        log.close();
    }

    @Test
    public void anUnknownMaterialWarnsOncePerType() {
        IrisLoot loot = lootOf("mymod:ruby");

        resolve(loot, 1);
        resolve(loot, 2);
        resolve(lootOf("mymod:ruby"), 3);

        assertEquals(1, log.warnings(UNKNOWN_MATERIAL).size());
    }

    @Test
    public void aDifferentUnknownMaterialWarnsSeparately() {
        resolve(lootOf("mymod:ruby"), 1);
        resolve(lootOf("mymod:sapphire"), 1);

        assertEquals(2, log.warnings(UNKNOWN_MATERIAL).size());
    }

    @Test
    public void unknownDyeColorsAndItemFlagsWarnOnceWhileItemsAreMade() {
        ItemMeta meta = mock(ItemMeta.class);
        ItemStack item = externalItem(meta);
        IrisLoot loot = lootOf("mymod:ruby");
        loot.setDyeColor("teal");
        loot.setItemFlags(new KList<>("HIDE_NOTHING", "hide_dye"));

        resolve(loot, 1);
        resolve(loot, 2);

        verify(item, times(2)).setItemMeta(meta);
        verify(meta, times(2)).addItemFlags(ItemFlag.HIDE_DYE);
        assertEquals(1, log.warnings("Unknown item flag: HIDE_NOTHING").size());
        assertEquals(1, log.warnings("Unknown dye color: teal").size());
    }

    @Test
    public void dyeColorSetsTheShieldBaseColorAndLeavesOtherItemsAlone() {
        ShieldMeta shield = mock(ShieldMeta.class);
        ItemMeta plain = mock(ItemMeta.class);
        IrisLoot loot = lootOf("mymod:ruby");
        loot.setDyeColor("light_blue");

        ItemStack item = externalItem(shield);
        resolve(loot, 1);
        verify(shield).setBaseColor(DyeColor.LIGHT_BLUE);
        verify(item).setItemMeta(shield);

        item = externalItem(plain);
        resolve(loot, 1);
        verify(item).setItemMeta(plain);

        ShieldMeta undyed = mock(ShieldMeta.class);
        externalItem(undyed);
        resolve(lootOf("mymod:ruby"), 1);
        verify(undyed, never()).setBaseColor(any());
    }

    private ItemStack externalItem(ItemMeta meta) {
        ItemStack item = mock(ItemStack.class);
        Material material = mock(Material.class);
        when(item.getType()).thenReturn(material);
        when(item.getItemMeta()).thenReturn(meta);
        when(external.getItemStack(any(), any())).thenReturn(Optional.of(item));
        return item;
    }

    private static IrisLoot lootOf(String type) {
        IrisLoot loot = new IrisLoot();
        loot.setType(type);
        return loot;
    }

    /**
     * The warning is logged before the AIR fallback is built, and building an ItemStack needs a Bukkit
     * server this test does not have.
     */
    private static void resolve(IrisLoot loot, long seed) {
        try {
            loot.get(false, new RNG(seed));
        } catch (NullPointerException noBukkitServer) {
            // expected: see above
        }
    }
}
