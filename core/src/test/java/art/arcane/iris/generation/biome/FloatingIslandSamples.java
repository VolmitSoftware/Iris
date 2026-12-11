package art.arcane.iris.generation.biome;

/** Builds island samples for tests outside this package. */
public final class FloatingIslandSamples {
    private FloatingIslandSamples() {
    }

    public static FloatingIslandSample of(IrisFloatingChildBiomes entry, int baseY, boolean[] solidMask) {
        int topIdx = -1;
        int solidCount = 0;
        for (int k = 0; k < solidMask.length; k++) {
            if (solidMask[k]) {
                topIdx = k;
                solidCount++;
            }
        }
        return FloatingIslandSample.constructForTest(entry, baseY, solidMask.length, topIdx, solidCount, solidMask, null);
    }
}
