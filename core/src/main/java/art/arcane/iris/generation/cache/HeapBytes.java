package art.arcane.iris.generation.cache;

import com.sun.management.HotSpotDiagnosticMXBean;

import java.lang.management.ManagementFactory;

/**
 * Shallow heap sizes of objects and arrays on the running VM, for caches that report their retained bytes.
 */
public final class HeapBytes {
    private static final long ALIGNMENT = 8L;
    public static final long REFERENCE = vmFlag("UseCompressedOops") ? Integer.BYTES : Long.BYTES;
    public static final long OBJECT_HEADER = vmFlag("UseCompactObjectHeaders") ? 8L
            : vmFlag("UseCompressedClassPointers") ? 12L : 16L;
    private static final long ARRAY_HEADER = align(OBJECT_HEADER + Integer.BYTES);
    public static final long BOXED_LONG = object(Long.BYTES);

    private HeapBytes() {
    }

    /**
     * An object whose declared fields take {@code fieldBytes}.
     */
    public static long object(long fieldBytes) {
        return align(OBJECT_HEADER + Math.max(0L, fieldBytes));
    }

    /**
     * The field bytes of {@code count} reference fields.
     */
    public static long references(long count) {
        return Math.max(0L, count) * REFERENCE;
    }

    public static long array(long length, long elementBytes) {
        return align(ARRAY_HEADER + Math.max(0L, length) * elementBytes);
    }

    public static long longs(long length) {
        return array(length, Long.BYTES);
    }

    public static long doubles(long length) {
        return array(length, Double.BYTES);
    }

    public static long ints(long length) {
        return array(length, Integer.BYTES);
    }

    public static long bytes(long length) {
        return array(length, Byte.BYTES);
    }

    /**
     * An array list of {@code size} elements with its backing array, not counting the elements.
     */
    public static long list(long size) {
        return object(2L * Integer.BYTES + REFERENCE) + array(size, REFERENCE);
    }

    public static long of(boolean[] array) {
        return array == null ? 0L : array(array.length, Byte.BYTES);
    }

    public static long of(byte[] array) {
        return array == null ? 0L : array(array.length, Byte.BYTES);
    }

    public static long of(short[] array) {
        return array == null ? 0L : array(array.length, Short.BYTES);
    }

    public static long of(char[] array) {
        return array == null ? 0L : array(array.length, Character.BYTES);
    }

    public static long of(int[] array) {
        return array == null ? 0L : array(array.length, Integer.BYTES);
    }

    public static long of(long[] array) {
        return array == null ? 0L : array(array.length, Long.BYTES);
    }

    public static long of(float[] array) {
        return array == null ? 0L : array(array.length, Float.BYTES);
    }

    public static long of(double[] array) {
        return array == null ? 0L : array(array.length, Double.BYTES);
    }

    /**
     * The slot array only; the referenced elements are not counted.
     */
    public static long of(Object[] array) {
        return array == null ? 0L : array(array.length, REFERENCE);
    }

    private static long align(long bytes) {
        return (bytes + ALIGNMENT - 1L) & -ALIGNMENT;
    }

    private static boolean vmFlag(String name) {
        try {
            HotSpotDiagnosticMXBean diagnostics = ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
            return diagnostics != null && Boolean.parseBoolean(diagnostics.getVMOption(name).getValue());
        } catch (RuntimeException unknown) {
            return false;
        }
    }
}
