package art.arcane.iris.world.boat;

/**
 * One tick of a boat as the server sees it. The position is the bottom centre of the hull.
 *
 * @param steering     1 while the driver paddles forward, -1 backward, 0 otherwise
 * @param latencyTicks how many ticks the driver's client runs ahead of this frame
 */
public record BoatFrame(double x, double y, double z, double width, double height, float yaw,
                        BoatState state, int steering, boolean jumping, int latencyTicks) {
    double minX() {
        return x - width / 2;
    }

    double maxX() {
        return x + width / 2;
    }

    double maxY() {
        return y + height;
    }

    double minZ() {
        return z - width / 2;
    }

    double maxZ() {
        return z + width / 2;
    }
}
