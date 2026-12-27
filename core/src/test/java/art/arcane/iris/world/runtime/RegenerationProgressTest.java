package art.arcane.iris.world.runtime;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RegenerationProgressTest {
    @Test
    public void structuresThatWereNotPlacedAreNamed() {
        String status = RegenerationProgress.describe(complete(3));

        assertTrue(status, status.endsWith("24/25 regenerated, 1 skipped, structures not placed: 3"));
    }

    @Test
    public void nothingIsAddedWhenEveryStructureWasPlaced() {
        String status = RegenerationProgress.describe(complete(0));

        assertTrue(status, status.endsWith("24/25 regenerated, 1 skipped"));
        assertFalse(status, status.contains("structures"));
    }

    private static RegenerationService.Progress complete(int structures) {
        return new RegenerationService.Progress(RegenerationService.State.COMPLETE, 24, 1, structures, 25, null);
    }
}
