package art.arcane.iris.structure.object;

/** Where the generated water lies, for placement that must sit on, beside or away from it. */
public interface WaterSurface {
    int dimensionFluidHeight();

    double waterHeadAt(int x, int z);

    WaterColumn waterColumnAt(int x, int z);

    boolean hasWaterOrShore(int x, int z);
}
