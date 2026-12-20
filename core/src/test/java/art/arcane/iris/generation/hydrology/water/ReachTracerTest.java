package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.grid.DemGrid;
import org.junit.Test;

import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class ReachTracerTest {
    private static final int WIDTH = 6;

    @Test
    public void chainRunsOneCellIntoThePondAlongItsCourse() {
        ReachTracer.Chain chain = traceRowInto(new int[]{3, 4});

        assertArrayEquals(new int[]{0, 1, 2, 3, 4}, chain.cells());
        assertEquals(ReachTracer.End.POND, chain.end());
        assertEquals(2, chain.joinedCells());
        assertArrayEquals(new float[]{1, 2, 3, 3, 3},
                ReachShaper.catchments(new float[]{1, 2, 3, 90, 120, 0}, chain), 0F);
    }

    @Test
    public void chainStopsAtThePondWhenTheCellAheadIsDry() {
        ReachTracer.Chain chain = traceRowInto(new int[]{3});

        assertArrayEquals(new int[]{0, 1, 2, 3}, chain.cells());
        assertEquals(1, chain.joinedCells());
    }

    private static ReachTracer.Chain traceRowInto(int[] pondCells) {
        DemGrid grid = new DemGrid(0, 0, 8, WIDTH, 1);
        int[] receivers = new int[WIDTH];
        for (int cell = 0; cell < WIDTH; cell++) {
            receivers[cell] = cell + 1 < WIDTH ? cell + 1 : -1;
        }
        BitSet channels = new BitSet();
        channels.set(0, 3);
        int[] pondAt = new int[WIDTH];
        Arrays.fill(pondAt, -1);
        for (int cell : pondCells) {
            pondAt[cell] = 0;
        }
        List<ReachTracer.Chain> chains = ReachTracer.trace(grid, receivers, channels, new boolean[WIDTH], pondAt, new BitSet());
        assertEquals(1, chains.size());
        return chains.getFirst();
    }
}
