package art.arcane.iris.world;

import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import org.junit.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class GenerationStallTest {
    private static final long LIMIT = TimeUnit.MINUTES.toNanos(GenerationStall.LIMIT_MINUTES);

    private final AtomicLong nanos = new AtomicLong();
    private final AtomicLong chunks = new AtomicLong();
    private final Engine engine = mock(Engine.class);
    private final IrisComplex complex = mock(IrisComplex.class);
    private final HydrologyRuntime hydrology = mock(HydrologyRuntime.class);

    @Test
    public void standsStillOnlyAfterTheWholeLimitWithoutProgress() {
        GenerationStall stall = new GenerationStall(chunks::get, () -> null, nanos::get);

        nanos.addAndGet(LIMIT - 1L);
        assertFalse(stall.reached());
        nanos.addAndGet(1L);
        assertTrue(stall.reached());
    }

    @Test
    public void everyChunkAndPlanOfTheWorldStartsTheLimitAgain() {
        when(engine.getComplex()).thenReturn(complex);
        when(complex.getHydrologyRuntime()).thenReturn(hydrology);
        GenerationStall stall = new GenerationStall(chunks::get, () -> engine, nanos::get);

        nanos.addAndGet(LIMIT);
        chunks.incrementAndGet();
        assertFalse("an awaited chunk", stall.reached());

        nanos.addAndGet(LIMIT);
        when(engine.getGenerated()).thenReturn(1);
        assertFalse("another chunk of the world", stall.reached());

        nanos.addAndGet(LIMIT);
        when(hydrology.previewRevision()).thenReturn(1L);
        assertFalse("a river plan", stall.reached());

        nanos.addAndGet(LIMIT);
        assertTrue(stall.reached());
    }

    @Test(timeout = 10_000L)
    public void aWaitEndsOnceGenerationStandsStill() {
        GenerationStall stall = new GenerationStall(chunks::get, () -> null, () -> nanos.addAndGet(LIMIT));

        TimeoutException failure = assertThrows(TimeoutException.class, () -> stall.await(new CompletableFuture<>()));

        assertEquals("Nothing was generated for " + GenerationStall.LIMIT_MINUTES + " minutes.", failure.getMessage());
    }

    @Test(timeout = 10_000L)
    public void aWaitReturnsTheWorkWhileGenerationMoves() throws Exception {
        GenerationStall stall = new GenerationStall(() -> nanos.get() / LIMIT, () -> null, () -> nanos.addAndGet(LIMIT));
        CompletableFuture<String> work = new CompletableFuture<>();
        CompletableFuture.delayedExecutor(1_200L, TimeUnit.MILLISECONDS).execute(() -> work.complete("done"));

        assertEquals("done", stall.await(work));
    }
}
