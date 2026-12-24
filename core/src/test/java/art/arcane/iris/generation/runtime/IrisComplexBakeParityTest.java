package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.bake.GeneratorEvaluations;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.SplittableRandom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class IrisComplexBakeParityTest {
    @ClassRule public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();
    @Rule public TemporaryFolder temporaryFolder = new TemporaryFolder();
    @Rule public TerrainComplexFixture.Platform platform = new TerrainComplexFixture.Platform();

    @Test
    public void batchedChunkBaseHeightsEqualScalarHeightsBitForBit() throws Exception {
        try (TerrainComplexFixture batched = new TerrainComplexFixture(pack()); TerrainComplexFixture scalar = new TerrainComplexFixture(pack())) {
            SplittableRandom random = new SplittableRandom(0xBA5EL);
            for (int chunk = 0; chunk < 48; chunk++) {
                int chunkX = random.nextInt(-400, 400);
                int chunkZ = random.nextInt(-400, 400);
                double[] baked = new double[256];
                batched.baseHeights().fillChunkDoubles(chunkX << 4, chunkZ << 4, baked);
                for (int index = 0; index < 256; index++) {
                    int x = (chunkX << 4) + (index & 15);
                    int z = (chunkZ << 4) + (index >> 4);
                    assertEquals("chunk " + chunkX + "," + chunkZ + " column " + index,
                            Double.doubleToRawLongBits(scalar.complex().getBaseTerrainHeightStream().getDouble(x, z)),
                            Double.doubleToRawLongBits(baked[index]));
                }
            }
        }
    }

    @Test
    public void regionConstantBoundsEqualFullBiomeBoundsBitForBit() throws Exception {
        try (TerrainComplexFixture shortcut = new TerrainComplexFixture(pack()); TerrainComplexFixture full = new TerrainComplexFixture(pack())) {
            Field regionBounds = IrisComplex.class.getDeclaredField("regionBounds");
            regionBounds.setAccessible(true);
            assertNotNull(regionBounds.get(shortcut.complex()));
            regionBounds.set(full.complex(), null);
            SplittableRandom random = new SplittableRandom(0x5EEDL);
            for (int column = 0; column < 2048; column++) {
                int x = random.nextInt(-6400, 6400);
                int z = random.nextInt(-6400, 6400);
                assertEquals("column " + x + "," + z,
                        Double.doubleToRawLongBits(full.complex().getBaseTerrainHeightStream().getDouble(x, z)),
                        Double.doubleToRawLongBits(shortcut.complex().getBaseTerrainHeightStream().getDouble(x, z)));
            }
        }
    }

    @Test
    public void batchedChunksEvaluateExactlyTheScalarGeneratorSet() throws Exception {
        try (TerrainComplexFixture batched = new TerrainComplexFixture(pack()); TerrainComplexFixture scalar = new TerrainComplexFixture(pack())) {
            SplittableRandom random = new SplittableRandom(0xC0DEL);
            long totalBatched = 0L;
            for (int chunk = 0; chunk < 32; chunk++) {
                int chunkX = random.nextInt(-400, 400);
                int chunkZ = random.nextInt(-400, 400);
                GeneratorEvaluations.Snapshot before = GeneratorEvaluations.snapshot();
                batched.baseHeights().fillChunkDoubles(chunkX << 4, chunkZ << 4, new double[256]);
                GeneratorEvaluations.Snapshot afterBatch = GeneratorEvaluations.snapshot();
                for (int index = 0; index < 256; index++) {
                    scalar.complex().getBaseTerrainHeightStream().getDouble((chunkX << 4) + (index & 15), (chunkZ << 4) + (index >> 4));
                }
                GeneratorEvaluations.Snapshot afterScalar = GeneratorEvaluations.snapshot();
                long batchedEvaluations = afterBatch.minus(before).bakedEvaluations();
                assertEquals(0L, afterBatch.minus(before).scalarEvaluations());
                assertEquals("chunk " + chunkX + "," + chunkZ, batchedEvaluations,
                        afterScalar.minus(afterBatch).scalarEvaluations());
                totalBatched += batchedEvaluations;
            }
            assertTrue(totalBatched > 0L);
        }
    }

    private Path pack() throws Exception {
        Path pack = temporaryFolder.newFolder().toPath();
        TerrainComplexFixture.varied(pack);
        return pack;
    }
}
