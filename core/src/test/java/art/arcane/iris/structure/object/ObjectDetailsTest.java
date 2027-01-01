package art.arcane.iris.structure.object;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ObjectDetailsTest {
    @Test
    public void bakedClearedPositionsAreIndependentAndKeepOrderAndDuplicates() {
        IrisBlockVector first = new IrisBlockVector(Short.MIN_VALUE, -1, Short.MAX_VALUE);
        IrisBlockVector last = new IrisBlockVector(29, 62, -91);
        List<IrisBlockVector> original = List.of(first, last, last, first);
        List<IrisBlockVector> input = new ArrayList<>(original);
        ObjectDetails baked = ObjectDetails.baked(null, Map.of(), input, List.of(), false);
        ObjectDetails direct = new ObjectDetails(null, Map.of(), input, List.of(), false);
        input.clear();
        assertTrue(baked.clearedBytes() < direct.clearedBytes());
        assertSame(first, direct.cleared().getFirst());
        List<IrisBlockVector> cells = baked.cleared();
        assertNotSame(first, cells.getFirst());
        assertEquals(original, cells);
        var iterator = cells.iterator();
        IrisBlockVector saved = iterator.next();
        assertNotSame(saved, iterator.next());
        assertEquals(first, saved);
        saved.setZ(0);
        assertEquals(first, cells.getFirst());
        assertThrows(UnsupportedOperationException.class, () -> cells.set(0, last));
        assertThrows(IndexOutOfBoundsException.class, () -> cells.get(Integer.MAX_VALUE));
        assertThrows(NullPointerException.class, () -> ObjectDetails.baked(null, Map.of(), Arrays.asList(first, null), List.of(), false));
    }

    @Test
    public void unrepresentableCoordinatesRemainExactOnEveryAxis() {
        for (double value : new double[]{-0.0, -0.25, -32769, 32768, 1e11, Double.NaN}) {
            for (IrisBlockVector cell : List.of(new IrisBlockVector(value, 1, 8),
                    new IrisBlockVector(3, value, 8), new IrisBlockVector(3, 1, value))) {
                var original = List.of(new IrisBlockVector(3, 1, 8), cell);
                IrisBlockVector last = ObjectDetails.baked(null, Map.of(), original, List.of(), false).cleared().getLast();
                assertEquals(Double.doubleToLongBits(cell.getX()), Double.doubleToLongBits(last.getX()));
                assertEquals(Double.doubleToLongBits(cell.getY()), Double.doubleToLongBits(last.getY()));
                assertEquals(Double.doubleToLongBits(cell.getZ()), Double.doubleToLongBits(last.getZ()));
            }
        }
    }
}
