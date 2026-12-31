package art.arcane.iris.generation.biome;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class IrisBiomeLayerHeightCacheTest {
    private static final PackRuntime RUNTIME = PackRuntime.standalone(null);

    private static final long TERRAIN_SEED = 7191L;
    private static final long CARVE_SEED = -872315L;
    private static final long FLOATING_SEED = (TERRAIN_SEED ^ 0x7EB0A73F1DCE514DL)
            + (0x7A4E ^ "magnetics/glass-shard".hashCode());

    @Test
    public void layerHeightUsesEachCallerSeedInEitherOrder() {
        IrisBiomePaletteLayer layer = layer();
        assertNoise(layer().getHeightGenerator(new RNG(CARVE_SEED), RUNTIME),
                layer.getHeightGenerator(new RNG(CARVE_SEED), RUNTIME));
        assertNoise(layer().getHeightGenerator(new RNG(FLOATING_SEED), RUNTIME),
                layer.getHeightGenerator(new RNG(FLOATING_SEED), RUNTIME));
        IrisBiomePaletteLayer reversed = layer();
        assertNoise(layer.getHeightGenerator(new RNG(FLOATING_SEED), RUNTIME),
                reversed.getHeightGenerator(new RNG(FLOATING_SEED), RUNTIME));
        assertNoise(layer.getHeightGenerator(new RNG(CARVE_SEED), RUNTIME),
                reversed.getHeightGenerator(new RNG(CARVE_SEED), RUNTIME));
    }

    @Test
    public void sharedSurfaceCarveAndFloatingBiomeIgnoresWarmOrder() {
        IrisBiome biome = biome();
        long[] seeds = {FLOATING_SEED, CARVE_SEED, TERRAIN_SEED, FLOATING_SEED + 733L};
        for (long seed : seeds) {
            assertGenerators(RUNTIME.biome(biome()).layerHeights(seed),
                    RUNTIME.biome(biome).layerHeights(seed));
        }
        IrisBiome reversed = biome();
        for (int i = seeds.length - 1; i >= 0; i--) {
            assertGenerators(RUNTIME.biome(biome).layerHeights(seeds[i]),
                    RUNTIME.biome(reversed).layerHeights(seeds[i]));
        }
        assertNotEquals(RUNTIME.biome(biome).layerHeights(TERRAIN_SEED).get(0).noise(13, -29),
                RUNTIME.biome(biome).layerHeights(FLOATING_SEED).get(0).noise(13, -29), 0D);
    }

    @Test
    public void concurrentSurfaceCarveAndFloatingCallersMatchIsolatedBiomes() throws Exception {
        IrisBiome shared = biome();
        ExecutorService executor = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> tasks = new ArrayList<>();
        long[] seeds = {TERRAIN_SEED, CARVE_SEED, FLOATING_SEED, FLOATING_SEED + 733L};
        try {
            for (int worker = 0; worker < 8; worker++) {
                long seed = seeds[worker % seeds.length];
                KList<CNG> expected = RUNTIME.biome(biome()).layerHeights(seed);
                tasks.add(executor.submit(() -> {
                    assertTrue(start.await(5, TimeUnit.SECONDS));
                    for (int sample = 0; sample < 30; sample++) {
                        assertGenerators(expected, RUNTIME.biome(shared).layerHeights(seed));
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> task : tasks) {
                task.get(10, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    public void runtimeIdentitiesDoNotReuseHeightGenerators() {
        IrisBiome biome = biome();
        IrisData data = MockPackData.create();
        PackRuntime standalone = data.standalonePackRuntime();
        PackRuntime otherData = MockPackData.create().standalonePackRuntime();
        PackRuntime engineScope = PackRuntime.forEngine(mock(Engine.class), data);
        RNG rng = new RNG(TERRAIN_SEED);
        KList<CNG> original = standalone.biome(biome).layerHeights(rng.getSeed());
        assertSame(original, standalone.biome(biome).layerHeights(rng.getSeed()));
        for (PackRuntime other : new PackRuntime[]{otherData, engineScope}) {
            KList<CNG> separate = other.biome(biome).layerHeights(rng.getSeed());
            assertNotSame(original, separate);
            assertNotSame(original.get(0), separate.get(0));
            assertGenerators(original, separate);
        }
        assertSame(original, standalone.biome(biome).layerHeights(rng.getSeed()));
    }

    @Test
    public void materialBandsMatchIsolatedGenerationAcrossSurfaceSeaAndCeiling() {
        NativeBlockState first = mock(NativeBlockState.class);
        NativeBlockState second = mock(NativeBlockState.class);
        IrisBiome shared = materialBiome(first, second);
        IrisDimension dimension = new IrisDimension();
        long[] seeds = {FLOATING_SEED, TERRAIN_SEED, CARVE_SEED, FLOATING_SEED + 733L};
        for (long seed : seeds) {
            IrisBiome isolated = materialBiome(first, second);
            RNG rng = new RNG(seed);
            for (int x = -65; x <= 65; x += 7) {
                assertEquals(isolated.generateLayers(dimension, x, -x, rng, 64, 120, RUNTIME, null),
                        shared.generateLayers(dimension, x, -x, rng, 64, 120, RUNTIME, null));
                assertEquals(isolated.generateCeilingLayers(dimension, x, -x, rng, 64, 120, RUNTIME, null),
                        shared.generateCeilingLayers(dimension, x, -x, rng, 64, 120, RUNTIME, null));
                assertEquals(isolated.generateSeaLayers(x, -x, rng, 64, RUNTIME),
                        shared.generateSeaLayers(x, -x, rng, 64, RUNTIME));
            }
        }
    }

    @Test
    public void deepLayersRespectSmallAndUnboundedColumnRequests() {
        NativeBlockState upper = mock(NativeBlockState.class);
        NativeBlockState lower = mock(NativeBlockState.class);
        KList<IrisBiomePaletteLayer> layers = new KList<>(
                IrisBiomeCeilingLayerTest.layer(upper, 3), IrisBiomeCeilingLayerTest.layer(lower, 96));
        IrisBiome biome = new IrisBiome().setLayers(layers).setCaveCeilingLayers(layers).setSeaLayers(layers);
        IrisDimension dimension = new IrisDimension();
        RNG rng = new RNG(TERRAIN_SEED);
        for (int limit : new int[]{-1, 0, 1, 3, 10, 11, 96, Integer.MAX_VALUE}) {
            List<NativeBlockState> expected = new ArrayList<>();
            for (int depth = 0; depth < Math.min(limit, 99); depth++) {
                expected.add(depth < 3 ? upper : lower);
            }
            assertEquals(expected, biome.generateLayers(dimension, -5D, 3D, rng, limit, 120, RUNTIME, null));
            assertEquals(expected, biome.generateCeilingLayers(dimension, -5D, 3D, rng, limit, 120, RUNTIME, null));
            assertEquals(expected, biome.generateSeaLayers(-5D, 3D, rng, limit, RUNTIME));
        }
    }

    @Test
    public void evictionRecomputesTheSameNoise() {
        IrisBiome biome = biome();
        KList<CNG> original = RUNTIME.biome(biome).layerHeights(TERRAIN_SEED);
        for (int seed = 0; seed < 96; seed++) {
            RUNTIME.biome(biome).layerHeights(seed);
        }
        KList<CNG> recomputed = RUNTIME.biome(biome).layerHeights(TERRAIN_SEED);
        assertNotSame(original, recomputed);
        assertNotSame(original.get(0), recomputed.get(0));
        assertGenerators(original, recomputed);
    }

    private static IrisBiomePaletteLayer layer() {
        return new IrisBiomePaletteLayer().zero().setMinHeight(1).setMaxHeight(12);
    }

    private static IrisBiome biome() {
        return new IrisBiome().setLayers(new KList<>(layer(), layer().setMinHeight(3).setMaxHeight(5)));
    }

    private static IrisBiome materialBiome(NativeBlockState first, NativeBlockState second) {
        IrisBiomePaletteLayer upper = IrisBiomeCeilingLayerTest.layer(first, 1).setMaxHeight(5);
        IrisBiomePaletteLayer lower = IrisBiomeCeilingLayerTest.layer(second, 3).setMaxHeight(12);
        KList<IrisBiomePaletteLayer> layers = new KList<>(upper, lower);
        return new IrisBiome().setLayers(layers).setCaveCeilingLayers(layers).setSeaLayers(layers);
    }

    private static void assertGenerators(KList<CNG> expected, KList<CNG> actual) {
        assertEquals(expected.size(), actual.size());
        for (int index = 0; index < expected.size(); index++) {
            assertNoise(expected.get(index), actual.get(index));
        }
    }

    private static void assertNoise(CNG expected, CNG actual) {
        for (int x = -97; x <= 97; x += 13) {
            assertEquals(expected.noise(x, x * -3.25), actual.noise(x, x * -3.25), 0D);
        }
    }
}
