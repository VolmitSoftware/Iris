package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.memory.MemoryBudget;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

public class CaveDensityGridTest {
    private static final int HEIGHT = 384;

    @Test
    public void densityColumnsReportFilledSegmentsAndShrinkUnderALowerLimit() {
        CaveDensityGrid grid = new CaveDensityGrid(HEIGHT, new MemoryBudget(() -> 64L * 1024L * 1024L));
        CaveDensityGrid.Owner owner = grid.owner("field");
        MemoryBudget.Participant participant = grid.densityParticipant();
        long empty = participant.weightBytes();
        for (int x = 0; x < 64; x++) {
            CaveDensityGrid.Column column = grid.column(owner, HEIGHT, x, 0);
            for (int y = 0; y < HEIGHT; y++) {
                column.set(y, y);
            }
        }
        long filled = participant.weightBytes();
        assertTrue(filled - empty >= 64L * CaveDensityGrid.Column.filledBytes(HEIGHT) / 2L);

        participant.limit(filled / 4L);

        assertTrue(participant.weightBytes() < filled / 2L);
    }
}
