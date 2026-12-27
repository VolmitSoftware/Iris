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

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.volmlib.util.collection.KList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SitePlannerTest {
    private static final int RADIUS = 48;
    private static final SamplePieces PIECES = new SamplePieces().with("stone", 3, 2, 5).with("tent", 7, 5, 4)
            .with("altar", 5, 5, 3).with("hall", 9, 15, 5).with("grave", 1, 3, 2).with("ship", 25, 25, 5).with("huts", PieceOutlineTest.farHuts());

    @Test
    public void theSameSeedPlansTheSameSite() {
        for (SitePattern pattern : SitePattern.values()) {
            IrisSiteLayout layout = furnished(pattern);
            LayoutPlan first = plan(layout, SampleLand.hills(3), 77);
            LayoutPlan second = plan(furnished(pattern), SampleLand.hills(3), 77);

            assertNotNull(pattern.name(), first);
            assertEquals(pattern.name(), described(first), described(second));
            assertNotEquals(pattern.name(), described(first), described(plan(layout, SampleLand.hills(3), 78)));
        }
    }

    @Test
    public void nothingLeavesTheReach() {
        LayoutBounds reach = new LayoutBounds(100 - RADIUS, -60 - RADIUS, 100 + RADIUS, -60 + RADIUS);
        int planned = 0;
        for (long seed = 0; seed < 120; seed++) {
            for (SitePattern pattern : SitePattern.values()) {
                IrisSiteLayout layout = furnished(pattern).setCount(ProceduralValue.constant(4 + seed % 60)).setStray((int) (seed % 4));
                LayoutPlan plan = layout.plan(context(100, -60, SampleLand.hills(seed), seed, PIECES));
                if (plan == null) {
                    continue;
                }
                planned++;
                assertTrue(reach + " holds " + plan.bounds(), reach.contains(plan.bounds()));
                plan.ground().forEach((key, column) -> {
                    assertTrue(plan.bounds().contains(GroundWorks.x(key), GroundWorks.z(key)));
                    assertTrue(column.y() >= plan.minY() && column.y() <= plan.maxY());
                });
                for (PlannedPiece piece : plan.pieces()) {
                    assertTrue(plan.bounds().contains(piece.plot()));
                }
            }
        }
        assertTrue("sites planned " + planned, planned > 300);
    }

    @Test
    public void objectsStandOnLevelGroundOfTheirOwn() {
        for (SitePattern pattern : SitePattern.values()) {
            for (long seed = 0; seed < 25; seed++) {
                LayoutPlan plan = plan(furnished(pattern), SampleLand.hills(seed), seed);
                if (plan == null) {
                    continue;
                }
                List<PlannedPiece> pieces = plan.pieces();
                for (int index = 0; index < pieces.size(); index++) {
                    PlannedPiece piece = pieces.get(index);
                    for (int x = piece.plot().minX(); x <= piece.plot().maxX(); x++) {
                        for (int z = piece.plot().minZ(); z <= piece.plot().maxZ(); z++) {
                            assertEquals(piece.key(), piece.y() - 1, plan.ground().at(x, z).y());
                        }
                    }
                    for (PlannedPiece other : pieces.subList(index + 1, pieces.size())) {
                        assertFalse(pattern + " " + piece + " in " + other, piece.plot().intersects(other.plot(), 0));
                    }
                }
            }
        }
    }

    /** The land that is moved ends where the slopes around the huts do, not where the box around both huts does. */
    @Test
    public void theLandBetweenTwoFarHutsOfOneObjectStays() {
        int stand = 0;
        for (long seed = 0; seed < 30; seed++) {
            SampleLand land = SampleLand.hills(seed);
            LayoutPlan plan = plan(site(SitePattern.SCATTER).setCenter(new KList<>(piece("huts"))).setClearance(0), land, seed);
            if (plan == null) {
                continue;
            }
            stand++;
            PlannedPiece huts = plan.pieces().getFirst();
            LongOpenHashSet standing = new LongOpenHashSet();
            PieceBaker.place(PieceOutlineTest.farHuts(), huts).forEachBlock((x, y, z) -> {
                if (y == huts.y()) {
                    standing.add(GroundWorks.key(x, z));
                    assertEquals(huts.y() - 1, plan.ground().at(x, z).y());
                } else if (y == huts.y() + 8) {
                    assertTrue("land in the beam", height(plan, land, x, z) < y);
                }
            });
            int moved = 0;
            for (int x = huts.plot().minX() - 9; x <= huts.plot().maxX() + 9; x++) {
                for (int z = huts.plot().minZ() - 9; z <= huts.plot().maxZ() + 9; z++) {
                    int y = height(plan, land, x, z);
                    assertTrue("a step at " + x + "," + z, Math.abs(y - height(plan, land, x + 1, z)) <= 3 && Math.abs(y - height(plan, land, x, z + 1)) <= 3);
                    if (y != land.ground(x, z)) {
                        moved++;
                        int column = x;
                        int row = z;
                        assertTrue("moved land far from a hut", standing.longStream().anyMatch(hut -> Math.abs(GroundWorks.x(hut) - column) <= 14 && Math.abs(GroundWorks.z(hut) - row) <= 14));
                    }
                }
            }
            assertTrue("moved " + moved + " columns", moved < 61 * 61 / 2);
        }
        assertTrue("sites " + stand, stand > 20);
    }

    @Test
    public void gentleLandStaysAlmostAsItIs() {
        SampleLand land = SampleLand.slope(0.05);
        for (long seed = 0; seed < 10; seed++) {
            LayoutPlan plan = plan(site(SitePattern.SCATTER).setCenter(new KList<>(piece("huts"))).setClearance(0), land, seed);

            int[] moved = {0};
            plan.ground().forEach((key, column) -> moved[0] += column.y() == land.ground(GroundWorks.x(key), GroundWorks.z(key)) ? 0 : 1);

            assertTrue("moved " + moved[0], moved[0] <= 4 * 81);
        }
    }

    @Test
    public void whatObjectsLookLikeDoesNotDecideWhetherASiteStands() {
        int stand = 0;
        for (SitePattern pattern : SitePattern.values()) {
            for (double steep = 0.1; steep < 0.9; steep += 0.1) {
                SampleLand land = SampleLand.slope(steep);
                IrisSiteLayout layout = site(pattern, "huts", "stone").setCenter(new KList<>(piece("huts"))).setCount(ProceduralValue.constant(4));
                for (long seed = 0; seed < 5; seed++) {
                    LayoutPlan told = layout.plan(new LayoutContext(null, 0, 1, 0, 3 * RADIUS, seed, false, ProceduralInputs.NONE, land, new PieceSizes(PIECES)));
                    LayoutPlan plan = layout.plan(new LayoutContext(null, 0, 1, 0, 3 * RADIUS, seed, false, ProceduralInputs.NONE, land, PIECES));
                    assertEquals(pattern + " at " + steep, columns(told), columns(plan));
                    stand += plan == null ? 0 : 1;
                }
            }
        }
        assertTrue("sites " + stand, stand > 10);
    }

    private static List<LayoutBounds> columns(LayoutPlan plan) {
        return plan == null ? null : plan.pieces().stream().map(PlannedPiece::plot).toList();
    }

    @Test
    public void theLandSlopesUpToAnObjectOnASiteThatFollowsIt() {
        IrisSiteLayout layout = site(SitePattern.SCATTER, "ship").setCount(ProceduralValue.constant(1)).setRadius(ProceduralValue.constant(28));
        SampleLand land = SampleLand.slope(0.25);
        int stand = 0;
        for (long seed = 0; seed < 20; seed++) {
            LayoutPlan plan = plan(layout, land, seed);
            for (PlannedPiece piece : plan == null ? List.<PlannedPiece>of() : plan.pieces()) {
                stand++;
                LayoutBounds plot = piece.plot();
                for (int x = plot.minX() - 9; x <= plot.maxX() + 8; x++) {
                    int step = height(plan, land, x + 1, piece.z()) - height(plan, land, x, piece.z());
                    assertTrue("a step of " + step + " at " + x + " beside " + plot, step >= 0 && step <= 2);
                }
            }
        }
        assertTrue("objects " + stand, stand > 10);
    }

    @Test
    public void aCliffBesideASiteStays() {
        IrisSiteLayout layout = site(SitePattern.SCATTER, "tent", "stone").setCenter(new KList<>(piece("altar"))).setRadius(ProceduralValue.constant(16));
        int beside = 0;
        for (int edge = 4; edge < 16; edge++) {
            int from = edge;
            SampleLand land = new SampleLand((x, z) -> x > from ? 10 : 70, SampleLand.flat().waterLevel());
            for (long seed = 0; seed < 5; seed++) {
                LayoutPlan plan = plan(layout, land, seed);
                if (plan == null) {
                    continue;
                }
                beside += plan.pieces().stream().anyMatch(piece -> from - piece.plot().maxX() < 4) ? 1 : 0;
                plan.ground().forEach((key, column) -> assertEquals("beside an edge at " + from, land.ground(GroundWorks.x(key), GroundWorks.z(key)), column.y()));
            }
        }
        assertTrue("sites at the edge " + beside, beside > 10);
    }

    /** Most of an object may stand at one end of it. The other end still gets no wall, and an even hillside is no cliff. */
    @Test
    public void aLongObjectAcrossAHillsideHasNoWallAroundIt() {
        int furthest = 0;
        for (double steep : new double[]{0.3, 0.35, 0.4}) {
            SampleLand land = SampleLand.slope(steep);
            LayoutPlan plan = plan(site(SitePattern.SCATTER).setCenter(new KList<>(piece("huts"))).setClearance(0), land, 1);
            PlannedPiece huts = plan.pieces().getFirst();
            LayoutBounds around = huts.plot().grown(LayoutDraft.SOFTEN_REACH);
            for (int x = around.minX() - 1; x <= around.maxX(); x++) {
                for (int z = around.minZ(); z <= around.maxZ(); z++) {
                    furthest = Math.max(furthest, Math.abs(height(plan, land, x, z) - land.ground(x, z)));
                    int step = Math.abs(height(plan, land, x + 1, z) - height(plan, land, x, z));
                    assertTrue("a wall of " + step + " at " + x + "," + z + " beside " + huts.plot() + " on " + steep, step <= 3);
                }
            }
        }
        assertTrue("moved " + furthest, furthest > 10);
    }

    private static int height(LayoutPlan plan, SampleLand land, int x, int z) {
        GroundColumn column = plan.ground().at(x, z);
        return column == null ? land.ground(x, z) : column.y();
    }

    @Test
    public void aRingFacesItsMiddle() {
        LayoutPlan plan = plan(site(SitePattern.RING, "stone").setCount(ProceduralValue.constant(12)), SampleLand.flat(), 5);

        assertEquals(12, plan.pieces().size());
        for (PlannedPiece piece : plan.pieces()) {
            assertTrue(piece.toString(), Math.hypot(piece.x() + piece.front().stepX(), piece.z() + piece.front().stepZ()) < Math.hypot(piece.x(), piece.z()));
        }
    }

    @Test
    public void anAxisLeadsToItsCenter() {
        IrisSiteLayout layout = site(SitePattern.AXIS, "stone").setCenter(new KList<>(piece("altar"))).setCount(ProceduralValue.constant(8));

        LayoutPlan plan = plan(layout, SampleLand.flat(), 9);

        PlannedPiece center = plan.pieces().getFirst();
        assertEquals("altar", center.key());
        assertEquals(9, plan.pieces().size());
        BlockFace front = center.front();
        for (PlannedPiece piece : plan.pieces().subList(1, 9)) {
            assertTrue((piece.x() - center.x()) * front.stepX() + (piece.z() - center.z()) * front.stepZ() > 0);
        }
    }

    @Test
    public void bothSidesOfAnAvenueCarryTheSameObject() {
        for (long seed = 0; seed < 20; seed++) {
            LayoutPlan plan = plan(site(SitePattern.AXIS, "stone", "tent", "grave").setCount(ProceduralValue.constant(12)), SampleLand.flat(), seed);

            assertEquals(12, plan.pieces().size());
            for (PlannedPiece piece : plan.pieces()) {
                assertTrue(plan.pieces().stream().anyMatch(other -> other != piece && other.key().equals(piece.key())
                        && other.front() == piece.front().opposite()
                        && (piece.front().stepX() == 0 ? other.x() == piece.x() : other.z() == piece.z())));
            }
        }
    }

    @Test
    public void aSiteStepsAsideForARiver() {
        for (SitePattern pattern : SitePattern.values()) {
            SampleLand land = SampleLand.river(6, 16);
            LayoutPlan plan = plan(furnished(pattern).setCount(ProceduralValue.constant(6)), land, 12);

            assertNotNull(pattern.name(), plan);
            for (PlannedPiece piece : plan.pieces()) {
                assertTrue(piece.toString(), piece.plot().maxX() < 6 || piece.plot().minX() > 16);
            }
            plan.ground().forEach((key, column) -> assertTrue("nothing is dug below the water beside it",
                    GroundWorks.x(key) < 5 || GroundWorks.x(key) > 17 || column.y() >= 66));
        }
    }

    @Test
    public void groundThatIsTooSteepIsLeftAlone() {
        IrisSiteLayout layout = site(SitePattern.RING, "stone").setMaxSlope(0.3);

        assertNotNull(plan(layout, SampleLand.slope(0.2), 1));
        assertNull(plan(layout, SampleLand.slope(0.8), 1));
    }

    @Test
    public void aSiteFindsTheOnlyLevelPlaceInReach() {
        int[][] places = {{13, -7}, {-21, 9}, {4, 24}, {-9, -19}, {17, 17}};
        for (SitePattern pattern : new SitePattern[]{SitePattern.RING, SitePattern.SCATTER}) {
            for (int[] place : places) {
                SampleLand land = SampleLand.terrace(place[0], place[1], 14);

                LayoutPlan plan = plan(site(pattern, "stone").setCount(ProceduralValue.constant(6)).setMaxSlope(0.2), land, 5);

                assertNotNull(pattern + " at " + place[0] + "," + place[1], plan);
                for (PlannedPiece piece : plan.pieces()) {
                    assertTrue(piece + " stands far down the slope", Math.hypot(piece.x() - place[0], piece.z() - place[1]) < 20);
                }
            }
        }
    }

    @Test
    public void aCampLeavesTheRockItsFireCannotStandOn() {
        SampleLand land = new SampleLand((x, z) -> Math.hypot(x, z) < 2 ? 80 : 70, SampleLand.DRY_LEVEL);

        LayoutPlan plan = plan(site(SitePattern.SCATTER, "tent").setCenter(new KList<>(piece("altar"))).setCount(ProceduralValue.constant(6)), land, 5);

        assertNotNull(plan);
        assertEquals("altar", plan.pieces().getFirst().key());
        plan.pieces().forEach(piece -> assertEquals(piece.toString(), 71, piece.y()));
    }

    /** The ways lead from the entrance and from the front of every object straight to the middle. */
    @Test
    public void nothingInACampStandsOnTheWayToItsFire() {
        for (long seed = 0; seed < 60; seed++) {
            LayoutPlan plan = plan(site(SitePattern.SCATTER, "tent").setCenter(new KList<>(piece("altar"))).setCount(ProceduralValue.constant(6)).setRadius(ProceduralValue.constant(15))
                    .setPath(palette("dirt_path")).setPathWidth(2), SampleLand.flat(), seed);
            assertNotNull("seed " + seed, plan);
            List<PlannedPiece> tents = plan.pieces().subList(1, plan.pieces().size());
            assertTrue("seed " + seed + " has " + tents.size() + " tents", tents.size() >= 4);
            int[] entrance = {0, 0};
            plan.ground().forEach((key, column) -> {
                if (column.surface().top() != null && Math.hypot(GroundWorks.x(key), GroundWorks.z(key)) > Math.hypot(entrance[0], entrance[1])) {
                    entrance[0] = GroundWorks.x(key);
                    entrance[1] = GroundWorks.z(key);
                }
            });
            assertTrue("seed " + seed + ": a tent stands in the entrance", tents.stream().noneMatch(tent -> crosses(entrance[0], entrance[1], tent.plot())));
            for (PlannedPiece tent : tents) {
                for (PlannedPiece other : tents) {
                    assertFalse("seed " + seed + ": " + other + " stands before " + tent, tent != other && crosses(tent.columnX(1, 0), tent.columnZ(1, 0), other.plot()));
                }
            }
        }
    }

    private static boolean crosses(int fromX, int fromZ, LayoutBounds plot) {
        int steps = Math.max(Math.abs(fromX), Math.abs(fromZ));
        for (int step = 0; step < steps; step++) {
            if (plot.contains((int) Math.round(fromX - (double) step * fromX / steps), (int) Math.round(fromZ - (double) step * fromZ / steps))) {
                return true;
            }
        }
        return false;
    }

    /** A camp asked for with less room than its objects take is still a camp, only a fuller or a smaller one. */
    @Test
    public void levelLandIsNeverTooSmallForAScatteredSite() {
        for (long seed = 0; seed < 40; seed++) {
            LayoutPlan lone = plan(site(SitePattern.SCATTER, "hall").setCenter(new KList<>(piece("hall"))).setCount(ProceduralValue.constant(1)).setRadius(ProceduralValue.constant(6)),
                    SampleLand.flat(), seed);
            assertNotNull("one beside the middle, seed " + seed, lone);
            assertEquals(2, lone.pieces().size());

            LayoutPlan crowded = plan(site(SitePattern.SCATTER, "tent").setCenter(new KList<>(piece("altar"))).setCount(ProceduralValue.constant(40)).setRadius(ProceduralValue.constant(14)),
                    SampleLand.flat(), seed);
            assertNotNull("a full camp, seed " + seed, crowded);
            assertTrue("tents " + crowded.pieces().size(), crowded.pieces().size() > 3 && crowded.pieces().size() < 40);
        }
    }

    @Test
    public void strayingObjectsNeverCrowdEachOtherOut() {
        for (long seed = 0; seed < 200; seed++) {
            IrisSiteLayout ring = site(SitePattern.RING, "tent", "ship", "hall", "stone").setCenter(new KList<>(piece("altar"))).setCount(ProceduralValue.constant(7))
                    .setSpacing(ProceduralValue.constant(2)).setStray(4).setFence(new IrisLayoutFence());

            assertNotNull("seed " + seed, plan(ring, SampleLand.flat(), seed));
        }
    }

    @Test
    public void openWaterHoldsNoSiteUnlessItMayEnterIt() {
        SampleLand sea = new SampleLand((x, z) -> 50, 62);
        IrisSiteLayout layout = site(SitePattern.RING, "stone");

        assertNull(plan(layout, sea, 1));
        assertNotNull(layout.plan(new LayoutContext(null, 0, 51, 0, RADIUS, 1, true, ProceduralInputs.NONE, sea, PIECES)));
    }

    @Test
    public void objectsThePackLacksAreLeftOut() {
        IrisSiteLayout layout = site(SitePattern.RING, "stone", "gone").setCount(ProceduralValue.constant(10));

        LayoutPlan plan = plan(layout, SampleLand.flat(), 4);

        assertEquals(10, plan.pieces().size());
        assertTrue(plan.pieces().stream().allMatch(piece -> piece.key().equals("stone")));
        assertNull(plan(site(SitePattern.RING, "gone"), SampleLand.flat(), 4));
        assertNull(plan(site(SitePattern.SCATTER, "gone").setCenter(new KList<>(piece("altar"))), SampleLand.flat(), 4));
    }

    @Test
    public void entriesKeepTheirMinimumAndMaximum() {
        for (long seed = 0; seed < 40; seed++) {
            IrisSiteLayout layout = site(SitePattern.RING, "stone").setCount(ProceduralValue.constant(9));
            layout.getObjects().add(piece("altar").setWeight(50).setMin(2).setMax(3));

            long altars = plan(layout, SampleLand.flat(), seed).pieces().stream().filter(piece -> piece.key().equals("altar")).count();

            assertTrue("altars " + altars, altars >= 2 && altars <= 3);
        }
    }

    @Test
    public void whatASiteMustHaveStandsWhateverElseItHas() {
        for (SitePattern pattern : SitePattern.values()) {
            for (long seed = 0; seed < 24; seed++) {
                IrisSiteLayout layout = site(pattern, "stone").setCount(ProceduralValue.constant(4));
                layout.getObjects().add(piece("altar").setMin(1).setMax(1).setZone(new KList<>(0D, 0.05D)));
                layout.getObjects().add(piece("tent").setMin(4).setMax(5));
                LayoutPlan plan = plan(layout, SampleLand.flat(), seed);

                assertEquals(pattern + " " + seed, 1, count(plan, "altar"));
                assertTrue(pattern + " " + seed, count(plan, "tent") >= 4);
            }
        }
    }

    private static long count(LayoutPlan plan, String key) {
        return plan.pieces().stream().filter(piece -> piece.key().equals(key)).count();
    }

    @Test
    public void aLevelSiteHasOneHeightAndSlopesIntoTheLand() {
        IrisSiteLayout layout = site(SitePattern.AXIS, "stone").setGround(SiteGround.LEVEL).setFloor(palette("stone_bricks"))
                .setRetaining(palette("cobblestone"));
        SampleLand land = SampleLand.slope(0.25);

        LayoutPlan plan = plan(layout, land, 3);

        int level = plan.pieces().getFirst().y() - 1;
        plan.ground().forEach((key, column) -> {
            if (column.surface().top() != null) {
                assertEquals(level, column.y());
            }
        });
        assertEquals(0, sheer(plan, land));
    }

    /** Around the objects of a site that is only smoothed the land may move with the slopes. */
    @Test
    public void noObjectOfASmoothedSiteStandsOnATable() {
        for (SitePattern pattern : SitePattern.values()) {
            for (long seed = 0; seed < 12; seed++) {
                SampleLand land = SampleLand.rolling(seed);
                LayoutPlan plan = plan(furnished(pattern).setRetaining(palette("cobblestone")), land, seed);
                if (plan != null) {
                    assertTrue(pattern + " " + seed + " has " + sheer(plan, land), sheer(plan, land) <= 2);
                }
            }
        }
    }

    /** How many sides of columns drop by three blocks and more where the land itself does not. */
    private static int sheer(LayoutPlan plan, SampleLand land) {
        int sheer = 0;
        LayoutBounds around = plan.bounds().grown(1);
        for (int x = around.minX(); x <= around.maxX(); x++) {
            for (int z = around.minZ(); z <= around.maxZ(); z++) {
                for (int[] side : new int[][]{{1, 0}, {0, 1}}) {
                    int step = height(plan, land, x + side[0], z + side[1]) - height(plan, land, x, z);
                    int natural = land.ground(x + side[0], z + side[1]) - land.ground(x, z);
                    sheer += Math.abs(step) >= 3 && Math.abs(step) - Math.abs(natural) >= 2 ? 1 : 0;
                }
            }
        }
        return sheer;
    }

    @Test
    public void aLevelSiteMovesNoMoreLandThanItMay() {
        for (long seed = 0; seed < 40; seed++) {
            SampleLand land = SampleLand.hills(seed);
            IrisSiteLayout layout = site(SitePattern.AXIS, "stone").setCenter(new KList<>(piece("altar"))).setGround(SiteGround.LEVEL)
                    .setFloor(palette("stone_bricks")).setRetaining(palette("cobblestone")).setMaxCut(4);

            LayoutPlan plan = plan(layout, land, seed);

            if (plan != null) {
                plan.ground().forEach((key, column) -> assertTrue("moved " + (column.y() - land.ground(GroundWorks.x(key), GroundWorks.z(key))),
                        Math.abs(column.y() - land.ground(GroundWorks.x(key), GroundWorks.z(key))) <= (column.surface().top() == null ? 7 : 5)));
            }
        }
    }

    @Test
    public void aCourtyardIsNeverBuiltOverAGrotto() {
        IrisSiteLayout layout = site(SitePattern.AXIS, "stone").setCenter(new KList<>(piece("altar"))).setGround(SiteGround.LEVEL)
                .setFloor(palette("stone_bricks"));
        HollowLand beside = new HollowLand(SampleLand.flat(), new LayoutBounds(8, -60, 60, 60), 1, 14);
        for (long seed = 0; seed < 10; seed++) {
            LayoutPlan plan = plan(layout, beside, seed);

            assertNotNull("there is firm ground beside the grotto", plan);
            plan.ground().forEach((key, column) -> assertTrue("firm at " + GroundWorks.x(key) + "," + GroundWorks.z(key),
                    column.surface().top() == null || beside.hole(GroundWorks.x(key), column.y(), GroundWorks.z(key)) <= LayoutTerrain.MAX_HOLE));
        }
        assertNull("all of the land is hollow", plan(layout, new HollowLand(SampleLand.flat(), new LayoutBounds(-90, -90, 90, 90), 1, 14), 1));
        assertNotNull("the roof of the cave is thick enough", plan(layout, new HollowLand(SampleLand.flat(), new LayoutBounds(-90, -90, 90, 90), 6, 14), 1));
        assertNotNull("the holes are shallow enough to fill", plan(layout, new HollowLand(SampleLand.flat(), new LayoutBounds(-90, -90, 90, 90), 0, 3), 1));
    }

    @Test
    public void standingStonesKeepOffACave() {
        HollowLand land = new HollowLand(SampleLand.flat(), new LayoutBounds(5, -60, 60, 60), 1, 14);
        for (long seed = 0; seed < 10; seed++) {
            LayoutPlan plan = plan(site(SitePattern.RING, "stone"), land, seed);

            assertNotNull(plan);
            for (PlannedPiece stone : plan.pieces()) {
                assertFalse("stone at " + stone.x() + "," + stone.z(), land.isHollow(stone.plot(), stone.y()));
            }
        }
    }

    @Test
    public void anAvenueStepsDownTheSlopeToItsEntrance() {
        IrisSiteLayout layout = site(SitePattern.AXIS, "stone").setCenter(new KList<>(piece("altar"))).setCount(ProceduralValue.constant(12))
                .setGround(SiteGround.LEVEL).setPath(palette("gravel")).setRetaining(palette("cobblestone"));
        SampleLand land = new SampleLand((x, z) -> 70 + (int) Math.round(0.3 * x) + (Math.abs(z) > 10 ? 40 : 0), SampleLand.DRY_LEVEL);

        assertNull("the gorge falls too far for one level", plan(layout, land, 3));
        LayoutPlan plan = plan(layout.setTerraces(3), land, 3);

        assertNotNull(plan);
        PlannedPiece altar = plan.pieces().getFirst();
        assertEquals(3, plan.pieces().stream().mapToInt(PlannedPiece::y).distinct().count());
        assertEquals("the altar lies highest", altar.y(), plan.pieces().stream().mapToInt(PlannedPiece::y).max().orElse(0));
        int before = altar.y() - 1;
        for (int ahead = altar.plot().width() / 2 + 1; plan.ground().at(altar.x() + altar.front().stepX() * ahead, altar.z() + altar.front().stepZ() * ahead) != null; ahead++) {
            int y = plan.ground().at(altar.x() + altar.front().stepX() * ahead, altar.z() + altar.front().stepZ() * ahead).y();
            assertTrue("a step of " + (before - y), Math.abs(before - y) <= 1);
            before = y;
        }
    }

    @Test
    public void oneWalksFromTheEntranceToTheCenterOfEverySiteWithSteps() {
        for (SitePattern pattern : SitePattern.values()) {
            for (SiteGround ground : EnumSet.complementOf(EnumSet.of(SiteGround.KEEP))) {
                int stand = 0;
                for (long seed = 0; seed < 60; seed++) {
                    double angle = seed * 0.7;
                    double slope = 0.1 + 0.3 * (seed % 7) / 6;
                    SampleLand land = new SampleLand((x, z) -> 90 + (int) Math.round(slope * (x * Math.cos(angle) + z * Math.sin(angle))), SampleLand.DRY_LEVEL);
                    IrisMaterialPalette path = palette("gravel");
                    IrisMaterialPalette steps = palette("stone_stairs");
                    LayoutPlan plan = plan(site(pattern, "stone").setCenter(new KList<>(piece("altar"))).setGround(ground).setTerraces(4).setMaxSlope(0.5)
                            .setPath(path).setPathWidth(5).setSteps(steps).setRetaining(palette("cobblestone")), land, seed);
                    if (plan != null) {
                        stand++;
                        assertTrue(pattern + " " + ground + " " + seed, isReached(plan, path, steps));
                    }
                }
                assertTrue(pattern + " " + ground + " stand " + stand, stand >= 40);
            }
        }
    }

    /** Whether the paths lead from their furthest end to the object in the middle without a step of more than one block. */
    private static boolean isReached(LayoutPlan plan, IrisMaterialPalette path, IrisMaterialPalette steps) {
        PlannedPiece center = plan.pieces().getFirst();
        LongOpenHashSet paved = new LongOpenHashSet();
        plan.ground().forEach((key, column) -> {
            if (column.surface().top() == path || column.surface().top() == steps) {
                paved.add((long) key);
            }
        });
        long furthest = paved.longStream().boxed().max(Comparator.comparingDouble((Long key) -> Math.hypot(GroundWorks.x(key) - center.x(), GroundWorks.z(key) - center.z()))
                .thenComparing(Comparator.naturalOrder())).orElseThrow();
        LongArrayList open = new LongArrayList(new long[]{furthest});
        paved.remove(furthest);
        while (!open.isEmpty()) {
            long at = open.removeLong(open.size() - 1);
            int y = plan.ground().at(GroundWorks.x(at), GroundWorks.z(at)).y();
            for (int[] side : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int x = GroundWorks.x(at) + side[0];
                int z = GroundWorks.z(at) + side[1];
                if (center.plot().contains(x, z) && Math.abs(center.y() - y) <= 1) {
                    return true;
                }
                if (paved.contains(GroundWorks.key(x, z)) && Math.abs(plan.ground().at(x, z).y() - y) <= 1) {
                    paved.remove(GroundWorks.key(x, z));
                    open.add(GroundWorks.key(x, z));
                }
            }
        }
        return false;
    }

    @Test
    public void aSiteStaysInLandThatSuitsIt() {
        for (SiteGround ground : SiteGround.values()) {
            int standing = 0;
            for (long seed = 0; seed < 20; seed++) {
                LayoutPlan plan = plan(furnished(SitePattern.RING).setGround(ground), new BorderLand(SampleLand.flat(), 6), seed);
                if (plan != null) {
                    standing++;
                    plan.pieces().forEach(piece -> assertTrue(ground + " " + piece, piece.plot().maxX() < 6));
                }
            }
            assertTrue(ground + " stands " + standing, standing > 15);
        }
    }

    @Test
    public void aFenceStopsAtTheObjectsItMeets() {
        int met = 0;
        int stand = 0;
        for (long seed = 0; seed < 40; seed++) {
            LayoutPlan plan = plan(site(SitePattern.SCATTER, "hall").setCount(ProceduralValue.constant(3)).setRadius(ProceduralValue.constant(16)).setSpacing(ProceduralValue.constant(0))
                    .setFence(new IrisLayoutFence()), SampleLand.flat(), seed);
            stand += plan == null ? 0 : 1;
            for (PlannedPiece hall : plan == null ? List.<PlannedPiece>of() : plan.pieces()) {
                for (int x = hall.plot().minX(); x <= hall.plot().maxX(); x++) {
                    for (int z = hall.plot().minZ(); z <= hall.plot().maxZ(); z++) {
                        assertFalse("seed " + seed + " fenced through " + hall, isFenced(plan, x, z));
                        assertEquals("seed " + seed + " ground under " + hall, hall.y() - 1, plan.ground().at(x, z).y());
                        met += isFenced(plan, x + 1, z) || isFenced(plan, x - 1, z) ? 1 : 0;
                    }
                }
            }
        }
        assertTrue("fences that meet a hall at " + stand + " sites: " + met, met > 0);
    }

    /** The middle has no zone, so an entry that is limited to one elsewhere still stands there. */
    @Test
    public void theCenterStandsWhateverItsZone() {
        LayoutPlan plan = plan(site(SitePattern.RING, "stone").setCenter(new KList<>(piece("altar").setZone(new KList<>(0.5D, 1D)))), SampleLand.flat(), 2);

        assertEquals("altar", plan.pieces().getFirst().key());
    }

    @Test
    public void aRingOnBrokenLandKeepsMostOfItsStones() {
        SampleLand broken = new SampleLand((x, z) -> 70 + (Math.floorMod(x, 37) < 12 && Math.floorMod(z, 41) < 14 ? 9 : 0), SampleLand.DRY_LEVEL);
        for (long seed = 0; seed < 40; seed++) {
            LayoutPlan plan = plan(site(SitePattern.RING, "stone").setCount(ProceduralValue.constant(12)), broken, seed);

            assertTrue("seed " + seed, plan == null || plan.pieces().size() >= 8);
        }
    }

    @Test
    public void aRingOnASteppedSlopeKeepsAllOfItsStones() {
        SampleLand stepped = new SampleLand((x, z) -> 70 + 4 * Math.floorDiv(x, 16), SampleLand.DRY_LEVEL);
        for (long seed = 0; seed < 40; seed++) {
            IrisSiteLayout layout = site(SitePattern.RING, "stone").setCount(ProceduralValue.constant(10)).setMaxSlope(0.25);

            LayoutPlan plan = plan(layout, stepped, seed);

            assertNotNull("seed " + seed, plan);
            assertEquals("seed " + seed, 10, plan.pieces().size());
        }
    }

    @Test
    public void aSiteIsSmallerWhereTheLandHasNoRoomForMore() {
        SampleLand land = SampleLand.terrace(8, 5, 11);
        IrisSiteLayout layout = site(SitePattern.RING, "stone").setMaxSlope(0.1);

        assertNull(plan(layout.setCount(ProceduralValue.constant(24)), land, 2));
        LayoutPlan plan = plan(layout.setCount(ProceduralValue.range(6, 24)), land, 2);

        assertEquals(6, plan.pieces().size());
    }

    @Test
    public void unpavedEdgesSlopeIntoTheLand() {
        IrisSiteLayout layout = site(SitePattern.RING, "stone").setGround(SiteGround.LEVEL);
        SampleLand land = SampleLand.slope(0.2);

        LayoutPlan plan = plan(layout, land, 3);

        plan.ground().forEach((key, column) -> {
            int x = GroundWorks.x(key);
            int z = GroundWorks.z(key);
            for (int[] side : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                GroundColumn beside = plan.ground().at(x + side[0], z + side[1]);
                int next = beside == null ? land.ground(x + side[0], z + side[1]) : beside.y();
                assertTrue("a step of " + (column.y() - next) + " at " + x + "," + z, Math.abs(column.y() - next) <= 2);
            }
        });
    }

    @Test
    public void aCenterMayStandAlone() {
        IrisSiteLayout layout = site(SitePattern.SCATTER).setCenter(new KList<>(piece("stone"), piece("hall"))).setClearance(0).setMaxSlope(0.15);
        Set<String> kinds = new HashSet<>();
        for (long seed = 0; seed < 20; seed++) {
            LayoutPlan plan = plan(layout, SampleLand.river(2, 8), seed * 7919 * 7919);
            assertEquals("seed " + seed, 1, plan.pieces().size());
            LayoutBounds plot = plan.pieces().getFirst().plot();
            assertTrue("by the river " + plot, plot.maxX() < 2 - 10 || plot.minX() > 8 + 10);
            kinds.add(plan.pieces().getFirst().key());
        }
        assertEquals(Set.of("stone", "hall"), kinds);
        assertNull(plan(site(SitePattern.SCATTER).setCenter(new KList<>(piece("hall"))).setMaxSlope(0.15), SampleLand.slope(0.6), 1));
        assertNull(plan(site(SitePattern.RING), SampleLand.flat(), 1));
    }

    @Test
    public void aFenceIsNeverOpenedByAStream() {
        IrisSiteLayout layout = site(SitePattern.GRID, "grave").setCount(ProceduralValue.constant(16)).setFence(new IrisLayoutFence()).setGround(SiteGround.SMOOTH);
        int stand = 0;
        for (int from = -24; from <= 24; from++) {
            LayoutPlan plan = plan(layout, SampleLand.river(from, from + 2), 6);
            stand += plan == null ? 0 : 1;
            assertTrue("a stream at " + from, plan == null || gaps(plan) == 3);
        }
        assertTrue("sites " + stand, stand > 40);
    }

    @Test
    public void aGridIsCloseRowsBeforeWhatItsPathLeadsTo() {
        IrisSiteLayout layout = site(SitePattern.GRID, "grave").setCenter(new KList<>(piece("hall"))).setCount(ProceduralValue.constant(24)).setSpacing(ProceduralValue.constant(1))
                .setFacing(SiteFacing.AXIS).setPath(palette("gravel")).setFence(new IrisLayoutFence());
        layout.getObjects().getFirst().setWeight(9);
        layout.getObjects().add(piece("tent").setMax(2));
        int tents = 0;
        for (long seed = 0; seed < 40; seed++) {
            LayoutPlan plan = plan(layout, SampleLand.flat(), seed * 7919 * 7919);
            PlannedPiece hall = plan.pieces().getFirst();
            assertEquals("hall", hall.key());
            assertEquals("a closed fence", 3, gaps(plan));
            assertNotNull("the path ends at the hall", plan.ground().at(hall.columnX(1, 0), hall.columnZ(1, 0)).surface().top());
            List<PlannedPiece> graves = plan.pieces().stream().filter(piece -> piece.key().equals("grave")).toList();
            tents += plan.pieces().size() - 1 - graves.size();
            assertTrue("graves " + graves.size(), graves.size() >= 12);
            for (PlannedPiece grave : graves) {
                int ahead = (grave.x() - hall.x()) * hall.front().stepX() + (grave.z() - hall.z()) * hall.front().stepZ();
                int aside = Math.abs((grave.x() - hall.x()) * hall.front().stepZ() + (grave.z() - hall.z()) * hall.front().stepX());
                assertTrue(grave + " before or beside " + hall, ahead > 8 || aside > 5);
                long near = graves.stream().filter(other -> other != grave && Math.abs(other.x() - grave.x()) + Math.abs(other.z() - grave.z()) <= 4).count();
                assertTrue(grave + " lies alone", near > 0 || plan.pieces().size() - 1 - graves.size() > 0);
            }
        }
        assertTrue("tents " + tents, tents > 30);
    }

    @Test
    public void noEntranceFacesACliff() {
        IrisSiteLayout layout = site(SitePattern.RING, "stone").setCenter(new KList<>(piece("altar"))).setPath(palette("gravel"));
        for (long seed = 0; seed < 20; seed++) {
            LayoutPlan plan = plan(layout, new SampleLand((x, z) -> Math.abs(z) > 14 || x > 14 ? 58 : 70, SampleLand.DRY_LEVEL), seed);
            assertEquals("seed " + seed, BlockFace.WEST, plan.pieces().getFirst().front());
        }
    }

    @Test
    public void aFencedSiteKeepsOffCliffs() {
        IrisSiteLayout layout = site(SitePattern.GRID, "grave").setCount(ProceduralValue.constant(16)).setFence(new IrisLayoutFence()).setGround(SiteGround.SMOOTH);
        int stand = 0;
        for (int from = -20; from <= 20; from++) {
            int edge = from;
            LayoutPlan plan = plan(layout, new SampleLand((x, z) -> x > edge ? 66 : 70, SampleLand.DRY_LEVEL), 6);
            if (plan == null) {
                continue;
            }
            stand++;
            for (PlannedPiece piece : plan.pieces()) {
                assertEquals("a cliff at " + from, plan.pieces().getFirst().x() > edge, piece.x() > edge);
            }
            plan.ground().forEach((key, column) -> assertTrue("a fence over a cliff at " + edge, column.fence() == null
                    || GroundWorks.x(key) > edge == plan.pieces().getFirst().x() > edge));
        }
        assertTrue("sites " + stand, stand > 30);
    }

    @Test
    public void decayBreaksTheFenceAndTheFloor() {
        IrisSiteLayout layout = site(SitePattern.GRID, "grave").setCount(ProceduralValue.constant(20)).setFloor(palette("stone_bricks"))
                .setFence(new IrisLayoutFence());

        LayoutPlan intact = plan(layout, SampleLand.flat(), 6);
        LayoutPlan worn = layout.plan(new LayoutContext(null, 0, 70, 0, RADIUS, 6, false,
                new ProceduralInputs(Map.of(), null, OptionalDouble.of(0.6)), SampleLand.flat(), PIECES));

        assertEquals("a closed fence but for its gate", 3, gaps(intact));
        assertTrue(gaps(worn) > 10);
        assertTrue(paved(worn) < paved(intact));
    }

    private static int gaps(LayoutPlan plan) {
        LayoutBounds bounds = null;
        for (int x = plan.bounds().minX(); x <= plan.bounds().maxX(); x++) {
            for (int z = plan.bounds().minZ(); z <= plan.bounds().maxZ(); z++) {
                if (isFenced(plan, x, z)) {
                    LayoutBounds here = new LayoutBounds(x, z, x, z);
                    bounds = bounds == null ? here : bounds.union(here);
                }
            }
        }
        int gaps = 0;
        for (int x = bounds.minX(); x <= bounds.maxX(); x++) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                boolean edge = x == bounds.minX() || x == bounds.maxX() || z == bounds.minZ() || z == bounds.maxZ();
                gaps += edge && !isFenced(plan, x, z) ? 1 : 0;
            }
        }
        return gaps;
    }

    private static boolean isFenced(LayoutPlan plan, int x, int z) {
        GroundColumn column = plan.ground().at(x, z);
        return column != null && column.fence() != null;
    }

    private static int paved(LayoutPlan plan) {
        int[] paved = {0};
        plan.ground().forEach((key, column) -> paved[0] += column.surface().top() != null ? 1 : 0);
        return paved[0];
    }

    private static IrisSiteLayout furnished(SitePattern pattern) {
        return site(pattern, "stone", "tent", "grave").setCenter(new KList<>(piece("altar"))).setPath(palette("gravel"))
                .setGround(SiteGround.SMOOTH);
    }

    private static IrisSiteLayout site(SitePattern pattern, String... objects) {
        KList<IrisLayoutPiece> pieces = new KList<>();
        for (String object : objects) {
            pieces.add(piece(object));
        }
        return new IrisSiteLayout().setPattern(pattern).setObjects(pieces);
    }

    private static IrisLayoutPiece piece(String object) {
        return new IrisLayoutPiece().setPlace(new KList<>(object));
    }

    private static IrisMaterialPalette palette(String block) {
        return new IrisMaterialPalette().qclear().qadd("minecraft:" + block);
    }

    private static LayoutPlan plan(IrisSiteLayout layout, LayoutTerrain land, long seed) {
        return layout.plan(context(0, 0, land, seed, PIECES));
    }

    private static LayoutContext context(int x, int z, LayoutTerrain land, long seed, PieceCatalog pieces) {
        return new LayoutContext(null, x, land.ground(x, z) + 1, z, RADIUS, seed, false, ProceduralInputs.NONE, land, pieces);
    }

    private static String described(LayoutPlan plan) {
        if (plan == null) {
            return "none";
        }
        List<String> lines = new ArrayList<>();
        plan.pieces().forEach(piece -> lines.add(piece.toString()));
        plan.ground().forEach((key, column) -> lines.add(key + " " + column.y() + " " + column.kind() + " " + column.headroom()
                + " " + (column.surface().top() == null) + (column.fence() == null)));
        lines.sort(null);
        return String.join("\n", lines);
    }
}
