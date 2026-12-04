package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.iris.generation.terrain.transform.TerrainTransformRuntime;
import art.arcane.volmlib.util.stream.ProceduralStream;

/**
 * The height, top and slope streams a dimension's terrain transform answers in place of the natural ones. A column
 * the transform leaves alone, or one read while natural terrain generates, falls back to the natural stream.
 */
final class TerrainTransformStreams {
    static final int UNTRANSFORMED = Integer.MIN_VALUE;
    private static final int SLOPE_RADIUS_BLOCKS = 3;

    /** The natural terrain a transformed column falls back to, and how the calling thread may read the transform. */
    interface NaturalTerrain {
        boolean generatesNaturalTerrain();

        boolean readsReadyTerrainOnly();

        double height(double x, double z);

        int roundedHeight(double x, double z);

        double top(double x, double z);

        double slope(double x, double z);
    }

    private final TerrainTransformRuntime runtime;
    private final NaturalTerrain natural;
    private final ProceduralStream<Double> heightStream;
    private final ProceduralStream<Integer> roundedHeightStream;
    private final ProceduralStream<Double> topStream;
    private final ProceduralStream<Double> slopeStream;

    TerrainTransformStreams(TerrainTransformRuntime runtime, NaturalTerrain natural) {
        this.runtime = runtime;
        this.natural = natural;
        heightStream = ProceduralStream.ofDouble((x, z) -> {
            int transformed = height((int) Math.floor(x), (int) Math.floor(z), true);
            return transformed == UNTRANSFORMED ? natural.height(x, z) : transformed;
        });
        roundedHeightStream = ProceduralStream.ofDouble((x, z) -> {
            int transformed = height((int) Math.floor(x), (int) Math.floor(z), true);
            return transformed == UNTRANSFORMED ? natural.roundedHeight(x, z) : transformed;
        }).round();
        topStream = ProceduralStream.ofDouble((x, z) -> {
            int transformed = height((int) Math.floor(x), (int) Math.floor(z), false);
            return transformed == UNTRANSFORMED ? natural.top(x, z) : transformed;
        });
        ProceduralStream<Double> effectiveSlope = heightStream.slope(SLOPE_RADIUS_BLOCKS);
        slopeStream = ProceduralStream.ofDouble((x, z) ->
                natural.generatesNaturalTerrain() ? natural.slope(x, z) : effectiveSlope.getDouble(x, z));
    }

    TerrainTransformRuntime runtime() {
        return runtime;
    }

    ProceduralStream<Double> heightStream() {
        return heightStream;
    }

    ProceduralStream<Integer> roundedHeightStream() {
        return roundedHeightStream;
    }

    ProceduralStream<Double> topStream() {
        return topStream;
    }

    ProceduralStream<Double> slopeStream() {
        return slopeStream;
    }

    int height(int x, int z, boolean ignoreFluid) {
        if (natural.generatesNaturalTerrain()) {
            return UNTRANSFORMED;
        }
        return natural.readsReadyTerrainOnly()
                ? runtime.readyHeight(x, z, ignoreFluid)
                : runtime.height(x, z, ignoreFluid);
    }

    Terrain3DColumn column(int x, int z) {
        if (natural.generatesNaturalTerrain()) {
            return null;
        }
        return natural.readsReadyTerrainOnly() ? runtime.readyColumn(x, z) : runtime.column(x, z);
    }

    int fluidHeight(int x, int z) {
        if (natural.generatesNaturalTerrain()) {
            return UNTRANSFORMED;
        }
        return natural.readsReadyTerrainOnly() ? runtime.readyFluidHeight(x, z) : runtime.fluidHeight(x, z);
    }

    void close() {
        runtime.close();
    }
}
