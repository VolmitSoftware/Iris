package art.arcane.iris.generation.hydrology.grid;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;

public class ValueNoiseTest {
    @Test
    public void everyCornerIsTheHashOfItsCell() {
        Random random = new Random(11L);
        for (int round = 0; round < 20_000; round++) {
            long seed = random.nextLong();
            long salt = random.nextLong();
            int scale = 1 + random.nextInt(80);
            int x = random.nextInt(-100_000, 100_000);
            int z = random.nextInt(-100_000, 100_000);

            assertEquals(Double.doubleToRawLongBits(plain(seed, salt, x, z, scale)),
                    Double.doubleToRawLongBits(ValueNoise.at(seed, salt, x, z, scale)));
        }
    }

    @Test
    public void aLayerReadsTheSameValuesInAnyOrder() {
        Random random = new Random(12L);
        NoiseLayer layer = new NoiseLayer(1337L, 99L);
        assertEquals(ValueNoise.at(1337L, 99L, 0, 0, 5), layer.at(0, 0, 5), 0D);
        for (int round = 0; round < 50_000; round++) {
            int scale = round % 3 == 0 ? 40 : 5 + random.nextInt(3);
            int x = random.nextInt(-20, 20);
            int z = random.nextInt(-20, 20);

            assertEquals(Double.doubleToRawLongBits(ValueNoise.at(1337L, 99L, x, z, scale)), Double.doubleToRawLongBits(layer.at(x, z, scale)));
        }
    }

    private static double plain(long seed, long salt, int x, int z, int scale) {
        int ix = Math.floorDiv(x, scale);
        int iz = Math.floorDiv(z, scale);
        double u = fade(Math.floorMod(x, scale) / (double) scale);
        double v = fade(Math.floorMod(z, scale) / (double) scale);
        double a = CellHash.unit(CellHash.mix(seed, salt, ix, iz));
        double b = CellHash.unit(CellHash.mix(seed, salt, ix + 1, iz));
        double c = CellHash.unit(CellHash.mix(seed, salt, ix, iz + 1));
        double d = CellHash.unit(CellHash.mix(seed, salt, ix + 1, iz + 1));
        return 2D * ((a + (b - a) * u) * (1D - v) + (c + (d - c) * u) * v) - 1D;
    }

    private static double fade(double value) {
        return value * value * value * (value * (value * 6D - 15D) + 10D);
    }
}
