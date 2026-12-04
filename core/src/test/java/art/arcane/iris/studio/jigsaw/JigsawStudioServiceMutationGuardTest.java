package art.arcane.iris.studio.jigsaw;

import art.arcane.volmlib.util.collection.KMap;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockCookEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.event.block.BrewingStartEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.BrewingStandFuelEvent;
import org.bukkit.event.inventory.FurnaceBurnEvent;
import org.bukkit.event.inventory.FurnaceStartSmeltEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class JigsawStudioServiceMutationGuardTest extends JigsawStudioServiceSupport {
    @Test
    public void recognizesVanillaNamespacedAndWorldEditMutationCommands() {
        assertTrue(JigsawStudioProtection.isMutatingCommand("/fill 0 0 0 1 1 1 stone"));
        assertTrue(JigsawStudioProtection.isMutatingCommand("minecraft:setblock 0 0 0 air"));
        assertTrue(JigsawStudioProtection.isMutatingCommand("//paste -a"));
        assertTrue(JigsawStudioProtection.isMutatingCommand("/execute as @s run setblock 0 0 0 stone"));
        assertTrue(JigsawStudioProtection.isMutatingCommand("/function test:build"));
        assertTrue(JigsawStudioProtection.isMutatingCommand("/data merge block 0 0 0 {}"));
        assertTrue(JigsawStudioProtection.isMutatingCommand("/item replace block 0 0 0 container.0 with stone"));
        assertFalse(JigsawStudioProtection.isMutatingCommand("/iris jigsaw status"));
        assertFalse(JigsawStudioProtection.isMutatingCommand("/tp 0 80 0"));
    }

    @Test
    public void nonOwnerMutatingCommandsAreBlockedAtHighestPriority() throws NoSuchMethodException {
        UUID ownerId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID otherId = UUID.fromString("22222222-2222-2222-2222-222222222222");

        assertTrue(JigsawStudioProtection.ownerMatches(ownerId, ownerId));
        assertTrue(JigsawStudioProtection.ownerMatches(null, otherId));
        assertFalse(JigsawStudioProtection.ownerMatches(ownerId, otherId));
        assertTrue(JigsawStudioProtection.blocksStudioEdit(ownerId, otherId));
        assertFalse(JigsawStudioProtection.blocksStudioEdit(ownerId, ownerId));
        assertFalse(JigsawStudioProtection.blocksStudioEdit(null, otherId));
        assertTrue(JigsawStudioProtection.blocksMutatingCommand(ownerId, otherId, "//paste -a"));
        assertFalse(JigsawStudioProtection.blocksMutatingCommand(ownerId, ownerId, "//paste -a"));
        assertFalse(JigsawStudioProtection.blocksMutatingCommand(null, otherId, "//paste -a"));
        assertFalse(JigsawStudioProtection.blocksMutatingCommand(ownerId, otherId, "/iris jigsaw status"));
        assertFalse(JigsawStudioProtection.blocksMutatingCommand(ownerId, otherId, "/msg owner hello"));
        assertTrue(JigsawStudioProtection.blocksMutatingCommand(ownerId, otherId, "/execute run say bypass"));
        assertTrue(JigsawStudioProtection.blocksMutatingCommand(ownerId, otherId, "/setblock 0 0 0 stone"));
        assertFalse(JigsawStudioProtection.blocksMutatingCommand(ownerId, otherId, "/unknownplugin status"));
        assertFalse(JigsawStudioProtection.blocksMutatingCommand(ownerId, otherId, "/spawn"));
        assertTrue(JigsawStudioProtection.blocksNonEditableWorkcellMutation(
                true, "/fill 0 0 0 1 1 1 stone"));
        assertTrue(JigsawStudioProtection.blocksNonEditableWorkcellMutation(true, "//paste -a"));
        assertFalse(JigsawStudioProtection.blocksNonEditableWorkcellMutation(
                true, "/iris jigsaw variant load test/end"));
        assertFalse(JigsawStudioProtection.blocksNonEditableWorkcellMutation(
                false, "/fill 0 0 0 1 1 1 stone"));

        Method method = JigsawStudioProtectionListener.class.getMethod(
                "onUnauthorizedPlayerCommand",
                PlayerCommandPreprocessEvent.class);
        EventHandler handler = method.getAnnotation(EventHandler.class);
        assertNotNull(handler);
        assertEquals(EventPriority.HIGHEST, handler.priority());
        assertTrue(handler.ignoreCancelled());
    }

    @Test
    public void indirectMutationEventsRemainMonitorListeners() throws NoSuchMethodException {
        assertMutationHandler("onPlayerInteract", PlayerInteractEvent.class);
        assertMutationHandler("onBlockRedstone", BlockRedstoneEvent.class);
        assertMutationHandler("onPistonExtend", BlockPistonExtendEvent.class);
        assertMutationHandler("onPistonRetract", BlockPistonRetractEvent.class);
    }

    @Test
    public void studioContainerMutationPolicyProtectsOperationsOwnersAndAutomation() {
        UUID ownerId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID otherId = UUID.fromString("22222222-2222-2222-2222-222222222222");

        assertFalse(JigsawStudioProtection.blocksStudioInventoryMutation(
                false, false, true, true, ownerId, otherId));
        assertFalse(JigsawStudioProtection.blocksStudioInventoryMutation(
                true, false, false, false, ownerId, ownerId));
        assertTrue(JigsawStudioProtection.blocksStudioInventoryMutation(
                true, false, true, false, ownerId, ownerId));
        assertTrue(JigsawStudioProtection.blocksStudioInventoryMutation(
                true, false, false, true, ownerId, ownerId));
        assertTrue(JigsawStudioProtection.blocksStudioInventoryMutation(
                true, false, false, false, ownerId, otherId));
        assertFalse(JigsawStudioProtection.blocksStudioInventoryMutation(
                true, false, false, false, ownerId, null));
        assertTrue(JigsawStudioProtection.blocksStudioInventoryMutation(
                true, true, false, false, ownerId, null));
        assertTrue(JigsawStudioProtection.blocksStudioInventoryMutation(
                true, true, false, false, ownerId, ownerId));
    }

    @Test
    public void containerAndMachineMutationEventsHaveProtectionAndAutosaveContracts()
            throws NoSuchMethodException {
        assertHandler("onProtectedInventoryClick", InventoryClickEvent.class, EventPriority.HIGHEST, true);
        assertHandler("onProtectedInventoryDrag", InventoryDragEvent.class, EventPriority.HIGHEST, true);
        assertHandler("onProtectedInventoryMove", InventoryMoveItemEvent.class, EventPriority.HIGHEST, true);
        assertHandler("onProtectedInventoryPickup", InventoryPickupItemEvent.class, EventPriority.HIGHEST, true);
        assertHandler("onProtectedBlockCook", BlockCookEvent.class, EventPriority.HIGHEST, true);
        assertHandler("onProtectedFurnaceBurn", FurnaceBurnEvent.class, EventPriority.HIGHEST, true);
        assertHandler("onProtectedBrew", BrewEvent.class, EventPriority.HIGHEST, true);
        assertHandler("onProtectedBrewingStandFuel", BrewingStandFuelEvent.class, EventPriority.HIGHEST, true);
        assertHandler("onProtectedBlockDispense", BlockDispenseEvent.class, EventPriority.HIGHEST, true);
        assertHandler("onProtectedCrafterCraft", CrafterCraftEvent.class, EventPriority.HIGHEST, true);

        assertMutationHandler("onBlockCook", BlockCookEvent.class);
        assertMutationHandler("onFurnaceBurn", FurnaceBurnEvent.class);
        assertHandler("onFurnaceStartSmelt", FurnaceStartSmeltEvent.class, EventPriority.MONITOR, false);
        assertMutationHandler("onBrew", BrewEvent.class);
        assertHandler("onBrewingStart", BrewingStartEvent.class, EventPriority.MONITOR, false);
        assertMutationHandler("onBrewingStandFuel", BrewingStandFuelEvent.class);
        assertMutationHandler("onBlockDispense", BlockDispenseEvent.class);
        assertMutationHandler("onCrafterCraft", CrafterCraftEvent.class);
        assertHandler("onWorldUnload", WorldUnloadEvent.class, EventPriority.HIGHEST, true);
    }

    @Test
    public void jigsawTileSnapshotDetectsLateVanillaGuiMutation() {
        KMap<String, Object> baseline = new KMap<>();
        baseline.put("name", "iris:start");
        KMap<String, Object> unchanged = new KMap<>();
        unchanged.put("name", "iris:start");
        KMap<String, Object> changed = new KMap<>();
        changed.put("name", "iris:hall");
        KMap<String, Object> changedAgain = new KMap<>();
        changedAgain.put("name", "iris:cap");

        assertFalse(JigsawStudioTileWatcher.tileSnapshotChanged(baseline, unchanged));
        assertTrue(JigsawStudioTileWatcher.tileSnapshotChanged(baseline, changed));
        assertEquals(
                new JigsawStudioTileWatcher.JigsawTilePollDecision(true, true),
                JigsawStudioTileWatcher.jigsawTilePollDecision(baseline, changed, false));
        assertEquals(
                new JigsawStudioTileWatcher.JigsawTilePollDecision(true, true),
                JigsawStudioTileWatcher.jigsawTilePollDecision(changed, changedAgain, false));
        assertEquals(
                new JigsawStudioTileWatcher.JigsawTilePollDecision(false, false),
                JigsawStudioTileWatcher.jigsawTilePollDecision(changedAgain, changedAgain, true));
    }

    private static void assertMutationHandler(String methodName, Class<?> eventType) throws NoSuchMethodException {
        assertHandler(methodName, eventType, EventPriority.MONITOR, true);
    }

    private static void assertHandler(
            String methodName,
            Class<?> eventType,
            EventPriority priority,
            boolean ignoreCancelled
    ) throws NoSuchMethodException {
        Method method = JigsawStudioProtectionListener.class.getMethod(methodName, eventType);
        EventHandler annotation = method.getAnnotation(EventHandler.class);
        assertNotNull(annotation);
        assertEquals(priority, annotation.priority());
        assertEquals(ignoreCancelled, annotation.ignoreCancelled());
    }
}
