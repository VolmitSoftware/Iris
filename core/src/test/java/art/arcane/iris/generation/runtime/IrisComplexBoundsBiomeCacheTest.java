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

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Answers.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.mockingDetails;

public class IrisComplexBoundsBiomeCacheTest {
    private static final List<String> MEMO_ARRAYS = List.of("xBits", "zBits", "values");

    @Test
    public void cachedBiomeColumnsReuseFractionalSamplesWithSignedParity() throws Exception {
        IrisInterpolator interpolator = new IrisInterpolator()
                .setFunction(InterpolationMethod.STARCAST_12).setHorizontalScale(1.25D);
        IrisBiome first = biome(interpolator, -15, 63);
        IrisBiome second = biome(interpolator, 7, 127);
        ProceduralStream<IrisBiome> source = ProceduralStream.of(
                (x, z) -> x.intValue() < 0 || z.intValue() < 0 ? first : second,
                Interpolated.of(value -> 0D, value -> first));
        try (MockedStatic<IrisServices> services = mockStatic(IrisServices.class)) {
            services.when(() -> IrisServices.get(PreservationRegistry.class))
                    .thenReturn(mock(PreservationRegistry.class));
            CachedStream2D<IrisBiome> stream = spy(new CachedStream2D<>("bounds", mock(Engine.class), source));
            Fixture fixture = new Fixture(stream, first, second);
            AtomicInteger requestedSamples = new AtomicInteger();
            Set<Long> columns = new HashSet<>();
            for (int z = -2; z <= 2; z++) {
                for (int x = -2; x <= 2; x++) {
                    NoiseBounds expected = interpolator.interpolateBounds(x, z, (xx, zz) -> {
                        requestedSamples.incrementAndGet();
                        columns.add(((long) (int) xx << 32) | ((int) zz & 0xffffffffL));
                        return (int) xx < 0 || (int) zz < 0
                                ? new NoiseBounds(-15D, 63D) : new NoiseBounds(7D, 127D);
                    });
                    assertBits(expected, fixture.sample(x, z));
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
        IrisInterpolator interpolator = new IrisInterpolator()
                .setFunction(InterpolationMethod.STARCAST_12).setHorizontalScale(1.25D);
        IrisBiome first = biome(interpolator, -15, 63);
        IrisBiome second = biome(interpolator, 7, 127);
        ProceduralStream<IrisBiome> source = ProceduralStream.of(
                (x, z) -> x.intValue() < 0 || z.intValue() < 0 ? first : second,
                Interpolated.of(value -> 0D, value -> first));
        try (MockedStatic<IrisServices> services = mockStatic(IrisServices.class)) {
            services.when(() -> IrisServices.get(PreservationRegistry.class))
                    .thenReturn(mock(PreservationRegistry.class));
            CachedStream2D<IrisBiome> stream = spy(new CachedStream2D<>("bounds", mock(Engine.class), source));
            Fixture fixture = new Fixture(stream, first, second);
            // Outside the shared memory budget, which empties the cache when the heap is full.
            SharedBoundsBiomes shared = new SharedBoundsBiomes(stream);
            shared.limit(1L << 20);
            fixture.set("sharedBoundsBiomes", shared);
            for (int z = -2; z <= 2; z++) {
                for (int x = -2; x <= 2; x++) {
                    fixture.sample(x, z);
                }
            }
            long firstReads = streamReads(stream);
            fixture.forgetThreadMemos();
            for (int z = -2; z <= 2; z++) {
                for (int x = -2; x <= 2; x++) {
                    NoiseBounds expected = interpolator.interpolateBounds(x, z, (xx, zz) ->
                            (int) xx < 0 || (int) zz < 0
                                    ? new NoiseBounds(-15D, 63D) : new NoiseBounds(7D, 127D));
                    assertBits(expected, fixture.sample(x, z));
                }
            }
            assertTrue(firstReads > 0L);
            assertTrue(streamReads(stream) - firstReads < firstReads);
        }
    }

    @Test
    public void replacingAWholeColumnStreamDropsSharedSamples() throws Exception {
        IrisInterpolator interpolator = new IrisInterpolator();
        IrisBiome first = biome(interpolator, -10, 20);
        IrisBiome second = biome(interpolator, 50, 80);
        try (MockedStatic<IrisServices> services = mockStatic(IrisServices.class)) {
            services.when(() -> IrisServices.get(PreservationRegistry.class))
                    .thenReturn(mock(PreservationRegistry.class));
            Fixture fixture = new Fixture(new CachedStream2D<>("bounds", mock(Engine.class), constant(first)), first, second);

            assertBits(new NoiseBounds(-10D, 20D), fixture.sample(0, 0));
            fixture.complex.setBaseBiomeStream(new CachedStream2D<>("bounds", mock(Engine.class), constant(second)));
            fixture.forgetThreadMemos();
            assertBits(new NoiseBounds(50D, 80D), fixture.sample(0, 0));
        }
    }

    private static long streamReads(CachedStream2D<IrisBiome> stream) {
        return mockingDetails(stream).getInvocations().stream()
                .filter(invocation -> invocation.getMethod().getName().equals("get"))
                .count();
    }

    @Test
    public void uncachedBiomeStreamsPreserveFractionalSamplesWithinOneColumn() throws Exception {
        IrisInterpolator sampling = new IrisInterpolator() {
            @Override
            public NoiseBounds interpolateBounds(double x, double z, NoiseBoundsProvider provider) {
                return provider.noise(x, z);
            }
        };
        IrisBiome first = biome(sampling, -10, 20);
        IrisBiome second = biome(sampling, 50, 80);
        ProceduralStream<IrisBiome> source = ProceduralStream.of(
                (x, z) -> x < -0.5D || z > 0.5D ? first : second,
                Interpolated.of(value -> 0D, value -> first));
        Fixture fixture = new Fixture(source, first, second);
        assertBits(new NoiseBounds(-10D, 20D), fixture.sample(-0.75D, 0.25D));
        assertBits(new NoiseBounds(50D, 80D), fixture.sample(-0.25D, 0.25D));
        assertBits(new NoiseBounds(-10D, 20D), fixture.sample(-0.25D, 0.75D));
    }

    @Test
    public void adjacentPassesReuseSamplesWithoutChangingInterpolationBits() throws Exception {
        IrisInterpolator interpolator = new IrisInterpolator();
        IrisBiome first = biome(interpolator, -15, 63);
        IrisBiome second = biome(interpolator, 7, 127);
        AtomicInteger reads = new AtomicInteger();
        ProceduralStream<IrisBiome> stream = ProceduralStream.of((x, z) -> {
            reads.incrementAndGet();
            return x + z < 0D ? first : second;
        }, Interpolated.of(value -> 0D, value -> first));
        Fixture fixture = new Fixture(stream, first, second);
        int uncachedReads = 0;

        for (int z = -32; z <= 32; z += 4) {
            for (int x = -32; x <= 32; x += 4) {
                AtomicInteger expectedReads = new AtomicInteger();
                NoiseBounds expected = interpolator.interpolateBounds(x, z, (xx, zz) -> {
                    expectedReads.incrementAndGet();
                    return xx + zz < 0D ? new NoiseBounds(-15D, 63D) : new NoiseBounds(7D, 127D);
                });
                assertBits(expected, fixture.sample(x, z));
                uncachedReads += expectedReads.get();
            }
        }

        assertTrue(reads.get() < uncachedReads / 4);
    }

    @Test
    public void replacingBiomeStreamInvalidatesRetainedSamples() throws Exception {
        IrisInterpolator interpolator = new IrisInterpolator();
        IrisBiome first = biome(interpolator, -10, 20);
        IrisBiome second = biome(interpolator, 50, 80);
        Fixture fixture = new Fixture(constant(first), first, second);

        assertBits(new NoiseBounds(-10D, 20D), fixture.sample(0, 0));
        fixture.complex.setBaseBiomeStream(constant(second));
        assertBits(new NoiseBounds(50D, 80D), fixture.sample(0, 0));
    }

    @Test
    public void replacingBiomeStreamInvalidatesTheGridOfARoundBlend() throws Exception {
        IrisInterpolator interpolator = new IrisInterpolator().setFunction(InterpolationMethod.ROUND).setHorizontalScale(12D);
        IrisBiome first = biome(interpolator, -10, 20);
        IrisBiome second = biome(interpolator, 50, 80);
        Fixture fixture = new Fixture(constant(first), first, second);

        assertBits(new NoiseBounds(-10D, 20D), fixture.sample(0, 0));
        fixture.complex.setBaseBiomeStream(constant(second));
        assertBits(new NoiseBounds(50D, 80D), fixture.sample(0, 0));
    }

    @Test
    public void theGridOfARoundBlendChangesNoBit() throws Exception {
        for (double scale : new double[]{1D, 6D, 52D}) {
            IrisInterpolator interpolator = new IrisInterpolator().setFunction(InterpolationMethod.ROUND).setHorizontalScale(scale);
            IrisBiome[] biomes = {biome(interpolator, -10, 20), biome(interpolator, 50, 80), biome(interpolator, -90, 3), FixedLink.biome()};
            ProceduralStream<IrisBiome> stream = ProceduralStream.of(
                    (x, z) -> biomes[(int) Math.floorMod(Math.round(Math.floor(x / 9D)) * 7L + Math.round(Math.floor(z / 5D)) * 3L, 4L)],
                    Interpolated.of(value -> 0D, value -> biomes[0]));
            Fixture fixture = new Fixture(stream, biomes);
            for (int[] origin : new int[][]{{-8, -8}, {19_999_992, -20_000_008}}) {
                for (int corner = 0; corner < 34 * 34; corner++) {
                    int x = origin[0] + (corner * 5 % 34) * 4;
                    int z = origin[1] + corner / 34 * 4;
                    NoiseBounds remembered = fixture.sample(x, z);
                    BoundsBlend blend = new BoundsBlend();
                    blend.begin();
                    blend.add(fixture.generators, 0, x, z, (group, sampleX, sampleZ) -> fixture.generators.links(group, stream.get(sampleX, sampleZ)));
                    assertBits(blend.result().of(0), remembered);
                }
            }
        }
    }

    @Test
    public void roundBlendsRememberNoFailedLookup() throws Exception {
        IrisInterpolator interpolator = new IrisInterpolator().setFunction(InterpolationMethod.ROUND).setHorizontalScale(12D);
        IrisBiome first = biome(interpolator, -10, 20);
        AtomicBoolean broken = new AtomicBoolean(true);
        ProceduralStream<IrisBiome> stream = ProceduralStream.of((x, z) -> {
            if (broken.get() && x > 10D) {
                throw new IllegalStateException("biome lookup");
            }
            return first;
        }, Interpolated.of(value -> 0D, value -> first));
        Fixture fixture = new Fixture(stream, first, first);

        double blended = fixture.sample(0, 0).max();
        assertTrue(blended > 0D && blended < 20D);
        broken.set(false);
        assertBits(new NoiseBounds(-10D, 20D), fixture.sample(0, 0));
    }

    @Test
    public void newComplexDoesNotReusePreviousComplexSamples() throws Exception {
        IrisInterpolator interpolator = new IrisInterpolator();
        IrisBiome first = biome(interpolator, -10, 20);
        IrisBiome second = biome(interpolator, 50, 80);
        Fixture firstFixture = new Fixture(constant(first), first, second);
        Fixture secondFixture = new Fixture(constant(second), first, second);

        assertBits(new NoiseBounds(-10D, 20D), firstFixture.sample(0, 0));
        assertBits(new NoiseBounds(50D, 80D), secondFixture.sample(0, 0));
        assertBits(new NoiseBounds(-10D, 20D), firstFixture.sample(0, 0));
    }

    @Test
    public void nestedPassDoesNotReplaceOuterGeneratorBounds() throws Exception {
        NestingInterpolator outer = new NestingInterpolator();
        IrisBiome first = biome(outer, -10, 20);
        IrisBiome second = biome(outer, 50, 80);
        Fixture fixture = new Fixture(ProceduralStream.of((x, z) -> x < 100D ? first : second,
                Interpolated.of(value -> 0D, value -> first)), first, second);
        outer.fixture = fixture;

        assertBits(new NoiseBounds(-10D, 20D), fixture.sample(0D, 0D));
        assertBits(new NoiseBounds(-10D, 20D), fixture.sample(0D, 0D));
        assertEquals(2, outer.nestedPasses);
    }

    @Test
    public void coordinateMemoKeepsExactKeysAndBoundedStorage() throws Exception {
        Class<?> type = Class.forName("art.arcane.iris.generation.runtime.IrisComplex$CoordinateBiomeCache");
        Constructor<?> constructor = type.getDeclaredConstructor(int.class);
        constructor.setAccessible(true);
        Object cache = constructor.newInstance(4096);
        Method get = type.getDeclaredMethod("get", double.class, double.class);
        Method put = type.getDeclaredMethod("put", double.class, double.class, Object.class);
        get.setAccessible(true);
        put.setAccessible(true);
        IrisBiome first = new IrisBiome();
        IrisBiome second = new IrisBiome();
        double[][] coordinates = {{0D, -0D}, {-0D, 0D}, {-0.25D, 0.75D}, {-0.75D, 0.25D},
                {0.125D, 0.125D}, {Math.nextUp(0.125D), 0.125D}, {1e12D, -1e12D}};

        for (double[] coordinate : coordinates) {
            put.invoke(cache, coordinate[0], coordinate[1], first);
            assertSame(first, get.invoke(cache, coordinate[0], coordinate[1]));
            assertNull(get.invoke(cache, Math.nextUp(coordinate[0]), coordinate[1]));
        }
        for (int i = 0; i < 100_000; i++) {
            put.invoke(cache, (double) i, (double) -i, second);
            assertSame(second, get.invoke(cache, (double) i, (double) -i));
        }
        for (double[] coordinate : coordinates) {
            Object result = get.invoke(cache, coordinate[0], coordinate[1]);
            assertTrue(result == null || result == first);
        }
        Field values = type.getDeclaredField("values");
        values.setAccessible(true);
        assertEquals(4096, ((Object[]) values.get(cache)).length);
    }

    @Test
    public void coordinateMemoAllocatesWithItsFirstSample() throws Exception {
        Class<?> type = Class.forName("art.arcane.iris.generation.runtime.IrisComplex$CoordinateBiomeCache");
        Constructor<?> constructor = type.getDeclaredConstructor(int.class);
        constructor.setAccessible(true);
        Object cache = constructor.newInstance(4096);
        Method get = type.getDeclaredMethod("get", double.class, double.class);
        Method put = type.getDeclaredMethod("put", double.class, double.class, Object.class);
        Method clear = type.getDeclaredMethod("clear");
        get.setAccessible(true);
        put.setAccessible(true);
        clear.setAccessible(true);

        clear.invoke(cache);
        for (double x : new double[]{0D, -0D, 1.5D}) {
            for (double z : new double[]{0D, -0D, 1.5D}) {
                assertNull(get.invoke(cache, x, z));
            }
        }
        assertUnallocated(cache);

        IrisBiome sample = new IrisBiome();
        put.invoke(cache, 0D, -0D, sample);
        assertSame(sample, get.invoke(cache, 0D, -0D));
        assertNull(get.invoke(cache, 0D, 0D));
        assertNull(get.invoke(cache, -0D, 0D));
        assertNull(get.invoke(cache, -0D, -0D));

        Object values = read(cache, "values");
        clear.invoke(cache);
        assertNull(get.invoke(cache, 0D, -0D));
        assertSame(values, read(cache, "values"));
        put.invoke(cache, 0D, 0D, sample);
        assertSame(sample, get.invoke(cache, 0D, 0D));
        assertNull(get.invoke(cache, 0D, -0D));
    }

    @Test
    public void roundBlendsNeverAllocateTheCoordinateMemo() throws Exception {
        IrisInterpolator interpolator = new IrisInterpolator().setFunction(InterpolationMethod.ROUND).setHorizontalScale(12D);
        IrisBiome first = biome(interpolator, -10, 20);
        IrisBiome second = biome(interpolator, 50, 80);
        Fixture fixture = new Fixture(constant(first), first, second);
        for (int x = -64; x <= 64; x += 16) {
            assertBits(new NoiseBounds(-10D, 20D), fixture.sample(x, -x));
        }
        assertUnallocated(fixture.memo());

        fixture.complex.setBaseBiomeStream(constant(second));
        for (int x = -64; x <= 64; x += 16) {
            assertBits(new NoiseBounds(50D, 80D), fixture.sample(x, -x));
        }
        assertUnallocated(fixture.memo());
    }

    @Test
    public void pointBlendsKeepOneCoordinateMemoAcrossStreams() throws Exception {
        IrisInterpolator interpolator = new IrisInterpolator()
                .setFunction(InterpolationMethod.STARCAST_12).setHorizontalScale(1.25D);
        IrisBiome first = biome(interpolator, -10, 20);
        IrisBiome second = biome(interpolator, 50, 80);
        AtomicInteger reads = new AtomicInteger();
        Fixture fixture = new Fixture(ProceduralStream.of((x, z) -> {
            reads.incrementAndGet();
            return first;
        }, Interpolated.of(value -> 0D, value -> first)), first, second);
        assertUnallocated(fixture.memo());

        assertBits(new NoiseBounds(-10D, 20D), fixture.sample(0D, 0D));
        Object values = read(fixture.memo(), "values");
        assertEquals(4096, ((Object[]) values).length);
        int firstReads = reads.get();
        assertTrue(firstReads > 0);
        assertBits(new NoiseBounds(-10D, 20D), fixture.sample(0D, 0D));
        assertTrue(reads.get() - firstReads < firstReads);

        fixture.complex.setBaseBiomeStream(constant(second));
        assertBits(new NoiseBounds(50D, 80D), fixture.sample(0D, 0D));
        assertSame(values, read(fixture.memo(), "values"));
    }

    @Test
    public void aBusySamplerLeavesItsMemoUntouched() throws Exception {
        IrisInterpolator interpolator = new IrisInterpolator()
                .setFunction(InterpolationMethod.STARCAST_12).setHorizontalScale(1.25D);
        IrisBiome first = biome(interpolator, -10, 20);
        Fixture fixture = new Fixture(constant(first), first);
        Object sampler = fixture.sampler();
        Method bind = sampler.getClass().getDeclaredMethod("bind", IrisComplex.class);
        Method release = sampler.getClass().getDeclaredMethod("release");
        bind.setAccessible(true);
        release.setAccessible(true);

        bind.invoke(sampler, fixture.complex);
        assertBits(new NoiseBounds(-10D, 20D), fixture.sample(0D, 0D));
        assertUnallocated(fixture.memo());
        release.invoke(sampler);
        assertUnallocated(fixture.memo());

        assertBits(new NoiseBounds(-10D, 20D), fixture.sample(0D, 0D));
        assertEquals(4096, ((Object[]) read(fixture.memo(), "values")).length);
    }

    private static void assertUnallocated(Object memo) throws ReflectiveOperationException {
        for (String array : MEMO_ARRAYS) {
            assertNull(array, read(memo, array));
        }
    }

    private static Object read(Object owner, String name) throws ReflectiveOperationException {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static ProceduralStream<IrisBiome> constant(IrisBiome biome) {
        return ProceduralStream.of((x, z) -> biome, Interpolated.of(value -> 0D, value -> biome));
    }

    private static IrisBiome biome(IrisInterpolator interpolator, int min, int max) {
        IrisGenerator generator = new IrisGenerator();
        generator.setLoadKey("shape");
        return FixedLink.biome(new FixedLink(generator.setInterpolator(interpolator), min, max));
    }

    private static void assertBits(NoiseBounds expected, NoiseBounds actual) {
        assertEquals(Double.doubleToLongBits(expected.min()), Double.doubleToLongBits(actual.min()));
        assertEquals(Double.doubleToLongBits(expected.max()), Double.doubleToLongBits(actual.max()));
    }

    private static final class NestingInterpolator extends IrisInterpolator {
        private Fixture fixture;
        private boolean nested;
        private int nestedPasses;

        @Override
        public NoiseBounds interpolateBounds(double x, double z, NoiseBoundsProvider provider) {
            if (nested) {
                return provider.noise(x, z);
            }
            NoiseBounds before = provider.noise(x, z);
            nested = true;
            try {
                assertBits(new NoiseBounds(50D, 80D), fixture.sample(x + 200D, z));
                nestedPasses++;
            } finally {
                nested = false;
            }
            provider.noise(x, z);
            return before;
        }
    }

    private static final class Fixture {
        private final IrisComplex complex = mock(IrisComplex.class, CALLS_REAL_METHODS);
        private final TerrainGenerators generators;

        private Fixture(ProceduralStream<IrisBiome> stream, IrisBiome... biomes) throws ReflectiveOperationException {
            complex.setBaseBiomeStream(stream);
            generators = TerrainGenerators.compile(List.of(biomes), FixedLink::find);
            set("terrainGenerators", generators);
            forgetThreadMemos();
        }

        private NoiseBounds sample(double x, double z) {
            return complex.sampleBounds(new BoundsBlend(), x, z).of(0);
        }

        private Object sampler() throws ReflectiveOperationException {
            Field field = IrisComplex.class.getDeclaredField("boundsSampler");
            field.setAccessible(true);
            return ((ThreadSlots<?>) field.get(complex)).get();
        }

        private Object memo() throws ReflectiveOperationException {
            return read(sampler(), "sampleCache");
        }

        private void forgetThreadMemos() throws ReflectiveOperationException {
            Constructor<?> sampler = Class.forName("art.arcane.iris.generation.runtime.IrisComplex$BoundsSampler").getDeclaredConstructor();
            sampler.setAccessible(true);
            set("boundsSampler", new ThreadSlots<>(() -> {
                try {
                    return sampler.newInstance();
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }));
        }

        private void set(String name, Object value) throws ReflectiveOperationException {
            Field field = IrisComplex.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(complex, value);
        }
    }
}
