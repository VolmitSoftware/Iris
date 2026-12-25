package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cache.ConcurrentClockCache;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class CaveForecastTest {
    private static final int SIDE = 12;

    private final Map<Long, Integer> carved = new ConcurrentHashMap<>();
    private final Engine engine = engine();

    @Test
    public void aPlanCarvesEachChunkOnceWhenItNeedsMoreThanAreSharedAtOnce() {
        CaveForecast forecast = forecast(4, false);

        forecast.prepare(columns());
        assertEquals(SIDE * SIDE, carved.size());
        for (int x = 0; x < SIDE << 4; x++) {
            for (int z = 0; z < SIDE << 4; z++) {
                assertEquals((x & 15) == (z & 15), forecast.isMouth(x, z));
            }
        }

        assertTrue(carved.values().stream().allMatch(times -> times == 1));
    }

    @Test
    public void plansShareTheChunksWorkedOutLately() {
        CaveForecast shared = forecast(1_024, false);

        shared.forPlan().prepare(columns());
        shared.forPlan().prepare(columns());

        assertTrue(carved.values().stream().allMatch(times -> times == 1));
    }

    @Test
    public void aProvisionalAnswerIsNotKept() {
        CaveForecast forecast = forecast(1_024, true);

        assertTrue(forecast.isMouth(5, 5));
        assertFalse(forecast.isMouth(5, 6));

        assertEquals(Map.of(0L, 2), carved);
    }

    @Test
    public void aBlockIsLookedUpHoweverDeepItLies() {
        List<Integer> depths = new ArrayList<>();
        CaveForecast forecast = new CaveForecast(engine, (complex, chunkX, chunkZ, depth) -> {
            depths.add(depth);
            int[] openings = new int[256 * (depth >> 5)];
            for (int under = 0; under < depth; under++) {
                openings[18 * (depth >> 5) + (under >> 5)] |= under % 50 == 7 ? 1 << (under & 31) : 0;
            }
            return openings;
        }, new ConcurrentClockCache<>(16));

        for (int under = 0; under < 384; under++) {
            assertEquals("" + under, under % 50 == 7, forecast.isOpen(1, 2, under));
            assertFalse(forecast.isOpen(2, 1, under));
        }
        assertFalse("under the world", forecast.isOpen(1, 2, 407));
        assertEquals("near the ground and down to the bottom, once each", List.of(32, 384), depths);
    }

    private CaveForecast forecast(int recent, boolean provisional) {
        return new CaveForecast(engine, (complex, chunkX, chunkZ, depth) -> {
            carved.merge((long) chunkX << 32 | chunkZ, 1, Integer::sum);
            if (provisional) {
                ProvisionalSampling.mark();
            }
            int[] openings = new int[256];
            for (int side = 0; side < 16; side++) {
                openings[side << 4 | side] = 1;
            }
            return openings;
        }, new ConcurrentClockCache<>(recent));
    }

    private static LongArrayList columns() {
        LongArrayList columns = new LongArrayList();
        for (int x = 0; x < SIDE << 4; x += 8) {
            for (int z = 0; z < SIDE << 4; z += 8) {
                columns.add((long) x << 32 | z);
            }
        }
        return columns;
    }

    private static Engine engine() {
        Engine engine = mock(Engine.class);
        IrisComplex complex = mock(IrisComplex.class);
        when(engine.getComplex()).thenReturn(complex);
        when(engine.getMantle()).thenReturn(mock(EngineMantle.class));
        when(engine.getHeight()).thenReturn(384);
        return engine;
    }
}
