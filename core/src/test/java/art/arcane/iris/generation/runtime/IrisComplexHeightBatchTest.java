package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.bake.GeneratorEvaluations;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.SplittableRandom;

import static org.junit.Assert.assertEquals;

public class IrisComplexHeightBatchTest {
    @ClassRule public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();
    private static final String DIMENSION = "{\"regions\":[\"alpha\",\"beta\"],\"landChance\":0.55,\"regionZoom\":0.2,"
            + "\"biomeZoom\":0.15,\"carvingEnabled\":false";
    private static final String EXPRESSION = "{\"expression\":\"wave\"}";

    @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();
    @Rule public final TerrainComplexFixture.Platform platform = new TerrainComplexFixture.Platform();

    @Test
    public void hydrologyBatchesEqualScalarHeightsBitForBit() throws Exception {
        assertHydrologyHeights(pack("}"), true);
    }

    @Test
    public void coarseSamplingAndStatefulStylesKeepTheScalarPath() throws Exception {
        assertHydrologyHeights(pack(",\"terrainSamplingStep\":2}"), false);
        assertHydrologyHeights(pack(",\"regionStyle\":" + EXPRESSION + "}"), false);
        assertHydrologyHeights(pack(",\"overlayNoise\":[{\"min\":0,\"max\":4,\"generator\":" + EXPRESSION + "}]}"), false);
        Path stateful = pack("}");
        TerrainComplexFixture.generator(stateful, "plain", "{\"composite\":[{\"style\":" + EXPRESSION + "}]}");
        assertHydrologyHeights(stateful, false);
    }

    @Test
    public void plainOverlaysAreBatched() throws Exception {
        assertHydrologyHeights(pack(",\"overlayNoise\":[{\"min\":0,\"max\":4,\"generator\":{\"style\":\"SIMPLEX\"}}]}"), true);
    }

    private static void assertHydrologyHeights(Path pack, boolean batched) throws Exception {
        try (TerrainComplexFixture batch = new TerrainComplexFixture(pack); TerrainComplexFixture scalar = new TerrainComplexFixture(pack)) {
            SplittableRandom random = new SplittableRandom(0xB47CL);
            for (int size : new int[]{1, 7, 640}) {
                int[] xs = random.ints(size + 3, -5000, 5000).toArray();
                int[] zs = random.ints(size + 3, -5000, 5000).toArray();
                double[] heights = new double[size];
                GeneratorEvaluations.Snapshot before = GeneratorEvaluations.snapshot();
                batch.complex().sampleHydrologyHeights(xs, zs, 2, size + 2, true, heights);
                GeneratorEvaluations.Snapshot ran = GeneratorEvaluations.snapshot().minus(before);
                assertEquals(batched, ran.scalarEvaluations() == 0L && ran.bakedEvaluations() == 0L);
                for (int index = 0; index < size; index++) {
                    assertEquals("column " + xs[index + 2] + "," + zs[index + 2],
                            Double.doubleToRawLongBits(scalar.height(xs[index + 2], zs[index + 2])),
                            Double.doubleToRawLongBits(heights[index]));
                }
            }
        }
    }

    private Path pack(String dimension) throws Exception {
        Path pack = temporaryFolder.newFolder().toPath();
        TerrainComplexFixture.varied(pack);
        TerrainComplexFixture.dimension(pack, DIMENSION + dimension);
        Files.createDirectories(pack.resolve("expressions"));
        Files.writeString(pack.resolve("expressions/wave.json"), "{\"expression\":\"sin(x * 0.01) * cos(z * 0.013) * 0.5 + 0.5\"}");
        return pack;
    }
}
