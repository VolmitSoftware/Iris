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

    private static LayoutPlan plan(LayoutTerrain terrain, long seed) {
        IrisSiteLayout ship = new IrisSiteLayout().setCenter(new KList<>(new IrisLayoutPiece().setPlace(new KList<>("ship"))));
        return ship.plan(new LayoutContext(null, 0, 64, 0, RADIUS, seed, true, ProceduralInputs.NONE, terrain, PIECES));
    }

    /** Level land that suits the ship between two borders, and past them only its sides, if at all. */
    private record Beach(int from, int to, boolean isNarrowShore) implements LayoutTerrain {
        @Override
        public int ground(int x, int z) {
            return 64;
        }

        @Override
        public int waterSurface(int x, int z) {
            return DRY;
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
}
