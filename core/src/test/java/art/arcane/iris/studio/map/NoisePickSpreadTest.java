package art.arcane.iris.studio.map;

import art.arcane.iris.pack.value.Weighted;
import art.arcane.iris.studio.map.NoisePickSpread.Band;
import art.arcane.iris.studio.map.NoisePickSpread.Option;
import org.junit.Test;

import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;

public class NoisePickSpreadTest {
    private static final int NOISE_SAMPLES = 20_000;

    @Test
    public void weightedBandsPickWhatTheWeightedStreamPicks() {
        List<Weighted<String>> entries = List.of(
                new Weighted<>("mountain", 1),
                new Weighted<>("plains", 2),
                new Weighted<>("forest", 5),
                new Weighted<>("plains", 3));
        List<Band> bands = NoisePickSpread.splitNoise(entries.stream()
                .map(entry -> new Option(entry.value(), entry.value(), 0, entry.weight()))
                .toList());
        Random random = new Random(7L);
        for (int sample = 0; sample < NOISE_SAMPLES; sample++) {
            double noise = random.nextDouble();
            assertEquals("noise " + noise, Weighted.pick(entries, noise, Weighted.Edge.EARLIER), bandAt(bands, noise));
        }
    }

    @Test
    public void weightsSetTheShareOfTheNoise() {
        NoisePickSpread spread = NoisePickSpread.of("Region noise", List.of(
                new Option("mountain", "Mountain", 0, 1),
                new Option("etopia", "Etopia", 0, 2)));

        List<NoisePickSpread.Row> rows = spread.rows();

        assertEquals(1D / 3D, rows.get(0).weightShare(), 1e-9);
        assertEquals(2D / 3D, rows.get(1).weightShare(), 1e-9);
    }

    @Test
    public void repeatedOptionsCombineWeightsAndKeepObservedSamplesSeparate() {
        NoisePickSpread spread = NoisePickSpread.of("Mixed list", List.of(
                new Option("a", "A", 0, 1), new Option("b", "B", 0, 2), new Option("a", "A", 0, 3)));
        spread.add(0.25);
        spread.add(0.5);
        var row = spread.rows().getFirst();
        assertEquals(4D, row.option().weight(), 0D);
        assertEquals(2D / 3, row.weightShare(), 1e-12);
        assertEquals(0D, row.actualShare(), 0D);
    }

    private static String bandAt(List<Band> bands, double noise) {
        for (Band band : bands) {
            if (noise <= band.toNoise()) {
                return band.option().key();
            }
        }
        return bands.getLast().option().key();
    }
}
