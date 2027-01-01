package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.cache.HeapBytes;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class Terrain3DColumnTest {
    @Test
    public void occupancyPreservesCavitiesAndIsolatedBlocks() {
        Terrain3DColumn column = Terrain3DColumn.fromOccupancy(7, 9,
                y -> y < 3 || y == 5 || y >= 7);
        assertEquals(3, column.spanCount());
        assertEquals(8, column.topY());
        assertEquals(2, column.surfaceY(1));
        assertEquals(5, column.surfaceY(5));
        assertFalse(column.isSolid(3));
        assertFalse(column.isSolid(6));
        assertTrue(column.isSolid(8));
    }

    @Test
    public void surfaceIsOpenSpaceAndTheTopTwoBlocksOfEachShelfAboveTheLowestOpening() {
        Terrain3DColumn column = new Terrain3DColumn(20D, 6, true, new int[]{0, 5, 9, 14});

        for (int y = 0; y < 20; y++) {
            boolean open = y > 5 && y < 9 || y > 14;
            assertEquals("y=" + y, open || y == 13 || y == 14, column.isSurface(y));
        }
    }

    @Test
    public void emptyOccupancyHasNoSurface() {
        Terrain3DColumn column = Terrain3DColumn.fromOccupancy(3, 9, y -> false);
        assertEquals(-1, column.topY());
        assertEquals(-1, column.highestSolidY(8));
        assertFalse(column.isSolid(0));
    }

    @Test
    public void displacementPreservesCavitiesAndUpperShelvesWhileKeepingBedrockGrounded() {
        Terrain3DColumn original = new Terrain3DColumn(40D, 25, true, new int[]{0, 30, 36, 42, 50, 54});
        Terrain3DColumn shifted = original.displaced(10, 128);

        assertEquals(50D, shifted.baseHeight(), 0D);
        assertEquals(64, shifted.topY());
        assertEquals(35, shifted.minY());
        assertEquals(3, shifted.spanCount());
        assertTrue(shifted.isSolid(0));
        assertTrue(shifted.isSolid(40));
        assertFalse(shifted.isSolid(41));
        assertFalse(shifted.isSolid(45));
        assertTrue(shifted.isSolid(46));
        assertTrue(shifted.isSolid(52));
        assertFalse(shifted.isSolid(53));
        assertTrue(shifted.isSolid(60));
        assertEquals(54, original.topY());
        assertSame(original, original.displaced(0, 128));
    }

    @Test
    public void loweringTerrainClipsOnlySpansOutsideTheWorld() {
        Terrain3DColumn original = new Terrain3DColumn(40D, 25, true, new int[]{0, 30, 36, 42, 50, 54});
        Terrain3DColumn shifted = original.displaced(-38, 128);

        assertEquals(2, shifted.spanCount());
        assertEquals(0, shifted.ceiling(0));
        assertEquals(4, shifted.floor(0));
        assertEquals(12, shifted.ceiling(1));
        assertEquals(16, shifted.floor(1));
        assertFalse(shifted.isSolid(8));
    }

    @Test
    public void upwardDisplacementClipsTheWorldCeilingWithoutCreatingAnEmptyColumn() {
        Terrain3DColumn column = new Terrain3DColumn(40D, 25, true, new int[]{0, 30, 36, 42});
        Terrain3DColumn shifted = column.displaced(100, 128);
        assertEquals(127, shifted.topY());
        assertEquals(1, shifted.spanCount());
        assertTrue(shifted.isSolid(0));
        assertTrue(shifted.isSolid(127));
        assertEquals(0, column.displaced(-100, 128).topY());
    }

    @Test
    public void everyQueryMatchesTheListOfBoundaries() {
        for (int[] boundaries : shapes()) {
            for (boolean shaped : new boolean[]{true, false}) {
                for (int minY : new int[]{Integer.MIN_VALUE, -3, 0, 12, Integer.MAX_VALUE}) {
                    Boundaries expected = new Boundaries(40.625D, minY, shaped, boundaries);
                    expected.check(new Terrain3DColumn(40.625D, minY, shaped, boundaries));
                }
            }
        }
    }

    @Test
    public void displacementMatchesTheListOfBoundaries() {
        for (int[] boundaries : shapes()) {
            for (boolean shaped : new boolean[]{true, false}) {
                Boundaries original = new Boundaries(40.625D, 25, shaped, boundaries);
                Terrain3DColumn column = new Terrain3DColumn(40.625D, 25, shaped, boundaries);
                for (int offset : new int[]{Integer.MIN_VALUE, -130, -41, -1, 1, 7, 90, Integer.MAX_VALUE}) {
                    for (int height : new int[]{1, 128, 4064}) {
                        original.displaced(offset, height).check(column.displaced(offset, height));
                    }
                }
                original.check(column);
            }
        }
    }

    @Test
    public void equalityAndHashesSeeEveryPartOfAColumn() {
        List<Boundaries> parts = new ArrayList<>();
        for (double baseHeight : new double[]{0D, -0D, 40.625D}) {
            for (int minY : new int[]{0, 1}) {
                for (boolean shaped : new boolean[]{true, false}) {
                    for (int[] boundaries : new int[][]{{}, {0}, {1}, {0, 0}, {0, 1}, {1, 1}, {0, -1}, {0, 5, 9, 9}, {0, 5, 9, 10}}) {
                        parts.add(new Boundaries(baseHeight, minY, shaped, boundaries));
                    }
                }
            }
        }
        for (Boundaries left : parts) {
            for (Boundaries right : parts) {
                if (left == right) {
                    assertEquals(left.column(), right.column());
                    assertEquals(left.hash(), right.column().hashCode());
                } else {
                    assertNotEquals(left.column(), right.column());
                }
            }
        }
    }

    @Test
    public void laterChangesOfTheArrayDoNotReachTheColumn() {
        for (int[] boundaries : new int[][]{{0, 30}, {4, 30}, {0, 30, 36, 42}}) {
            int[] passed = boundaries.clone();
            Terrain3DColumn whole = new Terrain3DColumn(40D, 25, true, passed);
            Terrain3DColumn part = new Terrain3DColumn(40D, 25, true, passed, 2);
            Arrays.fill(passed, 99);

            new Boundaries(40D, 25, true, boundaries).check(whole);
            new Boundaries(40D, 25, true, Arrays.copyOf(boundaries, 2)).check(part);
        }
    }

    @Test
    public void incompleteBoundariesFailWhereTheyAreRead() {
        assertThrows(NullPointerException.class, () -> new Terrain3DColumn(40D, 25, true, null));
        Terrain3DColumn empty = new Terrain3DColumn(40D, 25, false, new int[0]);
        assertEquals(0, empty.spanCount());
        assertFalse(empty.shaped());
        assertThrows(ArrayIndexOutOfBoundsException.class, empty::topY);
        Terrain3DColumn open = new Terrain3DColumn(40D, 25, true, new int[]{0});
        assertEquals(0, open.spanCount());
        assertTrue(open.shaped());
        assertThrows(ArrayIndexOutOfBoundsException.class, () -> open.surfaceY(0));
    }

    @Test
    public void onlyColumnsWithMoreThanTheGroundRetainAnArray() {
        long single = HeapBytes.object(Double.BYTES + 2L * Integer.BYTES + HeapBytes.REFERENCE);

        assertEquals(single, Terrain3DColumn.unshaped(40D, 128).retainedBytes());
        assertEquals(single, new Terrain3DColumn(40D, 25, true, new int[]{0, 30}).retainedBytes());
        assertEquals(single, Terrain3DColumn.fromOccupancy(3, 9, y -> false).retainedBytes());
        assertEquals(single, Terrain3DColumn.unshaped(40D, 128).displaced(9, 128).retainedBytes());
        assertEquals(single + HeapBytes.ints(2L), new Terrain3DColumn(40D, 25, true, new int[]{4, 30}).retainedBytes());
        assertEquals(single + HeapBytes.ints(4L), new Terrain3DColumn(40D, 25, true, new int[]{0, 30, 36, 42}).retainedBytes());
    }

    private static List<int[]> shapes() {
        int[] edges = {Integer.MIN_VALUE, -70, -1, 0, 1, 40, 127, Integer.MAX_VALUE - 1, Integer.MAX_VALUE};
        List<int[]> shapes = new ArrayList<>();
        for (int ceiling : edges) {
            for (int floor : edges) {
                shapes.add(new int[]{ceiling, floor});
            }
        }
        Random random = new Random(40961L);
        for (int index = 0; index < 200; index++) {
            int[] boundaries = new int[2 + 2 * random.nextInt(6)];
            int y = random.nextInt(4) == 0 ? random.nextInt(21) - 10 : 0;
            for (int boundary = 0; boundary < boundaries.length; boundary++) {
                boundaries[boundary] = y;
                y += (boundary & 1) == 0 ? random.nextInt(20) : 2 + random.nextInt(20);
            }
            shapes.add(boundaries);
        }
        return shapes;
    }

    /** A column as a plain list of boundaries, with every query written as a loop over it. */
    private record Boundaries(double baseHeight, int minY, boolean shaped, int[] list) {
        private Terrain3DColumn column() {
            return new Terrain3DColumn(baseHeight, minY, shaped, list);
        }

        private void check(Terrain3DColumn actual) {
            assertEquals(baseHeight, actual.baseHeight(), 0D);
            assertEquals(minY, actual.minY());
            assertEquals(shaped, actual.shaped());
            assertEquals(list[list.length - 1], actual.topY());
            assertEquals(list.length / 2, actual.spanCount());
            for (int span = 0; span < list.length / 2; span++) {
                assertEquals(list[span * 2], actual.ceiling(span));
                assertEquals(list[span * 2 + 1], actual.floor(span));
            }
            for (int span : new int[]{-1, list.length / 2}) {
                assertThrows(ArrayIndexOutOfBoundsException.class, () -> actual.ceiling(span));
                assertThrows(ArrayIndexOutOfBoundsException.class, () -> actual.floor(span));
            }
            for (int y : new int[]{Integer.MIN_VALUE, -1, 0, 1, minY - 1, minY, Integer.MAX_VALUE}) {
                checkAt(y, actual);
            }
            for (int boundary : list) {
                for (int y = boundary - 2; y != boundary + 3; y++) {
                    checkAt(y, actual);
                }
            }
            assertEquals(column(), actual);
            assertEquals(hash(), actual.hashCode());
        }

        private void checkAt(int y, Terrain3DColumn actual) {
            int surface = surfaceY(y);
            assertEquals(surface, actual.surfaceY(y));
            assertEquals(surface >= 0, actual.isSolid(y));
            assertEquals(y >= minY && (surface < 0 || surface >= y && surface - y < 2), actual.isSurface(y));
            assertEquals(highestSolidY(y), actual.highestSolidY(y));
            assertEquals(nearestSurfaceY(y), actual.nearestSurfaceY(y));
        }

        private int surfaceY(int y) {
            for (int index = 0; index < list.length; index += 2) {
                if (y < list[index]) {
                    return -1;
                }
                if (y <= list[index + 1]) {
                    return list[index + 1];
                }
            }
            return -1;
        }

        private int highestSolidY(int maximumY) {
            for (int index = list.length - 2; index >= 0; index -= 2) {
                if (maximumY >= list[index]) {
                    return Math.min(maximumY, list[index + 1]);
                }
            }
            return -1;
        }

        private int nearestSurfaceY(int y) {
            int nearest = list[1];
            for (int index = 3; index < list.length; index += 2) {
                if (Math.abs((long) list[index] - y) < Math.abs((long) nearest - y)) {
                    nearest = list[index];
                }
            }
            return nearest;
        }

        private Boundaries displaced(int offset, int height) {
            double base = Math.clamp(baseHeight + offset, 0D, height - 1D);
            List<Integer> kept = new ArrayList<>();
            for (int index = 0; index < list.length; index += 2) {
                long minimum = index == 0 && list[index] == 0 ? 0L : (long) list[index] + offset;
                long maximum = (long) list[index + 1] + offset;
                if (minimum < height && maximum >= 0L) {
                    kept.add((int) Math.max(0L, minimum));
                    kept.add((int) Math.min(height - 1L, maximum));
                }
            }
            if (kept.isEmpty()) {
                int top = Math.clamp(Math.round(base), 0, height - 1);
                return new Boundaries(base, top + 1, false, new int[]{0, top});
            }
            return new Boundaries(base, Math.clamp((long) minY + offset, 0, height), shaped,
                    kept.stream().mapToInt(Integer::intValue).toArray());
        }

        private int hash() {
            int result = 31 * Double.hashCode(baseHeight) + minY;
            return 31 * (31 * result + Boolean.hashCode(shaped)) + Arrays.hashCode(list);
        }
    }
}
