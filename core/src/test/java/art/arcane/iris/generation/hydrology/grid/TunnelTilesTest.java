package art.arcane.iris.generation.hydrology.grid;

import art.arcane.iris.generation.cave.field.TunnelProgram;
import art.arcane.iris.generation.cave.field.TunnelProgramTest;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;
import static org.mockito.Mockito.*;

public class TunnelTilesTest {
    @Test
    public void hintsKeepTraversalOrderAcrossDuplicateAnnouncementsAndOverlappingWorlds() {
        TunnelRegions regions = new TunnelRegions();
        Object world = new Object();
        Object other = new Object();
        regions.announce(world, -32, -32);
        regions.announce(other, 0, 0);
        regions.announce(world, 0, 1);
        assertNull(regions.at(world, 0, 0));
        regions.announce(world, 0, 0);
        regions.announce(world, -32, -32);
        var first = regions.at(world, -1, -512);
        assertNotNull(first);
        assertNull(regions.at(other, -1, -512));
        assertSame(regions.at(world, 511, 511), regions.next(world, first));
        assertNull(regions.next(other, regions.at(other, 0, 0)));
        regions.announce(world, 64, 0);
        assertNull(regions.next(world, regions.at(world, 0, 0)));
        regions.forget(other);
        assertNull(regions.at(other, 0, 0));
        assertSame(regions.at(world, 0, 0), regions.next(world, first));
        for (int i = 0; i < 8; i++) {
            regions.announce(other, i * 32, 32);
        }
        assertNull(regions.at(world, -1, -1));
        regions.clear();
        assertNull(regions.at(other, 0, 512));
    }

    @Test
    public void aPopularBandWarmsTheNextRegionWithoutBlockingLocalHitsOrDuplicatingWork() {
        // Smaller heaps use local tiles exclusively.
        assumeTrue(Runtime.getRuntime().maxMemory() >= 1L << 30);
        Object world = new Object();
        TunnelProgram program = TunnelProgramTest.sampleProgram();
        GridCompute compute = mock(GridCompute.class);
        ExecutorService worker = mock(ExecutorService.class);
        ArrayDeque<Runnable> queue = new ArrayDeque<>();
        doAnswer(call -> {
            queue.add(call.getArgument(0));
            return null;
        }).when(worker).execute(any(Runnable.class));
        doAnswer(call -> {
            var result = new TunnelProgram.Masks(call.getArgument(4), false);
            // A conservative device can leave every cell open for the CPU.
            Arrays.fill(result.words(), 0x0101010101010101L);
            return result.compact();
        }).when(compute).computeTunnels(same(program), anyInt(), anyInt(), anyInt(), anyBoolean());
        try (TunnelTiles tiles = new TunnelTiles(compute, worker)) {
            assertNull(tiles.lookup(world, program, -16, 130, 0));
            queue.remove().run();
            tiles.prepareRegion(world, -32, 0);
            tiles.prepareRegion(world, 0, 0);
            for (int i = 0; i < 3; i++) {
                assertEquals(TunnelProgram.CELLS, tiles.lookup(world, program, -16, 130, 0).side());
            }
            assertEquals(1, queue.size());
            queue.remove().run();
            for (int i = 0; i < 64; i++) {
                assertEquals(TunnelProgram.REGION_CELLS, tiles.lookup(world, program, -512 + 16 * (i % 32), 130, 16 * (i / 32)).side());
            }
            assertEquals(1, queue.size());
            assertNull(tiles.lookup(world, program, 0, 130, 0));
            assertEquals(1, queue.size());
            queue.remove().run();
            assertEquals(TunnelProgram.REGION_CELLS, tiles.lookup(world, program, 496, 255, 496).side());
            assertTrue(queue.isEmpty());
            verify(compute, times(1)).computeTunnels(same(program), eq(0), eq(128), eq(0), eq(true));
            tiles.forgetRegions(world);
            assertFalse(tiles.hasRegions());
            assertNull(tiles.lookup(world, program, 496, 255, 496));
            assertEquals(1, queue.size());
        }
    }
}
