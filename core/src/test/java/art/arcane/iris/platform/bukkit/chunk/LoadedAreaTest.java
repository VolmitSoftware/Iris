package art.arcane.iris.platform.bukkit.chunk;

import art.arcane.iris.world.GenerationStall;
import art.arcane.volmlib.nativelib.terrain.NativeChunkRequest;
import org.bukkit.Chunk;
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
import static org.mockito.Mockito.mock;

public class LoadedAreaTest {
    private final Map<String, CompletableFuture<Chunk>> loading = new HashMap<>();
    private final Set<String> held = new HashSet<>();
    private final AtomicLong nanos = new AtomicLong();
    private final AtomicLong step = new AtomicLong();

    @Test
    public void everyChunkIsHeldUntilTheAreaIsClosed() {
        CompletableFuture<LoadedArea> area = load();
        assertEquals(9, loading.size());

        loading.values().forEach(future -> {
            assertFalse(area.isDone());
            future.complete(mock(Chunk.class));
        });

        assertEquals(loading.keySet(), held);
        area.join().close();
        assertTrue(held.isEmpty());
    }

    @Test
    public void aChunkThatCanNotLoadFailsTheAreaAndNothingStaysHeld() {
        CompletableFuture<LoadedArea> area = load();
        loading.remove("4,-3").completeExceptionally(new IllegalStateException("no chunk"));
        loading.values().forEach(future -> future.complete(mock(Chunk.class)));

        assertTrue(area.isCompletedExceptionally());
        assertTrue(held.isEmpty());
    }

    @Test
    public void aChunkThatFailsWhileItIsAskedForLetsGoOfTheOthers() {
        Set<String> open = new HashSet<>();
        CompletableFuture<LoadedArea> area = LoadedArea.load((x, z) -> {
            if (x == 4 && z == -3) {
                throw new IllegalStateException("no chunk");
            }
            open.add(x + "," + z);
            return new NativeChunkRequest() {
                @Override
                public CompletableFuture<Chunk> chunk() {
                    return CompletableFuture.completedFuture(mock(Chunk.class));
                }

                @Override
                public void close() {
                    open.remove(x + "," + z);
                }
            };
        }, 4, -3, 1, () -> null, nanos::get);

        assertTrue(area.isCompletedExceptionally());
        assertTrue(open.isEmpty());
    }

    @Test
    public void aChunkIncludedLaterIsHeldAndReleasedWithTheOthers() {
        LoadedArea area = loaded();
        assertTrue(area.holds(5, -3));
        assertTrue(area.include(5, -3).isDone());
        assertEquals("a chunk is loaded once", 9, loading.size());

        CompletableFuture<Void> included = area.include(6, -3);
        assertFalse(area.holds(6, -3));
        loading.get("6,-3").complete(mock(Chunk.class));
        assertTrue(included.isDone());
        assertTrue(area.holds(6, -3));
        assertTrue(held.contains("6,-3"));

        area.close();
        assertTrue(held.isEmpty());
    }

    @Test(timeout = 60_000L)
    public void aChunkIncludedLaterThatNeverComesFailsAndIsReleasedWithTheOthers() {
        LoadedArea area = loaded();
        CompletableFuture<Void> included = area.include(6, -3);
        assertFalse(included.isDone());

        step.set(TimeUnit.MINUTES.toNanos(GenerationStall.LIMIT_MINUTES));

        CompletionException failure = assertThrows(CompletionException.class, included::join);
        assertTrue(String.valueOf(failure.getCause()), failure.getCause() instanceof TimeoutException);
        assertFalse(area.holds(6, -3));
        area.close();
        assertTrue(held.isEmpty());
    }

    @Test
    public void aChunkTheServerGivesUpFailsTheArea() {
        CompletableFuture<LoadedArea> area = load();
        loading.values().forEach(future -> future.complete(null));

        assertTrue(area.isCompletedExceptionally());
        assertTrue(held.isEmpty());
    }

    @Test(timeout = 60_000L)
    public void aChunkThatNeverComesFailsTheAreaAndNothingStaysHeld() {
        CompletableFuture<LoadedArea> area = load();
        loading.remove("4,-3");
        loading.values().forEach(future -> future.complete(mock(Chunk.class)));
        assertFalse(area.isDone());
        assertEquals(9, held.size());

        step.set(TimeUnit.MINUTES.toNanos(GenerationStall.LIMIT_MINUTES));

        CompletionException failure = assertThrows(CompletionException.class, area::join);
        assertTrue(String.valueOf(failure.getCause().getCause()), failure.getCause().getCause() instanceof TimeoutException);
        assertTrue(held.isEmpty());
    }

    private LoadedArea loaded() {
        CompletableFuture<LoadedArea> area = load();
        loading.values().forEach(future -> future.complete(mock(Chunk.class)));
        return area.join();
    }

    private CompletableFuture<LoadedArea> load() {
        return LoadedArea.load(Request::new, 4, -4, 1, () -> null, () -> nanos.addAndGet(step.get()));
    }

    private final class Request implements NativeChunkRequest {
        private final String position;

        private Request(int chunkX, int chunkZ) {
            position = chunkX + "," + chunkZ;
            held.add(position);
            loading.put(position, new CompletableFuture<>());
        }

        @Override
        public CompletableFuture<Chunk> chunk() {
            return loading.get(position);
        }

        @Override
        public void close() {
            held.remove(position);
        }
    }
}
