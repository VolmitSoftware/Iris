package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.cache.HeapBytes;

import java.util.Arrays;
import java.util.function.IntPredicate;

public final class Terrain3DColumn implements Terrain3DFragmentFilter.Density {
    /** Marks an unshaped column with a single span from 0. A shaped one has no array at all. */
    private static final int[] UNSHAPED = new int[0];

    private final double baseHeight;
    private final int minY;
    // The top of a single span from 0. Beside an array of boundaries, 1 for a shaped column and 0 for an unshaped one.
    private final int top;
    private final int[] boundaries;

    Terrain3DColumn(double baseHeight, int minY, boolean shaped, int[] boundaries) {
        this(baseHeight, minY, shaped, boundaries, boundaries.length);
    }

    /** Copies the first {@code count} boundaries. */
    Terrain3DColumn(double baseHeight, int minY, boolean shaped, int[] boundaries, int count) {
        this.baseHeight = baseHeight;
        this.minY = minY;
        if (count == 2 && boundaries[0] == 0) {
            this.top = boundaries[1];
            this.boundaries = shaped ? null : UNSHAPED;
        } else {
            this.top = shaped ? 1 : 0;
            this.boundaries = Arrays.copyOf(boundaries, count);
        }
    }

    /** A single span from 0 to {@code top}. */
    Terrain3DColumn(double baseHeight, int minY, boolean shaped, int top) {
        this.baseHeight = baseHeight;
        this.minY = minY;
        this.top = top;
        this.boundaries = shaped ? null : UNSHAPED;
    }

    public static Terrain3DColumn unshaped(double baseHeight, int height) {
        int top = Math.clamp(Math.round(baseHeight), 0, height - 1);
        return new Terrain3DColumn(baseHeight, top + 1, false, top);
    }

    public static Terrain3DColumn fromOccupancy(double baseHeight, int height, IntPredicate solid) {
        if (height < 1) {
            throw new IllegalArgumentException("Terrain column height must be positive");
        }
        int[] spans = new int[height + 1];
        int count = 0;
        boolean occupied = false;
        for (int y = 0; y < height; y++) {
            boolean next = solid.test(y);
            if (next && !occupied) {
                spans[count++] = y;
            } else if (!next && occupied) {
                spans[count++] = y - 1;
            }
            occupied = next;
        }
        if (occupied) {
            spans[count++] = height - 1;
        }
        return count == 0 ? new Terrain3DColumn(baseHeight, 0, true, -1)
                : new Terrain3DColumn(baseHeight, 0, true, spans, count);
    }

    public long retainedBytes() {
        long bytes = HeapBytes.object(Double.BYTES + 2L * Integer.BYTES + HeapBytes.REFERENCE);
        return single() ? bytes : bytes + HeapBytes.of(boundaries);
    }

    private boolean single() {
        return boundaries == null || boundaries == UNSHAPED;
    }

    private int boundary(int index) {
        if (!single()) {
            return boundaries[index];
        }
        return switch (index) {
            case 0 -> 0;
            case 1 -> top;
            default -> throw new ArrayIndexOutOfBoundsException("Index " + index + " out of bounds for length 2");
        };
    }

    public double baseHeight() {
        return baseHeight;
    }

    public int topY() {
        return single() ? top : boundaries[boundaries.length - 1];
    }

    public int minY() {
        return minY;
    }

    public boolean shaped() {
        return boundaries == null || boundaries != UNSHAPED && top != 0;
    }

    public int spanCount() {
        return single() ? 1 : boundaries.length / 2;
    }

    public int floor(int span) {
        return boundary(span * 2 + 1);
    }

    public int ceiling(int span) {
        return boundary(span * 2);
    }

    public boolean isSolid(int y) {
        return surfaceY(y) >= 0;
    }

    public int highestSolidY(int maximumY) {
        if (single()) {
            return maximumY < 0 ? -1 : Math.min(maximumY, top);
        }
        for (int index = boundaries.length - 2; index >= 0; index -= 2) {
            if (maximumY >= boundaries[index]) {
                return Math.min(maximumY, boundaries[index + 1]);
            }
        }
        return -1;
    }

    public int surfaceY(int y) {
        if (single()) {
            return y < 0 || y > top ? -1 : top;
        }
        for (int index = 0; index < boundaries.length; index += 2) {
            if (y < boundaries[index]) {
                return -1;
            }
            if (y <= boundaries[index + 1]) {
                return boundaries[index + 1];
            }
        }
        return -1;
    }

    /**
     * Whether a height lies in the open or within the top two blocks of the ground below it.
     */
    public boolean isSurface(int y) {
        if (y < minY) {
            return false;
        }
        if (!isSolid(y)) {
            return true;
        }
        int surface = surfaceY(y);
        return surface >= y && surface - y < 2;
    }

    public int nearestSurfaceY(int y) {
        if (single()) {
            return top;
        }
        int nearest = boundaries[1];
        long distance = Math.abs((long) nearest - y);
        for (int index = 3; index < boundaries.length; index += 2) {
            long candidateDistance = Math.abs((long) boundaries[index] - y);
            if (candidateDistance < distance) {
                nearest = boundaries[index];
                distance = candidateDistance;
            }
        }
        return nearest;
    }

    public Terrain3DColumn displaced(int offset, int height) {
        if (height < 1) {
            throw new IllegalArgumentException("Terrain column height must be positive");
        }
        if (offset == 0) {
            return this;
        }
        double displacedBase = Math.clamp(baseHeight + offset, 0D, height - 1D);
        int displacedMinY = Math.clamp((long) minY + offset, 0, height);
        if (single()) {
            long displacedTop = (long) top + offset;
            return displacedTop < 0L ? unshaped(displacedBase, height)
                    : new Terrain3DColumn(displacedBase, displacedMinY, shaped(), (int) Math.min(height - 1L, displacedTop));
        }
        int[] displaced = new int[boundaries.length];
        int count = 0;
        for (int index = 0; index < boundaries.length; index += 2) {
            long minimum = index == 0 && boundaries[index] == 0 ? 0L : (long) boundaries[index] + offset;
            long maximum = (long) boundaries[index + 1] + offset;
            if (minimum >= height || maximum < 0L) {
                continue;
            }
            displaced[count++] = (int) Math.max(0L, minimum);
            displaced[count++] = (int) Math.min(height - 1L, maximum);
        }
        return count == 0 ? unshaped(displacedBase, height)
                : new Terrain3DColumn(displacedBase, displacedMinY, shaped(), displaced, count);
    }

    @Override
    public boolean equals(Object value) {
        return this == value || value instanceof Terrain3DColumn other
                && Double.compare(baseHeight, other.baseHeight) == 0
                && minY == other.minY && top == other.top && single() == other.single()
                && Arrays.equals(boundaries, other.boundaries);
    }

    @Override
    public int hashCode() {
        int result = Double.hashCode(baseHeight);
        result = 31 * result + minY;
        result = 31 * result + Boolean.hashCode(shaped());
        return 31 * result + (single() ? 961 + top : Arrays.hashCode(boundaries));
    }
}
