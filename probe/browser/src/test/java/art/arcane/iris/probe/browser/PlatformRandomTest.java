/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.probe.browser;

import org.junit.Test;
import org.teavm.classlib.java.util.TRandom;
import org.teavm.classlib.java.util.TSplittableRandom;
import org.teavm.classlib.java.util.TUUID;

import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.SplittableRandom;
import java.util.UUID;

import static org.junit.Assert.assertEquals;

/** The random numbers of the module are the ones of the JDK. */
public final class PlatformRandomTest {
    private static final long[] SEEDS = {0L, 1L, -1L, 1337L, 0x5DEECE66DL, Long.MIN_VALUE, Long.MAX_VALUE};
    private static final int[] BOUNDS = {1, 2, 3, 100, 1 << 20, (1 << 30) + 1, Integer.MAX_VALUE};
    private static final int DRAWS = 50;

    @Test
    public void randomDrawsWhatTheJdkDraws() {
        for (long seed : SEEDS) {
            Random jdk = new Random(seed);
            TRandom module = new TRandom(seed);
            for (int draw = 0; draw < DRAWS; draw++) {
                for (int bound : BOUNDS) {
                    assertEquals(jdk.nextInt(bound), module.nextInt(bound));
                    assertEquals(jdk.nextInt(-bound, bound), module.nextInt(-bound, bound));
                    assertEquals(jdk.nextLong(bound), module.nextLong(bound));
                    assertEquals(jdk.nextLong(Long.MAX_VALUE - bound), module.nextLong(Long.MAX_VALUE - bound));
                    assertEquals(jdk.nextLong((1L << 62) + bound), module.nextLong((1L << 62) + bound));
                }
                assertEquals(jdk.nextLong(), module.nextLong());
                assertEquals(jdk.nextDouble(), module.nextDouble(), 0D);
                assertEquals(jdk.nextFloat(), module.nextFloat(), 0F);
                assertEquals(jdk.nextBoolean(), module.nextBoolean());
                assertEquals(jdk.nextGaussian(), module.nextGaussian(), 0D);
            }
        }
    }

    @Test
    public void splittableRandomDrawsWhatTheJdkDraws() {
        for (long seed : SEEDS) {
            SplittableRandom jdk = new SplittableRandom(seed);
            TSplittableRandom module = new TSplittableRandom(seed);
            for (int draw = 0; draw < DRAWS; draw++) {
                for (int bound : BOUNDS) {
                    assertEquals(jdk.nextInt(-bound, bound), module.nextInt(-bound, bound));
                    assertEquals(jdk.nextDouble(bound), module.nextDouble(bound), 0D);
                    assertEquals(jdk.nextDouble(-bound, bound), module.nextDouble(-bound, bound), 0D);
                }
                assertEquals(jdk.nextInt(), module.nextInt());
                assertEquals(jdk.nextLong(), module.nextLong());
                assertEquals(jdk.nextDouble(), module.nextDouble(), 0D);
            }
        }
    }

    @Test
    public void namedIdsAreTheOnesOfTheJdk() {
        for (int length = 0; length < 200; length++) {
            byte[] name = "Iris World Generator: ".repeat(10).substring(0, length).getBytes(StandardCharsets.UTF_8);
            UUID jdk = UUID.nameUUIDFromBytes(name);
            TUUID module = TUUID.nameUUIDFromBytes(name);
            assertEquals(jdk.toString(), module.toString());
            assertEquals(jdk.getMostSignificantBits(), module.getMostSignificantBits());
            assertEquals(jdk.getLeastSignificantBits(), module.getLeastSignificantBits());
        }
    }
}
