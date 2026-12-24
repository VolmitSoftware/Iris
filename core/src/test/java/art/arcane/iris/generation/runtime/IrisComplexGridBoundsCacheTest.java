package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisInterpolator;
import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.interpolation.NoiseBounds;
import art.arcane.volmlib.util.interpolation.NoiseBoundsProvider;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static art.arcane.iris.generation.runtime.TerrainComplexFixture.FLUID_HEIGHT;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class IrisComplexGridBoundsCacheTest {
    @ClassRule public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();
    @Rule public final TerrainComplexFixture.Platform platform = new TerrainComplexFixture.Platform();

    @Test
    public void heightsFollowTheRuleWrittenOutPerGeneratorOnEveryGrid() throws Exception {
        for (int step : new int[]{4, 8, 16, 32}) {
            try (TerrainComplexFixture terrain = new TerrainComplexFixture(varied(step))) {
                SplittableRandom random = new SplittableRandom(step * 31L);
                for (int sample = 0; sample < 600; sample++) {
                    int x = random.nextInt(-2000, 2000);
                    int z = random.nextInt(-40, 40);
                    assertEquals("step " + step + " at " + x + "," + z, terrain.ruleHeight(step, x, z), terrain.height(x, z), 1.0E-9D);
                }
            }
        }
    }

    @Test
    public void cachedCornersGiveTheHeightsOfFreshOnesInAnyOrder() throws Exception {
        Path pack = varied(4);
        try (TerrainComplexFixture forward = new TerrainComplexFixture(pack); TerrainComplexFixture backward = new TerrainComplexFixture(pack)) {
            double[][] heights = new double[96][96];
            for (int x = 0; x < 96; x++) {
                for (int z = 0; z < 96; z++) {
                    heights[x][z] = forward.height(x * 3 - 140, z * 3 - 140);
                }
            }
            for (int x = 95; x >= 0; x--) {
                for (int z = 95; z >= 0; z--) {
                    assertBits(heights[x][z], backward.height(x * 3 - 140, z * 3 - 140));
                }
            }
            for (int sample = 0; sample < 24; sample++) {
                int x = sample * 4 % 96;
                int z = sample * 13 % 96;
                try (TerrainComplexFixture fresh = new TerrainComplexFixture(pack)) {
                    assertBits(heights[x][z], fresh.height(x * 3 - 140, z * 3 - 140));
                }
            }
        }
    }

    @Test(timeout = 60_000L)
    public void threadsShareOneCornerTableAndAgreeOnEveryHeight() throws Exception {
        Path pack = varied(4);
        try (TerrainComplexFixture shared = new TerrainComplexFixture(pack); TerrainComplexFixture alone = new TerrainComplexFixture(pack);
             ExecutorService threads = Executors.newFixedThreadPool(4)) {
            assertNull(shared.complex().getBaseHeights().getSharedCornerBounds());
            CyclicBarrier start = new CyclicBarrier(4);
            List<Callable<SharedCornerBounds>> workers = new ArrayList<>();
            double[][] heights = new double[4][4096];
            for (int worker = 0; worker < 4; worker++) {
                int index = worker;
                workers.add(() -> {
                    start.await();
                    for (int column = 0; column < 4096; column++) {
                        heights[index][column] = shared.height((column & 63) * 2, (column >> 6) * 2);
                    }
                    return shared.complex().getBaseHeights().getSharedCornerBounds();
                });
            }
            for (Future<SharedCornerBounds> table : threads.invokeAll(workers)) {
                assertNotNull(table.get());
                assertSame(shared.complex().getBaseHeights().getSharedCornerBounds(), table.get());
            }
            for (int column = 0; column < 4096; column++) {
                double expected = alone.height((column & 63) * 2, (column >> 6) * 2);
                for (int worker = 0; worker < 4; worker++) {
                    assertBits(expected, heights[worker][column]);
                }
            }
        }
    }

    @Test
    public void aColumnOnlySamplesTheCornersItNeeds() throws Exception {
        CountingInterpolator interpolator = new CountingInterpolator();
        try (TerrainComplexFixture terrain = replaced(4, new FixedLink(new SampleGenerator("first", interpolator, 0.5D), 2, 12))) {
            for (int sample = 0; sample < 32; sample++) {
                terrain.height(sample * 64, sample * -64);
            }
            assertEquals(32, interpolator.calls);
            terrain.height(2049, 0);
            assertEquals(34, interpolator.calls);
            terrain.height(4096, 1);
            assertEquals(36, interpolator.calls);
            terrain.height(8193, 1);
            assertEquals(40, interpolator.calls);
            terrain.height(8194, 2);
            assertEquals(40, interpolator.calls);
        }
    }

    @Test
    public void coarseGridsSampleFewerCorners() throws Exception {
        for (int step : new int[]{4, 8, 16, 32}) {
            CountingInterpolator interpolator = new CountingInterpolator();
            try (TerrainComplexFixture terrain = replaced(step, new FixedLink(new SampleGenerator("first", interpolator, 0.5D), 2, 12))) {
                for (int x = 0; x < 32; x += 4) {
                    for (int z = 0; z < 32; z += 4) {
                        assertEquals(FLUID_HEIGHT + 7D, terrain.height(x, z), 0D);
                    }
                }
                int side = step == 4 ? 8 : 32 / step + 1;
                assertEquals(side * side, interpolator.calls);
            }
        }
    }

    @Test
    public void generatorsShareTheLookupsButRunOnlyWhereTheirRangeIsOpen() throws Exception {
        CountingInterpolator interpolator = new CountingInterpolator();
        SampleGenerator open = new SampleGenerator("open", interpolator, 0.25D);
        SampleGenerator flat = new SampleGenerator("flat", interpolator, 0.75D);
        SampleGenerator absent = new SampleGenerator("absent", interpolator, 0.75D);
        try (TerrainComplexFixture terrain = replaced(4, new FixedLink(open, 10, 30), new FixedLink(flat, 6, 6), new FixedLink(absent, 0, 0))) {
            assertEquals(FLUID_HEIGHT + 15D + 6D, terrain.height(65, 65), 0D);
            assertEquals(4, interpolator.calls);
            assertEquals(1, open.calls);
            assertEquals(0, flat.calls);
            assertEquals(0, absent.calls);
        }
    }

    @Test
    public void nestedHeightSamplesLeaveTheOuterColumnIntact() throws Exception {
        ReentrantGenerator reentrant = new ReentrantGenerator();
        IrisInterpolator interpolator = new IrisInterpolator().setHorizontalScale(9D);
        SampleGenerator after = new SampleGenerator("zone", interpolator, 0.5D);
        reentrant.setInterpolator(interpolator);
        try (TerrainComplexFixture terrain = replaced(4, new FixedLink(reentrant, 0, 10), new FixedLink(after, -8, 4))) {
            reentrant.target = terrain;
            for (int x = -200; x < 200; x += 7) {
                assertEquals(FLUID_HEIGHT + 10D * ReentrantGenerator.outer(x) - 2D, terrain.height(x, 3), 1.0E-9D);
            }
        }
    }

    @Test
    public void cornersThatAreNotFiniteFailAndAreSampledAgain() throws Exception {
        CountingInterpolator interpolator = new CountingInterpolator();
        SampleGenerator generator = new SampleGenerator("first", interpolator, 0.5D);
        IrisBiome low = FixedLink.biome(new FixedLink(generator, 2, 12));
        IrisBiome high = FixedLink.biome(new FixedLink(generator, 6, 26));
        try (TerrainComplexFixture terrain = new TerrainComplexFixture(varied(4), "sea")) {
            terrain.replaceBiomes(ProceduralStream.of((x, z) -> x < 4D ? low : high, Interpolated.of(value -> 0D, value -> low)), low, high);
            interpolator.invalid = true;
            for (int attempt = 0; attempt < 2; attempt++) {
                IllegalStateException failure = assertThrows(IllegalStateException.class, () -> terrain.height(4, 4));
                assertTrue(failure.getMessage(), failure.getMessage().contains("generator=first"));
            }
            assertEquals(4, interpolator.calls);
            interpolator.invalid = false;
            double height = terrain.height(4, 4) - FLUID_HEIGHT;
            assertTrue("height " + height, height > 7D && height < 16D);
            assertEquals(6, interpolator.calls);
        }
    }

    private Path varied(int step) throws Exception {
        Path pack = temporaryFolder.newFolder().toPath();
        TerrainComplexFixture.varied(pack);
        TerrainComplexFixture.dimension(pack, "{\"regions\":[\"alpha\",\"beta\"],\"landChance\":0.55,\"regionZoom\":0.2,\"biomeZoom\":0.15,"
                + "\"carvingEnabled\":false,\"biomeBoundsSamplingStep\":" + step + "}");
        return pack;
    }

    private TerrainComplexFixture replaced(int step, FixedLink... links) throws Exception {
        TerrainComplexFixture terrain = new TerrainComplexFixture(varied(step), "sea");
        IrisBiome biome = FixedLink.biome(links);
        terrain.replaceBiomes(ProceduralStream.of((x, z) -> biome, Interpolated.of(value -> 0D, value -> biome)), biome);
        return terrain;
    }

    private static void assertBits(double expected, double actual) {
        assertEquals(Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual));
    }

    private static final class CountingInterpolator extends IrisInterpolator {
        private int calls;
        private boolean invalid;

        @Override
        public NoiseBounds interpolateBounds(double x, double z, NoiseBoundsProvider provider) {
            calls++;
            NoiseBounds bounds = super.interpolateBounds(x, z, provider);
            return invalid ? new NoiseBounds(Double.NaN, bounds.max()) : bounds;
        }
    }

    private static class SampleGenerator extends IrisGenerator {
        private final double value;
        private int calls;

        private SampleGenerator(String key, IrisInterpolator interpolator, double value) {
            this.value = value;
            setLoadKey(key);
            setInterpolator(interpolator);
        }

        @Override
        public double getHeight(NoiseRuntime runtime, double x, double z, long seed) {
            calls++;
            return value;
        }
    }

    private static final class ReentrantGenerator extends SampleGenerator {
        private TerrainComplexFixture target;
        private boolean nested;

        private ReentrantGenerator() {
            super("inner", new IrisInterpolator(), 0D);
        }

        private static double outer(double x) {
            return ((x + 4099D) * 0.0001D * 10D - 2D - (x - 8191D) * 0.0001D * 10D + 2D) * 0.01D;
        }

        @Override
        public double getHeight(NoiseRuntime runtime, double x, double z, long seed) {
            if (nested) {
                return x * 0.0001D;
            }
            nested = true;
            try {
                return (target.height((int) x + 4099, (int) z - 2053) - target.height((int) x - 8191, (int) z + 1031)) * 0.01D;
            } finally {
                nested = false;
            }
        }
    }
}
