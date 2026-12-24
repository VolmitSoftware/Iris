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

package art.arcane.iris.structure.layout;

import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SiteTerracesTest {
    private static final int ALONG = 24;
    private static final int MAX_STEP = 6;

    @Test
    public void theTerracesMoveTheLeastLandOfAllThereCouldBe() {
        int stepped = 0;
        for (long seed = 0; seed < 400; seed++) {
            RNG rng = new RNG(seed);
            int[] lowest = land(rng);
            int[] highest = lowest.clone();
            for (int row = 0; row < highest.length; row++) {
                highest[row] += rng.nextInt(3);
            }
            double[] breaks = breaks(rng, 1 + rng.nextInt(8));
            int most = 1 + rng.nextInt(5);

            SiteTerraces found = SiteTerraces.of(rows(lowest, highest), breaks, most);
            SiteTerraces best = null;
            for (int count = 1; count <= Math.min(most, breaks.length + 1); count++) {
                SiteTerraces split = tried(lowest, highest, breaks, new double[count - 1], 0, 0);
                best = split != null && (best == null || split.cost() < best.cost()) ? split : best;
            }

            if (best == null) {
                assertNull("seed " + seed, found);
                continue;
            }
            stepped += best.edges().length > 1 ? 1 : 0;
            assertEquals("seed " + seed, best.cut(), found.cut());
            assertArrayEquals("seed " + seed, best.edges(), found.edges(), 0);
            assertArrayEquals("seed " + seed, best.levels(), found.levels());
        }
        assertTrue("with more than two terraces " + stepped, stepped > 20);
    }

    @Test(timeout = 5_000)
    public void aLongAvenueIsSplitWithoutTryingEverything() {
        for (long seed = 0; seed < 40; seed++) {
            RNG rng = new RNG(seed);
            int[] land = land(rng);
            double[] breaks = new double[2 * ALONG - 2];
            Arrays.setAll(breaks, index -> index - ALONG + 1.5D);

            SiteTerraces found = SiteTerraces.of(rows(land, land), breaks, 6);

            assertTrue("seed " + seed, found == null || found.levels().length <= 6);
        }
    }

    /** Land that falls toward the entrance, unevenly. */
    private static int[] land(RNG rng) {
        int[] land = new int[2 * ALONG + 1];
        int height = 90;
        for (int row = 0; row < land.length; row++) {
            height -= rng.nextInt(10) < 3 ? 1 : 0;
            land[row] = height;
        }
        return land;
    }

    private static double[] breaks(RNG rng, int count) {
        double[] breaks = new double[count];
        for (int index = 0; index < count; index++) {
            breaks[index] = Math.floor((index + rng.nextDouble()) * (2 * ALONG - 2) / count) - ALONG + 1.5D;
        }
        return breaks;
    }

    private static SiteTerraces.Rows rows(int[] lowest, int[] highest) {
        SiteTerraces.Rows rows = new SiteTerraces.Rows(ALONG);
        for (int row = 0; row < lowest.length; row++) {
            rows.land(row - ALONG, lowest[row]);
            rows.land(row - ALONG, highest[row]);
        }
        return rows;
    }

    /** The best of all ways to end the terraces from {@code edge} on at some of the breaks. */
    private static SiteTerraces tried(int[] lowest, int[] highest, double[] breaks, double[] edges, int edge, int from) {
        if (edge == edges.length) {
            return levelled(lowest, highest, edges);
        }
        SiteTerraces best = null;
        for (int index = from; index <= breaks.length - (edges.length - edge); index++) {
            edges[edge] = breaks[index];
            SiteTerraces found = tried(lowest, highest, breaks, edges, edge + 1, index + 1);
            best = found != null && (best == null || found.cut() < best.cut()) ? found : best;
        }
        return best;
    }

    private static SiteTerraces levelled(int[] lowest, int[] highest, double[] edges) {
        int[] levels = new int[edges.length + 1];
        int cut = 0;
        int from = 0;
        for (int terrace = 0; terrace < levels.length; terrace++) {
            int to = terrace == edges.length ? lowest.length : (int) Math.floor(edges[terrace]) + ALONG + 1;
            int low = Arrays.stream(lowest, from, to).min().orElse(Integer.MAX_VALUE);
            int high = Arrays.stream(highest, from, to).max().orElse(Integer.MIN_VALUE);
            if (low > high) {
                return null;
            }
            levels[terrace] = Math.floorDiv(low + high, 2);
            if (terrace > 0 && (levels[terrace] >= levels[terrace - 1] || levels[terrace - 1] - levels[terrace] > MAX_STEP)) {
                return null;
            }
            cut = Math.max(cut, Math.max(high - levels[terrace], levels[terrace] - low));
            from = to;
        }
        return new SiteTerraces(edges.clone(), levels, cut);
    }
}
