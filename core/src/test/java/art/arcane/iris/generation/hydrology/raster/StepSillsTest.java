package art.arcane.iris.generation.hydrology.raster;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StepSillsTest {
    private static final int GRID = 8;
    private static final int[] SIDES = {1, -1, GRID, -GRID};
    private static final int UPPER = 101;
    private static final int LOWER = 100;

    @Test
    public void sillsEveryLowerCellOnADiagonalStep() {
        int[] head = diagonalStep();
        int sills = 0;
        for (int z = 1; z < GRID - 1; z++) {
            for (int x = 1; x < GRID - 1; x++) {
                int cell = z * GRID + x;
                boolean onStair = x + z == GRID;
                assertEquals("cell " + x + "," + z, onStair, StepSills.innerCorner(head, SIDES, cell));
                if (onStair) {
                    sills++;
                }
            }
        }
        assertEquals(GRID - 3, sills);
    }

    @Test
    public void leavesAStraightStepAlone() {
        int[] head = new int[GRID * GRID];
        for (int cell = 0; cell < head.length; cell++) {
            head[cell] = cell % GRID < GRID / 2 ? UPPER : LOWER;
        }
        assertFalse(StepSills.innerCorner(head, SIDES, 3 * GRID + GRID / 2));
    }

    @Test
    public void ignoresTwoBlockStepsAndDryCells() {
        int[] head = diagonalStep();
        for (int cell = 0; cell < head.length; cell++) {
            if (head[cell] == LOWER) {
                head[cell] = LOWER - 1;
            }
        }
        int corner = 4 * GRID + 4;
        assertFalse(StepSills.innerCorner(head, SIDES, corner));
        head[corner] = Integer.MIN_VALUE;
        assertFalse(StepSills.innerCorner(head, SIDES, corner));
    }

    @Test
    public void sillsAnInnerCornerOfAnLShapedStep() {
        int[] head = new int[GRID * GRID];
        for (int cell = 0; cell < head.length; cell++) {
            int x = cell % GRID;
            int z = cell / GRID;
            head[cell] = x < 3 || z < 3 ? UPPER : LOWER;
        }
        assertTrue(StepSills.innerCorner(head, SIDES, 3 * GRID + 3));
        assertFalse(StepSills.innerCorner(head, SIDES, 3 * GRID + 5));
    }

    private static int[] diagonalStep() {
        int[] head = new int[GRID * GRID];
        for (int cell = 0; cell < head.length; cell++) {
            head[cell] = cell % GRID + cell / GRID < GRID ? UPPER : LOWER;
        }
        return head;
    }
}
