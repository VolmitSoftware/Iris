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

import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ShoreSiteTest {
    private static final int RADIUS = 80;
    private static final SamplePieces PIECES = new SamplePieces().with("ship", 25, 25, 5);

    @Test
    public void aShipLongerThanTheBeachIsWideLiesAcrossIt() {
        for (long seed = 0; seed < 20; seed++) {
            LayoutPlan plan = plan(new Beach(20, 28, true), seed);

            assertNotNull(plan);
            assertEquals(1, plan.pieces().size());
            LayoutBounds plot = plan.pieces().getFirst().plot();
            int middle = (plot.minX() + plot.maxX()) / 2;
            assertTrue("middle at " + middle, middle >= 18 && middle <= 29);
        }
    }

    @Test
    public void itStaysOffLandThatItMayNotReachOver() {
        for (long seed = 0; seed < 20; seed++) {
            assertNull(plan(new Beach(20, 28, false), seed));
            assertNotNull(plan(new Beach(0, 60, false), seed));
        }
    }

    @Test
    public void itLiesDryAndAsCloseToTheWaterAsItMay() {
        LayoutTerrain narrow = new Beach(0, 18, true);
        for (long seed = 0; seed < 20; seed++) {
            assertNull("the beach is too narrow to keep away", plan(ship(), narrow, seed, false));

            LayoutPlan plan = plan(ship().setShore(0), narrow, seed, false);

            assertNotNull(plan);
            assertTrue(plan.pieces().getFirst().plot().toString(), plan.pieces().getFirst().plot().minX() >= 0);
        }
    }

    @Test
    public void onlyItsSidesReachIntoTheWater() {
        LayoutTerrain spit = new Spit(16);
        for (long seed = 0; seed < 20; seed++) {
            assertNull("the spit is narrower than the ship", plan(ship().setShore(0), spit, seed, false));
            assertNull(plan(ship().setShore(-2), spit, seed, false));

            LayoutPlan plan = plan(ship().setShore(-6), spit, seed, false);

            assertNotNull(plan);
            LayoutBounds plot = plan.pieces().getFirst().plot();
            assertTrue(plot.toString(), plot.minX() >= -6 && plot.maxX() <= 16 + 6);
        }
    }

    private static LayoutPlan plan(LayoutTerrain terrain, long seed) {
        return plan(ship(), terrain, seed, true);
    }

    private static LayoutPlan plan(IrisSiteLayout site, LayoutTerrain terrain, long seed, boolean entersWater) {
        return site.plan(new LayoutContext(null, 0, 64, 0, RADIUS, seed, entersWater, ProceduralInputs.NONE, terrain, PIECES));
    }

    private static IrisSiteLayout ship() {
        return new IrisSiteLayout().setCenter(new KList<>(new IrisLayoutPiece().setPlace(new KList<>("ship"))));
    }

    /** Level land that suits the ship between two borders, and past them only its sides, if at all. There is water left of x 0. */
    private record Beach(int from, int to, boolean isNarrowShore) implements LayoutTerrain {
        @Override
        public int ground(int x, int z) {
            return 64;
        }

        @Override
        public int waterSurface(int x, int z) {
            return x < 0 ? 64 : DRY;
        }

        @Override
        public int minY() {
            return -63;
        }

        @Override
        public int maxY() {
            return 319;
        }

        @Override
        public boolean suits(int x, int z) {
            return x >= from && x <= to;
        }

        @Override
        public boolean suitsEdge(int x, int z) {
            return isNarrowShore || suits(x, z);
        }
    }

    /** A strip of level land between two waters. */
    private record Spit(int width) implements LayoutTerrain {
        @Override
        public int ground(int x, int z) {
            return x < 0 || x > width ? 60 : 63;
        }

        @Override
        public int waterSurface(int x, int z) {
            return x < 0 || x > width ? 63 : DRY;
        }

        @Override
        public int minY() {
            return -63;
        }

        @Override
        public int maxY() {
            return 319;
        }
    }
}
