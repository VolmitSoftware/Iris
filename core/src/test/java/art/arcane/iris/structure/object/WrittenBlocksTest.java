package art.arcane.iris.structure.object;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WrittenBlocksTest {
    private static final int[] COORDINATES = {0, 1, -1, 15, 256, 4096, 1 << 20, 1 << 21, 1 << 26, -(1 << 21),
            Integer.MAX_VALUE, Integer.MIN_VALUE};

    @Test
    public void onlyTheWrittenPositionsAreHeld() {
        for (int seed = 0; seed < 20; seed++) {
            Random random = new Random(seed);
            WrittenBlocks written = new WrittenBlocks();
            Set<List<Integer>> expected = new HashSet<>();
            for (int count = 0; count < 200; count++) {
                List<Integer> position = List.of(any(random), any(random), any(random));
                written.add(position.get(0), position.get(1), position.get(2));
                expected.add(position);
            }
            for (int x : COORDINATES) {
                for (int y : COORDINATES) {
                    for (int z : COORDINATES) {
                        assertEquals(expected.contains(List.of(x, y, z)), written.contains(x, y, z));
                    }
                }
            }
        }
    }

    @Test
    public void positionsTwoMillionBlocksApartAreNotTheSame() {
        WrittenBlocks written = new WrittenBlocks();
        written.add(5, 70, -3);
        assertTrue(written.contains(5, 70, -3));
        assertFalse(written.contains(5 + (1 << 21), 70, -3));
        assertFalse(written.contains(5, 70 + (1 << 21), -3));
        assertFalse(written.contains(5, 70, -3 - (1 << 21)));
        assertFalse(written.contains(-3, 70, 5));
    }

    private static int any(Random random) {
        return COORDINATES[random.nextInt(COORDINATES.length)];
    }
}
