package art.arcane.iris.generation.runtime;

/**
 * Terrain another dimension layer owns inside an engine's world: the host's protected feature band of a dimension
 * stack, or everything from an upper dimension's surface up.
 */
final class AdditionalTerrain {
    private AdditionalTerrain() {
    }

    static boolean owns(Engine engine, int x, int y, int z) {
        DimensionStackContext stack = engine.getDimensionStackContext();
        if (stack != null && stack.getLayout(x, z).isHostFeatureProtectedY(y)) {
            return true;
        }
        UpperDimensionContext upper = engine.getUpperContext();
        return upper != null && y >= upper.getEffectiveSurfaceY(x, z) && y < engine.getHeight();
    }
}
