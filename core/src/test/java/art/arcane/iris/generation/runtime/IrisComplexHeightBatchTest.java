package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.IrisInterpolator;
import art.arcane.iris.generation.noise.IrisNoiseGenerator;
import art.arcane.iris.generation.noise.IrisShapedGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.HashMap;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class IrisComplexHeightBatchTest {
    @Test
    public void standardSurfaceGraphsCanBatchAndCoarseSamplingKeepsScalarPath() {
        IrisDimension dimension = new IrisDimension();
        IrisGenerator generator = new IrisGenerator().setSurfaceDetail(0.5D)
                .setComposite(new KList<>(new IrisNoiseGenerator().setStyle(NoiseStyle.FRACTAL_SMOKE.style())
                        .setFracture(new KList<>(new IrisNoiseGenerator().setStyle(NoiseStyle.IRIS.style())))));
        TerrainGenerators generators = generators(generator);
        assertTrue(eligible(generators, dimension, true));
        for (int step : new int[]{2, 4, 8}) {
            dimension.setTerrainSamplingStep(step);
            assertFalse(eligible(generators, dimension, true));
        }
        dimension.setTerrainSamplingStep(1);
        assertTrue(eligible(generators, dimension, true));
        generator.getComposite().getFirst().setStyle(new IrisGeneratorStyle().setExpression("height"));
        assertFalse(eligible(generators, dimension, true));
    }

    @Test
    public void statefulBiomeAndOverlaySourcesKeepScalarPath() {
        IrisDimension dimension = new IrisDimension();
        TerrainGenerators generators = generators(new IrisGenerator()
                .setComposite(new KList<>(new IrisNoiseGenerator().setStyle(NoiseStyle.SIMPLEX.style()))));
        assertFalse(eligible(generators, dimension, false));
        assertFalse(BaseTerrainHeight.supportsBatch(dimension, generators, true, true));
        dimension.setOverlayNoise(new KList<>(new IrisShapedGeneratorStyle()
                .setGenerator(new IrisGeneratorStyle() {})));
        assertFalse(eligible(generators, dimension, true));
        dimension.getOverlayNoise().getFirst().setGenerator(NoiseStyle.SIMPLEX.style());
        assertTrue(eligible(generators, dimension, true));
    }

    private static TerrainGenerators generators(IrisGenerator generator) {
        GeneratorGroup group = new GeneratorGroup(new IrisInterpolator(), new IrisGenerator[]{generator});
        return new TerrainGenerators(new GeneratorGroup[]{group}, new HashMap<>());
    }

    private static boolean eligible(TerrainGenerators generators, IrisDimension dimension, boolean naturalBiomesFixed) {
        return BaseTerrainHeight.supportsBatch(dimension, generators, false, naturalBiomesFixed);
    }
}
