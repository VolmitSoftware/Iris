package art.arcane.iris.generation.hydrology.grid;

public interface HydrologyTerrainSource {
    void sample(int[] xs, int[] zs, HydrologySampleBuffer out, boolean baseOnly);

    default CavePassages passages() {
        return CavePassages.NONE;
    }

    default ClosedGround closed() {
        return ClosedGround.NONE;
    }
}
