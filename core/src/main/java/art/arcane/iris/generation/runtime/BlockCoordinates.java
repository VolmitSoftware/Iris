package art.arcane.iris.generation.runtime;

/** Stream sample coordinates as the block column that holds them. */
final class BlockCoordinates {
    private BlockCoordinates() {
    }

    static int block(double coordinate) {
        if (!Double.isFinite(coordinate)) {
            throw new IllegalArgumentException("Generation coordinate must be finite");
        }
        return (int) Math.floor(coordinate);
    }
}
