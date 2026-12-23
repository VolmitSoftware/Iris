package art.arcane.iris.probe.cave.view;

/**
 * A textured parallelogram inside a block cell. {@code origin} is its top left corner seen from the front, {@code right} and
 * {@code down} its edges, and {@code uv} the texture coordinates of the top left, top right and bottom left corners.
 */
record BlockQuad(double[] origin, double[] right, double[] down, double[] normal, double[] uv, BlockTexture texture, int tint, boolean flat) {
    /** The cell face this quad covers completely, or -1. Faces are down, up, north, south, west, east. */
    int coveredFace() {
        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(normal[axis]) < 0.999D) {
                continue;
            }
            double plane = normal[axis] > 0D ? 1D : 0D;
            if (Math.abs(origin[axis] - plane) > 1.0E-4D) {
                return -1;
            }
            double area = 1D;
            for (int other = 0; other < 3; other++) {
                if (other != axis) {
                    area *= Math.abs(right[other]) + Math.abs(down[other]);
                }
            }
            return area < 0.999D ? -1 : face(axis, normal[axis] > 0D);
        }
        return -1;
    }

    static int face(int axis, boolean positive) {
        return switch (axis) {
            case 0 -> positive ? 5 : 4;
            case 1 -> positive ? 1 : 0;
            default -> positive ? 3 : 2;
        };
    }

    /** Distance along the ray to the front of this quad, or a negative number. The hit's edge fractions go to {@code edges}. */
    double hit(double ox, double oy, double oz, double dx, double dy, double dz, double[] edges) {
        double facing = dx * normal[0] + dy * normal[1] + dz * normal[2];
        if (facing > -1.0E-9D) {
            return -1D;
        }
        double distance = ((origin[0] - ox) * normal[0] + (origin[1] - oy) * normal[1] + (origin[2] - oz) * normal[2]) / facing;
        double x = ox + dx * distance - origin[0];
        double y = oy + dy * distance - origin[1];
        double z = oz + dz * distance - origin[2];
        double across = (x * right[0] + y * right[1] + z * right[2]) / (right[0] * right[0] + right[1] * right[1] + right[2] * right[2]);
        double along = (x * down[0] + y * down[1] + z * down[2]) / (down[0] * down[0] + down[1] * down[1] + down[2] * down[2]);
        if (across < -1.0E-6D || across > 1.000001D || along < -1.0E-6D || along > 1.000001D) {
            return -1D;
        }
        edges[0] = across;
        edges[1] = along;
        return distance;
    }

    int pixel(double across, double along) {
        return texture.sample(uv[0] + across * (uv[2] - uv[0]) + along * (uv[4] - uv[0]), uv[1] + across * (uv[3] - uv[1]) + along * (uv[5] - uv[1]));
    }
}
