package art.arcane.iris.generation.mantle;

import art.arcane.iris.structure.object.IObjectPlacer;
import org.jetbrains.annotations.Nullable;

/**
 * The open run of one cave column. Heights count from the bottom of the world like a cave anchor, so 0 is the lowest
 * block of the world. {@code floorY} is the lowest open cell and {@code ceilingY} the highest, with rock directly below
 * and above them. Water and lava count as open, which puts the floor of a pool on its bed and not on its surface.
 */
public record CaveRoom(int floorY, int ceilingY) {
    public static final int REACH = 256;

    /** Open blocks between floor and ceiling. */
    public int height() {
        return ceilingY - floorY + 1;
    }

    /**
     * Measures the column through a cave anchor, in an authored gallery or an ordinary cave, and returns null when the
     * cell is rock. Blocks of objects already placed there count as rock. It reads only the anchor's own column, so it
     * is safe at chunk borders, and stops {@link #REACH} blocks from the anchor both ways: a taller room comes back
     * higher than REACH, but not at its full height.
     */
    public static @Nullable CaveRoom measure(IObjectPlacer placer, int x, int y, int z) {
        if (!placer.isCarved(x, y, z)) {
            return null;
        }
        int floorY = y;
        while (floorY > 0 && y - floorY < REACH && placer.isCarved(x, floorY - 1, z)) {
            floorY--;
        }
        int ceilingY = y;
        while (ceilingY - y < REACH && placer.isCarved(x, ceilingY + 1, z)) {
            ceilingY++;
        }
        return new CaveRoom(floorY, ceilingY);
    }
}
