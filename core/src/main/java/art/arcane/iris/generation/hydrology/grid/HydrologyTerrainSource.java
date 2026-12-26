package art.arcane.iris.generation.hydrology.grid;

public interface HydrologyTerrainSource {
    void sample(int[] xs, int[] zs, HydrologySampleBuffer out, boolean baseOnly);

    /** World Y of the lowest block, where heights start to count. */
    default int worldBottom() {
        return 0;
    }

    default CavePassages passages() {
        return CavePassages.NONE;
    }

    default ClosedGround closed() {
        return ClosedGround.NONE;
    }
}
