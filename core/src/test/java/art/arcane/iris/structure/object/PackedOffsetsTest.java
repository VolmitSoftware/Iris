package art.arcane.iris.structure.object;

import org.junit.Test;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class PackedOffsetsTest {
    private static final Map<Long, Class<?>> STORAGE_BY_SPAN = new LinkedHashMap<>();

    static {
        STORAGE_BY_SPAN.put(0L, byte[].class);
        STORAGE_BY_SPAN.put(255L, byte[].class);
        STORAGE_BY_SPAN.put(256L, char[].class);
        STORAGE_BY_SPAN.put(65_535L, char[].class);
        STORAGE_BY_SPAN.put(65_536L, int[].class);
        STORAGE_BY_SPAN.put((long) Integer.MAX_VALUE, int[].class);
        STORAGE_BY_SPAN.put((long) Integer.MAX_VALUE - Integer.MIN_VALUE, int[].class);
    }

    @Test
    public void everySpanKeepsItsOffsetsInTheNarrowestStorage() {
        STORAGE_BY_SPAN.forEach((span, storage) -> {
            for (long lowest : new long[]{Integer.MIN_VALUE, -40_000L, -200L, -1L, 0L, 90L, Integer.MAX_VALUE - span}) {
                if (lowest < Integer.MIN_VALUE || lowest + span > Integer.MAX_VALUE) {
                    continue;
                }
                int[] wide = {(int) (lowest + span), (int) lowest, (int) (lowest + span / 2), (int) lowest};
                int[] near = {-3, 4, 0, -3};
                assertOffsets(wide, near, near, storage);
                assertOffsets(near, wide, near, storage);
                assertOffsets(near, near, wide, storage);
            }
        });
    }

    @Test
    public void axesFarApartStillFitBytes() {
        assertOffsets(new int[]{Integer.MIN_VALUE, Integer.MIN_VALUE + 255}, new int[]{Integer.MAX_VALUE, Integer.MAX_VALUE - 255},
                new int[]{-128, 127}, byte[].class);
    }

    @Test
    public void laterChangesToTheSourceArraysDoNotShow() {
        int[] x = {1, -2};
        int[] y = {3, -4};
        int[] z = {5, -6};
        int[] triples = {1, 3, 5, -2, -4, -6};
        PackedOffsets axes = PackedOffsets.of(x, y, z);
        PackedOffsets cells = PackedOffsets.ofTriples(triples);
        x[0] = y[0] = z[0] = triples[0] = triples[1] = triples[2] = 99;

        for (PackedOffsets packed : new PackedOffsets[]{axes, cells}) {
            assertEquals(1, packed.x(0));
            assertEquals(3, packed.y(0));
            assertEquals(5, packed.z(0));
        }
    }

    @Test
    public void noCellsShareOneInstance() {
        assertSame(PackedOffsets.NONE, PackedOffsets.of(new int[0], new int[0], new int[0]));
        assertSame(PackedOffsets.NONE, PackedOffsets.ofTriples(new int[0]));
        assertEquals(0, PackedOffsets.NONE.count());
    }

    private static void assertOffsets(int[] x, int[] y, int[] z, Class<?> storage) {
        int[] triples = new int[x.length * 3];
        for (int cell = 0; cell < x.length; cell++) {
            triples[cell * 3] = x[cell];
            triples[cell * 3 + 1] = y[cell];
            triples[cell * 3 + 2] = z[cell];
        }
        for (PackedOffsets packed : new PackedOffsets[]{PackedOffsets.of(x, y, z), PackedOffsets.ofTriples(triples)}) {
            assertEquals(x.length, packed.count());
            for (int cell = 0; cell < x.length; cell++) {
                assertEquals(x[cell], packed.x(cell));
                assertEquals(y[cell], packed.y(cell));
                assertEquals(z[cell], packed.z(cell));
            }
            assertEquals(storage, storage(packed));
        }
    }

    /** The type of the one array that is set. */
    static Class<?> storage(PackedOffsets packed) {
        Class<?> found = null;
        for (Field field : PackedOffsets.class.getDeclaredFields()) {
            if (!field.getType().isArray()) {
                continue;
            }
            field.setAccessible(true);
            try {
                if (field.get(packed) != null) {
                    assertEquals("one array", null, found);
                    found = field.getType();
                }
            } catch (IllegalAccessException denied) {
                throw new AssertionError(denied);
            }
        }
        return found;
    }
}
