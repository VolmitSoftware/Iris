package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeEntry;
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
        for (var type : List.of(InferredType.CAVE, InferredType.LAND)) {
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
            assertSame(field, BiomeSelection.prepare(region, type, field));
            var raw = new RarityStream<>(field, pool);
            region.setBiomeSelection(BiomeSelection.QUANTILE_V1);
            var noise = BiomeSelection.prepare(region, type, field);
            var calibrated = new RarityStream<>(noise, pool);
            var weighted = new WeightedStream<>(noise, pool.stream().map(b -> new Weighted<>(b, 1)).toList());
            Collections.swap(pool, 0, 3);
            var swapped = new RarityStream<>(noise, pool);
            int[] counts = new int[7];
            int total = 0;
            for (int x = -2500; x <= 2500; x += 13) {
                for (int z = -2500; z <= 2500; z += 13) {
                    int legacy = ids.get(raw.get(x, z));
                    assertTrue(legacy > 0 && legacy < 6);
                    IrisBiome pick = calibrated.get(x, z);
                    int index = ids.get(pick);
                    assertSame(pick, weighted.get(x, z));
                    assertSame(pool.get(index), swapped.get(x, z));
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
    public void preservesFlatDiscreteAndInvalidFields() {
        for (var field : List.of(ProceduralStream.ofDouble((x, z) -> 0.5D),
                ProceduralStream.ofDouble((x, z) -> x < 0 ? 0D : 1D),
                ProceduralStream.ofDouble((x, z) -> Double.NaN))) {
            assertSame(field, BiomeSelection.calibrate(field));
        }
    }

    @Test
    public void reproducibleRanksRespectUnequalWeights() {
        var field = ProceduralStream.ofDouble((x, z) -> Math.pow(x / 1000000D, 2));
        var first = BiomeSelection.calibrate(field);
        var second = BiomeSelection.calibrate(field);
        var weighted = new WeightedStream<>(first, List.of(new Weighted<>("a", 1), new Weighted<>("b", 3)));
        int hits = 0;
        for (int x = 0; x < 1000000; x += 1000) {
            assertEquals(first.get(x, 0), second.get(x, 0));
            if ("a".equals(weighted.get(x, 0))) {
                hits++;
            }
        }
        assertEquals(250, hits, 15);
    }
}
