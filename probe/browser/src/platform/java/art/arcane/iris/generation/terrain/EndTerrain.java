package art.arcane.iris.generation.terrain;

/** Browser previews always evaluate the live pack. They have no native device or bundled End kernels. */
abstract class EndTerrain {
    static EndTerrain bind(IrisTerrain3D config, Terrain3DRuntime.Options options,
                           Terrain3DRuntime.NoiseSource density, Terrain3DRuntime.NoiseSource cracks) {
        return null;
    }

    abstract Terrain3DColumn column(int x, int z);
    abstract boolean verified();
    abstract void accepted();
    abstract void disable(String reason);
    abstract double sample(int x, int y, int z);
    abstract void close();

    static double density(int y, double d) { throw new AssertionError(); }
    static double cracks(int y, double d) { throw new AssertionError(); }
}
