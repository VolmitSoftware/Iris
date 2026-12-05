package art.arcane.iris.platform.generation;

import art.arcane.iris.generation.runtime.IrisWorld;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.iris.world.runtime.WorldRuntimeControlService;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import art.arcane.iris.testsupport.FakeScheduler;
import art.arcane.iris.world.task.RegionScheduler;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class BukkitChunkGeneratorInitialSpawnTest {
    private final FakeScheduler scheduler = new FakeScheduler().holdTasks();
    private WorldRuntimeControlService runtimeControl;

    @Test
    public void spawnReadinessWaitsForChunkAndRegionPlacement() throws Exception {
        CompletableFuture<Void> readiness = new CompletableFuture<>();
        BukkitChunkGenerator generator = generatorWithReadiness(readiness);
        World world = world("spawn-success");
        Chunk chunk = chunk(world);
        CompletableFuture<Chunk> chunkFuture = new CompletableFuture<>();
        when(world.getChunkAtAsync(0, 0, true)).thenReturn(chunkFuture);
        when(world.getSpawnLocation()).thenReturn(new Location(world, 0.5D, 64D, 0.5D));
        when(world.getHighestBlockYAt(any(Location.class))).thenReturn(70);


        invokeUpdateSpawnLocation(generator, world);
        assertFalse(readiness.isDone());

        chunkFuture.complete(chunk);
        assertEquals(1, scheduler.queued().size());
        assertFalse(readiness.isDone());
        scheduler.runNextQueued();
        readiness.get(5L, TimeUnit.SECONDS);
        verify(world).getChunkAtAsync(0, 0, true);
        verify(world, never()).getChunkAtAsync(0, 0, true, true);
    }

    @Test
    public void freshConsoleWorldRequestsOnlyCanonicalChunkAndWaitsForRegionPlacement() throws Exception {
        CompletableFuture<Void> readiness = new CompletableFuture<>();
        BukkitChunkGenerator generator = generatorWithReadiness(readiness);
        generator.beginInitialEntry(false);
        World world = world("fresh-spawn-success");
        Chunk chunk = chunk(world);
        CompletableFuture<Chunk> chunkFuture = new CompletableFuture<>();
        WorldRuntimeControlService runtime = mock(WorldRuntimeControlService.class);
        when(runtime.requestChunkAsync(world, 0, 0, true, true)).thenReturn(chunkFuture);
        when(world.getSpawnLocation()).thenReturn(new Location(world, 0.5D, 64D, 0.5D));
        when(world.getHighestBlockYAt(any(Location.class))).thenReturn(70);

        runtimeControl = runtime;

        invokeUpdateSpawnLocation(generator, world);
        verify(runtime).requestChunkAsync(world, 0, 0, true, true);
        verify(runtime, times(1)).requestChunkAsync(eq(world), anyInt(), anyInt(), eq(true), eq(true));
        verify(world, never()).getChunkAtAsync(0, 0, true);
        assertFalse(readiness.isDone());

        chunkFuture.complete(chunk);
        assertEquals(1, scheduler.queued().size());
        assertFalse(readiness.isDone());
        scheduler.runNextQueued();
        readiness.get(5L, TimeUnit.SECONDS);
    }

    @Test
    public void playerEntryRequestsNativeFootprintBeforeCanonicalChunkCompletes() throws Exception {
        CompletableFuture<Void> readiness = new CompletableFuture<>();
        BukkitChunkGenerator generator = generatorWithReadiness(readiness);
        generator.beginInitialEntry(true);
        World world = world("player-entry-footprint");
        Chunk chunk = chunk(world);
        CompletableFuture<Chunk> canonical = new CompletableFuture<>();
        CompletableFuture<Chunk> neighbours = new CompletableFuture<>();
        WorldRuntimeControlService runtime = mock(WorldRuntimeControlService.class);
        when(runtime.requestChunkAsync(eq(world), anyInt(), anyInt(), eq(true), eq(true))).thenReturn(neighbours);
        when(runtime.requestChunkAsync(world, 0, 0, true, true)).thenReturn(canonical);
        when(world.getSpawnLocation()).thenReturn(new Location(world, 0.5D, 64D, 0.5D));
        when(world.getHighestBlockYAt(any(Location.class))).thenReturn(52);

        runtimeControl = runtime;

        invokeUpdateSpawnLocation(generator, world);
        verify(runtime).requestChunkAsync(world, 0, 0, true, true);
        verify(runtime).requestChunkAsync(world, -1, -1, true, true);
        verify(runtime).requestChunkAsync(world, -1, 0, true, true);
        verify(runtime).requestChunkAsync(world, 0, -1, true, true);
        verify(runtime, times(4)).requestChunkAsync(eq(world), anyInt(), anyInt(), eq(true), eq(true));
        assertFalse(canonical.isDone());
        neighbours.complete(chunk);
        assertTrue(scheduler.queued().isEmpty());
        assertFalse(readiness.isDone());
        verify(world, never()).getHighestBlockYAt(any(Location.class));

        canonical.complete(chunk);
        assertEquals(1, scheduler.queued().size());
        assertFalse(readiness.isDone());
        scheduler.runNextQueued();
        readiness.get(5L, TimeUnit.SECONDS);
        verify(world).setSpawnLocation(new Location(world, 0.5D, 53D, 0.5D));
    }

    @Test
    public void failedEntryNeighbourWaitsForOtherRequiredChunksAndFailsReadiness() throws Exception {
        CompletableFuture<Void> readiness = new CompletableFuture<>();
        BukkitChunkGenerator generator = generatorWithReadiness(readiness);
        generator.beginInitialEntry(true);
        World world = world("player-entry-footprint-failure");
        CompletableFuture<Chunk> pending = new CompletableFuture<>();
        IllegalStateException failure = new IllegalStateException("entry neighbour request rejected");
        WorldRuntimeControlService runtime = mock(WorldRuntimeControlService.class);
        when(runtime.requestChunkAsync(eq(world), anyInt(), anyInt(), eq(true), eq(true))).thenReturn(pending);
        when(runtime.requestChunkAsync(world, -1, -1, true, true)).thenThrow(failure);

        runtimeControl = runtime;
        invokeUpdateSpawnLocation(generator, world);
        verify(runtime, times(4)).requestChunkAsync(eq(world), anyInt(), anyInt(), eq(true), eq(true));
        assertFalse(readiness.isDone());
        pending.complete(chunk(world));
        assertSame(failure, awaitFailure(readiness));
        assertTrue(scheduler.queued().isEmpty());
    }

    @Test
    public void canonicalEntryFailureRetainsItsCauseAfterNeighboursDrain() throws Exception {
        CompletableFuture<Void> readiness = new CompletableFuture<>();
        BukkitChunkGenerator generator = generatorWithReadiness(readiness);
        generator.beginInitialEntry(true);
        World world = world("player-entry-canonical-failure");
        CompletableFuture<Chunk> neighbours = new CompletableFuture<>();
        IllegalStateException failure = new IllegalStateException("canonical entry failed");
        IllegalArgumentException neighbourFailure = new IllegalArgumentException("entry neighbour failed");
        WorldRuntimeControlService runtime = mock(WorldRuntimeControlService.class);
        when(runtime.requestChunkAsync(eq(world), anyInt(), anyInt(), eq(true), eq(true))).thenReturn(neighbours);
        when(runtime.requestChunkAsync(world, 0, 0, true, true)).thenReturn(CompletableFuture.failedFuture(failure));

        runtimeControl = runtime;
        invokeUpdateSpawnLocation(generator, world);
        assertFalse(readiness.isDone());
        neighbours.completeExceptionally(neighbourFailure);
        assertSame(failure, awaitFailure(readiness));
        assertEquals(List.of(neighbourFailure), List.of(failure.getSuppressed()));
    }

    @Test
    public void failedUrgentChunkRequestFailsSpawnReadiness() throws Exception {
        CompletableFuture<Void> readiness = new CompletableFuture<>();
        BukkitChunkGenerator generator = generatorWithReadiness(readiness);
        generator.beginInitialEntry(false);
        World world = world("fresh-spawn-chunk-failure");
        IllegalStateException failure = new IllegalStateException("urgent chunk failed");
        WorldRuntimeControlService runtime = mock(WorldRuntimeControlService.class);
        when(runtime.requestChunkAsync(world, 0, 0, true, true))
                .thenReturn(CompletableFuture.failedFuture(failure));

        runtimeControl = runtime;
        invokeUpdateSpawnLocation(generator, world);

        assertSame(failure, awaitFailure(readiness));
    }

    @Test
    public void rejectedUrgentChunkRequestFailsSpawnReadiness() throws Exception {
        CompletableFuture<Void> readiness = new CompletableFuture<>();
        BukkitChunkGenerator generator = generatorWithReadiness(readiness);
        generator.beginInitialEntry(false);
        World world = world("fresh-spawn-request-failure");
        IllegalStateException failure = new IllegalStateException("urgent request rejected");
        WorldRuntimeControlService runtime = mock(WorldRuntimeControlService.class);
        when(runtime.requestChunkAsync(world, 0, 0, true, true)).thenThrow(failure);

        runtimeControl = runtime;
        invokeUpdateSpawnLocation(generator, world);

        assertSame(failure, awaitFailure(readiness));
    }

    @Test
    public void failedChunkRequestFailsSpawnReadiness() throws Exception {
        CompletableFuture<Void> readiness = new CompletableFuture<>();
        BukkitChunkGenerator generator = generatorWithReadiness(readiness);
        World world = world("spawn-chunk-failure");
        IllegalStateException failure = new IllegalStateException("chunk failed");
        when(world.getChunkAtAsync(0, 0, true)).thenReturn(CompletableFuture.failedFuture(failure));

        invokeUpdateSpawnLocation(generator, world);

        assertSame(failure, awaitFailure(readiness));
    }

    @Test
    public void nullChunkFailsSpawnReadiness() throws Exception {
        CompletableFuture<Void> readiness = new CompletableFuture<>();
        BukkitChunkGenerator generator = generatorWithReadiness(readiness);
        World world = world("spawn-null-chunk");
        when(world.getChunkAtAsync(0, 0, true)).thenReturn(CompletableFuture.completedFuture(null));

        invokeUpdateSpawnLocation(generator, world);

        Throwable failure = awaitFailure(readiness);
        assertTrue(failure.getMessage().contains("Initial spawn preparation failed"));
        assertNotNull(failure.getCause());
        assertTrue(failure.getCause().getMessage().contains("completed without a chunk"));
    }

    @Test
    public void rejectedRegionScheduleFailsSpawnReadiness() throws Exception {
        IllegalStateException failure = new IllegalStateException("region rejected");
        RegionScheduler rejecting = mock(RegionScheduler.class);
        when(rejecting.completeInRegion(any(World.class), anyInt(), anyInt(), any(Runnable.class)))
                .thenReturn(CompletableFuture.failedFuture(failure));
        CompletableFuture<Void> readiness = new CompletableFuture<>();
        BukkitChunkGenerator generator = generatorWithReadiness(readiness, rejecting);
        World world = world("spawn-schedule-failure");
        Chunk chunk = chunk(world);
        when(world.getChunkAtAsync(0, 0, true)).thenReturn(CompletableFuture.completedFuture(chunk));

        invokeUpdateSpawnLocation(generator, world);

        assertSame(failure, awaitFailure(readiness));
    }

    @Test
    public void failedRegionPlacementFailsSpawnReadiness() throws Exception {
        CompletableFuture<Void> readiness = new CompletableFuture<>();
        BukkitChunkGenerator generator = generatorWithReadiness(readiness);
        World world = world("spawn-placement-failure");
        Chunk chunk = chunk(world);
        IllegalStateException failure = new IllegalStateException("spawn placement failed");
        when(world.getChunkAtAsync(0, 0, true)).thenReturn(CompletableFuture.completedFuture(chunk));
        when(world.getSpawnLocation()).thenThrow(failure);

        invokeUpdateSpawnLocation(generator, world);
        scheduler.runQueued();

        assertSame(failure, awaitFailure(readiness));
    }

    private BukkitChunkGenerator generatorWithReadiness(
            CompletableFuture<Void> readiness
    ) throws ReflectiveOperationException {
        return generatorWithReadiness(readiness, scheduler);
    }

    private BukkitChunkGenerator generatorWithReadiness(
            CompletableFuture<Void> readiness,
            RegionScheduler regionScheduler
    ) throws ReflectiveOperationException {
        BukkitChunkGenerator generator = new BukkitChunkGenerator(
                mock(IrisWorld.class), false, new File("initial-spawn"), "test", null, regionScheduler,
                () -> runtimeControl);
        Field readinessField = BukkitChunkGenerator.class.getDeclaredField("initialSpawnReady");
        readinessField.setAccessible(true);
        readinessField.set(generator, readiness);
        return generator;
    }

    private static World world(String name) {
        World world = mock(World.class);
        when(world.getName()).thenReturn(name);
        when(world.getMinHeight()).thenReturn(-64);
        when(world.getMaxHeight()).thenReturn(320);
        return world;
    }

    private static Chunk chunk(World world) {
        Chunk chunk = mock(Chunk.class);
        when(chunk.getWorld()).thenReturn(world);
        when(chunk.getX()).thenReturn(0);
        when(chunk.getZ()).thenReturn(0);
        return chunk;
    }

    private static void invokeUpdateSpawnLocation(
            BukkitChunkGenerator generator,
            World world
    ) throws ReflectiveOperationException {
        Method updateSpawnLocation = BukkitChunkGenerator.class.getDeclaredMethod(
                "updateSpawnLocation",
                World.class);
        updateSpawnLocation.setAccessible(true);
        updateSpawnLocation.invoke(generator, world);
    }

    private static Throwable awaitFailure(CompletableFuture<Void> readiness) throws Exception {
        try {
            readiness.get(5L, TimeUnit.SECONDS);
            fail("Expected initial spawn readiness to fail.");
            throw new AssertionError("unreachable");
        } catch (ExecutionException exception) {
            return exception.getCause();
        }
    }
}
