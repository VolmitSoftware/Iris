package art.arcane.iris.generation.hydrology.engine;

import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.memory.ChunksInFlight;
import org.junit.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class RasterMemoryTest {
    private static final long TIMEOUT_SECONDS = 60L;

    @Test
    public void readsDoNotWaitForAThreadThatChangesTheMemory() throws Exception {
        HydrologyRuntime.RasterMemory memory = new HydrologyRuntime.RasterMemory();
        memory.put(7L, ChunkWaterRaster.EMPTY);

        synchronized (memory) {
            CompletableFuture<ChunkWaterRaster> read = CompletableFuture.supplyAsync(() -> memory.get(7L));
            assertSame(ChunkWaterRaster.EMPTY, read.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        }
    }

    @Test
    public void readRastersOutliveUnreadOnes() {
        HydrologyRuntime.RasterMemory memory = filled(4);
        memory.limit(memory.weightBytes());
        memory.get(0L);
        memory.get(2L);

        memory.put(4L, ChunkWaterRaster.EMPTY);
        memory.put(5L, ChunkWaterRaster.EMPTY);

        assertSame(ChunkWaterRaster.EMPTY, memory.get(0L));
        assertNull(memory.get(1L));
        assertSame(ChunkWaterRaster.EMPTY, memory.get(2L));
        assertNull(memory.get(3L));
        assertSame(ChunkWaterRaster.EMPTY, memory.get(4L));
        assertSame(ChunkWaterRaster.EMPTY, memory.get(5L));
    }

    @Test
    public void aNewRasterIsKeptWhenEveryOtherOneWasRead() {
        HydrologyRuntime.RasterMemory memory = filled(3);
        memory.limit(memory.weightBytes());
        for (long key = 0L; key < 3L; key++) {
            memory.get(key);
        }

        memory.put(3L, ChunkWaterRaster.EMPTY);

        assertSame(ChunkWaterRaster.EMPTY, memory.get(3L));
    }

    @Test
    public void weightFollowsTheLimit() {
        HydrologyRuntime.RasterMemory memory = filled(8);
        long weight = memory.weightBytes();

        memory.limit(weight / 2L);
        assertEquals(weight / 2L, memory.weightBytes());

        memory.limit(0L);
        assertEquals(0L, memory.weightBytes());
        memory.put(9L, ChunkWaterRaster.EMPTY);
        assertEquals(0L, memory.weightBytes());
        assertNull(memory.get(9L));
    }

    @Test
    public void theRastersOfTheChunksInFlightFitTheNeededBytes() {
        HydrologyRuntime.RasterMemory memory = filled(4 * ChunksInFlight.COUNT);

        memory.limit(memory.neededBytes());

        int kept = 0;
        for (long key = 0L; key < 4L * ChunksInFlight.COUNT; key++) {
            kept += memory.get(key) == null ? 0 : 1;
        }
        assertEquals(ChunksInFlight.COUNT, kept);
    }

    @Test
    public void onlyTheFirstRasterOfAChunkCountsAsNew() {
        HydrologyRuntime.RasterMemory memory = new HydrologyRuntime.RasterMemory();

        assertTrue(memory.put(1L, ChunkWaterRaster.EMPTY));
        long weight = memory.weightBytes();
        assertFalse(memory.put(1L, ChunkWaterRaster.EMPTY));
        assertEquals(weight, memory.weightBytes());

        memory.clear();
        assertEquals(0L, memory.weightBytes());
        assertTrue(memory.put(1L, ChunkWaterRaster.EMPTY));
    }

    private static HydrologyRuntime.RasterMemory filled(int count) {
        HydrologyRuntime.RasterMemory memory = new HydrologyRuntime.RasterMemory();
        for (long key = 0L; key < count; key++) {
            memory.put(key, ChunkWaterRaster.EMPTY);
        }
        return memory;
    }
}
