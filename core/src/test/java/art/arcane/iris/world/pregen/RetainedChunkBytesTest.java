package art.arcane.iris.world.pregen;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RetainedChunkBytesTest {
    @Test
    public void measuresTheHeapEachRetainedChunkAddsAcrossCollections() {
        RetainedChunkBytes bytes = new RetainedChunkBytes();
        bytes.sample(0, 1_000_000L);
        bytes.sample(100, 1_005_000L);
        bytes.sample(400, 1_020_000L);
        bytes.sample(200, 1_010_000L);

        assertEquals(50D, bytes.perChunk(), 1.0E-9D);
    }

    @Test
    public void staysUnknownUntilTheRetainedCountHasVaried() {
        RetainedChunkBytes bytes = new RetainedChunkBytes();
        assertTrue(Double.isNaN(bytes.perChunk()));
        bytes.sample(10, 1_000L);
        bytes.sample(10, 2_000L);
        assertTrue(Double.isNaN(bytes.perChunk()));
    }

    @Test
    public void keepsTheLastPositiveMeasurementWhileNoiseHidesTheSlope() {
        RetainedChunkBytes bytes = new RetainedChunkBytes();
        bytes.sample(0, 1_000L);
        bytes.sample(10, 1_500L);
        assertEquals(50D, bytes.perChunk(), 1.0E-9D);
        bytes.sample(0, 2_000L);
        bytes.sample(10, 1_000L);
        assertEquals(50D, bytes.perChunk(), 1.0E-9D);
    }

    @Test
    public void theLiveSetSpreadOverTheRetainedChunksIsTheMostOneCanCost() {
        RetainedChunkBytes bytes = new RetainedChunkBytes();
        bytes.sample(100, 10_000L);
        bytes.sample(200, 100_000L);

        assertEquals(100D, bytes.perChunk(), 1.0E-9D);
    }

    @Test
    public void aSlopeThatIsNotPositiveIsUnknown() {
        RetainedChunkBytes bytes = new RetainedChunkBytes();
        bytes.sample(0, 2_000L);
        bytes.sample(10, 1_000L);
        assertTrue(Double.isNaN(bytes.perChunk()));
    }
}
