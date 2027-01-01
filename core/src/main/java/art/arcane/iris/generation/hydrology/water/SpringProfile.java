package art.arcane.iris.generation.hydrology.water;

/** The small basin at the head of a stream and the run of water leaving it. Also exported to Studio. */
public final class SpringProfile {
    /** Distance is measured along the channel. Shape is a single draw in [0, 1) for the whole spring. */
    public static double minimumHalfWidth(double distance, double growth, double shape, double waterShare, double limit) {
        if (distance >= growth) {
            return 0.0;
        }
        double radius = 1.95 + 0.45 * shape;
        double throat = 1.25 + 0.15 * (1.0 - shape);
        double t = Math.min(1.0, distance / (4.0 + 2.0 * shape));
        double water = radius + (throat - radius) * t * t * (3.0 - 2.0 * t);
        // Yield to the tier's normal width, even when the pack asks for a very thin stream.
        double fade = Math.min(1.0, 2.0 * (1.0 - distance / growth));
        // A wide, mostly dry riverbed must not cut a valley just to fit a spring.
        return Math.min(limit, water / Math.max(0.5, waterShare)) * fade;
    }
}
