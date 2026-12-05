package art.arcane.iris.structure.object;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

/** The generated terrain surface a structure or object is placed onto. */
public interface TerrainSurface {
    /** Whether terrain can be sampled at all; an engine without an active generation complex cannot answer. */
    boolean samplesTerrain();

    int hostSurfaceHeight(int x, int z, boolean ignoreFluid);

    double terrainHeightAt(double x, double z);

    double slopeAt(int x, int z);

    NativeBlockState rockAt(int x, int z);

    boolean hasBedrockFloor();
}
