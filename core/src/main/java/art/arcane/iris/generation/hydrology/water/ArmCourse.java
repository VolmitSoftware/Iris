package art.arcane.iris.generation.hydrology.water;

/** The points of a planned sea arm from the sea inland, and the box around them. Most waters of a window lie far outside that box. */
final class ArmCourse {
    private final float[] xs;
    private final float[] zs;
    private final float[] widths;
    private final float[] distance;
    private final float minX;
    private final float minZ;
    private final float maxX;
    private final float maxZ;
    private final float widest;

    ArmCourse(float[] xs, float[] zs, float[] widths, float[] distance) {
        this.xs = xs;
        this.zs = zs;
        this.widths = widths;
        this.distance = distance;
        float lowX = Float.POSITIVE_INFINITY;
        float lowZ = Float.POSITIVE_INFINITY;
        float highX = Float.NEGATIVE_INFINITY;
        float highZ = Float.NEGATIVE_INFINITY;
        float width = 0f;
        for (int point = 0; point < xs.length; point++) {
            lowX = Math.min(lowX, xs[point]);
            lowZ = Math.min(lowZ, zs[point]);
            highX = Math.max(highX, xs[point]);
            highZ = Math.max(highZ, zs[point]);
            width = Math.max(width, widths[point]);
        }
        minX = lowX;
        minZ = lowZ;
        maxX = highX;
        maxZ = highZ;
        widest = width;
    }

    /** The distance along the arm up to which it runs into a circle around another water, or 0. */
    float blocked(float x, float z, float radius) {
        float farthest = widest + radius;
        float outsideX = Math.max(0f, Math.max(minX - x, x - maxX));
        float outsideZ = Math.max(0f, Math.max(minZ - z, z - maxZ));
        if (outsideX * outsideX + outsideZ * outsideZ >= farthest * farthest) {
            return 0f;
        }
        for (int point = xs.length - 1; point >= 0; point--) {
            float gap = widths[point] + radius;
            float dx = xs[point] - x;
            float dz = zs[point] - z;
            if (dx * dx + dz * dz < gap * gap) {
                return distance[point] + radius + widths[point];
            }
        }
        return 0f;
    }
}
