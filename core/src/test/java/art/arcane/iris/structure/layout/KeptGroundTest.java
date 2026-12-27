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

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.testsupport.PlainBlocks;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Sites that leave the land as it is. */
public class KeptGroundTest {
    private static final int RADIUS = 48;
    private static final int SINK = 6;
    private static final SamplePieces PIECES = new SamplePieces().with("stone", 3, 2, 5).with("colossus", colossus()).with("arch", arch());

    /** A trunk nine blocks wide with a beam over it that is 61 long. */
    private static IrisObject colossus() {
        IrisObject object = new IrisObject(61, 31, 61);
        fill(object, -4, 0, -4, 4, 30, 4);
        fill(object, -30, 28, -4, 30, 30, 4);
        return object;
    }

    /** Two feet with nothing between them but a beam high over the land. */
    private static IrisObject arch() {
        IrisObject object = new IrisObject(61, 31, 11);
        fill(object, -30, 0, -4, -22, 30, 4);
        fill(object, 22, 0, -4, 30, 30, 4);
        fill(object, -30, 28, -4, 30, 30, 4);
        return object;
    }

    private static void fill(IrisObject object, int minX, int minLayer, int minZ, int maxX, int maxLayer, int maxZ) {
        for (int x = minX; x <= maxX; x++) {
            for (int layer = minLayer; layer <= maxLayer; layer++) {
                for (int z = minZ; z <= maxZ; z++) {
                    object.getBlocks().put(new IrisBlockVector(x, layer - object.getH() / 2, z), PlainBlocks.of("minecraft:stone"));
                }
            }
        }
    }

    @Test
    public void nothingOfTheLandIsShapedAndThePieceStandsAtTheMedianOfItsFoot() {
        for (long seed = 0; seed < 40; seed++) {
            SampleLand land = SampleLand.hills(seed);

            LayoutPlan plan = plan(kept("colossus"), land, seed);

            assertNotNull("seed " + seed, plan);
            assertEquals(0, plan.ground().size());
            assertNull(plan.ground().bounds());
            PlannedPiece piece = plan.pieces().getFirst();
            assertEquals("seed " + seed, median(land, new LayoutBounds(piece.x(), piece.z(), piece.x(), piece.z()).grown(5)), ground(piece), 1);
        }
    }

    @Test
    public void landThatBreaksOffBesideTheFootKeepsNothingAway() {
        SampleLand column = new SampleLand((x, z) -> Math.max(Math.abs(x), Math.abs(z)) < 10 ? 90 : 60, SampleLand.DRY_LEVEL);
        for (long seed = 0; seed < 10; seed++) {
            LayoutPlan plan = plan(kept("colossus"), column, seed);

            assertNotNull("seed " + seed, plan);
            assertEquals(90, ground(plan.pieces().getFirst()));
            assertNull(plan(kept("colossus").setGround(SiteGround.FOLLOW), column, seed));
        }
    }

    @Test
    public void onlyTheFootHasToBeOnAGentleSlope() {
        assertNotNull(plan(kept("colossus").setMaxSlope(0.5), SampleLand.slope(0.4), 1));
        assertNull(plan(kept("colossus").setMaxSlope(0.5), SampleLand.slope(0.9), 1));
    }

    @Test
    public void aRiverBesideTheFootIsNoReasonToMove() {
        for (long seed = 0; seed < 10; seed++) {
            PlannedPiece piece = plan(kept("colossus"), SampleLand.river(9, 18), seed).pieces().getFirst();

            assertEquals("seed " + seed, List.of(0, 0, 70), List.of(piece.x(), piece.z(), ground(piece)));
        }
    }

    @Test
    public void theFootKeepsOutOfWaterItMayNotEnter() {
        SampleLand land = SampleLand.river(3, 20);
        for (long seed = 0; seed < 10; seed++) {
            PlannedPiece piece = plan(kept("colossus"), land, seed).pieces().getFirst();

            assertEquals(70, land.ground(piece.x(), piece.z()));
            assertTrue("in the river at " + piece.x(), piece.x() <= -3 || piece.x() >= 25);
        }
    }

    @Test
    public void underWaterTheBedCounts() {
        SampleLand sea = new SampleLand((x, z) -> 40, 62);

        LayoutPlan plan = kept("colossus").plan(context(sea, 3, RADIUS, true, PIECES));

        assertEquals(40, ground(plan.pieces().getFirst()));
        assertNull(plan(kept("colossus"), sea, 3));
    }

    @Test
    public void neitherOfTwoFeetHangsInTheAir() {
        SampleLand step = new SampleLand((x, z) -> x < 10 ? 90 : 70, SampleLand.DRY_LEVEL);
        SampleLand steps = new SampleLand((x, z) -> Math.floorMod(x, 40) < 20 != Math.floorMod(z, 40) < 20 ? 90 : 70, SampleLand.DRY_LEVEL);
        int stand = 0;
        for (long seed = 0; seed < 20; seed++) {
            for (SampleLand land : List.of(step, steps, SampleLand.mountains(seed))) {
                LayoutPlan plan = kept("arch").setMaxSlope(1).plan(context(land, seed, 2 * RADIUS, false, PIECES));
                if (plan == null) {
                    continue;
                }
                stand++;
                PlannedPiece piece = plan.pieces().getFirst();
                for (int side : new int[]{-26, 26}) {
                    int x = piece.x() + side * piece.front().turned(1).stepX();
                    int z = piece.z() + side * piece.front().turned(1).stepZ();
                    assertTrue(piece + " hangs over " + x + "," + z, land.ground(x, z) >= piece.y() - 1);
                }
            }
        }
        assertTrue("arches " + stand, stand > 30);
        assertNull(kept("arch").setMaxSlope(1).plan(context(new SampleLand((x, z) -> 40 + 3 * Math.floorDiv(x + z, 3), SampleLand.DRY_LEVEL), 1, RADIUS, false, PIECES)));
    }

    @Test
    public void aSiteOverAGapIsFoundWhereItStands() {
        SampleLand gap = new SampleLand((x, z) -> Math.max(Math.abs(x), Math.abs(z)) < 15 ? -60 : 70, SampleLand.DRY_LEVEL);
        for (long seed = 0; seed < 20; seed++) {
            LayoutPlan plan = plan(kept("arch"), gap, seed);

            assertEquals("seed " + seed, 0, plan.pieces().getFirst().x());
            assertEquals("seed " + seed, 70, plan.known().getY());
            assertEquals("seed " + seed, 70, gap.ground(plan.known().getX(), plan.known().getZ()));
        }
    }

    @Test
    public void aSiteNeverMovesToLandThePlacementLeavesOut() {
        SampleLand island = new SampleLand((x, z) -> Math.max(Math.abs(x - 20), Math.abs(z)) < 12 ? 70 : -60, SampleLand.DRY_LEVEL);
        for (long seed = 0; seed < 20; seed++) {
            for (SiteGround ground : List.of(SiteGround.KEEP, SiteGround.FOLLOW, SiteGround.LEVEL)) {
                String object = ground == SiteGround.KEEP ? "colossus" : "stone";
                IrisSiteLayout layout = kept(object).setGround(ground);

                LayoutPlan plan = plan(layout, new HighLand(island, 20), seed);

                assertNotNull(ground + " seed " + seed, plan);
                PlannedPiece piece = plan.pieces().getFirst();
                assertEquals(ground + " seed " + seed, 70, island.ground(piece.x(), piece.z()));
                assertNull(ground + " seed " + seed, plan(layout, new HighLand(island, 80), seed));
            }
            PlannedPiece arch = plan(kept("arch"), new HighLand(new SampleLand((x, z) -> Math.abs(x) < 15 ? -60 : 70, SampleLand.DRY_LEVEL), 20), seed).pieces().getFirst();
            assertEquals("a gap under its middle does not count, seed " + seed, 0, arch.x());
        }
    }

    @Test
    public void onlyWhereItStandsTheBiomeHasToFit() {
        for (long seed = 0; seed < 10; seed++) {
            LayoutPlan plan = plan(kept("colossus"), new BorderLand(SampleLand.flat(), 8), seed);

            assertNotNull("seed " + seed, plan);
            assertEquals(0, plan.pieces().getFirst().x());
            assertNull(plan(kept("colossus").setGround(SiteGround.FOLLOW), new BorderLand(SampleLand.flat(), 8), seed));
            assertTrue(plan(kept("colossus"), new BorderLand(SampleLand.flat(), 3), seed).pieces().getFirst().x() < -2);
        }
    }

    @Test
    public void onlyACaveUnderTheFootIsAskedFor() {
        assertEquals(0, plan(kept("colossus"), new HollowLand(SampleLand.flat(), new LayoutBounds(9, -60, 60, 60), 1, 14), 1).pieces().getFirst().x());
        assertTrue(plan(kept("colossus"), new HollowLand(SampleLand.flat(), new LayoutBounds(2, -60, 60, 60), 1, 14), 1).pieces().getFirst().x() < -2);
        assertNull(plan(kept("colossus"), new HollowLand(SampleLand.flat(), new LayoutBounds(-90, -90, 90, 90), 1, 14), 1));
    }

    @Test
    public void aGuessWithoutTheObjectNeverRefusesWhatStands() {
        int stand = 0;
        for (long seed = 0; seed < 60; seed++) {
            for (String object : List.of("colossus", "arch")) {
                SampleLand land = SampleLand.mountains(seed);
                IrisSiteLayout layout = kept(object).setMaxSlope(0.6);
                if (plan(layout, land, seed) != null) {
                    stand++;
                    assertNotNull("seed " + seed, layout.plan(context(land, seed, RADIUS, false, new PieceSizes(PIECES))));
                }
            }
        }
        assertTrue("sites " + stand, stand > 20);
    }

    @Test
    public void theReachOnlyHasToHoldThePiece() {
        assertNotNull(kept("colossus").plan(context(SampleLand.flat(), 1, 32, false, PIECES)));
        assertNull(kept("colossus").setGround(SiteGround.FOLLOW).plan(context(SampleLand.flat(), 1, 32, false, PIECES)));
    }

    @Test
    public void severalObjectsStandInTheLandEachAtItsOwnHeight() {
        SampleLand land = SampleLand.hills(5);
        IrisSiteLayout ring = kept("colossus").setPattern(SitePattern.RING).setObjects(new KList<>(sunk("stone", 1))).setCount(ProceduralValue.constant(8));

        LayoutPlan plan = ring.plan(context(land, 5, 2 * RADIUS, false, PIECES));

        assertTrue("objects " + plan.pieces().size(), plan.pieces().size() > 6);
        assertEquals(0, plan.ground().size());
        for (PlannedPiece stone : plan.pieces().subList(1, plan.pieces().size())) {
            assertEquals(median(land, stone.plot()), stone.y());
        }
    }

    private static int median(SampleLand land, LayoutBounds columns) {
        int[] heights = new int[columns.width() * columns.depth()];
        for (int index = 0; index < heights.length; index++) {
            heights[index] = land.ground(columns.minX() + index / columns.depth(), columns.minZ() + index % columns.depth());
        }
        Arrays.sort(heights);
        return heights[heights.length / 2];
    }

    /** The height a sunk piece takes for that of the land. */
    private static int ground(PlannedPiece piece) {
        return piece.y() - 1 + SINK;
    }

    private static IrisSiteLayout kept(String object) {
        return new IrisSiteLayout().setCenter(new KList<>(sunk(object, SINK))).setGround(SiteGround.KEEP);
    }

    private static IrisLayoutPiece sunk(String object, int sink) {
        return new IrisLayoutPiece().setPlace(new KList<>(object)).setSink(sink);
    }

    private static LayoutPlan plan(IrisSiteLayout layout, LayoutTerrain land, long seed) {
        return layout.plan(context(land, seed, RADIUS, false, PIECES));
    }

    private static LayoutContext context(LayoutTerrain land, long seed, int radius, boolean entersWater, PieceCatalog pieces) {
        return new LayoutContext(null, 0, land.ground(0, 0) + 1, 0, radius, seed, entersWater, ProceduralInputs.NONE, land, pieces);
    }

    /** Land whose placement only takes ground from a height on. */
    private record HighLand(SampleLand land, int lowest) implements LayoutTerrain {
        @Override
        public int ground(int x, int z) {
            return land.ground(x, z);
        }

        @Override
        public int waterSurface(int x, int z) {
            return land.waterSurface(x, z);
        }

        @Override
        public int minY() {
            return land.minY();
        }

        @Override
        public int maxY() {
            return land.maxY();
        }

        @Override
        public boolean allows(int ground) {
            return ground >= lowest;
        }
    }
}
