package art.arcane.iris.generation.land;

import java.util.Arrays;

/** Places along a border that each pull the ground around them by some blocks. */
final class BorderPoints {
    static final BorderPoints NONE = new BorderPoints();

    private int size;
    private int[] places = new int[0];
    private double[] pulls = new double[0];

    /** @param border how many blocks the pull reaches */
    void add(int blockX, int blockZ, int land, int border, double pull) {
        if (size == pulls.length) {
            int room = Math.max(size * 2, 16);
            places = Arrays.copyOf(places, room * 4);
            pulls = Arrays.copyOf(pulls, room);
        }
        places[size * 4] = blockX;
        places[size * 4 + 1] = blockZ;
        places[size * 4 + 2] = land;
        places[size * 4 + 3] = border;
        pulls[size++] = pull;
    }

    /** Takes over the points between two corners, which both count. */
    void add(BorderPoints others, int minX, int minZ, int maxX, int maxZ) {
        for (int point = 0; point < others.size; point++) {
            int blockX = others.x(point);
            int blockZ = others.z(point);
            if (blockX >= minX && blockX <= maxX && blockZ >= minZ && blockZ <= maxZ) {
                add(blockX, blockZ, others.land(point), others.border(point), others.pull(point));
            }
        }
    }

    int size() {
        return size;
    }

    int x(int point) {
        return places[point * 4];
    }

    int z(int point) {
        return places[point * 4 + 1];
    }

    int land(int point) {
        return places[point * 4 + 2];
    }

    int border(int point) {
        return places[point * 4 + 3];
    }

    double pull(int point) {
        return pulls[point];
    }

    int bytes() {
        return pulls.length * 24;
    }
}
