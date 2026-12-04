package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.history.TransitionDisplacementField;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.util.function.Function;

import static art.arcane.iris.generation.runtime.BlockCoordinates.block;

/**
 * The fluid block a column's water holds: the sea's, which a historical neighbour can override, a hydrology fluid
 * profile's, or a cave cell's.
 */
final class WaterFluids {
    private final HydrologyFluids profiles;
    private final ProceduralStream<NativeBlockState> dimensionFluid;
    private final TransitionDisplacementField displacement;
    private final Function<String, NativeBlockState> blocks;
    private final EffectiveWaterField water;

    WaterFluids(HydrologyFluids profiles, ProceduralStream<NativeBlockState> dimensionFluid,
                TransitionDisplacementField displacement, Function<String, NativeBlockState> blocks, EffectiveWaterField water) {
        this.profiles = profiles;
        this.dimensionFluid = dimensionFluid;
        this.displacement = displacement;
        this.blocks = blocks;
        this.water = water;
    }

    HydrologyFluids profiles() {
        return profiles;
    }

    NativeBlockState sea(double x, double z) {
        NativeBlockState historical = historicalSurfaceFluid(x, z);
        return historical != null ? historical : dimensionFluid.get(x, z);
    }

    /** The fluid of the hydrology water the column's raster settled. */
    NativeBlockState water(int x, int z) {
        String profile = water.fluidProfile(x, z);
        if (profile == null) {
            throw new IllegalStateException("Column " + x + "," + z + " has no water fluid in its hydrology raster");
        }
        return water(profile, x, z);
    }

    NativeBlockState water(String profile, int x, int z) {
        if (HydrologyCaveCell.SEA_FLUID.equals(profile)) {
            return sea(x, z);
        }
        ProceduralStream<NativeBlockState> stream = profiles.profile(profile);
        if (stream == null) {
            throw new IllegalArgumentException("Unknown hydrology fluid profile: " + profile);
        }
        return stream.get(x, z);
    }

    /** A cave cell's fluid; a profile the hydrology no longer names falls back to the dimension fluid. */
    NativeBlockState caveCell(String profile, int x, int z) {
        if (HydrologyCaveCell.SEA_FLUID.equals(profile)) {
            return sea(x, z);
        }
        ProceduralStream<NativeBlockState> stream = profiles.profile(profile);
        if (stream != null) {
            return stream.get(x, z);
        }
        IrisLogging.warnOnce("hydrology-cave-cell-fluid:" + profile,
                "Cave water with the unknown fluid profile '%s' uses the dimension fluid instead.", profile);
        return dimensionFluid.get(x, z);
    }

    private NativeBlockState historicalSurfaceFluid(double x, double z) {
        if (displacement == null) {
            return null;
        }
        String historical = displacement.fluidStateKey(block(x), block(z));
        if (historical == null || historical.isEmpty()) {
            return null;
        }
        NativeBlockState fluid = blocks.apply(historical);
        if (fluid == null || !fluid.isFluid()) {
            throw new IllegalStateException("Historical surface fluid is unavailable: " + historical);
        }
        return fluid;
    }
}
