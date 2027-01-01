package art.arcane.iris.generation.mantle;

import org.junit.Test;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class StandingPillarsTest {
    @Test
    public void pillarEndsCheckTheAdjacentSectionAndIgnoreOtherColumns() {
        StandingPillars pillars = new StandingPillars(35);
        pillars.stand(15, 15, 15, true);
        pillars.open(15, 16, 15);
        pillars.stand(0, 32, 0, true);
        pillars.open(0, 31, 0);
        CaveCellSink cells = mock(CaveCellSink.class);
        when(cells.isOpen(anyInt(), anyInt(), anyInt())).thenReturn(true);
        pillars.restore(cells);

        verify(cells).fill(15, 0, 15);
        verify(cells).fill(15, 15, 15);
        verify(cells, never()).fill(15, 16, 15);
        verify(cells, never()).fill(0, 31, 0);
        verify(cells).fill(0, 32, 0);
        verify(cells).fill(0, 34, 0);
        verify(cells, never()).fill(0, 35, 0);
    }
}
