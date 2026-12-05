package art.arcane.iris.modded;

import art.arcane.iris.spi.LogLevel;
import art.arcane.iris.testsupport.LogCapture;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeProtocolPlayer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeWorldTeleport;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A configured primary Iris world that did not load used to be skipped silently, leaving every player in the
 * overworld generating terrain Iris was configured to replace.
 */
public class ModdedPrimaryWorldRouterTest {
    private static final int TICK_INTERVAL = 20;
    private static final String PRIMARY = "iris:primary";

    private final SaveState save = new SaveState();
    private final ModdedPrimaryWorldRouter router = new ModdedPrimaryWorldRouter(save);

    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    public void aPrimaryWorldThisSaveListsButDidNotRestoreRefusesPlayers() {
        NativeModdedServer server = mock(NativeModdedServer.class);
        NativeProtocolPlayer online = mock(NativeProtocolPlayer.class);
        onlinePlayers(server, online);
        save.config = config(true, PRIMARY);
        save.persisted = persisted();

        try (LogCapture logs = LogCapture.open()) {
            evaluate(server);
            evaluate(server);

            verify(online, times(2)).disconnect(contains(PRIMARY));
            assertEquals(1, logs.messages(LogLevel.ERROR).stream()
                    .filter(line -> line.startsWith("Cause: ") && line.contains(PRIMARY)).count());
            NativeProtocolPlayer joining = mock(NativeProtocolPlayer.class);
            assertTrue(router.refuseIfUnavailable(joining));
            verify(joining).disconnect(contains(PRIMARY));
        }
    }

    /**
     * primaryWorld lives in the instance-wide modded.json, but the dimension it names lives in one save. Another
     * save, a new world or a reset world folder never had it, so nothing failed there and nothing is refused.
     */
    @Test
    public void aPrimaryWorldThisSaveNeverHadLeavesRoutingIdleWithOneWarning() {
        NativeModdedServer server = mock(NativeModdedServer.class);
        NativeProtocolPlayer online = mock(NativeProtocolPlayer.class);
        onlinePlayers(server, online);
        save.config = config(true, PRIMARY);

        try (LogCapture logs = LogCapture.open()) {
            evaluate(server);
            evaluate(server);

            verify(online, never()).disconnect(anyString());
            assertFalse(router.refuseIfUnavailable(mock(NativeProtocolPlayer.class)));
            assertEquals(1, logs.messages(LogLevel.WARN).stream().filter(line -> line.contains(PRIMARY)).count());
            assertTrue(logs.messages(LogLevel.ERROR).isEmpty());
        }
    }

    /**
     * Joins are processed before the first Iris tick restores persistent dimensions, so a primary world that is
     * missing then is still loading, not broken.
     */
    @Test
    public void aPrimaryWorldIsNotJudgedBeforeStartupRestoresDimensions() {
        NativeModdedServer server = mock(NativeModdedServer.class);
        NativeProtocolPlayer online = mock(NativeProtocolPlayer.class);
        onlinePlayers(server, online);
        save.config = config(true, PRIMARY);
        save.dimensionsRestored = false;

        evaluate(server);

        verify(online, never()).disconnect(anyString());
        assertFalse(router.refuseIfUnavailable(mock(NativeProtocolPlayer.class)));
    }

    @Test
    public void refusalLiftsOnceThePrimaryWorldIsLoadedOrUnconfigured() {
        NativeModdedServer server = mock(NativeModdedServer.class);
        NativeWorld overworld = mock(NativeWorld.class);
        when(server.overworld()).thenReturn(overworld);
        onlinePlayers(server, mock(NativeProtocolPlayer.class));
        ModdedModConfig routed = config(true, PRIMARY);
        save.persisted = persisted();

        try (LogCapture ignored = LogCapture.open()) {
            save.config = routed;
            evaluate(server);
            assertTrue(router.refuseIfUnavailable(mock(NativeProtocolPlayer.class)));

            save.config = config(true, "");
            evaluate(server);
            assertFalse(router.refuseIfUnavailable(mock(NativeProtocolPlayer.class)));

            save.config = routed;
            evaluate(server);
            save.level = overworld;
            evaluate(server);
            assertFalse(router.refuseIfUnavailable(mock(NativeProtocolPlayer.class)));
        }
    }

    /**
     * A registry that cannot be read cannot prove the primary world was never here, so it counts as expected.
     */
    @Test
    public void anUnreadableRegistryRefusesPlayersRatherThanGuessing() {
        NativeModdedServer server = mock(NativeModdedServer.class);
        NativeProtocolPlayer online = mock(NativeProtocolPlayer.class);
        onlinePlayers(server, online);
        save.config = config(true, PRIMARY);
        save.registryFailure = new IllegalStateException("registry could not be read");

        try (LogCapture logs = LogCapture.open()) {
            evaluate(server);

            verify(online).disconnect(contains(PRIMARY));
            assertTrue(router.refuseIfUnavailable(mock(NativeProtocolPlayer.class)));
            assertTrue(logs.reported(PRIMARY, save.registryFailure));
        }
    }

    /**
     * A refusal judged for one save is dropped when the server stops, so the next save the same process opens is
     * judged on its own registry.
     */
    @Test
    public void disablingTheRouterDropsTheRefusalOfTheStoppedSave() {
        NativeModdedServer server = mock(NativeModdedServer.class);
        onlinePlayers(server, mock(NativeProtocolPlayer.class));
        save.config = config(true, PRIMARY);
        save.persisted = persisted();

        try (LogCapture ignored = LogCapture.open()) {
            evaluate(server);
            assertTrue(router.refuseIfUnavailable(mock(NativeProtocolPlayer.class)));

            router.onDisable();

            assertFalse(router.refuseIfUnavailable(mock(NativeProtocolPlayer.class)));
        }
    }

    /**
     * Routing waits on the primary world's first chunk, which on a cold world also loads the pack and binds the
     * engine, so it gets the same bounded deadline as /iris tp instead of timing out and retrying every second.
     */
    @Test
    public void routingWaitsForAColdPrimaryWorldWithinTheTeleportDeadline() {
        NativeModdedServer server = mock(NativeModdedServer.class);
        NativeWorld overworld = mock(NativeWorld.class);
        when(overworld.nativeHandle()).thenReturn(new Object());
        NativeWorld primary = mock(NativeWorld.class);
        when(primary.nativeHandle()).thenReturn(new Object());
        when(server.overworld()).thenReturn(overworld);
        NativeProtocolPlayer player = mock(NativeProtocolPlayer.class);
        when(player.id()).thenReturn(UUID.randomUUID());
        when(player.isInWorld(overworld)).thenReturn(true);
        onlinePlayers(server, player);
        save.config = config(true, PRIMARY);
        save.level = primary;
        save.teleports.add(new CompletableFuture<>());

        long before = System.nanoTime();
        evaluate(server);
        long after = System.nanoTime();

        NativeWorldTeleport.Destination requested = save.requested.get(0);
        assertSame(primary, requested.world());
        long deadline = requested.deadlineNanos();
        assertTrue("deadline must outlast a cold first chunk", deadline - before >= TimeUnit.SECONDS.toNanos(60L));
        assertTrue("deadline must be bounded", deadline - after <= TimeUnit.SECONDS.toNanos(120L));
    }

    @Test
    public void disconnectCancelsOldRoutingWithoutAffectingReconnectedPlayer() {
        NativeModdedServer server = mock(NativeModdedServer.class);
        NativeWorld overworld = mock(NativeWorld.class);
        NativeWorld primary = mock(NativeWorld.class);
        when(overworld.nativeHandle()).thenReturn(new Object());
        when(primary.nativeHandle()).thenReturn(new Object());
        when(server.overworld()).thenReturn(overworld);
        NativeProtocolPlayer player = mock(NativeProtocolPlayer.class);
        UUID id = UUID.randomUUID();
        when(player.id()).thenReturn(id);
        when(player.isInWorld(overworld)).thenReturn(true);
        onlinePlayers(server, player);
        CompletableFuture<Boolean> oldRoute = new CompletableFuture<>();
        CompletableFuture<Boolean> newRoute = new CompletableFuture<>();
        save.config = config(true, PRIMARY);
        save.level = primary;
        save.teleports.add(oldRoute);
        save.teleports.add(newRoute);

        evaluate(server);
        router.forget(id);
        assertTrue(oldRoute.isCancelled());
        evaluate(server);
        oldRoute.complete(true);
        evaluate(server);

        assertEquals(2, save.requested.size());
        assertFalse(newRoute.isDone());
        router.clear();
        assertTrue(newRoute.isCancelled());
    }

    private static ModdedDimensionRegistryStore.PersistentDimension persisted() {
        return new ModdedDimensionRegistryStore.PersistentDimension(PRIMARY, "overworld", "overworld", 1337L);
    }

    private void evaluate(NativeModdedServer server) {
        for (int tick = 0; tick < TICK_INTERVAL; tick++) {
            router.onServerTick(server);
        }
    }

    @SuppressWarnings("unchecked")
    private static void onlinePlayers(NativeModdedServer server, NativeProtocolPlayer player) {
        doAnswer(invocation -> {
            invocation.getArgument(0, Consumer.class).accept(player);
            return null;
        }).when(server).forEachPlayer(any());
    }

    private static ModdedModConfig config(boolean route, String primary) {
        ModdedModConfig config = mock(ModdedModConfig.class);
        when(config.routePlayersToPrimaryWorld()).thenReturn(route);
        when(config.primaryWorld()).thenReturn(primary);
        return config;
    }

    private static final class SaveState implements ModdedPrimaryWorldRouter.Sources {
        private ModdedModConfig config;
        private NativeWorld level;
        private boolean dimensionsRestored = true;
        private ModdedDimensionRegistryStore.PersistentDimension persisted;
        private RuntimeException registryFailure;
        private final Deque<CompletableFuture<Boolean>> teleports = new ArrayDeque<>();
        private final List<NativeWorldTeleport.Destination> requested = new ArrayList<>();

        @Override
        public ModdedModConfig config() {
            return config;
        }

        @Override
        public NativeWorld level(NativeModdedServer server, String dimensionId) {
            return level;
        }

        @Override
        public boolean dimensionsRestored() {
            return dimensionsRestored;
        }

        @Override
        public ModdedDimensionRegistryStore.PersistentDimension persisted(NativeModdedServer server, String dimensionId) {
            if (registryFailure != null) {
                throw registryFailure;
            }
            return persisted;
        }

        @Override
        public CompletableFuture<Boolean> teleport(NativeProtocolPlayer player, NativeWorldTeleport.Destination destination) {
            requested.add(destination);
            return teleports.isEmpty() ? new CompletableFuture<>() : teleports.poll();
        }
    }
}
