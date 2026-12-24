package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.hydrology.underground.WaterCave;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngineMantle;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.TestWaterCaves;
import art.arcane.iris.world.storage.matter.IrisMatterSupport;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.runtime.MantleHooks;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class MantleLooseRockComponentTest {
    private static final int HEIGHT = 96;
    private static final MatterCavern AIR = new MatterCavern(true, "", (byte) 3);

    /** A room from 2, 20, 2 to 29, 40, 13 with a rock across the chunk border hanging at 28 to 30. */
    private static Map<Long, MantleChunk<Matter>> room() {
        IrisMatterSupport.ensureRegistered();
        Map<Long, MantleChunk<Matter>> chunks = new HashMap<>();
        for (int x = -2; x <= 3; x++) {
            for (int z = -2; z <= 2; z++) {
                chunks.put(key(x, z), new MantleChunk<>(HEIGHT >> 4, x, z,
                        IrisEngineMantle.createRuntimeDataAdapter(mock(IrisData.class)), MantleHooks.NONE));
            }
        }
        for (int x = 2; x <= 29; x++) {
            for (int z = 2; z <= 13; z++) {
                for (int y = 20; y <= 40; y++) {
                    if (x < 13 || x > 18 || z < 6 || z > 8 || y < 28 || y > 30) {
                        new MantleCaveCellSink(chunks.get(key(x >> 4, 0)), HEIGHT).set(x & 15, y, z, AIR);
                    }
                }
            }
        }
        return chunks;
    }

    private static long key(int x, int z) {
        return (long) x << 32 | z & 0xffffffffL;
    }

    @SuppressWarnings("unchecked")
    private static int openedBlocks(List<WaterCave> water) {
        IrisComplex complex = mock(IrisComplex.class);
        ProceduralStream<Double> heights = mock(ProceduralStream.class);
        when(heights.getDouble(anyDouble(), anyDouble())).thenReturn(80D);
        when(complex.getHeightStream()).thenReturn(heights);
        when(complex.allowsMantleChunkWrite(anyInt(), anyInt())).thenReturn(true);
        Map<Long, MantleChunk<Matter>> chunks = room();
        for (int chunkX = 0; chunkX <= 1; chunkX++) {
            int minX = chunkX << 4;
            int around = MantleLooseRockComponent.WATER_CAVE_REACH;
            List<WaterCave> nearby = water.stream().filter(cave -> cave.touches(minX - around, -around, minX + 15 + around, 15 + around)).toList();
            MantleLooseRockComponent.open((x, z) -> chunks.get(key(x, z)), 0, HEIGHT, complex, nearby, chunkX, 0);
        }
        int opened = 0;
        for (int x = 13; x <= 18; x++) {
            for (int z = 6; z <= 8; z++) {
                for (int y = 28; y <= 30; y++) {
                    opened += new MantleCaveCellSink(chunks.get(key(x >> 4, 0)), HEIGHT).isOpen(x & 15, y, z) ? 1 : 0;
                }
            }
        }
        return opened;
    }

    @Test
    public void looseRockInTheCorridorOfAWaterCaveStaysWhole() {
        assertEquals(6 * 3 * 3, openedBlocks(List.of()));
        // Closed rock starts at x = 18, so only the end of the piece in the next chunk lies in it.
        WaterCave water = TestWaterCaves.cave(5L, 0f, TestWaterCaves.straight(27, 7f, 4, 32));
        assertEquals(0, openedBlocks(List.of(water)));
        WaterCave under = TestWaterCaves.cave(5L, 0f, TestWaterCaves.straight(27, 7f, 4, 24));
        assertEquals(6 * 3 * 3, openedBlocks(List.of(under)));
    }
}
