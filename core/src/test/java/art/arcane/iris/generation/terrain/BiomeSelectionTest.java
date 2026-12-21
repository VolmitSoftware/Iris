package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeEntry;
import art.arcane.iris.generation.image.IrisImageMapValidationException;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.stream.RarityStream;
import art.arcane.iris.generation.stream.WeightedStream;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;

import static org.junit.Assert.*;

public class BiomeSelectionTest {
    @Test
    public void simplexReachesBothEndsAndTracksTheListOrder() {
        var runtime = PackRuntime.standalone(null);
        for (var type : InferredType.values()) {
            var field = NoiseStyle.SIMPLEX.style().zoomed(2.6)
                    .create(new RNG(new SeedManager(1337L).getComplex()).nextParallelRNG(type.ordinal()), runtime)
                    .stream().zoom(3.3);
            var region = new IrisRegion();
            var ids = new IdentityHashMap<IrisBiome, Integer>();
            var pool = new ArrayList<IrisBiome>();
            for (int i = 0; i < 7; i++) {
                region.getBiomeEntries(type).add(IrisBiomeEntry.plain("b" + i));
                pool.add(new IrisBiome().setRarity(1).setInferredType(type));
                ids.put(pool.getLast(), i);
            }
            var direct = new RarityStream<>(field, pool);
            var noise = BiomeSelection.prepare(region, type, field);
            var calibrated = new RarityStream<>(noise, pool);
            var weighted = new WeightedStream<>(field, pool.stream().map(b -> new Weighted<>(b, 1)).toList());
            Collections.swap(pool, 0, 3);
            var swapped = new RarityStream<>(field, pool);
            int[] counts = new int[7];
            int total = 0;
            for (int x = -2500; x <= 2500; x += 13) {
                for (int z = -2500; z <= 2500; z += 13) {
                    double raw = field.getDouble(x, z);
                    IrisBiome pick = calibrated.get(x, z);
                    int index = ids.get(pick);
                    assertSame(pick, direct.pick(raw));
                    assertSame(pick, calibrated.pick(noise.getDouble(x, z)));
                    assertSame(pick, direct.get(x, z));
                    assertEquals(index, Math.max(0, (int) Math.ceil(noise.getDouble(x, z) * 7) - 1));
                    assertSame(pick, weighted.get(x, z));
                    assertSame(pool.get(index), swapped.pick(raw));
                    counts[index]++;
                    total++;
                }
            }
            for (int count : counts) {
                assertEquals(1D / 7, (double) count / total, 0.02D);
            }
        }
    }

    @Test
    public void handlesFlatAndInvalidFieldsWithoutInventingVariation() {
        for (double value : new double[]{0.5, Double.NaN}) {
            var field = ProceduralStream.ofDouble((x, z) -> value);
            assertEquals(value, BiomeSelection.calibrationFor(field, new IrisBiome()).getDouble(42, 0), 0);
        }
    }

    @Test
    public void bothSidesOfABinaryMaskRemainReachable() {
        var field = ProceduralStream.ofDouble((x, z) -> x < 0 ? 0.42 : 0.49);
        var a = new IrisBiome();
        var b = new IrisBiome();
        var selection = new RarityStream<>(field, List.of(a, b));
        assertSame(a, selection.get(-1, 0));
        assertSame(b, selection.get(1, 0));
    }

    @Test
    public void samplingOutsideAFiniteImageDoesNotDisableItsBounds() {
        var field = ProceduralStream.ofDouble((x, z) -> {
            if (Math.abs(x) > 8) {
                throw new IrisImageMapValidationException("Outside image");
            }
            return 0.5;
        });
        var selection = BiomeSelection.calibrationFor(field, new IrisBiome());
        assertEquals(0.5, selection.getDouble(0, 0), 0);
        assertThrows(IrisImageMapValidationException.class, () -> selection.getDouble(100, 0));
    }

    @Test
    public void reproducibleRanksRespectUnequalWeights() {
        var field = ProceduralStream.ofDouble((x, z) -> Math.pow(x / 1000000D, 2));
        var a = new IrisBiome().setRarity(3);
        var b = new IrisBiome().setRarity(1);
        var rarity = new RarityStream<>(field, List.of(a, b));
        var weighted = new WeightedStream<>(field, List.of(new Weighted<>(a, 1), new Weighted<>(b, 3)));
        int hits = 0;
        for (int x = 0; x < 1000000; x += 1000) {
            assertSame(rarity.get(x, 0), weighted.get(x, 0));
            if (weighted.get(x, 0) == a) {
                hits++;
            }
        }
        assertEquals(250, hits, 15);
    }
}
