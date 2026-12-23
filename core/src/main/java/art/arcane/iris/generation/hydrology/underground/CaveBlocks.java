package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.RNG;

/** The block a palette puts at a position. Null where the server has none. */
@FunctionalInterface
public interface CaveBlocks {
    CaveBlocks NONE = (palette, x, y, z) -> null;

    NativeBlockState at(IrisMaterialPalette palette, int x, int y, int z);

    static CaveBlocks of(long seed, PackRuntime runtime) {
        RNG rng = new RNG(seed);
        return (palette, x, y, z) -> palette.get(rng, x, y, z, runtime);
    }

    /** The palette's block where it can hold a pool or bridge a crack, else null. */
    default NativeBlockState solid(IrisMaterialPalette palette, int x, int y, int z) {
        NativeBlockState state = palette == null ? null : at(palette, x, y, z);
        return CavePolicyChecks.holds(state) ? state : null;
    }
}
