package art.arcane.iris.world.runtime;

import art.arcane.iris.testsupport.FakeScheduler;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.Test;
import org.mockito.InOrder;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class WorldRuntimeControlServiceTeleportTest {
    @Test
    public void scheduledTeleportKeepsTheRequestedDestination() {
        Player player = mock(Player.class);
        Location destination = new Location(null, 12.5D, 70D, -30.5D);
        Location expected = destination.clone();
        AtomicReference<Location> received = new AtomicReference<>();
        FakeScheduler scheduling = new FakeScheduler().holdTasks();
        CompletableFuture<Boolean> result = WorldRuntimeControlService.scheduleTeleport(scheduling, player, destination,
                null, (target, location) -> {
                    received.set(location);
                    return CompletableFuture.completedFuture(false);
                });
        destination.setX(900D);
        destination.setY(-64D);
        scheduling.runNextQueued();
        assertFalse(result.join());
        assertEquals(expected, received.get());
    }

    @Test
    public void retiredPlayerCompletesTeleportWithoutApplyingGameMode() {
        Player player = mock(Player.class);
        FakeScheduler scheduling = new FakeScheduler().holdTasks();
        CompletableFuture<Boolean> result = WorldRuntimeControlService.scheduleTeleport(scheduling, player,
                new Location(null, 1D, 70D, 2D), GameMode.SPECTATOR,
                (target, location) -> { throw new AssertionError("Retired player was teleported"); });
        scheduling.queued().getFirst().retire();
        assertFalse(result.join());
        verify(player, never()).setGameMode(any());
    }

    @Test
    public void failedModeTeleportRestoresThePreviousGameMode() {
        Player player = mock(Player.class);
        Location destination = mock(Location.class);
        CompletableFuture<Boolean> nativeTeleport = new CompletableFuture<>();
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);

        FakeScheduler scheduling = new FakeScheduler();
        CompletableFuture<Boolean> result = WorldRuntimeControlService.scheduleTeleport(
                scheduling,
                player,
                destination,
                GameMode.SPECTATOR,
                (target, location) -> nativeTeleport);
        nativeTeleport.complete(false);

        assertFalse(result.join());
        InOrder gameModes = inOrder(player);
        gameModes.verify(player).setGameMode(GameMode.SPECTATOR);
        gameModes.verify(player).setGameMode(GameMode.SURVIVAL);
    }

    @Test
    public void exceptionalModeTeleportRestoresThePreviousGameMode() {
        Player player = mock(Player.class);
        Location destination = mock(Location.class);
        CompletableFuture<Boolean> nativeTeleport = new CompletableFuture<>();
        when(player.getGameMode()).thenReturn(GameMode.ADVENTURE);

        FakeScheduler scheduling = new FakeScheduler();
        CompletableFuture<Boolean> result = WorldRuntimeControlService.scheduleTeleport(
                scheduling,
                player,
                destination,
                GameMode.SPECTATOR,
                (target, location) -> nativeTeleport);
        nativeTeleport.completeExceptionally(new IllegalStateException("teleport failed"));

        assertThrows(CompletionException.class, result::join);
        InOrder gameModes = inOrder(player);
        gameModes.verify(player).setGameMode(GameMode.SPECTATOR);
        gameModes.verify(player).setGameMode(GameMode.ADVENTURE);
    }

    @Test
    public void timedOutModeTeleportCancelsNativeWorkAndRestoresThePreviousGameMode() {
        Player player = mock(Player.class);
        Location destination = mock(Location.class);
        CompletableFuture<Boolean> nativeTeleport = new CompletableFuture<>();
        when(player.getGameMode()).thenReturn(GameMode.CREATIVE);

        FakeScheduler scheduling = new FakeScheduler();
        CompletableFuture<Boolean> result = WorldRuntimeControlService.scheduleTeleport(
                scheduling,
                player,
                destination,
                GameMode.SPECTATOR,
                (target, location) -> nativeTeleport);
        assertTrue(result.completeExceptionally(new TimeoutException("timed out")));

        assertThrows(CompletionException.class, result::join);
        assertTrue(nativeTeleport.isCancelled());
        InOrder gameModes = inOrder(player);
        gameModes.verify(player).setGameMode(GameMode.SPECTATOR);
        gameModes.verify(player).setGameMode(GameMode.CREATIVE);
    }

    @Test
    public void teleportNeverTouchesThePlayersViewDistance() {
        Player player = mock(Player.class);
        Location destination = mock(Location.class);
        CompletableFuture<Boolean> nativeTeleport = new CompletableFuture<>();
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);

        FakeScheduler scheduling = new FakeScheduler();
        CompletableFuture<Boolean> result = WorldRuntimeControlService.scheduleTeleport(
                scheduling,
                player,
                destination,
                GameMode.SPECTATOR,
                (target, location) -> nativeTeleport);
        nativeTeleport.complete(true);

        assertTrue(result.join());
        verify(player).setGameMode(GameMode.SPECTATOR);
        verify(player, never()).setViewDistance(anyInt());
        verify(player, never()).getViewDistance();
    }
}
