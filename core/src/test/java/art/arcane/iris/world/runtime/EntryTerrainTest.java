package art.arcane.iris.world.runtime;

import art.arcane.iris.generation.mantle.ChunkArea;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisEngine;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class EntryTerrainTest {
    private final AtomicInteger generated = new AtomicInteger(300);
    private final CompletableFuture<Void> structures = new CompletableFuture<>();

    @Test
    public void theStageIsTheWorkThatRuns() {
        IrisEngine engine = engine(IrisEngine.class);
        when(engine.isGenerationCacheWarmPending()).thenReturn(true);
        EntryTerrain terrain = EntryTerrain.prepare(engine, EntryArea.seenFrom(0, 0));
        assertEquals(new EntryTerrain.Progress(EntryTerrain.Stage.PREPARE_GENERATOR, 0, 49), terrain.progress());

        when(engine.isGenerationCacheWarmPending()).thenReturn(false);
        assertEquals(new EntryTerrain.Progress(EntryTerrain.Stage.PLAN_STRUCTURES, 0, 49), terrain.progress());

        generated.set(312);
        assertEquals(new EntryTerrain.Progress(EntryTerrain.Stage.GENERATE_CHUNKS, 12, 49), terrain.progress());
        generated.set(300);
        structures.complete(null);
        assertEquals(new EntryTerrain.Progress(EntryTerrain.Stage.GENERATE_CHUNKS, 0, 49), terrain.progress());
    }

    @Test
    public void theStructuresOfTheWholeTerrainArePlannedBeforeTheChunksAsk() {
        Engine engine = engine(Engine.class);

        EntryTerrain.prepare(engine, EntryArea.seenFrom(0, 0));

        verify(engine).prepareStructures(eq(new ChunkArea(-3, -3, 3, 3)), any());
    }

    @Test
    public void theCountNeverLeavesTheEntry() {
        EntryTerrain terrain = EntryTerrain.prepare(engine(Engine.class), EntryArea.under(0, 0));

        generated.set(400);
        assertEquals(25, terrain.progress().generated());
        assertEquals(1D, terrain.progress().fraction(), 0D);
        generated.set(0);
        assertEquals(0, terrain.progress().generated());
    }

    @Test(timeout = 10_000L)
    public void waitingReportsTheTerrainUntilTheChunksAreThere() throws Exception {
        EntryTerrain terrain = EntryTerrain.prepare(engine(Engine.class), EntryArea.seenFrom(0, 0));
        CompletableFuture<String> chunks = new CompletableFuture<>();
        List<Integer> reported = new ArrayList<>();

        AtomicInteger asked = new AtomicInteger();

        String finished = EntryTerrain.await(chunks, () -> asked.getAndIncrement() == 0 ? null : terrain, progress -> {
            reported.add(progress.generated());
            generated.addAndGet(20);
            if (reported.size() == 3) {
                chunks.complete("entry");
            }
        }, 10L, TimeUnit.SECONDS);

        assertEquals("entry", finished);
        assertEquals(List.of(0, 20, 40), reported);
    }

    @Test(timeout = 10_000L)
    public void waitingEndsWithTheFailureOrTheTimeLimit() {
        IllegalStateException failure = new IllegalStateException("entry chunk failed");
        ExecutionException failed = assertThrows(ExecutionException.class, () -> EntryTerrain.await(
                CompletableFuture.failedFuture(failure), () -> null, progress -> { }, 10L, TimeUnit.SECONDS));
        assertSame(failure, failed.getCause());

        long started = System.nanoTime();
        assertThrows(TimeoutException.class, () -> EntryTerrain.await(
                new CompletableFuture<>(), () -> null, progress -> { }, 250L, TimeUnit.MILLISECONDS));
        assertTrue(System.nanoTime() - started >= TimeUnit.MILLISECONDS.toNanos(250L));
    }

    private <E extends Engine> E engine(Class<E> type) {
        E engine = mock(type);
        when(engine.getGenerated()).thenAnswer(invocation -> generated.get());
        when(engine.prepareStructures(any(), any())).thenReturn(structures);
        return engine;
    }
}
