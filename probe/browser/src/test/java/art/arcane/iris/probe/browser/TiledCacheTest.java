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

import java.util.stream.IntStream;

import static org.junit.Assert.assertArrayEquals;

public final class TiledCacheTest {
    private static final int SIZE = 300;
    private static final Grid GRID = new Grid(-20D, -20D, 1D, 0, 0, SIZE);

    /** The grid reaches beyond the baked square, whose values are rounded to floats. */
    @Test
    public void manyThreadsReadWhatOneReads() {
        for (int round = 0; round < 20; round++) {
            double[][] alone = new double[SIZE][];
            cached().fill(GRID, 0, SIZE, (row, values) -> alone[row] = values.clone());
            double[][] together = new double[SIZE][];
            PreviewNoise shared = cached();
            IntStream.range(0, SIZE).parallel().forEach(row ->
                    shared.fill(GRID, row, row + 1, (written, values) -> together[written] = values.clone()));
            for (int row = 0; row < SIZE; row++) {
                assertArrayEquals("Row " + row, alone[row], together[row], 0D);
            }
        }
    }

    private static PreviewNoise cached() {
        return new PreviewPack().open(PreviewPack.Kind.STYLE, "{\"style\": \"CLOUDS\", \"zoom\": 0.4, \"cacheSize\": 256}", true, 7L);
    }
}
