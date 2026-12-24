package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.stream.ProceduralStream;

public final class ContinentGenerator {
    private static final int CONTINENT_SEED_SALT = 234234565;

    private ContinentGenerator() {
    }

    public static CNG create(IrisDimension dimension, RNG parentSeedSource, NoiseRuntime runtime) {
        return createScaledContinentalStyleGenerator(dimension, deriveContinentSeed(parentSeedSource), runtime);
    }

    /** Land or sea, before a region without sea biomes turns its sea into land. */
    public static ProceduralStream<InferredType> types(IrisDimension dimension, RNG parentSeedSource, NoiseRuntime runtime) {
        return create(dimension, parentSeedSource, runtime).stream()
                .convert(value -> value >= dimension.getLandChance() ? InferredType.SEA : InferredType.LAND);
    }

    private static CNG createScaledContinentalStyleGenerator(IrisDimension dimension, RNG continentSeed, NoiseRuntime runtime) {
        return dimension.getContinentalStyle().createScaledGenerator(continentSeed, runtime, inverseContinentZoom(dimension));
    }

    static RNG deriveContinentSeed(RNG parentSeedSource) {
        return parentSeedSource.nextParallelRNG(CONTINENT_SEED_SALT);
    }

    private static double inverseContinentZoom(IrisDimension dimension) {
        return 1D / dimension.getContinentZoom();
    }
}
