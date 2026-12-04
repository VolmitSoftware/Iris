package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisInterpolator;
import art.arcane.iris.generation.stream.CachedStream2D;
import art.arcane.iris.spi.IrisServices;
import art.arcane.volmlib.util.interpolation.InterpolationMethod;
import art.arcane.volmlib.util.interpolation.NoiseBounds;
import art.arcane.volmlib.util.interpolation.NoiseBoundsProvider;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static art.arcane.iris.testsupport.TestEngineEnvironment.withLiveEnvironment;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.mockingDetails;

public class IrisComplexBoundsBiomeCacheTest {
    @Test
    public void cachedBiomeColumnsReuseFractionalSamplesWithSignedParity() throws Exception {
        IrisBiome first = new IrisBiome();
        IrisBiome second = new IrisBiome();
        ProceduralStream<IrisBiome> source = ProceduralStream.of(
                (x, z) -> x.intValue() < 0 || z.intValue() < 0 ? first : second,
                Interpolated.of(value -> 0D, value -> first));
        try (MockedStatic<IrisServices> services = mockStatic(IrisServices.class)) {
            services.when(() -> IrisServices.get(PreservationRegistry.class))
                    .thenReturn(mock(PreservationRegistry.class));
            CachedStream2D<IrisBiome> stream = spy(new CachedStream2D<>("bounds", withLiveEnvironment(mock(Engine.class)), source, 16));
            Fixture fixture = new Fixture(stream);
            IrisInterpolator interpolator = new IrisInterpolator()
                    .setFunction(InterpolationMethod.STARCAST_12).setHorizontalScale(1.25D);
            fixture.setBounds(interpolator, first, -15.25D, 63.5D);
            fixture.setBounds(interpolator, second, 7.75D, 127.25D);
            AtomicInteger requestedSamples = new AtomicInteger();
            Set<Long> columns = new HashSet<>();
            for (int z = -2; z <= 2; z++) {
                for (int x = -2; x <= 2; x++) {
                    NoiseBounds expected = interpolator.interpolateBounds(x, z, (xx, zz) -> {
                        requestedSamples.incrementAndGet();
                        columns.add(((long) (int) xx << 32) | ((int) zz & 0xffffffffL));
                        return (int) xx < 0 || (int) zz < 0
                                ? new NoiseBounds(-15.25D, 63.5D) : new NoiseBounds(7.75D, 127.25D);
                    });
                    assertBits(expected, fixture.sample(interpolator, x, z));
                }
            }
            long reads = mockingDetails(stream).getInvocations().stream()
                    .filter(invocation -> invocation.getMethod().getName().equals("get"))
                    .count();
            assertTrue(reads <= columns.size() * 2L);
            assertTrue(reads < requestedSamples.get() / 4L);
        }
    }

    @Test
    public void wholeColumnSamplesAreSharedAcrossThreadMemos() throws Exception {
        IrisBiome first = new IrisBiome();
        IrisBiome second = new IrisBiome();
        ProceduralStream<IrisBiome> source = ProceduralStream.of(
                (x, z) -> x.intValue() < 0 || z.intValue() < 0 ? first : second,
                Interpolated.of(value -> 0D, value -> first));
        try (MockedStatic<IrisServices> services = mockStatic(IrisServices.class)) {
            services.when(() -> IrisServices.get(PreservationRegistry.class))
                    .thenReturn(mock(PreservationRegistry.class));
            CachedStream2D<IrisBiome> stream = spy(new CachedStream2D<>("bounds", withLiveEnvironment(mock(Engine.class)), source, 16));
            Fixture fixture = new Fixture(stream);
            IrisInterpolator interpolator = new IrisInterpolator()
                    .setFunction(InterpolationMethod.STARCAST_12).setHorizontalScale(1.25D);
            fixture.setBounds(interpolator, first, -15.25D, 63.5D);
            fixture.setBounds(interpolator, second, 7.75D, 127.25D);
            for (int z = -2; z <= 2; z++) {
                for (int x = -2; x <= 2; x++) {
                    fixture.sample(interpolator, x, z);
                }
            }
            long firstReads = streamReads(stream);
            for (int z = -2; z <= 2; z++) {
                for (int x = -2; x <= 2; x++) {
                    NoiseBounds expected = interpolator.interpolateBounds(x, z, (xx, zz) ->
                            (int) xx < 0 || (int) zz < 0
                                    ? new NoiseBounds(-15.25D, 63.5D) : new NoiseBounds(7.75D, 127.25D));
                    assertBits(expected, fixture.sampleOnOtherThread(interpolator, x, z));
                }
            }
            assertTrue(firstReads > 0L);
            assertEquals(firstReads, streamReads(stream));
        }
    }

    @Test
    public void replacingAWholeColumnStreamDropsSharedSamples() throws Exception {
        IrisBiome first = new IrisBiome();
        IrisBiome second = new IrisBiome();
        try (MockedStatic<IrisServices> services = mockStatic(IrisServices.class)) {
            services.when(() -> IrisServices.get(PreservationRegistry.class))
                    .thenReturn(mock(PreservationRegistry.class));
            Fixture fixture = new Fixture(new CachedStream2D<>("bounds", withLiveEnvironment(mock(Engine.class)), constant(first), 16));
            IrisInterpolator interpolator = new IrisInterpolator();
            fixture.setBounds(interpolator, first, -10D, 20D);
            fixture.setBounds(interpolator, second, 50D, 80D);

            assertBits(new NoiseBounds(-10D, 20D), fixture.sample(interpolator, 0, 0));
            fixture.setBaseBiomes(new CachedStream2D<>("bounds", withLiveEnvironment(mock(Engine.class)), constant(second), 16));
            assertBits(new NoiseBounds(50D, 80D), fixture.sampleOnOtherThread(interpolator, 0, 0));
        }
    }

    private static long streamReads(CachedStream2D<IrisBiome> stream) {
        return mockingDetails(stream).getInvocations().stream()
                .filter(invocation -> invocation.getMethod().getName().equals("get"))
                .count();
    }

    @Test
    public void uncachedBiomeStreamsPreserveFractionalSamplesWithinOneColumn() throws Exception {
        IrisBiome first = new IrisBiome();
        IrisBiome second = new IrisBiome();
        ProceduralStream<IrisBiome> source = ProceduralStream.of(
                (x, z) -> x < -0.5D || z > 0.5D ? first : second,
                Interpolated.of(value -> 0D, value -> first));
        Fixture fixture = new Fixture(source);
        IrisInterpolator sampling = new IrisInterpolator() {
            @Override
            public NoiseBounds interpolateBounds(double x, double z, NoiseBoundsProvider provider) {
                return provider.noise(x, z);
            }
        };
        fixture.setBounds(sampling, first, -10D, 20D);
        fixture.setBounds(sampling, second, 50D, 80D);
        assertBits(new NoiseBounds(-10D, 20D), fixture.sample(sampling, -0.75D, 0.25D));
        assertBits(new NoiseBounds(50D, 80D), fixture.sample(sampling, -0.25D, 0.25D));
        assertBits(new NoiseBounds(-10D, 20D), fixture.sample(sampling, -0.25D, 0.75D));
    }

    @Test
    public void adjacentPassesReuseSamplesWithoutChangingInterpolationBits() throws Exception {
        IrisBiome first = new IrisBiome();
        IrisBiome second = new IrisBiome();
        AtomicInteger reads = new AtomicInteger();
        ProceduralStream<IrisBiome> stream = ProceduralStream.of((x, z) -> {
            reads.incrementAndGet();
            return x + z < 0D ? first : second;
        }, Interpolated.of(value -> 0D, value -> first));
        IrisInterpolator interpolator = new IrisInterpolator();
        Fixture fixture = new Fixture(stream);
        fixture.setBounds(interpolator, first, -15.25D, 63.5D);
        fixture.setBounds(interpolator, second, 7.75D, 127.25D);
        int uncachedReads = 0;

        for (int z = -32; z <= 32; z += 4) {
            for (int x = -32; x <= 32; x += 4) {
                AtomicInteger expectedReads = new AtomicInteger();
                NoiseBounds expected = interpolator.interpolateBounds(x, z, (xx, zz) -> {
                    expectedReads.incrementAndGet();
                    return xx + zz < 0D ? new NoiseBounds(-15.25D, 63.5D) : new NoiseBounds(7.75D, 127.25D);
                });
                assertBits(expected, fixture.sample(interpolator, x, z));
                uncachedReads += expectedReads.get();
            }
        }

        assertTrue(reads.get() < uncachedReads / 4);
    }

    @Test
    public void replacingBiomeStreamInvalidatesRetainedSamples() throws Exception {
        IrisBiome first = new IrisBiome();
        IrisBiome second = new IrisBiome();
        Fixture fixture = new Fixture(constant(first));
        IrisInterpolator interpolator = new IrisInterpolator();
        fixture.setBounds(interpolator, first, -10D, 20D);
        fixture.setBounds(interpolator, second, 50D, 80D);

        assertBits(new NoiseBounds(-10D, 20D), fixture.sample(interpolator, 0, 0));
        fixture.setBaseBiomes(constant(second));
        assertBits(new NoiseBounds(50D, 80D), fixture.sample(interpolator, 0, 0));
    }

    @Test
    public void newComplexDoesNotReusePreviousComplexSamples() throws Exception {
        IrisBiome first = new IrisBiome();
        IrisBiome second = new IrisBiome();
        Fixture firstFixture = new Fixture(constant(first));
        Fixture secondFixture = new Fixture(constant(second));
        IrisInterpolator interpolator = new IrisInterpolator();
        firstFixture.setBounds(interpolator, first, -10D, 20D);
        secondFixture.setBounds(interpolator, second, 50D, 80D);

        assertBits(new NoiseBounds(-10D, 20D), firstFixture.sample(interpolator, 0, 0));
        assertBits(new NoiseBounds(50D, 80D), secondFixture.sample(interpolator, 0, 0));
        assertBits(new NoiseBounds(-10D, 20D), firstFixture.sample(interpolator, 0, 0));
    }

    @Test
    public void nestedPassDoesNotReplaceOuterGeneratorBounds() throws Exception {
        IrisBiome biome = new IrisBiome();
        Fixture fixture = new Fixture(constant(biome));
        IrisInterpolator nested = new IrisInterpolator().setHorizontalScale(19D);
        fixture.setBounds(nested, biome, 50D, 80D);
        IrisInterpolator outer = new IrisInterpolator() {
            @Override
            public NoiseBounds interpolateBounds(double x, double z, NoiseBoundsProvider provider) {
                NoiseBounds before = provider.noise(x, z);
                assertBits(new NoiseBounds(50D, 80D), fixture.sample(nested, x, z));
                assertBits(before, provider.noise(x, z));
                return before;
            }
        };
        fixture.setBounds(outer, biome, -10D, 20D);

        assertBits(new NoiseBounds(-10D, 20D), fixture.sample(outer, 0D, 0D));
        assertBits(new NoiseBounds(-10D, 20D), fixture.sample(outer, 0D, 0D));
    }

    @Test
    public void coordinateMemoKeepsExactKeysAndBoundedStorage() throws Exception {
        CoordinateBiomeCache cache = new CoordinateBiomeCache(4096);
        IrisBiome first = new IrisBiome();
        IrisBiome second = new IrisBiome();
        double[][] coordinates = {{0D, -0D}, {-0D, 0D}, {-0.25D, 0.75D}, {-0.75D, 0.25D},
                {0.125D, 0.125D}, {Math.nextUp(0.125D), 0.125D}, {1e12D, -1e12D}};

        for (double[] coordinate : coordinates) {
            cache.put(coordinate[0], coordinate[1], first);
            assertSame(first, cache.get(coordinate[0], coordinate[1]));
            assertNull(cache.get(Math.nextUp(coordinate[0]), coordinate[1]));
        }
        for (int i = 0; i < 100_000; i++) {
            cache.put((double) i, (double) -i, second);
            assertSame(second, cache.get((double) i, (double) -i));
        }
        for (double[] coordinate : coordinates) {
            Object result = cache.get(coordinate[0], coordinate[1]);
            assertTrue(result == null || result == first);
        }
        Field values = CoordinateBiomeCache.class.getDeclaredField("values");
        values.setAccessible(true);
        assertEquals(4096, ((Object[]) values.get(cache)).length);
    }

    private static ProceduralStream<IrisBiome> constant(IrisBiome biome) {
        return ProceduralStream.of((x, z) -> biome, Interpolated.of(value -> 0D, value -> biome));
    }

    private static void assertBits(NoiseBounds expected, NoiseBounds actual) {
        assertEquals(Double.doubleToLongBits(expected.min()), Double.doubleToLongBits(actual.min()));
        assertEquals(Double.doubleToLongBits(expected.max()), Double.doubleToLongBits(actual.max()));
    }

    private static final class Fixture {
        private final StubTerrainBiomes biomes;
        private final Map<IrisInterpolator, IdentityHashMap<IrisBiome, GeneratorBounds>> bounds = new HashMap<>();
        private final List<IrisInterpolator> interpolators = new ArrayList<>();
        private NoiseBoundsGrid grid;

        private Fixture(ProceduralStream<IrisBiome> stream) {
            biomes = new StubTerrainBiomes(stream);
        }

        private void setBaseBiomes(ProceduralStream<IrisBiome> stream) {
            biomes.setBaseBiomes(stream);
        }

        private void setBounds(IrisInterpolator interpolator, IrisBiome biome, double min, double max) {
            if (!bounds.containsKey(interpolator)) {
                interpolators.add(interpolator);
            }
            bounds.computeIfAbsent(interpolator, ignored -> new IdentityHashMap<>())
                    .put(biome, new GeneratorBounds(min, max));
        }

        private NoiseBounds sample(IrisInterpolator interpolator, double x, double z) {
            return grid().sampleBounds(interpolators.indexOf(interpolator), x, z);
        }

        private NoiseBounds sampleOnOtherThread(IrisInterpolator interpolator, double x, double z) throws Exception {
            NoiseBoundsGrid sampled = grid();
            int group = interpolators.indexOf(interpolator);
            try (ExecutorService otherThread = Executors.newSingleThreadExecutor()) {
                return otherThread.submit(() -> sampled.sampleBounds(group, x, z)).get();
            }
        }

        private NoiseBoundsGrid grid() {
            if (grid == null) {
                GeneratorGroup[] groups = new GeneratorGroup[interpolators.size()];
                for (int group = 0; group < groups.length; group++) {
                    groups[group] = new GeneratorGroup(interpolators.get(group), new IrisGenerator[0]);
                }
                grid = new NoiseBoundsGrid(new TerrainGenerators(groups, bounds), biomes, null, 1, false);
            }
            return grid;
        }
    }
}
