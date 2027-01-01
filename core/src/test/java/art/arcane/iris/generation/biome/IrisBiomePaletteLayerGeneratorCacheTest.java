package art.arcane.iris.generation.biome;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.iris.generation.noise.IrisExpression;
import art.arcane.iris.generation.noise.IrisExpressionFunction;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public final class IrisBiomePaletteLayerGeneratorCacheTest {
    private static final int SIGNATURE = 7;
    private static final long LAYER_SIGNATURE = 2L;

    @Test
    public void weightedPaletteMatchesListSamplingForFlatAndZoomedStyles() {
        PackRuntime runtime = MockPackData.create().standalonePackRuntime();
        NativeBlockState middle = mock(NativeBlockState.class);
        KList<NativeBlockState> blocks = new KList<>(mock(NativeBlockState.class), middle, middle,
                mock(NativeBlockState.class));
        for (IrisGeneratorStyle style : List.of(
                new IrisGeneratorStyle(NoiseStyle.SIMPLEX),
                new IrisGeneratorStyle(NoiseStyle.SIMPLEX).setSeed(-79L),
                new IrisGeneratorStyle(NoiseStyle.CELLULAR).setSeed(33L)
                        .setFracture(new IrisGeneratorStyle(NoiseStyle.IRIS)))) {
            IrisBiomePaletteLayer layer = new IrisBiomePaletteLayer().setStyle(style).setZoom(2.75D).setMaxHeight(64);
            layer.getBlockData().aquire(() -> blocks);
            PaletteLayerRuntime linked = runtime.paletteLayer(layer);
            for (long seed : new long[]{-991L, Long.MAX_VALUE}) {
                RNG parent = new RNG(seed);
                for (int depth = 0; depth < 64; depth++) {
                    int signature = SIGNATURE + depth;
                    double x = depth * 3.25D - 107D;
                    double z = 68.5D - depth * 5D;
                    CNG generator = layer.getLayerGenerator(parent, signature, runtime);
                    NativeBlockState expected = style.isSeeded()
                            ? generator.fit(blocks, x, z)
                            : generator.fit(blocks, x / 2.75D, depth / 2.75D, z / 2.75D);
                    assertSame(expected, layer.get(parent, signature, x, depth, z, runtime));
                    assertSame(expected, layer.get(parent, signature, x, depth, z, linked));
                }
            }
        }
    }

    @Test
    public void invalidThreeDimensionalNoiseFallsBackToTheFirstBlock() {
        PackRuntime runtime = MockPackData.create().standalonePackRuntime();
        IrisGeneratorStyle style = mock(IrisGeneratorStyle.class);
        CNG generator = mock(CNG.class);
        when(style.createNoCache(any(RNG.class), any())).thenReturn(generator);
        when(generator.fit(0, 1, 3D, 1D, -2D)).thenReturn(2).thenThrow(new IllegalStateException("Bad noise"));
        IrisBiomePaletteLayer layer = new IrisBiomePaletteLayer().setStyle(style).setZoom(2D);
        NativeBlockState first = mock(NativeBlockState.class);
        layer.getBlockData().aquire(() -> new KList<>(first, mock(NativeBlockState.class)));
        RNG parent = new RNG(11L);
        assertSame(first, layer.get(parent, SIGNATURE, 6D, 2D, -4D, runtime));
        assertSame(first, layer.get(parent, SIGNATURE, 6D, 2D, -4D, runtime));
        verify(generator, times(2)).fit(0, 1, 3D, 1D, -2D);
    }

    @Test
    public void coordinateOnlyLayerSharesOneGeneratorWithoutChangingItsSamples() {
        IrisGeneratorStyle color = new IrisGeneratorStyle().setExpression("color");
        PackRuntime runtime = runtimeWithExpressions(Map.of(
                "material", new IrisExpression()
                        .setExpression("if(y >= 25 + 19 * cos((x-y)/43), 0.90, color(abs(sin((x-y)/19 + z/33)), 0, 0))")
                        .setFunctions(new KList<>(new IrisExpressionFunction().setName("color").setArgs(3).setStyleValue(color))),
                "color", new IrisExpression().setExpression("if(x < 0.03, 0.70, if(x < 0.07, 0.40, 0.10))")));
        IrisGeneratorStyle style = new IrisGeneratorStyle().setExpression("material");
        IrisBiomePaletteLayer layer = new IrisBiomePaletteLayer().zero().setStyle(style);
        CNG shared = layer.getLayerGenerator(new RNG(17L), 0, runtime);
        List<String> blocks = List.of("end_stone", "blackstone", "obsidian", "air");

        for (int depth = 0; depth < 79; depth++) {
            RNG caller = new RNG(17L + depth * 41L);
            long originalSeed = caller.getSeed() + depth + LAYER_SIGNATURE;
            CNG original = style.createNoCache(new RNG(originalSeed), runtime);
            assertSame(shared, layer.getLayerGenerator(caller, depth, runtime));
            for (int x = -32; x < 32; x += 3) {
                double z = 41.5D - x;
                assertEquals(original.fit(blocks, x, depth, z), shared.fit(blocks, x, depth, z));
                assertEquals(original.noise(x, depth, z), shared.noise(x, depth, z), 0D);
            }
        }
    }

    @Test
    public void nestedSeededNoiseKeepsDistinctLayerGenerators() {
        IrisGeneratorStyle style = new IrisGeneratorStyle().setExpression("seeded");
        PackRuntime runtime = runtimeWithExpressions(Map.of(
                "seeded", new IrisExpression().setExpression("noise(x, z)")
                        .setFunctions(new KList<>(new IrisExpressionFunction()
                                .setName("noise").setStyleValue(NoiseStyle.SIMPLEX.style())))));
        IrisBiomePaletteLayer layer = new IrisBiomePaletteLayer().zero().setStyle(style);
        CNG first = layer.getLayerGenerator(new RNG(17L), 0, runtime);
        CNG second = layer.getLayerGenerator(new RNG(29L), 0, runtime);

        assertNotSame(first, second);
        assertEquals(style.createNoCache(new RNG(17L + LAYER_SIGNATURE), runtime).noise(-23D, 7D, 11D),
                first.noise(-23D, 7D, 11D), 0D);
        assertEquals(style.createNoCache(new RNG(29L + LAYER_SIGNATURE), runtime).noise(-23D, 7D, 11D),
                second.noise(-23D, 7D, 11D), 0D);
    }

    @Test
    public void recursiveAndMissingExpressionReferencesDoNotQualifyForSharing() {
        IrisGeneratorStyle recursive = new IrisGeneratorStyle().setExpression("recursive");
        IrisGeneratorStyle missing = new IrisGeneratorStyle().setExpression("missing");
        PackRuntime runtime = runtimeWithExpressions(Map.of(
                "recursive", new IrisExpression().setExpression("again(x, z)")
                        .setFunctions(new KList<>(new IrisExpressionFunction()
                                .setName("again").setStyleValue(recursive)))));

        assertFalse(recursive.isSeedFree(runtime));
        assertFalse(missing.isSeedFree(runtime));
    }

    private static PackRuntime runtimeWithExpressions(Map<String, IrisExpression> contents) {
        IrisData data = MockPackData.create();
        ResourceLoader<IrisExpression> expressions = mock();
        when(data.getExpressionLoader()).thenReturn(expressions);
        when(expressions.load(any(String.class))).thenAnswer(call -> contents.get(call.getArgument(0)));
        return data.standalonePackRuntime();
    }

    @Test
    public void callerSeedsDoNotShareAFirstWinnerGenerator() {
        GeneratorFixture fixture = new GeneratorFixture();

        assertSame(fixture.carveGenerator,
                fixture.layer.getLayerGenerator(new RNG(11L), SIGNATURE, fixture.data.standalonePackRuntime()));
        assertSame(fixture.postGenerator,
                fixture.layer.getLayerGenerator(new RNG(29L), SIGNATURE, fixture.data.standalonePackRuntime()));
        assertSame(fixture.carveGenerator,
                fixture.layer.getLayerGenerator(new RNG(11L), SIGNATURE, fixture.data.standalonePackRuntime()));
    }

    @Test
    public void reverseInitializationOrderKeepsSeedAssignments() {
        GeneratorFixture fixture = new GeneratorFixture();

        assertSame(fixture.postGenerator,
                fixture.layer.getLayerGenerator(new RNG(29L), SIGNATURE, fixture.data.standalonePackRuntime()));
        assertSame(fixture.carveGenerator,
                fixture.layer.getLayerGenerator(new RNG(11L), SIGNATURE, fixture.data.standalonePackRuntime()));
    }

    @Test
    public void concurrentInitializationKeepsSeedAssignments() throws Exception {
        GeneratorFixture fixture = new GeneratorFixture();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<CNG> carve = executor.submit(() -> {
                assertTrue(start.await(5L, TimeUnit.SECONDS));
                return fixture.layer.getLayerGenerator(new RNG(11L), SIGNATURE, fixture.data.standalonePackRuntime());
            });
            Future<CNG> post = executor.submit(() -> {
                assertTrue(start.await(5L, TimeUnit.SECONDS));
                return fixture.layer.getLayerGenerator(new RNG(29L), SIGNATURE, fixture.data.standalonePackRuntime());
            });
            start.countDown();

            assertSame(fixture.carveGenerator, carve.get(5L, TimeUnit.SECONDS));
            assertSame(fixture.postGenerator, post.get(5L, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }

    private static final class GeneratorFixture {
        private final IrisData data = MockPackData.create();
        private final Engine engine = mock(Engine.class);
        private final IrisGeneratorStyle style = mock(IrisGeneratorStyle.class);
        private final CNG carveGenerator = mock(CNG.class);
        private final CNG postGenerator = mock(CNG.class);
        private final IrisBiomePaletteLayer layer = new IrisBiomePaletteLayer().zero().setStyle(style);

        private GeneratorFixture() {
            when(data.getEngine()).thenReturn(engine);
            Map<Long, CNG> generators = Map.of(
                    11L + SIGNATURE + LAYER_SIGNATURE, carveGenerator,
                    29L + SIGNATURE + LAYER_SIGNATURE, postGenerator
            );
            when(style.createNoCache(any(RNG.class), any())).thenAnswer(invocation -> {
                RNG rng = invocation.getArgument(0);
                return generators.get(rng.getSeed());
            });
        }
    }
}
