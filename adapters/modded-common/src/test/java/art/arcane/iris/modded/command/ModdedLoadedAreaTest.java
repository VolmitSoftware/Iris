package art.arcane.iris.modded.command;

import art.arcane.iris.world.GenerationStall;
import art.arcane.volmlib.nativelib.terrain.NativePregenRuntime;
import art.arcane.volmlib.nativelib.terrain.NativePregenRuntime.ChunkLoad;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ModdedLoadedAreaTest {
    private final NativePregenRuntime runtime = mock(NativePregenRuntime.class);
    private final Map<String, CompletableFuture<ChunkLoad>> loading = new HashMap<>();
    private final Set<String> released = new HashSet<>();
    private final AtomicLong nanos = new AtomicLong();
    private final AtomicLong step = new AtomicLong();

    @Before
    public void trackChunks() {
        when(runtime.isRunning()).thenReturn(true);
        when(runtime.loadChunk(anyInt(), anyInt())).thenAnswer(call ->
                loading.computeIfAbsent(call.getArgument(0) + "," + call.getArgument(1), key -> new CompletableFuture<>()));
        doAnswer(call -> released.add(call.getArgument(0) + "," + call.getArgument(1))).when(runtime).releaseChunk(anyInt(), anyInt());
    }

    @Test
    public void everyChunkIsLoadedAndHeldUntilTheAreaIsClosed() {
        CompletableFuture<ModdedLoadedArea> area = load();
        assertEquals(9, loading.size());
        loading.values().forEach(future -> {
            assertFalse(area.isDone());
            future.complete(new ChunkLoad(true, null));
        });
        assertTrue(released.isEmpty());
        area.join().close();
        assertEquals(loading.keySet(), released);
    }

    @Test
    public void aChunkThatCanNotLoadFailsTheAreaAndNothingStaysHeld() {
        CompletableFuture<ModdedLoadedArea> area = load();
        loading.values().forEach(future -> future.complete(new ChunkLoad(future != loading.get("4,-3"), "no chunk")));
        assertTrue(area.isCompletedExceptionally());
        assertEquals(loading.keySet(), released);
    }

    @Test
    public void aStoppedServerIsLeftAlone() {
        ModdedLoadedArea area = loaded();
        when(runtime.isRunning()).thenReturn(false);

        assertTrue(area.include(6, -3).isCompletedExceptionally());
        assertTrue(load().isCompletedExceptionally());
        area.close();

        assertEquals(9, loading.size());
        assertTrue(released.isEmpty());
    }

    @Test
    public void aChunkIncludedLaterIsReleasedWithTheOthers() {
        ModdedLoadedArea area = loaded();
        assertTrue(area.include(5, -3).isDone());
        assertEquals("a chunk is loaded once", 9, loading.size());

        CompletableFuture<Void> included = area.include(6, -3);
        assertFalse(included.isDone());
        loading.get("6,-3").complete(new ChunkLoad(true, null));
        assertTrue(included.isDone());

        area.close();
        assertEquals(10, released.size());
        assertTrue(released.contains("6,-3"));
    }

    @Test(timeout = 10_000L)
    public void aChunkIncludedLaterThatNeverComesFailsAndIsReleasedWithTheOthers() {
        ModdedLoadedArea area = loaded();
        CompletableFuture<Void> included = area.include(6, -3);
        assertFalse(included.isDone());

        step.set(TimeUnit.MINUTES.toNanos(GenerationStall.LIMIT_MINUTES));

        CompletionException failure = assertThrows(CompletionException.class, included::join);
        assertTrue(failure.getCause() instanceof TimeoutException);
        area.close();
        assertEquals(loading.keySet(), released);
    }

    @Test(timeout = 10_000L)
    public void aChunkThatNeverComesFailsTheAreaAndNothingStaysHeld() {
        CompletableFuture<ModdedLoadedArea> area = load();
        loading.forEach((chunk, future) -> {
            if (!chunk.equals("4,-3")) {
                future.complete(new ChunkLoad(true, null));
            }
        });
        assertFalse(area.isDone());
        assertTrue(released.isEmpty());

        step.set(TimeUnit.MINUTES.toNanos(GenerationStall.LIMIT_MINUTES));

        CompletionException failure = assertThrows(CompletionException.class, area::join);
        assertTrue(failure.getCause().getCause() instanceof TimeoutException);
        assertEquals(loading.keySet(), released);
    }

    private ModdedLoadedArea loaded() {
        CompletableFuture<ModdedLoadedArea> area = load();
        loading.values().forEach(future -> future.complete(new ChunkLoad(true, null)));
        return area.join();
    }

    private CompletableFuture<ModdedLoadedArea> load() {
        return ModdedLoadedArea.load(runtime, 4, -4, 1, null, () -> nanos.addAndGet(step.get()));
    }
}
