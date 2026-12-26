package art.arcane.iris.generation.datapack.terrain;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class ColumnMoveTest {
    private static final int BOTTOM = -64;
    private static final int[] FLOORS = {-64, -63, -50, -40, -39, -30, 0, 72, 250};
    private static final int[] SHIFTS = {-300, -90, -31, -7, -1, 1, 2, 13, 60, 200};

    @Test
    public void nothingChangesWithoutAShift() {
        for (int floor : FLOORS) {
            ColumnMove move = new ColumnMove(BOTTOM, floor, 0);
            for (int y = BOTTOM - 5; y < 330; y++) {
                assertEquals(y, move.moved(y));
                assertEquals(y, move.source(y));
            }
        }
    }

    @Test
    public void blocksKeepTheirOrderAndLeaveNoGap() {
        for (int floor : FLOORS) {
            for (int shift : SHIFTS) {
                ColumnMove move = new ColumnMove(BOTTOM, floor, shift);
                String column = move.toString();
                assertEquals(column, BOTTOM, move.source(BOTTOM));
                for (int y = BOTTOM; y < 330; y++) {
                    int step = move.moved(y + 1) - move.moved(y);
                    assertTrue(column + " at " + y, step >= 0);
                    int sourceStep = move.source(y + 1) - move.source(y);
                    assertTrue(column + " at " + y, sourceStep >= 0);
                    assertTrue(column + " at " + y, move.source(y) >= BOTTOM);
                }
            }
        }
    }

    @Test
    public void groundMovesAsOnePiece() {
        for (int floor : FLOORS) {
            for (int shift : SHIFTS) {
                ColumnMove move = new ColumnMove(BOTTOM, floor, shift);
                // In a thin ground only the upper half is one piece.
                for (int y = Math.max(BOTTOM + (floor - BOTTOM >> 1), floor - 24); y < floor + 40; y++) {
                    assertEquals(move + " at " + y, y + move.shift(), move.moved(y));
                    assertEquals(move + " at " + y, y, move.source(y + move.shift()));
                }
            }
        }
    }

    @Test
    public void aBlockIsShownWhereItWentUnlessTheColumnBecameShorter() {
        ColumnMove longer = new ColumnMove(BOTTOM, 72, 31);
        ColumnMove shorter = new ColumnMove(BOTTOM, 72, -31);
        for (int y = BOTTOM; y < 100; y++) {
            assertEquals(y, longer.source(longer.moved(y)));
            assertEquals(y, shorter.moved(shorter.source(y)));
        }
    }

    @Test
    public void nextColumnsWithNearlyTheSameShiftMoveNearlyAlike() {
        for (int shift = -60; shift < 60; shift++) {
            ColumnMove one = new ColumnMove(BOTTOM, 72, shift);
            ColumnMove next = new ColumnMove(BOTTOM, 72, shift + 1);
            for (int y = BOTTOM; y < 100; y++) {
                assertTrue(Math.abs(one.moved(y) - next.moved(y)) <= 1);
            }
        }
    }

    @Test
    public void groundNeverSinksThroughTheBottom() {
        ColumnMove move = new ColumnMove(BOTTOM, 0, -500);
        assertEquals(-32, move.shift());
        assertEquals(-32, move.ground());
        assertEquals(0, new ColumnMove(BOTTOM, -50, -10).shift());
    }

    @Test
    public void waterOnTheGroundKeepsItsHeight() {
        assertEquals(63, new ColumnMove(BOTTOM, 50, -5).surface(63));
        assertEquals(63, new ColumnMove(BOTTOM, 50, 9).surface(63));
        assertEquals(70, new ColumnMove(BOTTOM, 50, 20).surface(63));
        assertEquals(45, new ColumnMove(BOTTOM, 50, -5).surface(50));
    }
}
