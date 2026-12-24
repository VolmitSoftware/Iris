package art.arcane.iris.generation.biome;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.RunningEnginePackData;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import static art.arcane.iris.testsupport.GeneratorSampling.SAMPLE_BLOCKS;
import static art.arcane.iris.testsupport.GeneratorSampling.sampleSharedGenerator;
import static org.junit.Assert.assertArrayEquals;

public class IrisBiomeChildrenGeneratorTest {
    private static final long WORLD_SEED = 7L;
    private static final double CHILD_SHRINK_FACTOR = 4D;

    private final IrisData packData = RunningEnginePackData.create();
    private final IrisBiome biome = createBiomeWithSimplexChildStyle(packData);

    @Test
    public void doesBuildingTheChildrenGeneratorLeaveTheSharedChildStyleGeneratorUnscaled() {
        assertArrayEquals(sampleUntouchedSharedChildStyleGenerator(), sampleSharedChildStyleGeneratorAfterChildrenGeneratorBuilt(), 0D);
    }

    private double[] sampleSharedChildStyleGeneratorAfterChildrenGeneratorBuilt() {
        buildChildrenGenerator();
        return sampleSharedChildStyleGenerator(biome.getChildStyle());
    }

    private void buildChildrenGenerator() {
        biome.setChildShrinkFactor(CHILD_SHRINK_FACTOR).createChildrenGenerator(new RNG(WORLD_SEED), PackRuntime.standalone(biome.getLoader()));
    }

    private double[] sampleUntouchedSharedChildStyleGenerator() {
        return sampleSharedChildStyleGenerator(createSimplexStyle());
    }

    private double[] sampleSharedChildStyleGenerator(IrisGeneratorStyle childStyle) {
        return sampleSharedGenerator(childStyle, deriveSharedChildStyleSeed(), PackRuntime.of(packData.getEngine(), packData));
    }

    private static RNG deriveSharedChildStyleSeed() {
        return IrisBiome.deriveChildStyleSeed(new RNG(WORLD_SEED));
    }

    private static IrisBiome createBiomeWithSimplexChildStyle(IrisData packData) {
        IrisBiome biome = new IrisBiome().setChildStyle(createSimplexStyle());
        biome.setLoader(packData);
        return biome;
    }

    private static IrisGeneratorStyle createSimplexStyle() {
        return new IrisGeneratorStyle(NoiseStyle.SIMPLEX);
    }
}
