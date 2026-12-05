package art.arcane.iris.generation.runtime;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.junit.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class WorldTeleportWarmupTest {
    @Test
    public void cancelledTeleportUsesNativeAsyncPathWithOriginalCause() {
        World world = mock(World.class);
        Player player = mock(Player.class);
        PlayerTeleportEvent event = mock(PlayerTeleportEvent.class);
        Location destination = new Location(world, 400.5D, 96D, 2.5D, 45F, 10F);
        PlayerTeleportEvent.TeleportCause cause = PlayerTeleportEvent.TeleportCause.COMMAND;
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        AtomicReference<Location> capturedDestination = new AtomicReference<>();

        when(event.getPlayer()).thenReturn(player);
        when(event.getTo()).thenReturn(destination);
        when(event.getCause()).thenReturn(cause);

        new WorldTeleportWarmup((target, to, reason) -> {
            assertSame(player, target);
            assertEquals(cause, reason);
            capturedDestination.set(to);
            return result;
        }).teleportAsync(event);

        verify(event).setCancelled(true);
        assertEquals(destination, capturedDestination.get());
        assertNotSame(destination, capturedDestination.get());
    }

    @Test
    public void missingDestinationLeavesTeleportUntouched() {
        PlayerTeleportEvent event = mock(PlayerTeleportEvent.class);
        when(event.getTo()).thenReturn(null);
        AtomicBoolean teleported = new AtomicBoolean();

        new WorldTeleportWarmup((target, to, reason) -> {
            teleported.set(true);
            return CompletableFuture.completedFuture(true);
        }).teleportAsync(event);

        verify(event, never()).setCancelled(true);
        assertFalse(teleported.get());
    }

    @Test
    public void falseNativeSettlementDoesNotThrowFromCompletion() {
        PlayerTeleportEvent event = commandTeleport();

        new WorldTeleportWarmup((target, to, reason) -> CompletableFuture.completedFuture(false)).teleportAsync(event);

        verify(event).setCancelled(true);
    }

    @Test
    public void missingNativeFutureDoesNotThrowAfterCancellation() {
        PlayerTeleportEvent event = commandTeleport();

        new WorldTeleportWarmup((target, to, reason) -> null).teleportAsync(event);

        verify(event).setCancelled(true);
    }

    private static PlayerTeleportEvent commandTeleport() {
        World world = mock(World.class);
        Player player = mock(Player.class);
        PlayerTeleportEvent event = mock(PlayerTeleportEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(event.getTo()).thenReturn(new Location(world, 0.5D, 80D, 0.5D));
        when(event.getCause()).thenReturn(PlayerTeleportEvent.TeleportCause.COMMAND);
        when(player.getName()).thenReturn("Player");
        return event;
    }
}
