package art.arcane.iris.generation.runtime;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.platform.bukkit.BukkitBlockResolution;
import art.arcane.iris.testsupport.BukkitTestServer;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.iris.world.task.J;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Barrel;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Chest;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.invocation.InvocationOnMock;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class UnfilledContainersTest {
    @ClassRule
    public static final PlatformBinding PLATFORM = PlatformBinding.mockPlatform();

    @BeforeClass
    public static void installServer() {
        BukkitTestServer.initializeRegistries();
    }

    private final IrisWorldManager manager = mock(IrisWorldManager.class);
    private final WorldChunkMaintenance maintenance = mock(WorldChunkMaintenance.class);
    private final World world = mock(World.class);
    private final Player player = mock(Player.class);
    private final PlayerInventory hands = mock(PlayerInventory.class);
    private final Inventory contents = mock(Inventory.class);
    private final Queue<Runnable> nextTick = new ArrayDeque<>();
    private final Set<Integer> updatedChunks = new HashSet<>();
    private MockedStatic<J> scheduling;
    private MockedStatic<IrisSettings> configured;
    private MockedStatic<BukkitBlockResolution> blocks;
    private UnfilledContainers containers;

    @Before
    public void aPlayerInFrontOfABarrel() throws Exception {
        Field field = IrisWorldManager.class.getDeclaredField("chunkMaintenance");
        field.setAccessible(true);
        field.set(manager, maintenance);
        when(manager.managedTask(anyString(), any(Runnable.class), any(Runnable.class)))
                .thenAnswer((InvocationOnMock invocation) -> invocation.getArgument(1));
        when(maintenance.isUpdated(anyInt(), anyInt()))
                .thenAnswer((InvocationOnMock invocation) -> updatedChunks.contains((Integer) invocation.getArgument(0)));
        when(player.getUniqueId()).thenReturn(new UUID(1L, 2L));
        when(player.isOnline()).thenReturn(true);
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenReturn(new Location(world, 15D, 64D, 2D));
        when(player.getInventory()).thenReturn(hands);
        ItemStack nothing = item(Material.AIR);
        when(hands.getItemInMainHand()).thenReturn(nothing);
        when(hands.getItemInOffHand()).thenReturn(nothing);
        scheduling = mockStatic(J.class);
        scheduling.when(() -> J.runEntity(any(Entity.class), any(Runnable.class), anyInt(), any(Runnable.class)))
                .thenAnswer((InvocationOnMock invocation) -> nextTick.add(invocation.getArgument(1)));
        IrisSettings settings = new IrisSettings();
        settings.getWorld().setPostLoadBlockUpdates(true);
        configured = mockStatic(IrisSettings.class);
        configured.when(IrisSettings::get).thenReturn(settings);
        blocks = mockStatic(BukkitBlockResolution.class);
        blocks.when(() -> BukkitBlockResolution.isStorageChest(any(BlockData.class))).thenReturn(true);
        containers = new UnfilledContainers(manager);
    }

    @After
    public void closeMocks() {
        blocks.close();
        configured.close();
        scheduling.close();
    }

    @Test
    public void aContainerOpensOnceItsChunkHasItsLoot() {
        PlayerInteractEvent click = click(container(15, mock(BlockData.class)), Action.RIGHT_CLICK_BLOCK);

        containers.onInteract(click);

        assertEquals(Event.Result.DENY, click.useInteractedBlock());
        verify(maintenance).scheduleChunkUpdate(world, 0, 0);
        nextTick.remove().run();
        verify(player, never()).openInventory(contents);

        updatedChunks.add(0);
        nextTick.remove().run();
        verify(player).openInventory(contents);
        assertTrue(nextTick.isEmpty());
    }

    @Test
    public void aSecondClickWhileWaitingOpensTheContainerOnlyOnce() {
        Block barrel = container(15, mock(BlockData.class));
        containers.onInteract(click(barrel, Action.RIGHT_CLICK_BLOCK));
        containers.onInteract(click(barrel, Action.RIGHT_CLICK_BLOCK));

        updatedChunks.add(0);
        nextTick.remove().run();

        assertTrue(nextTick.isEmpty());
        verify(player).openInventory(contents);
    }

    @Test
    public void aContainerInAnUpdatedChunkOpensOnItsOwn() {
        updatedChunks.add(0);
        PlayerInteractEvent click = click(container(15, mock(BlockData.class)), Action.RIGHT_CLICK_BLOCK);

        containers.onInteract(click);

        assertEquals(Event.Result.ALLOW, click.useInteractedBlock());
        assertTrue(nextTick.isEmpty());
        verify(maintenance, never()).scheduleChunkUpdate(any(), anyInt(), anyInt());
    }

    @Test
    public void aDoubleChestWaitsForTheChunkOfItsOtherHalf() {
        updatedChunks.add(0);
        Chest half = mock(Chest.class);
        when(half.getType()).thenReturn(Chest.Type.LEFT);
        when(half.getFacing()).thenReturn(BlockFace.NORTH);
        Block chest = container(15, half);
        Block otherHalf = container(16, half);
        Block above = mock(Block.class);
        when(above.getBlockData()).thenReturn(mock(BlockData.class));
        when(chest.getRelative(BlockFace.EAST)).thenReturn(otherHalf);
        when(chest.getRelative(BlockFace.UP)).thenReturn(above);
        PlayerInteractEvent click = click(chest, Action.RIGHT_CLICK_BLOCK);

        containers.onInteract(click);

        assertEquals(Event.Result.DENY, click.useInteractedBlock());
        verify(maintenance).scheduleChunkUpdate(world, 1, 0);
    }

    @Test
    public void startingToBreakAContainerAsksForItsLootWithoutHoldingThePlayer() {
        PlayerInteractEvent click = click(container(15, mock(BlockData.class)), Action.LEFT_CLICK_BLOCK);

        containers.onInteract(click);

        assertEquals(Event.Result.ALLOW, click.useInteractedBlock());
        verify(maintenance).scheduleChunkUpdate(world, 0, 0);
        assertTrue(nextTick.isEmpty());
    }

    @Test
    public void placingABlockAgainstAContainerIsNotHeld() {
        ItemStack torch = item(Material.TORCH);
        when(player.isSneaking()).thenReturn(true);
        when(hands.getItemInMainHand()).thenReturn(torch);
        PlayerInteractEvent click = click(container(15, mock(BlockData.class)), Action.RIGHT_CLICK_BLOCK);

        containers.onInteract(click);

        assertEquals(Event.Result.ALLOW, click.useInteractedBlock());
        assertTrue(nextTick.isEmpty());
    }

    @Test
    public void aContainerStaysClosedForAsLongAsItsLootIsOnItsWay() {
        containers.onInteract(click(container(15, mock(BlockData.class)), Action.RIGHT_CLICK_BLOCK));

        for (int tick = 0; tick < 1000; tick++) {
            nextTick.remove().run();
        }
        verify(player, never()).openInventory(contents);

        updatedChunks.add(0);
        nextTick.remove().run();
        verify(player).openInventory(contents);
    }

    @Test
    public void aContainerWhoseChunkCannotBeUpdatedOpensAsItIs() {
        when(maintenance.hasFailed(0, 0)).thenReturn(true);
        PlayerInteractEvent click = click(container(15, mock(BlockData.class)), Action.RIGHT_CLICK_BLOCK);

        containers.onInteract(click);

        assertEquals(Event.Result.ALLOW, click.useInteractedBlock());
        verify(maintenance).scheduleChunkUpdate(world, 0, 0);
        assertTrue(nextTick.isEmpty());
    }

    @Test
    public void walkingAwayEndsTheWait() {
        containers.onInteract(click(container(15, mock(BlockData.class)), Action.RIGHT_CLICK_BLOCK));
        when(player.getLocation()).thenReturn(new Location(world, 40D, 64D, 2D));

        nextTick.remove().run();

        assertTrue(nextTick.isEmpty());
        verify(player, never()).openInventory(contents);
    }

    @Test
    public void theContainerClickedLastIsTheOneThatOpens() {
        Inventory others = mock(Inventory.class);
        Block other = container(17, mock(BlockData.class));
        Barrel state = mock(Barrel.class);
        when(state.getInventory()).thenReturn(others);
        when(other.getState()).thenReturn(state);
        containers.onInteract(click(container(15, mock(BlockData.class)), Action.RIGHT_CLICK_BLOCK));
        containers.onInteract(click(other, Action.RIGHT_CLICK_BLOCK));

        updatedChunks.add(0);
        updatedChunks.add(1);
        nextTick.remove().run();

        assertTrue(nextTick.isEmpty());
        verify(player).openInventory(others);
        verify(player, never()).openInventory(contents);
    }

    @Test
    public void aContainerCannotBeBrokenBeforeItHasItsLoot() {
        BlockBreakEvent early = new BlockBreakEvent(container(15, mock(BlockData.class)), player);
        containers.onBreak(early);
        assertTrue(early.isCancelled());

        updatedChunks.add(0);
        BlockBreakEvent late = new BlockBreakEvent(container(15, mock(BlockData.class)), player);
        containers.onBreak(late);
        assertFalse(late.isCancelled());
    }

    private PlayerInteractEvent click(Block block, Action action) {
        return new PlayerInteractEvent(player, action, null, block, BlockFace.NORTH);
    }

    private Block container(int x, BlockData data) {
        Barrel state = mock(Barrel.class);
        when(state.getInventory()).thenReturn(contents);
        Block block = mock(Block.class);
        when(block.getWorld()).thenReturn(world);
        when(block.getX()).thenReturn(x);
        when(block.getY()).thenReturn(64);
        when(block.getZ()).thenReturn(1);
        when(block.getLocation()).thenReturn(new Location(world, x, 64D, 1D));
        when(block.getBlockData()).thenReturn(data);
        when(block.getState()).thenReturn(state);
        return block;
    }

    private static ItemStack item(Material type) {
        ItemStack item = mock(ItemStack.class);
        when(item.getType()).thenReturn(type);
        return item;
    }
}
