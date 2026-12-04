package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.BrinkRule;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.Scene;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.PondKind;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import org.junit.Test;

import java.util.List;
import java.util.function.IntBinaryOperator;

import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.SEA_LEVEL;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.circle;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.line;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.mouthed;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.pond;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.seededSettings;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.settings;
import static art.arcane.iris.generation.hydrology.raster.ChunkWaterRasterFixtures.tier;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ChunkWaterRasterBrinkCurveTest {
    private static final double BRINK_HALO_LIMIT = 11D;

    private static final double BRINK_SCAN = 0.02D;

    @Test
    public void coastalFallMarksLipAndMouthSitsAtSeaLevel() {
        for (int bankBand : new int[]{0, 32}) {
            assertCoastalFall(bankBand);
        }
    }

    private static void assertCoastalFall(int bankBand) {
        String banks = "bankBand " + bankBand + ": ";
        IntBinaryOperator coast = (x, z) -> x < 40 ? 60 : SEA_LEVEL - 10;
        HydrologyTier stream = tier("stream", 1.5f, 0.5f, bankBand, IrisBankStyle.SMOOTH);
        Reach drawn = line(121L, stream, 0L, -20f, 8f, 50f, 8f, (x, z) -> x < 40f ? 59 : SEA_LEVEL);
        ReachStyle[] style = drawn.style().clone();
        for (int point = 0; point < style.length; point++) {
            boolean sea = drawn.xs()[point] >= 40f;
            boolean lip = !sea && point + 1 < style.length && drawn.xs()[point + 1] >= 40f;
            style[point] = sea ? ReachStyle.MOUTH : lip ? ReachStyle.WATERFALL : ReachStyle.RUN;
        }
        Reach coastal = new Reach(drawn.id(), stream, 0L, drawn.xs(), drawn.zs(), drawn.grade(), drawn.halfWidth(), drawn.depth(), style,
                drawn.catchment());
        Scene scene = new Scene(settings(new IrisHydrology()), coast).reach(coastal);
        assertEquals(banks + "the lip carries the fall", WaterRole.WATERFALL, scene.role(38, 8));
        assertEquals(banks + "lip head", 58, scene.head(38, 8));
        int minZ = -bankBand;
        int maxZ = 16 + bankBand;
        int mouths = 0;
        for (int x = -20; x <= 56; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (scene.role(x, z) == WaterRole.MOUTH) {
                    mouths++;
                    assertEquals(banks + "mouth at sea level at " + x + "," + z, SEA_LEVEL, scene.head(x, z));
                    if (x >= 40) {
                        assertEquals(banks + "the fall leaves the sea floor under the mouth at " + x + "," + z, coast.applyAsInt(x, z), scene.terrain(x, z));
                    }
                }
                if (scene.water(x, z)) {
                    continue;
                }
                int ground = scene.terrain(x, z);
                if (x < 40) {
                    assertTrue(banks + "dry shore at " + x + "," + z + " is cut to " + ground + ", below the sea surface", ground >= SEA_LEVEL);
                } else {
                    assertEquals(banks + "no berm is built in the sea at " + x + "," + z, coast.applyAsInt(x, z), ground);
                }
            }
        }
        assertTrue(banks + "mouth columns " + mouths, mouths > 20);
        assertEquals(banks + "leaks", 0, scene.leaks(-20, minZ, 56, maxZ));
    }

    @Test
    public void waterfallBrinkCurvesAcrossTheChannelAndBanksStepOnOneLine() {
        HydrologyTier tier = tier("stream", 4f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach reach = line(191L, tier, 0L, -20f, 8f, 60f, 30f, (x, z) -> x < 20f ? 90 : 78);
        BrinkFrame frame = new BrinkFrame(reach);
        int tongues = 0;
        int horseshoes = 0;
        for (long seed = 1L; seed <= 24L; seed++) {
            String label = "seed " + seed + ": ";
            Scene scene = new Scene(seededSettings(seed), (x, z) -> frame.along(x, z) < 0D ? 92 : 80).reach(reach);
            double[] positions = new double[7];
            for (int offset = -3; offset <= 3; offset++) {
                positions[offset + 3] = frame.rasterBrink(scene, offset);
            }
            double centre = positions[3];
            double edges = (positions[0] + positions[6]) / 2D;
            assertTrue(label + "centre " + centre + " against edges " + edges, Math.abs(centre - edges) >= 1D);
            if (centre > edges) {
                tongues++;
            } else {
                horseshoes++;
            }
            assertEquals(label + "leaks", 0, scene.leaks(-30, -10, 70, 50));
            assertBanksStepOnOneLine(label, frame, new Scene(seededSettings(seed), (x, z) -> 92).reach(reach));
            assertRasterFollowsTheRule(label, scene, reach, seed, -30, -10, 70, 50);
            assertTheRuleCurvesSmoothly(label, frame, reach, seed);
        }
        assertTrue("both tongues and horseshoes across seeds: " + tongues + " and " + horseshoes, tongues >= 4 && horseshoes >= 4);
    }

    @Test
    public void waterfallBrinkCurvesThroughTheGuardOnGroundThatKeepsItsTongues() {
        int natural = 92;
        HydrologyTier tier = tier("stream", 4f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach reach = line(191L, tier, 0L, -20f, 8f, 60f, 30f, (x, z) -> x < 20f ? 90 : 78);
        BrinkFrame frame = new BrinkFrame(reach);
        int tongues = 0;
        int horseshoes = 0;
        for (long seed = 1L; seed <= 24L; seed++) {
            String label = "seed " + seed + ": ";
            Reach kept = TongueGuard.guard(reach, (x, z) -> natural, seed, SEA_LEVEL, seededSettings(seed).deformation().maxFill());
            assertEquals(label + "the guard stops no curve", 0, kept.straightFalls().length);
            Scene scene = new Scene(seededSettings(seed), (x, z) -> natural).reach(kept);
            double[] positions = new double[7];
            for (int offset = -3; offset <= 3; offset++) {
                positions[offset + 3] = frame.rasterBrink(scene, offset);
            }
            double centre = positions[3];
            double edges = (positions[0] + positions[6]) / 2D;
            assertTrue(label + "centre " + centre + " against edges " + edges, Math.abs(centre - edges) >= 1D);
            if (centre > edges) {
                tongues++;
            } else {
                horseshoes++;
            }
            assertEquals(label + "leaks", 0, scene.leaks(-30, -10, 70, 50));
            assertBanksStepOnOneLine(label, frame, scene);
            assertRasterFollowsTheRule(label, scene, kept, seed, -30, -10, 70, 50);
            assertTheRuleCurvesSmoothly(label, frame, kept, seed);
        }
        assertTrue("both tongues and horseshoes across seeds: " + tongues + " and " + horseshoes, tongues >= 4 && horseshoes >= 4);
    }

    @Test
    public void squareOnBrinkCellsStepAtMostOneBlockBetweenRows() {
        HydrologyTier tier = tier("stream", 4f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach reach = line(201L, tier, 0L, -20f, 8f, 60f, 8f, (x, z) -> x < 20f ? 90 : 78);
        BrinkFrame frame = new BrinkFrame(reach);
        double displaced = 0D;
        for (long seed = 1L; seed <= 24L; seed++) {
            Scene scene = new Scene(seededSettings(seed), (x, z) -> 92).reach(reach);
            double[] positions = new double[7];
            for (int offset = -3; offset <= 3; offset++) {
                positions[offset + 3] = frame.rasterBrink(scene, offset);
            }
            for (int offset = 0; offset < 6; offset++) {
                assertTrue("seed " + seed + " rows " + (offset - 3) + " and " + (offset - 2) + " step at " + positions[offset] + " and " + positions[offset + 1],
                        Math.abs(positions[offset] - positions[offset + 1]) <= 1D);
            }
            displaced = Math.max(displaced, Math.abs(positions[3] - positions[0]));
        }
        assertTrue("the centre leaves the edge line: " + displaced, displaced >= 1D);
    }

    private static void assertTheRuleCurvesSmoothly(String label, BrinkFrame frame, Reach reach, long seed) {
        double[] exact = new double[7];
        for (int offset = -3; offset <= 3; offset++) {
            exact[offset + 3] = frame.ruleBrink(reach, seed, offset);
        }
        for (int offset = 0; offset < 6; offset++) {
            assertTrue(label + "the rule at " + (offset - 3) + " and " + (offset - 2) + " steps at " + exact[offset] + " and " + exact[offset + 1],
                    Math.abs(exact[offset] - exact[offset + 1]) <= 1D + 2D * BRINK_SCAN);
        }
        assertTrue(label + "rule centre " + exact[3], Math.abs(exact[3]) >= 1D - BRINK_SCAN);
        assertEquals(label + "edges of the rule stay on the straight line", 0D, exact[0], BRINK_SCAN);
        assertEquals(label + "edges of the rule stay on the straight line", 0D, exact[6], BRINK_SCAN);
    }

    private static void assertRasterFollowsTheRule(String label, Scene scene, Reach reach, long seed, int minX, int minZ, int maxX, int maxZ) {
        BrinkRule rule = new BrinkRule(seed, reach);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (scene.water(x, z)) {
                    assertEquals(label + "head at " + x + "," + z, rule.head(x, z), scene.head(x, z));
                    assertTrue(label + "bed at " + x + "," + z + " is " + scene.terrain(x, z) + " under " + scene.head(x, z), scene.terrain(x, z) < scene.head(x, z));
                    assertEquals(label + "waterfall role at " + x + "," + z, rule.style(x, z) == ReachStyle.WATERFALL, scene.role(x, z) == WaterRole.WATERFALL);
                }
            }
        }
    }

    @Test
    public void curvedWaterStaysBehindTheStraightLineAtTheChannelEdge() {
        int curved = 0;
        for (float width : new float[]{2f, 4f, 8f, 16f}) {
            HydrologyTier tier = tier("river", width, 0.5f, 8, IrisBankStyle.SMOOTH);
            Reach reach = line(192L, tier, 0L, -40f, 8f, 80f, 8f, (x, z) -> x < 20f ? 90 : 58);
            for (int degrees : new int[]{0, 30, 60}) {
                double normalX = Math.cos(Math.toRadians(degrees));
                double normalZ = Math.sin(Math.toRadians(degrees));
                IntBinaryOperator cliff = (x, z) -> (x - 20D) * normalX + (z - 8D) * normalZ < 0D ? 92 : 60;
                for (long seed = 1L; seed <= 24L; seed++) {
                    String label = "seed " + seed + " width " + width + " at " + degrees + " degrees: ";
                    Scene scene = new Scene(seededSettings(seed), cliff).reach(reach);
                    BrinkRule curve = new BrinkRule(seed, reach);
                    int reachOut = (int) width + 4;
                    for (int x = 20 - 2 * reachOut; x <= 20 + 2 * reachOut; x++) {
                        for (int z = 8 - reachOut; z <= 8 + reachOut; z++) {
                            if (!scene.water(x, z)) {
                                continue;
                            }
                            curved += scene.head(x, z) != curve.straightHead(x, z) ? 1 : 0;
                            if (!scene.water(x + 1, z) || !scene.water(x - 1, z) || !scene.water(x, z + 1) || !scene.water(x, z - 1)) {
                                assertEquals(label + "water beside dry ground at " + x + "," + z, curve.straightHead(x, z), scene.head(x, z));
                            }
                        }
                    }
                    assertEquals(label + "leaks", 0, scene.leaks(20 - 2 * reachOut, 8 - reachOut, 20 + 2 * reachOut, 8 + reachOut));
                }
            }
        }
        assertTrue("cells on the curve: " + curved, curved > 500);
    }

    @Test
    public void brinksStayStraightInOutletZonesAndAboveMouths() {
        HydrologyTier tier = tier("river", 6f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach mouth = mouthed(line(193L, tier, 0L, -20f, 8f, 50f, 8f, (x, z) -> x < 20f ? 59 : SEA_LEVEL), 20f);
        Reach zone = withStartStyle(line(194L, tier, 0L, -20f, 8f, 60f, 8f, (x, z) -> x < -14f ? 100 : 88), ReachStyle.POND_OUTLET, 4);
        Reach held = withStartStyle(line(195L, tier, 0L, -20f, 8f, 60f, 8f, (x, z) -> x < 30f ? 100 : 88), ReachStyle.POND_OUTLET, 4);
        for (long seed = 1L; seed <= 24L; seed++) {
            for (Reach reach : List.of(mouth, zone, held)) {
                String label = "seed " + seed + " reach " + reach.id() + ": ";
                Scene scene = new Scene(seededSettings(seed), (x, z) -> 110).reach(reach);
                BrinkRule rule = new BrinkRule(seed, reach);
                for (int x = -30; x <= 70; x++) {
                    for (int z = -8; z <= 24; z++) {
                        if (scene.water(x, z)) {
                            assertEquals(label + "head at " + x + "," + z, rule.straightHead(x, z), scene.head(x, z));
                        }
                    }
                }
            }
        }
    }

    @Test
    public void aFallBelowTheOutletZoneNeverCurvesBackIntoIt() {
        HydrologyTier tier = tier("river", 12f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach reach = withStartStyle(line(196L, tier, 0L, -20f, 8f, 60f, 8f, (x, z) -> x < 12f ? 100 : x < 16f ? 92 : 84), ReachStyle.POND_OUTLET, 4);
        int downstream = 0;
        for (long seed = 1L; seed <= 24L; seed++) {
            BrinkRule rule = new BrinkRule(seed, reach);
            for (double x = -20D; x < 11D; x += 0.25D) {
                for (double z = -3D; z <= 19D; z += 0.25D) {
                    int head = rule.head(x, z);
                    if (head != Integer.MIN_VALUE) {
                        assertEquals("seed " + seed + " upstream of the first fall at " + x + "," + z, 100, head);
                    }
                }
            }
            for (double x = 11.5D; x <= 60D; x += 0.25D) {
                for (double z = -3D; z <= 19D; z += 0.25D) {
                    int head = rule.head(x, z);
                    if (head != rule.straightHead(x, z)) {
                        downstream++;
                    }
                }
            }
        }
        assertTrue("the second fall still curves: " + downstream, downstream > 0);
    }

    @Test
    public void wideChannelsKeepTheirBrinkInsideTheCandidateHalo() {
        HydrologyTier tier = tier("river", 40f, 0.5f, 8, IrisBankStyle.SMOOTH);
        for (float endZ : new float[]{8f, 52f}) {
            Reach reach = line(199L, tier, 0L, -60f, 8f - (endZ - 8f), 100f, endZ, (x, z) -> x < 20f ? 90 : 78);
            BrinkFrame frame = new BrinkFrame(reach);
            double widestTongue = 0D;
            double widestHorseshoe = 0D;
            for (long seed = 1L; seed <= 24L; seed++) {
                BrinkRule rule = new BrinkRule(seed, reach);
                for (double along = -30D; along <= 30D; along += BRINK_SCAN) {
                    double x = frame.originX() + along * frame.unitX();
                    double z = frame.originZ() + along * frame.unitZ();
                    if (rule.head(x, z) != rule.straightHead(x, z)) {
                        if (along > 0D) {
                            widestTongue = Math.max(widestTongue, along);
                        } else {
                            widestHorseshoe = Math.max(widestHorseshoe, -along);
                        }
                    }
                }
            }
            String label = "line ending at z " + endZ + ": ";
            assertTrue(label + "tongue " + widestTongue, widestTongue >= BRINK_HALO_LIMIT - 0.5D && widestTongue <= BRINK_HALO_LIMIT + 2D * BRINK_SCAN);
            assertTrue(label + "horseshoe " + widestHorseshoe, widestHorseshoe >= BRINK_HALO_LIMIT - 0.5D && widestHorseshoe <= BRINK_HALO_LIMIT + 2D * BRINK_SCAN);
        }
    }

    @Test
    public void aSteppedOutletZoneKeepsItsBrinksStraight() {
        HydrologyTier tier = tier("river", 6f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach byLength = withStartStyle(line(202L, tier, 0L, -20f, 8f, 60f, 8f, (x, z) -> x < -16f ? 100 : x < -10f ? 98 : 88), ReachStyle.POND_OUTLET, 4);
        Reach byStyle = withStartStyle(line(203L, tier, 0L, -20f, 8f, 60f, 8f, (x, z) -> x < -16f ? 100 : x < 0f ? 98 : 88), ReachStyle.POND_OUTLET, 12);
        for (long seed = 1L; seed <= 24L; seed++) {
            assertEverywhereStraight("seed " + seed + " zone by length", new BrinkRule(seed, byLength), -30D, 70D, -3D, 19D);
            assertEverywhereStraight("seed " + seed + " zone by style", new BrinkRule(seed, byStyle), -30D, 70D, -3D, 19D);
        }
    }

    @Test
    public void aHorseshoeBelowTheOutletZoneStopsAtItsEnd() {
        HydrologyTier tier = tier("river", 12f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach reach = withStartStyle(line(204L, tier, 0L, -20f, 8f, 60f, 8f, (x, z) -> x < -16f ? 100 : x < 10f ? 98 : 84), ReachStyle.POND_OUTLET, 4);
        int curved = 0;
        for (long seed = 1L; seed <= 24L; seed++) {
            BrinkRule rule = new BrinkRule(seed, reach);
            assertEverywhereStraight("seed " + seed + " inside the zone", rule, -20D, 6D, -3D, 19D);
            for (double x = 6.25D; x <= 40D; x += 0.25D) {
                curved += rule.head(x, 8D) != rule.straightHead(x, 8D) ? 1 : 0;
            }
        }
        assertTrue("the fall still curves: " + curved, curved > 0);
    }

    @Test
    public void aFeederKeepsAStraightFallOntoItsLandingLevel() {
        HydrologyTier tier = tier("river", 8f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach single = line(205L, tier, 999L, -20f, 8f, 60f, 8f, (x, z) -> x < 20f ? 90 : 78);
        Reach chained = line(206L, tier, 999L, -20f, 8f, 60f, 8f, (x, z) -> x < 0f ? 100 : x < 30f ? 90 : 78);
        int upper = 0;
        for (long seed = 1L; seed <= 24L; seed++) {
            assertEverywhereStraight("seed " + seed + " single fall", new BrinkRule(seed, single), -30D, 70D, -6D, 22D);
            BrinkRule rule = new BrinkRule(seed, chained);
            assertEverywhereStraight("seed " + seed + " last fall", rule, 15D, 70D, -6D, 22D);
            for (double x = -15D; x <= 14D; x += 0.25D) {
                upper += rule.head(x, 8D) != rule.straightHead(x, 8D) ? 1 : 0;
            }
        }
        assertTrue("the fall above the landing still curves: " + upper, upper > 0);
    }

    @Test
    public void estuariesKeepTheirFallsStraightAndTonguesStopShort() {
        HydrologyTier tier = tier("river", 12f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach inside = mouthed(line(207L, tier, 0L, -20f, 8f, 50f, 8f, (x, z) -> x < 20f ? 59 : SEA_LEVEL), 10f);
        Reach above = mouthed(line(208L, tier, 0L, -20f, 8f, 50f, 8f, (x, z) -> x < 20f ? 70 : 58), 22f);
        int tongues = 0;
        for (long seed = 1L; seed <= 24L; seed++) {
            assertEverywhereStraight("seed " + seed + " fall inside the estuary", new BrinkRule(seed, inside), -30D, 60D, -5D, 21D);
            BrinkRule rule = new BrinkRule(seed, above);
            assertEverywhereStraight("seed " + seed + " estuary below a tongue", rule, 22D, 60D, -5D, 21D);
            for (double x = 19D; x < 22D; x += 0.25D) {
                tongues += rule.head(x, 8D) == 70 ? 1 : 0;
            }
        }
        assertTrue("tongues still reach toward the estuary: " + tongues, tongues > 0);
    }

    @Test
    public void narrowChannelsKeepAStraightBrink() {
        HydrologyTier tier = tier("stream", 1.5f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach reach = line(209L, tier, 0L, -20f, 8f, 60f, 8f, (x, z) -> x < 20f ? 90 : 78);
        for (long seed = 1L; seed <= 24L; seed++) {
            assertEverywhereStraight("seed " + seed, new BrinkRule(seed, reach), -30D, 70D, 5D, 11D);
        }
    }

    @Test
    public void onlyDropsOfTheMinimumCurve() {
        HydrologyTier tier = tier("river", 8f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach small = line(210L, tier, 0L, -20f, 8f, 60f, 8f, (x, z) -> x < 20f ? 90 : 87);
        Reach minimum = line(211L, tier, 0L, -20f, 8f, 60f, 8f, (x, z) -> x < 20f ? 90 : 86);
        Reach mixed = line(216L, tier, 0L, -20f, 8f, 60f, 8f, (x, z) -> x < 0f ? 100 : x < 30f ? 97 : 80);
        int curved = 0;
        for (long seed = 1L; seed <= 24L; seed++) {
            assertEverywhereStraight("seed " + seed + " drop of 3", new BrinkRule(seed, small), -30D, 70D, -3D, 19D);
            BrinkRule rule = new BrinkRule(seed, minimum);
            curved += Math.abs(new BrinkFrame(minimum).ruleBrink(minimum, seed, 0)) >= 1D - BRINK_SCAN ? 1 : 0;
            assertEquals("seed " + seed + " both ends keep their levels", 90, rule.head(-10D, 8D));
            assertEverywhereStraight("seed " + seed + " drop of 3 above a fall", new BrinkRule(seed, mixed), -30D, 15D, -3D, 19D);
        }
        assertEquals("every drop of the minimum curves", 24, curved);
    }

    @Test
    public void curvesStayInsideTheEndsOfAShortReach() {
        HydrologyTier tier = tier("river", 12f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach endFall = line(212L, tier, 0L, -20f, 8f, 24f, 8f, (x, z) -> x < 20f ? 90 : 78);
        Reach startFall = line(213L, tier, 0L, -20f, 8f, 60f, 8f, (x, z) -> x < -14f ? 90 : 78);
        int tongues = 0;
        int horseshoes = 0;
        for (long seed = 1L; seed <= 24L; seed++) {
            BrinkRule end = new BrinkRule(seed, endFall);
            BrinkRule start = new BrinkRule(seed, startFall);
            assertEquals("seed " + seed + " the reach ends on its lower level", 78, end.head(24D, 8D));
            assertEquals("seed " + seed + " the reach starts on its upper level", 90, start.head(-20D, 8D));
            tongues += end.head(21D, 8D) == 90 ? 1 : 0;
            horseshoes += start.head(-17D, 8D) == 78 ? 1 : 0;
        }
        assertTrue("tongues near the end: " + tongues, tongues > 0);
        assertTrue("horseshoes near the start: " + horseshoes, horseshoes > 0);
    }

    @Test
    public void aFallsCurveDependsOnItsPositionAndTheSeedOnly() {
        HydrologyTier tier = tier("river", 8f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach shortReach = line(214L, tier, 0L, -20f, 8f, 60f, 8f, (x, z) -> x < 20f ? 90 : 78);
        Reach longReach = line(215L, tier, 0L, -60f, 8f, 60f, 8f, (x, z) -> x < 20f ? 90 : 78);
        for (long seed = 1L; seed <= 24L; seed++) {
            BrinkRule first = new BrinkRule(seed, shortReach);
            BrinkRule second = new BrinkRule(seed, longReach);
            for (double x = 0D; x <= 40D; x += 0.25D) {
                for (double z = 1D; z <= 15D; z += 0.5D) {
                    assertEquals("seed " + seed + " head at " + x + "," + z, first.head(x, z), second.head(x, z));
                }
            }
        }
    }

    @Test
    public void aBrinksCurveKeepsItsRangeAndParabola() {
        HydrologyTier tier = tier("river", 12f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach reach = line(217L, tier, 0L, -40f, 8f, 80f, 8f, (x, z) -> x < 20f ? 90 : 78);
        BrinkFrame frame = new BrinkFrame(reach);
        double inner = 12D - ReachGeometry.EDGE_MARGIN;
        double smallest = Double.POSITIVE_INFINITY;
        double largest = 0D;
        for (long seed = 1L; seed <= 24L; seed++) {
            double centre = Math.abs(frame.ruleBrink(reach, seed, 0));
            smallest = Math.min(smallest, centre);
            largest = Math.max(largest, centre);
            double halfway = Math.abs(frame.ruleBrink(reach, seed, 5));
            assertEquals("seed " + seed + " at five blocks off the centre", centre * (1D - 25D / (inner * inner)), halfway, 4D * BRINK_SCAN);
        }
        assertTrue("smallest centre shift " + smallest, smallest >= 0.25D * inner - BRINK_SCAN && smallest <= 0.33D * inner);
        assertTrue("largest centre shift " + largest, largest <= 0.6D * inner + BRINK_SCAN && largest >= 0.52D * inner);
    }

    @Test
    public void aFallBelowAnEstuaryPointKeepsItsStraightLevels() {
        HydrologyTier tier = tier("river", 12f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach onUpper = withPointStyle(line(218L, tier, 0L, -20f, 8f, 60f, 8f, (x, z) -> x < 20f ? 90 : 78), 19, ReachStyle.MOUTH);
        Reach above = withPointStyle(line(219L, tier, 0L, -20f, 8f, 60f, 8f, (x, z) -> x < 20f ? 100 : x < 24f ? 90 : 88), 5, ReachStyle.MOUTH);
        for (long seed = 1L; seed <= 24L; seed++) {
            assertEverywhereStraight("seed " + seed + " estuary point on the upper end", new BrinkRule(seed, onUpper), -30D, 70D, -3D, 19D);
            assertEverywhereStraight("seed " + seed + " estuary point upstream", new BrinkRule(seed, above), 19.25D, 70D, -3D, 19D);
        }
    }

    @Test
    public void aChannelThatPinchesBelowAFallKeepsItsStraightLevel() {
        HydrologyTier tier = tier("river", 8f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach drawn = line(220L, tier, 0L, -20f, 8f, 60f, 8f, (x, z) -> x < 20f ? 90 : 78);
        float[] widths = drawn.halfWidth().clone();
        for (int point = 0; point < widths.length; point++) {
            widths[point] = drawn.xs()[point] < 20f ? 8f : 0.5f;
        }
        Reach pinched = new Reach(drawn.id(), drawn.tier(), drawn.downstreamId(), drawn.xs(), drawn.zs(), drawn.grade(), widths, drawn.depth(), drawn.style(), drawn.catchment());
        for (long seed = 1L; seed <= 24L; seed++) {
            assertEverywhereStraight("seed " + seed, new BrinkRule(seed, pinched), 20D, 70D, 7.75D, 8.25D);
        }
    }

    @Test
    public void overlappingChannelsOwnTheCellByTheirCurvedLevels() {
        HydrologyTier tier = tier("river", 12f, 0.5f, 8, IrisBankStyle.SMOOTH);
        Reach falling = line(221L, tier, 0L, -40f, 8f, 80f, 8f, (x, z) -> x < 20f ? 90 : 78);
        Reach beside = line(222L, tier, 0L, -40f, 12f, 80f, 12f, (x, z) -> 84);
        int moved = 0;
        for (long seed = 1L; seed <= 24L; seed++) {
            BrinkRule both = new BrinkRule(seed, falling, beside);
            BrinkRule alone = new BrinkRule(seed, falling);
            for (double x = 0D; x <= 40D; x += 0.25D) {
                for (double z = 2D; z <= 18D; z += 0.5D) {
                    int own = alone.head(x, z);
                    int expected = own == Integer.MIN_VALUE ? 84 : Math.min(own, 84);
                    assertEquals("seed " + seed + " head at " + x + "," + z, expected, both.head(x, z));
                    moved += own != alone.straightHead(x, z) ? 1 : 0;
                }
            }
        }
        assertTrue("cells on the curve: " + moved, moved > 0);
    }

    @Test
    public void aPondOverAHorseshoeKeepsTheChannelBedBelowIt() {
        HydrologyTier tier = tier("river", 12f, 2f, 8, IrisBankStyle.SMOOTH);
        Reach reach = line(223L, tier, 0L, -40f, 8f, 80f, 8f, (x, z) -> x < 20f ? 90 : 78);
        Pond pond = new Pond(224L, PondKind.NATURAL, 78, 70, 15, 8, 79f, circle(15, 8, 6, 1), 0L, 0, "water", 15, 8);
        int moved = 0;
        for (long seed = 1L; seed <= 24L; seed++) {
            Scene scene = new Scene(seededSettings(seed), (x, z) -> 110).reach(reach).pond(pond);
            BrinkRule rule = new BrinkRule(seed, reach);
            for (int x = 9; x <= 21; x++) {
                for (int z = 4; z <= 12; z++) {
                    if (scene.role(x, z) == WaterRole.POND && rule.head(x, z) == 78 && rule.straightHead(x, z) == 90) {
                        assertTrue("seed " + seed + " bed at " + x + "," + z + " is " + scene.terrain(x, z), scene.terrain(x, z) <= 68);
                        moved++;
                    }
                }
            }
        }
        assertTrue("pond cells on the curve: " + moved, moved > 0);
    }

    @Test
    public void aTongueAcrossAChunkLineKeepsItsBedContinuous() {
        HydrologyTier tier = tier("river", 20f, 0.5f, 8, IrisBankStyle.SMOOTH);
        int line = 32;
        Reach falling = line(225L, tier, 0L, line - 60f, 8f, line + 60f, 8f, (x, z) -> x < line ? 90 : 78);
        int checked = 0;
        int widest = 0;
        for (long seed = 1L; seed <= 24L; seed++) {
            BrinkRule rule = new BrinkRule(seed, falling);
            Scene fall = new Scene(seededSettings(seed), (x, z) -> 110).reach(falling);
            for (int z = 4; z <= 12; z++) {
                if (rule.head(line + 7D, z) == 90) {
                    widest = Math.max(widest, Math.abs(fall.terrain(line - 1, z) - fall.terrain(line, z)));
                    checked++;
                }
            }
        }
        assertTrue("cells checked: " + checked, checked > 0);
        assertTrue("widest bed step at the chunk line: " + widest, widest <= 2);
    }

    private static Reach withPointStyle(Reach reach, int point, ReachStyle style) {
        ReachStyle[] styles = reach.style().clone();
        styles[point] = style;
        return new Reach(reach.id(), reach.tier(), reach.downstreamId(), reach.xs(), reach.zs(), reach.grade(), reach.halfWidth(), reach.depth(),
                styles, reach.catchment());
    }

    private static void assertEverywhereStraight(String label, BrinkRule rule, double minX, double maxX, double minZ, double maxZ) {
        for (double x = minX; x <= maxX; x += 0.25D) {
            for (double z = minZ; z <= maxZ; z += 0.25D) {
                assertEquals(label + " head at " + x + "," + z, rule.straightHead(x, z), rule.head(x, z));
            }
        }
    }

    private static Reach withStartStyle(Reach reach, ReachStyle style, int points) {
        ReachStyle[] styles = reach.style().clone();
        for (int point = 0; point < points; point++) {
            if (styles[point] == ReachStyle.RUN) {
                styles[point] = style;
            }
        }
        return new Reach(reach.id(), reach.tier(), reach.downstreamId(), reach.xs(), reach.zs(), reach.grade(), reach.halfWidth(), reach.depth(),
                styles, reach.catchment());
    }

    private static void assertBanksStepOnOneLine(String label, BrinkFrame frame, Scene scene) {
        int checked = 0;
        for (int x = -10; x <= 50; x++) {
            for (int z = 0; z <= 40; z++) {
                double lateral = Math.abs(frame.lateral(x, z));
                double along = frame.along(x, z);
                if (scene.water(x, z) || lateral <= 5D || lateral > 7D || Math.abs(along) > 12D) {
                    continue;
                }
                int ground = scene.terrain(x, z);
                checked++;
                if (along < -1D) {
                    assertTrue(label + "upper bank at " + x + "," + z + " is " + ground, ground >= 90);
                } else if (along > 1D) {
                    assertTrue(label + "lower bank at " + x + "," + z + " is " + ground, ground < 90);
                }
            }
        }
        assertTrue(label + "bank cells " + checked, checked > 40);
    }

    private record BrinkFrame(double originX, double originZ, double unitX, double unitZ) {
        private BrinkFrame(Reach reach) {
            this(stepMid(reach, reach.xs()), stepMid(reach, reach.zs()), unit(reach, true), unit(reach, false));
        }

        private static double stepMid(Reach reach, float[] values) {
            for (int point = 0; point + 1 < values.length; point++) {
                if (reach.grade()[point] != reach.grade()[point + 1]) {
                    return (values[point] + values[point + 1]) / 2D;
                }
            }
            throw new IllegalArgumentException("no step on " + reach);
        }

        private static double unit(Reach reach, boolean x) {
            int last = reach.xs().length - 1;
            double dx = reach.xs()[last] - reach.xs()[0];
            double dz = reach.zs()[last] - reach.zs()[0];
            return (x ? dx : dz) / Math.hypot(dx, dz);
        }

        private double along(double x, double z) {
            return (x - originX) * unitX + (z - originZ) * unitZ;
        }

        private double lateral(double x, double z) {
            return (z - originZ) * unitX - (x - originX) * unitZ;
        }

        private double ruleBrink(Reach reach, long seed, int offset) {
            BrinkRule rule = new BrinkRule(seed, reach);
            double found = Double.NaN;
            int last = Integer.MAX_VALUE;
            for (double along = -8D; along <= 8D; along += BRINK_SCAN) {
                double x = originX + along * unitX - offset * unitZ;
                double z = originZ + along * unitZ + offset * unitX;
                int head = rule.head(x, z);
                if (last != Integer.MAX_VALUE && head != last) {
                    assertTrue("the head changes once at offset " + offset, Double.isNaN(found));
                    found = along;
                }
                last = head;
            }
            return found;
        }

        private double rasterBrink(Scene scene, int offset) {
            double lastUpper = Double.NEGATIVE_INFINITY;
            double firstLower = Double.POSITIVE_INFINITY;
            for (int x = (int) originX - 16; x <= originX + 16; x++) {
                for (int z = (int) originZ - 16; z <= originZ + 16; z++) {
                    if (Math.abs(lateral(x, z) - offset) > 0.5D || !scene.water(x, z)) {
                        continue;
                    }
                    double along = along(x, z);
                    if (scene.head(x, z) >= 90) {
                        lastUpper = Math.max(lastUpper, along);
                    } else {
                        firstLower = Math.min(firstLower, along);
                    }
                }
            }
            return (lastUpper + firstLower) / 2D;
        }
    }
}
