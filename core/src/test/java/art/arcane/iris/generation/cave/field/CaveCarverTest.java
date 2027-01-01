package art.arcane.iris.generation.cave.field;

import art.arcane.iris.generation.cave.CavePillarShape;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.TestSettings;
import art.arcane.iris.generation.hydrology.underground.WaterCave;
import art.arcane.iris.generation.hydrology.underground.WaterCaveCorridor;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.testsupport.TestWaterCaves;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class CaveCarverTest {
    private static final int CHUNKS = 8;
    private static final int SIZE = CHUNKS * 16;
    private static final int SURFACE_Y = 160;
    private static final int LAYERS = SURFACE_Y + 1;
    private static final int WORLD_BOTTOM_Y = 0;
    private static final int WORLD_HEIGHT = 256;
    private static final long SEED = 91_277L;
    private static final String TUNNELS = "{\"tunnel\": {\"width\": {\"min\": 4, \"max\": 6}, \"spacing\": {\"horizontal\": 48, \"vertical\": 34}}, \"opensToSurface\": true}";
    private static final String OPEN_CAVERN = "{\"cavern\": {\"size\": 40, \"height\": 18, \"coverage\": 0.3}}";

    private final NoiseFactory noise = CngNoiseFactory.standalone();

    /**
     * Caves of the shapes packs write, each with the number of blocks it carves over the test area and a hash of which
     * ones. Any change to the carving math or to the noise it reads moves them, which should never happen by accident.
     */
    private static final List<String> PINNED_CAVES = List.of(
            "{\"tunnel\": {\"width\": {\"min\": 4, \"max\": 6}, \"spacing\": {\"horizontal\": 48, \"vertical\": 32}}, \"opensToSurface\": true}",
            "{\"tunnel\": {\"width\": {\"min\": 3, \"max\": 6}, \"spacing\": {\"horizontal\": 64, \"vertical\": 32}, \"coverage\": {\"share\": 0.5}}, \"opensToSurface\": true}",
            "{\"cavern\": {\"size\": 40, \"height\": 18, \"coverage\": 0.3, \"pillars\": {\"spacing\": 14, \"thickness\": 4}}}",
            "{\"tunnel\": {\"width\": {\"min\": 3, \"max\": 5}, \"spacing\": {\"horizontal\": 40, \"vertical\": 32}, \"coverage\": {\"share\": 0.6}},"
                    + " \"cavern\": {\"size\": 32, \"height\": 14, \"coverage\": 0.12, \"pillars\": {\"spacing\": 12, \"thickness\": 3}}}",
            "{\"cavern\": {\"size\": 110, \"height\": 40, \"coverage\": 0.18, \"pillars\": {\"spacing\": 26, \"thickness\": 5}}, \"fade\": 14, \"surfaceClearance\": 16}",
            "{\"tunnel\": {\"width\": {\"min\": 4, \"max\": 9}, \"height\": {\"min\": 3, \"max\": 14}, \"spacing\": {\"horizontal\": 52, \"vertical\": 30}, \"coverage\": {\"share\": 0.7}}}",
            "{\"tunnel\": {\"width\": {\"min\": 3, \"max\": 8}, \"height\": {\"min\": 4, \"max\": 12, \"style\": {\"style\": \"SIMPLEX\", \"zoom\": 0.8}}, \"spacing\": {\"horizontal\": 44, \"vertical\": 36}}}",
            "{\"cavern\": {\"size\": 60, \"height\": 26, \"coverage\": 0.4, \"pillars\": {\"spacing\": 18, \"thickness\": {\"min\": 4, \"max\": 8}, \"forms\": ["
                    + "{\"shape\": \"COLUMN\", \"roughness\": 0.8}, {\"shape\": \"ROOTED\", \"roughness\": 0.5}, {\"shape\": \"JAWS\", \"roughness\": 1}]}}}");
    private static final List<String> PINNED_CARVES = List.of("240258:814421920", "117004:943037438", "544420:-526036293", "334618:-2041373290", "451257:1682925441",
            "380065:-565424541", "338336:-215741789", "829000:-263692407");

    @Test
    public void pinnedCavesCarveTheSameBlocksOnEveryRun() {
        List<String> carves = PINNED_CAVES.stream().map(cave -> carve(cave, SEED, false)).map(carved -> carved.cardinality() + ":" + carved.hashCode()).toList();

        assertEquals(PINNED_CARVES, carves);
    }

    @Test
    public void spelledOutStylesCarveRoughlyWhatTheirDefaultsCarve() {
        String defaults = "{\"tunnel\": {\"width\": {\"min\": 2, \"max\": 3}, \"spacing\": {\"horizontal\": 64, \"vertical\": 53}, \"coverage\": {\"share\": 0.4}}, \"surfaceClearance\": 6}";
        String spelledOut = """
                {"tunnel": {
                  "width": {"min": 2, "max": 3, "style": {"style": "SIMPLEX", "zoom": 1.2}},
                  "spacing": {"horizontal": 64, "vertical": 53},
                  "warp": {"style": "SIMPLEX", "zoom": 0.25, "multiplier": 8},
                  "coverage": {"share": 0.4, "style": {"style": "SIMPLEX", "zoom": 2.4}}},
                 "surfaceClearance": 6}
                """;

        int byDefaults = 0;
        int bySpelledOut = 0;
        for (long seed = 0L; seed < 24L; seed++) {
            byDefaults += carve(defaults, seed, false).cardinality();
            bySpelledOut += carve(spelledOut, seed, false).cardinality();
        }

        assertWithin("spelled out against defaults", bySpelledOut, byDefaults, 0.2D);
    }

    @Test
    public void theSameSeedCarvesTheSameCaveAndAnotherSeedADifferentOne() {
        BitSet first = carve(TUNNELS, SEED, false);

        assertFalse(first.isEmpty());
        assertEquals(first, carve(TUNNELS, SEED, false));
        assertNotEquals(first, carve(TUNNELS, SEED + 1, false));
    }

    @Test
    public void tunnelsJoinIntoOneNetwork() {
        BitSet carved = carve(TUNNELS, SEED, false);

        double largestShare = largestConnectedShare(carved);

        assertTrue("largest connected share " + largestShare, largestShare > 0.7D);
    }

    @Test
    public void minimumWidthStillCarvesBlocks() {
        assertFalse(carve(tunnel("\"width\": 1, \"height\": 1"), SEED, false).isEmpty());
    }

    @Test
    public void thinTunnelsSurviveBetweenTheLatticePoints() {
        BitSet carved = carve(tunnel("\"width\": {\"min\": 2, \"max\": 3}, \"spacing\": {\"horizontal\": 48, \"vertical\": 34}"), SEED, false);

        double largestShare = largestConnectedShare(carved);

        assertTrue("largest connected share " + largestShare, largestShare > 0.5D);
    }

    @Test
    public void widerSpacingCarvesSparserTunnels() {
        int close = carve(tunnel("\"spacing\": {\"horizontal\": 48, \"vertical\": 34}"), SEED, false).cardinality();
        int wide = carve(tunnel("\"spacing\": {\"horizontal\": 96, \"vertical\": 34}"), SEED, false).cardinality();

        assertTrue(close + " close against " + wide + " wide", wide < close * 0.75D);
    }

    @Test
    public void closerVerticalSpacingStacksMoreTunnels() {
        int far = carve(tunnel("\"spacing\": {\"horizontal\": 64, \"vertical\": 64}"), SEED, false).cardinality();
        int close = carve(tunnel("\"spacing\": {\"horizontal\": 64, \"vertical\": 24}"), SEED, false).cardinality();

        assertTrue(far + " far apart against " + close + " close", close > far * 1.4D);
    }

    @Test
    public void aFlatWarpLeavesTheTunnelsWhereTheSheetsMeet() {
        String spacing = "\"spacing\": {\"horizontal\": 48, \"vertical\": 34}, ";
        BitSet flat = carve(tunnel(spacing + "\"warp\": {\"style\": \"FLAT\", \"multiplier\": 30}"), SEED, false);
        BitSet barelyMoved = carve(tunnel(spacing + "\"warp\": {\"style\": \"SIMPLEX\", \"multiplier\": 0.0001}"), SEED, false);
        BitSet swung = carve(tunnel(spacing + "\"warp\": {\"style\": \"SIMPLEX\", \"zoom\": 0.3, \"multiplier\": 16}"), SEED, false);

        assertTrue("a flat warp moves nothing: " + differenceShare(flat, barelyMoved), differenceShare(flat, barelyMoved) < 0.002D);
        assertTrue("a warp moves the tunnels: " + differenceShare(flat, swung), differenceShare(flat, swung) > 0.5D);
    }

    @Test
    public void aLargerWarpMultiplierSwingsTheTunnelsFurther() {
        String spacing = "\"spacing\": {\"horizontal\": 48, \"vertical\": 34}, ";
        BitSet flat = carve(tunnel(spacing + "\"warp\": {}"), SEED, false);
        BitSet small = carve(tunnel(spacing + "\"warp\": {\"style\": \"SIMPLEX\", \"zoom\": 0.3, \"multiplier\": 1}"), SEED, false);
        BitSet large = carve(tunnel(spacing + "\"warp\": {\"style\": \"SIMPLEX\", \"zoom\": 0.3, \"multiplier\": 12}"), SEED, false);

        assertTrue(differenceShare(flat, small) < differenceShare(flat, large));
    }

    @Test
    public void aWidthStyleDecidesWhereTunnelsAreNarrowOrWide() {
        String spacing = "\"spacing\": {\"horizontal\": 48, \"vertical\": 34}, ";
        BitSet slow = carve(tunnel(spacing + "\"width\": {\"min\": 2, \"max\": 8}"), SEED, false);
        BitSet styled = carve(tunnel(spacing + "\"width\": {\"min\": 2, \"max\": 8, \"style\": {\"style\": \"SIMPLEX\", \"zoom\": 0.2}}"), SEED, false);
        BitSet even = carve(tunnel(spacing + "\"width\": {\"min\": 5, \"max\": 5}"), SEED, false);

        assertTrue(differenceShare(slow, styled) > 0.2D);
        assertTrue(differenceShare(slow, even) > 0.2D);
    }

    @Test
    public void aHeightAsLargeAsTheWidthCarvesRoundTunnels() {
        String spacing = "\"spacing\": {\"horizontal\": 48, \"vertical\": 34}, ";

        BitSet round = carve(tunnel(spacing + "\"width\": {\"min\": 3, \"max\": 6}"), SEED, false);
        BitSet ovalAsRound = carve(tunnel(spacing + "\"width\": {\"min\": 3, \"max\": 6}, \"height\": {\"min\": 3, \"max\": 6}"), SEED, false);

        assertEquals(round, ovalAsRound);
    }

    /**
     * Runs along an axis also cross sloping tunnels lengthwise, so they change less than the height does: a sloping
     * tunnel's vertical chord is partly its length, and its horizontal runs grow with its height.
     */
    @Test
    public void aHeightChangesHowTallTunnelsAreRatherThanHowWide() {
        String spacing = "\"spacing\": {\"horizontal\": 48, \"vertical\": 34}, ";
        BitSet round = carve(tunnel(spacing + "\"width\": {\"min\": 6, \"max\": 6}"), SEED, false);
        BitSet tall = carve(tunnel(spacing + "\"width\": {\"min\": 6, \"max\": 6}, \"height\": {\"min\": 12, \"max\": 12}"), SEED, false);
        BitSet low = carve(tunnel(spacing + "\"width\": {\"min\": 6, \"max\": 6}, \"height\": {\"min\": 3, \"max\": 3}"), SEED, false);

        double tallHeight = meanRun(tall, 0, 1, 0) / meanRun(round, 0, 1, 0);
        double tallWidth = horizontalMeanRun(tall) / horizontalMeanRun(round);
        double lowHeight = meanRun(low, 0, 1, 0) / meanRun(round, 0, 1, 0);
        double lowWidth = horizontalMeanRun(low) / horizontalMeanRun(round);

        assertTrue("tall: height " + tallHeight + ", width " + tallWidth, tallHeight > 1.3D && tallWidth < 1.15D);
        assertTrue("low: height " + lowHeight + ", width " + lowWidth, lowHeight < 0.75D && lowWidth > 0.85D);
    }

    @Test
    public void aLowerCoverageShareLeavesMoreRockAndAStyleShapesWhere() {
        String spacing = "\"spacing\": {\"horizontal\": 48, \"vertical\": 34}, ";
        BitSet everywhere = carve(tunnel(spacing + "\"coverage\": {\"share\": 1}"), SEED, false);
        BitSet half = carve(tunnel(spacing + "\"coverage\": {\"share\": 0.5}"), SEED, false);
        BitSet styledHalf = carve(tunnel(spacing + "\"coverage\": {\"share\": 0.5, \"style\": {\"style\": \"SIMPLEX\", \"zoom\": 0.6}}"), SEED, false);

        assertTrue(half.cardinality() < everywhere.cardinality() * 0.8D);
        assertTrue(styledHalf.cardinality() < everywhere.cardinality() * 0.8D);
        assertTrue(differenceShare(half, styledHalf) > 0.2D);
    }

    @Test
    public void aRoomStyleIsScaledToTheRoomSize() {
        IrisGeneratorStyle cellular = TestSettings.of(IrisGeneratorStyle.class, "{\"style\": \"CELLULAR\"}");
        IrisGeneratorStyle simplex = TestSettings.of(IrisGeneratorStyle.class, "{\"style\": \"SIMPLEX\", \"zoom\": 7}");

        for (IrisGeneratorStyle style : List.of(cellular, simplex)) {
            for (double spacing : new double[]{30D, 150D}) {
                Field3 field = new CaveNoise(noise, SEED).scaledTo(style, spacing, spacing);

                double measured = FieldStats.featureBlocks(field, spacing).orElseThrow();

                assertWithin(style + " at " + spacing, measured, spacing, 0.15D);
            }
        }
    }

    @Test
    public void aCavernWithAStyleCarvesItsShareInOtherRooms() {
        String styled = "{\"cavern\": {\"size\": 40, \"height\": 18, \"coverage\": 0.3, \"style\": {\"style\": \"CELLULAR\", \"fracture\": {\"style\": \"SIMPLEX\", \"multiplier\": 12}}}}";

        BitSet byDefault = carve(OPEN_CAVERN, SEED, false);
        BitSet byStyle = carve(styled, SEED, false);

        assertWithin("styled against default", byStyle.cardinality(), byDefault.cardinality(), 0.5D);
        assertTrue(differenceShare(byDefault, byStyle) > 0.5D);
    }

    @Test
    public void terracesOnlyFillRockInUnderTheRooms() {
        BitSet open = carve(OPEN_CAVERN, SEED, false);
        BitSet terraced = carve(terraced(6), SEED, false);

        BitSet added = (BitSet) terraced.clone();
        added.andNot(open);
        assertTrue("terraces carve nothing of their own", added.isEmpty());
        assertTrue(terraced.cardinality() > open.cardinality() / 2);
        for (int block = open.nextSetBit(0); block >= 0; block = open.nextSetBit(block + 1)) {
            if (terraced.get(block)) {
                continue;
            }
            int below = block - (SIZE * SIZE);
            assertFalse("filled rock stands on rock", below >= 0 && terraced.get(below));
        }
    }

    @Test
    public void terracesLevelTheFloorsAndLeaveTheCeilings() {
        BitSet open = carve(OPEN_CAVERN, SEED, false);
        BitSet terraced = carve(terraced(6), SEED, false);

        double naturalFloors = levelShare(open, -1);
        double terracedFloors = levelShare(terraced, -1);

        assertTrue(naturalFloors + " of the floor level without terraces, " + terracedFloors + " with", terracedFloors > naturalFloors + 0.25D);
        assertEquals("ceilings", levelShare(open, 1), levelShare(terraced, 1), 0.05D);
    }

    @Test
    public void noTerracesCarveTheCavernAsItWas() {
        assertEquals(carve(OPEN_CAVERN, SEED, false), carve(terraced(0), SEED, false));
    }

    @Test
    public void terracesMeetAcrossChunkBordersAndUnderAHeightBand() {
        int shift = 8;
        String cave = "{\"cavern\": {\"size\": 40, \"height\": 18, \"coverage\": 0.3, \"terraces\": 7, \"pillars\": {\"spacing\": 14, \"thickness\": 4, \"forms\": [{\"shape\": \"HEXAGONS\"}]}}}";
        CarvedArea straight = CarvedArea.carveAt(noise, cave, SEED, 3, 0, 0);
        CarvedArea shifted = CarvedArea.carveAt(noise, cave, SEED, 3, shift, shift);

        for (int x = shift; x < straight.size; x++) {
            for (int z = shift; z < straight.size; z++) {
                for (int y = 0; y < CarvedArea.LAYERS; y++) {
                    assertEquals("at " + x + " " + y + " " + z, straight.carved.get(straight.index(x, y, z)),
                            shifted.carved.get(shifted.index(x - shift, y, z - shift)));
                }
            }
        }
        BitSet whole = carve(terraced(7), SEED, false);
        BitSet band = carveWithin(terraced(7), new HeightBand(61, 90), null);
        BitSet cut = (BitSet) whole.clone();
        cut.clear(0, 61 * SIZE * SIZE);
        cut.clear(91 * SIZE * SIZE, LAYERS * SIZE * SIZE);
        assertEquals(cut, band);
    }

    @Test
    public void pillarsLeaveRockStandingInACavern() {
        BitSet withoutPillars = carve(OPEN_CAVERN, SEED, false);
        BitSet withPillars = carve(pillared("\"spacing\": 14, \"thickness\": 4"), SEED, false);

        assertTrue(withPillars.cardinality() < withoutPillars.cardinality());
        BitSet onlyWithPillars = (BitSet) withPillars.clone();
        onlyWithPillars.andNot(withoutPillars);
        assertTrue("pillars only ever keep rock", onlyWithPillars.isEmpty());
    }

    @Test
    public void pillarsWithoutVerticalAndFlareAreTheSameFromFloorToCeiling() {
        BitSet open = carve(OPEN_CAVERN, SEED, false);
        BitSet straight = carve(pillared("\"spacing\": 14, \"thickness\": 4, \"flare\": 1"), SEED, false);

        assertEquals(0, columnsPartlyKept(open, straight));
        assertTrue(open.cardinality() > straight.cardinality());
    }

    @Test
    public void flarePillarsWidenTowardsFloorAndCeiling() {
        BitSet straight = carve(pillared("\"spacing\": 14, \"thickness\": 4, \"flare\": 1"), SEED, false);
        BitSet flared = carve(pillared("\"spacing\": 14, \"thickness\": 4, \"flare\": 6"), SEED, false);
        BitSet open = carve(OPEN_CAVERN, SEED, false);

        assertTrue(flared.cardinality() < straight.cardinality());
        assertTrue(columnsPartlyKept(open, flared) > 0);
    }

    @Test
    public void verticalLetsPillarsChangeWithHeight() {
        BitSet open = carve(OPEN_CAVERN, SEED, false);
        BitSet changing = carve(pillared("\"spacing\": 14, \"thickness\": 4, \"flare\": 1, \"vertical\": 16"), SEED, false);

        assertTrue(columnsPartlyKept(open, changing) > 0);
        BitSet onlyWithPillars = (BitSet) changing.clone();
        onlyWithPillars.andNot(open);
        assertTrue("pillars only ever keep rock", onlyWithPillars.isEmpty());
    }

    @Test
    public void aPillarStyleMovesThePillars() {
        BitSet byDefault = carve(pillared("\"spacing\": 14, \"thickness\": 4"), SEED, false);
        BitSet byStyle = carve(pillared("\"spacing\": 14, \"thickness\": 4, \"style\": {\"style\": \"CELLULAR\"}"), SEED, false);
        BitSet open = carve(OPEN_CAVERN, SEED, false);

        assertNotEquals(byDefault, byStyle);
        assertTrue(byStyle.cardinality() < open.cardinality());
    }

    @Test
    public void everyPillarFormKeepsRockAndNothingElse() {
        BitSet open = carve(OPEN_CAVERN, SEED, false);

        for (CavePillarShape shape : CavePillarShape.values()) {
            BitSet formed = carve(formed("", shape, ""), SEED, false);
            BitSet onlyWithPillars = (BitSet) formed.clone();
            onlyWithPillars.andNot(open);

            assertTrue(shape + " carves nothing of its own", onlyWithPillars.isEmpty());
            double kept = 1D - (formed.cardinality() / (double) open.cardinality());
            assertTrue(shape + " keeps " + kept, kept > 0.005D && kept < 0.5D);
        }
    }

    @Test
    public void everyPillarFormMeetsItselfAcrossChunkBorders() {
        int shift = 8;
        for (CavePillarShape shape : CavePillarShape.values()) {
            String cave = formed("", shape, ", \"lean\": 0.3");
            CarvedArea straight = CarvedArea.carveAt(noise, cave, SEED, 3, 0, 0);
            CarvedArea shifted = CarvedArea.carveAt(noise, cave, SEED, 3, shift, shift);

            for (int x = shift; x < straight.size; x++) {
                for (int z = shift; z < straight.size; z++) {
                    for (int y = 0; y < CarvedArea.LAYERS; y++) {
                        assertEquals(shape + " at " + x + " " + y + " " + z, straight.carved.get(straight.index(x, y, z)),
                                shifted.carved.get(shifted.index(x - shift, y, z - shift)));
                    }
                }
            }
        }
    }

    @Test
    public void hangingFormsStayOffTheFloorAndStandingFormsOffTheCeiling() {
        BitSet open = carve(OPEN_CAVERN, SEED, false);
        double[] hanging = endsKept(open, carve(formed("", CavePillarShape.STALACTITE, ""), SEED, false));
        double[] standing = endsKept(open, carve(formed("", CavePillarShape.STALAGMITE, ""), SEED, false));

        assertTrue("stalactites on the floor " + hanging[0] + ", on the ceiling " + hanging[1], hanging[0] < hanging[1] * 0.2D);
        assertTrue("stalagmites on the ceiling " + standing[1] + ", on the floor " + standing[0], standing[1] < standing[0] * 0.2D);
    }

    @Test
    public void aFormOnlyStandsInRoomsOfItsHeight() {
        BitSet open = carve(OPEN_CAVERN, SEED, false);

        assertEquals(open, carve(formed("", CavePillarShape.COLUMN, ", \"minHeight\": 200"), SEED, false));
        assertNotEquals(open, carve(formed("", CavePillarShape.COLUMN, ", \"maxHeight\": 200"), SEED, false));
    }

    @Test
    public void chanceThinsThePillarsOut() {
        int open = carve(OPEN_CAVERN, SEED, false).cardinality();
        int every = open - carve(formed("", CavePillarShape.COLUMN, ""), SEED, false).cardinality();
        int some = open - carve(formed("\"chance\": 0.3, ", CavePillarShape.COLUMN, ""), SEED, false).cardinality();
        int none = open - carve(formed("\"chance\": 0, ", CavePillarShape.COLUMN, ""), SEED, false).cardinality();

        assertTrue(some + " of " + every, some > 0 && some < every * 0.6D);
        assertEquals(0, none);
    }

    @Test
    public void aCaveOpensTheSurfaceOnlyWhereItMayAndKeepsItsRockElsewhere() {
        String cave = "{\"tunnel\": {\"width\": {\"min\": 5, \"max\": 7}, \"spacing\": {\"horizontal\": 32, \"vertical\": 23}}, \"opensToSurface\": true, \"surfaceClearance\": 10}";

        BitSet open = carve(cave, SEED, false);
        BitSet sealed = carve(cave, SEED, true);

        assertTrue("an open cave reaches the surface somewhere", highestCarvedY(open) == SURFACE_Y);
        assertTrue("a sealed cave keeps its clearance: " + highestCarvedY(sealed), highestCarvedY(sealed) <= SURFACE_Y - 10);
    }

    @Test
    public void aHeightBandCutsTheCaveOffAtItsEndsAndLeavesTheRestAsItWas() {
        int lowestY = 60;
        int highestY = 100;
        BitSet whole = carve(TUNNELS, SEED, false);

        BitSet banded = carveWithin(TUNNELS, new HeightBand(lowestY, highestY), null);

        BitSet wholeInsideBand = whole.get(index(0, lowestY, 0), index(0, highestY + 1, 0));
        assertFalse(banded.isEmpty());
        assertEquals(wholeInsideBand, banded.get(index(0, lowestY, 0), index(0, highestY + 1, 0)));
        assertEquals(lowestY, banded.nextSetBit(0) / (SIZE * SIZE));
        assertEquals(highestY, highestCarvedY(banded));
    }

    @Test
    public void onlyABandThatMissesTheDepthRangeHasNothingToCarve() {
        CaveCarver carver = tunnelsBetween("40", "90");
        CaveCarver.ChunkColumns columns = columnsWithin(null, null);

        assertSame(CaveCarver.Plan.EMPTY, carver.prepare(-32, 48, columns, new HeightBand(0, 39), false));
        assertSame(CaveCarver.Plan.EMPTY, carver.prepare(-32, 48, columns, new HeightBand(91, 255), false));
        assertNotSame(CaveCarver.Plan.EMPTY, carver.prepare(-32, 48, columns, new HeightBand(0, 40), false));
        assertNotSame(CaveCarver.Plan.EMPTY, carver.prepare(-32, 48, columns, new HeightBand(90, 255), false));
    }

    @Test
    public void theFloorAndRoofOfABandNarrowTheDepthRangeForThatBandAlone() {
        CaveCarver carver = tunnelsBetween("20", "120");
        BitSet whole = carveWithin(carver, null, null);
        BitSet narrowed = carveWithin(tunnelsBetween("40", "90"), null, null);
        BitSet raised = carveWithin(tunnelsBetween("40", "120"), null, null);

        assertFalse("the range carves below the floor", whole.get(0, index(0, 40, 0)).isEmpty());
        assertFalse("the narrowed range still carves", narrowed.isEmpty());
        assertNotEquals(whole, narrowed);
        assertEquals(narrowed, carveWithin(carver, everywhere(40), everywhere(90)));
        assertEquals("a band wider than the range changes nothing", whole, carveWithin(carver, everywhere(10), everywhere(200)));

        int[] uneven = new int[256];
        for (int column = 0; column < uneven.length; column++) {
            uneven[column] = (column & 1) == 0 ? 10 : 40;
        }
        BitSet partly = carveWithin(carver, uneven, null);
        for (int block = 0; block < SIZE * SIZE * LAYERS; block++) {
            BitSet expected = (block / SIZE % SIZE & 1) == 0 ? whole : raised;
            assertEquals(expected.get(block), partly.get(block));
        }

        assertEquals("an earlier band leaves the range as it was", whole, carveWithin(carver, null, null));
    }

    @Test
    public void aBandFloorAlsoRaisesADepthRangeThatVaries() {
        CaveCarver carver = tunnelsBetween("{\"min\": 20, \"max\": 30}", "120");
        BitSet whole = carveWithin(carver, null, null);

        BitSet raised = carveWithin(carver, everywhere(60), null);

        int floor = index(0, 60, 0);
        assertFalse("the range carves below the floor", whole.get(0, floor).isEmpty());
        assertTrue("the floor keeps the rock below it", raised.get(0, floor).isEmpty());
        assertFalse("the cave goes on above the floor", raised.isEmpty());
        assertEquals(carveWithin(tunnelsBetween("60", "120"), null, null), raised);
        assertEquals(whole, carveWithin(carver, everywhere(10), null));
        assertEquals(whole, carveWithin(carver, null, null));
    }

    private CaveCarver tunnelsBetween(String depthMin, String depthMax) {
        String cave = "{\"depth\": {\"min\": " + depthMin + ", \"max\": " + depthMax + "}, " + TUNNELS.substring(1);
        return new CaveCarver(TestSettings.of(IrisCave.class, cave), noise, SEED, WORLD_BOTTOM_Y, WORLD_HEIGHT);
    }

    private static int[] everywhere(int y) {
        int[] heights = new int[256];
        Arrays.fill(heights, y);
        return heights;
    }

    private static CaveCarver.ChunkColumns columnsWithin(int[] bandFloorY, int[] bandRoofY) {
        double[] weight = new double[256];
        Arrays.fill(weight, 1D);
        return new CaveCarver.ChunkColumns(everywhere(SURFACE_Y), weight, new boolean[256], null, bandFloorY, bandRoofY, WaterCaveCorridor.NONE);
    }

    private BitSet carveWithin(CaveCarver carver, int[] bandFloorY, int[] bandRoofY) {
        CaveCarver.ChunkColumns columns = columnsWithin(bandFloorY, bandRoofY);
        BitSet carved = new BitSet(SIZE * SIZE * LAYERS);
        for (int chunkX = 0; chunkX < CHUNKS; chunkX++) {
            for (int chunkZ = 0; chunkZ < CHUNKS; chunkZ++) {
                int originX = chunkX * 16;
                int originZ = chunkZ * 16;
                carver.carve(originX, originZ, columns, HeightBand.UNLIMITED,
                        (localX, y, localZ) -> carved.set(index(originX + localX, y, originZ + localZ)));
            }
        }
        return carved;
    }

    @Test
    public void aCapKeepsTheCaveUnderItAndClosesItBeneath() {
        int capY = 90;
        int[] cap = new int[256];
        Arrays.fill(cap, capY);

        BitSet capped = carveWithin(TUNNELS, HeightBand.UNLIMITED, cap);

        assertFalse(capped.isEmpty());
        assertTrue("a capped cave stays under its cap: " + highestCarvedY(capped), highestCarvedY(capped) <= capY);
    }

    @Test
    public void cavesCloseAroundTheWaterOfAWaterCaveAndStayAsTheyWereElsewhere() {
        int level = 90;
        List<WaterCave> water = List.of(
                TestWaterCaves.cave(5L, 0.6f, TestWaterCaves.straight(-20, 40.5f, 50, level)),
                TestWaterCaves.cave(6L, 0f, TestWaterCaves.straight(20, 90f, 20, level + 30)));
        List<String> caves = new ArrayList<>(PINNED_CAVES);
        caves.add(terraced(7));
        caves.add("{\"cavern\": {\"size\": 40, \"height\": 30, \"coverage\": 0.4, \"terraces\": 11,"
                + " \"pillars\": {\"spacing\": 14, \"thickness\": 4, \"forms\": [{\"shape\": \"HEXAGONS\"}]}}}");
        for (String cave : caves) {
            BitSet before = carve(cave, SEED, false);
            BitSet after = carveBeside(water, cave);
            int closed = 0;
            int narrowed = 0;
            int kept = 0;
            for (int chunkX = 0; chunkX < CHUNKS; chunkX++) {
                for (int chunkZ = 0; chunkZ < CHUNKS; chunkZ++) {
                    WaterCaveCorridor corridor = WaterCaveCorridor.of(water, chunkX, chunkZ);
                    for (int cell = 0; cell < LAYERS << 8; cell++) {
                        int y = cell >> 8;
                        int block = index((chunkX << 4) + (cell >> 4 & 15), y, (chunkZ << 4) + (cell & 15));
                        double openness = corridor.openness(cell >> 4 & 15, y, cell & 15);
                        if (openness >= 1D) {
                            assertEquals("the corridor changes a block outside it", before.get(block), after.get(block));
                            continue;
                        }
                        assertTrue("the corridor opens rock", before.get(block) || !after.get(block));
                        if (openness <= 0D) {
                            assertFalse("a cave cuts into the water", after.get(block));
                            closed += before.get(block) ? 1 : 0;
                        } else if (before.get(block)) {
                            narrowed += after.get(block) ? 0 : 1;
                            kept += after.get(block) ? 1 : 0;
                        }
                    }
                }
            }
            assertTrue(cave + " closed " + closed + ", narrowed " + narrowed + ", kept " + kept, closed > 500 && narrowed > 100 && kept > 100);
        }
    }

    private BitSet carveBeside(List<WaterCave> water, String caveJson) {
        CaveCarver carver = new CaveCarver(TestSettings.of(IrisCave.class, caveJson), noise, SEED, WORLD_BOTTOM_Y, WORLD_HEIGHT);
        int[] surfaceY = new int[256];
        Arrays.fill(surfaceY, SURFACE_Y);
        double[] weight = new double[256];
        Arrays.fill(weight, 1D);
        BitSet carved = new BitSet(SIZE * SIZE * LAYERS);
        for (int chunkX = 0; chunkX < CHUNKS; chunkX++) {
            for (int chunkZ = 0; chunkZ < CHUNKS; chunkZ++) {
                int originX = chunkX * 16;
                int originZ = chunkZ * 16;
                CaveCarver.ChunkColumns columns = new CaveCarver.ChunkColumns(surfaceY, weight, new boolean[256], null, null, null,
                        WaterCaveCorridor.of(water, chunkX, chunkZ));
                carver.carve(originX, originZ, columns, HeightBand.UNLIMITED,
                        (localX, y, localZ) -> carved.set(index(originX + localX, y, originZ + localZ)));
            }
        }
        return carved;
    }

    private BitSet carveWithin(String caveJson, HeightBand band, int[] topLimitY) {
        CaveCarver carver = new CaveCarver(TestSettings.of(IrisCave.class, caveJson), noise, SEED, WORLD_BOTTOM_Y, WORLD_HEIGHT);
        int[] surfaceY = new int[256];
        Arrays.fill(surfaceY, SURFACE_Y);
        double[] weight = new double[256];
        Arrays.fill(weight, 1D);
        CaveCarver.ChunkColumns columns = new CaveCarver.ChunkColumns(surfaceY, weight, new boolean[256], topLimitY);
        BitSet carved = new BitSet(SIZE * SIZE * LAYERS);
        for (int chunkX = 0; chunkX < CHUNKS; chunkX++) {
            for (int chunkZ = 0; chunkZ < CHUNKS; chunkZ++) {
                int originX = chunkX * 16;
                int originZ = chunkZ * 16;
                carver.carve(originX, originZ, columns, band, (localX, y, localZ) -> carved.set(index(originX + localX, y, originZ + localZ)));
            }
        }
        return carved;
    }

    private static String tunnel(String keys) {
        return "{\"tunnel\": {" + keys + "}, \"opensToSurface\": true}";
    }

    private static String terraced(int height) {
        return "{\"cavern\": {\"size\": 40, \"height\": 18, \"coverage\": 0.3, \"terraces\": " + height + "}}";
    }

    /** Share of the floor or ceiling blocks of the open space whose four neighbours lie at the same height. */
    private static double levelShare(BitSet carved, int towardsRock) {
        int faces = 0;
        int level = 0;
        for (int y = 1; y < LAYERS - 1; y++) {
            for (int x = 1; x < SIZE - 1; x++) {
                for (int z = 1; z < SIZE - 1; z++) {
                    if (!isFace(carved, x, y, z, towardsRock)) {
                        continue;
                    }
                    faces++;
                    if (isFace(carved, x + 1, y, z, towardsRock) && isFace(carved, x - 1, y, z, towardsRock)
                            && isFace(carved, x, y, z + 1, towardsRock) && isFace(carved, x, y, z - 1, towardsRock)) {
                        level++;
                    }
                }
            }
        }
        return level / (double) Math.max(1, faces);
    }

    private static boolean isFace(BitSet carved, int x, int y, int z, int towardsRock) {
        return carved.get(index(x, y, z)) && !carved.get(index(x, y + towardsRock, z));
    }

    private static String pillared(String pillarKeys) {
        return "{\"cavern\": {\"size\": 40, \"height\": 18, \"coverage\": 0.3, \"pillars\": {" + pillarKeys + "}}}";
    }

    private static String formed(String pillarKeys, CavePillarShape shape, String formKeys) {
        return pillared(pillarKeys + "\"spacing\": 18, \"thickness\": {\"min\": 3, \"max\": 6}, \"forms\": [{\"shape\": \"" + shape + "\"" + formKeys + "}]");
    }

    /** Share of the open cavern's columns whose lowest and whose highest block the pillars keep. */
    private static double[] endsKept(BitSet open, BitSet pillared) {
        int columns = 0;
        int floors = 0;
        int ceilings = 0;
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                for (int y = 1; y < LAYERS - 1; y++) {
                    int block = index(x, y, z);
                    if (!open.get(block)) {
                        continue;
                    }
                    columns += open.get(index(x, y - 1, z)) ? 0 : 1;
                    floors += !open.get(index(x, y - 1, z)) && !pillared.get(block) ? 1 : 0;
                    ceilings += !open.get(index(x, y + 1, z)) && !pillared.get(block) ? 1 : 0;
                }
            }
        }
        return new double[]{floors / (double) columns, ceilings / (double) columns};
    }

    private static void assertWithin(String what, double actual, double expected, double share) {
        assertTrue(what + ": " + actual + " against " + expected, Math.abs(actual - expected) <= expected * share);
    }

    private BitSet carve(String caveJson, long seed, boolean sealEveryColumn) {
        CaveCarver carver = new CaveCarver(TestSettings.of(IrisCave.class, caveJson), noise, seed, WORLD_BOTTOM_Y, WORLD_HEIGHT);
        int[] surfaceY = new int[256];
        Arrays.fill(surfaceY, SURFACE_Y);
        double[] weight = new double[256];
        Arrays.fill(weight, 1D);
        boolean[] sealed = new boolean[256];
        Arrays.fill(sealed, sealEveryColumn);
        BitSet carved = new BitSet(SIZE * SIZE * LAYERS);
        for (int chunkX = 0; chunkX < CHUNKS; chunkX++) {
            for (int chunkZ = 0; chunkZ < CHUNKS; chunkZ++) {
                int originX = chunkX * 16;
                int originZ = chunkZ * 16;
                carver.carve(originX, originZ, surfaceY, weight, sealed, (localX, y, localZ) -> carved.set(index(originX + localX, y, originZ + localZ)));
            }
        }
        return carved;
    }

    private static int index(int x, int y, int z) {
        return (y * SIZE * SIZE) + (z * SIZE) + x;
    }

    private static int highestCarvedY(BitSet carved) {
        return (carved.length() - 1) / (SIZE * SIZE);
    }

    /** Share of the blocks either set carves that only one of them carves. */
    private static double differenceShare(BitSet first, BitSet second) {
        BitSet either = (BitSet) first.clone();
        either.or(second);
        BitSet onlyOne = (BitSet) first.clone();
        onlyOne.xor(second);
        return onlyOne.cardinality() / (double) Math.max(1, either.cardinality());
    }

    /** Columns where pillars keep some, but not all, of the blocks the open cavern carves. */
    private static int columnsPartlyKept(BitSet open, BitSet pillared) {
        int partly = 0;
        for (int x = 0; x < SIZE; x++) {
            for (int z = 0; z < SIZE; z++) {
                int kept = 0;
                int carvedOpen = 0;
                for (int y = 0; y < LAYERS; y++) {
                    int block = index(x, y, z);
                    if (!open.get(block)) {
                        continue;
                    }
                    carvedOpen++;
                    if (!pillared.get(block)) {
                        kept++;
                    }
                }
                if (kept > 0 && kept < carvedOpen) {
                    partly++;
                }
            }
        }
        return partly;
    }

    private static double horizontalMeanRun(BitSet carved) {
        return (meanRun(carved, 1, 0, 0) + meanRun(carved, 0, 0, 1)) / 2D;
    }

    /** Mean length of the unbroken runs of carved blocks along one axis. */
    private static double meanRun(BitSet carved, int stepX, int stepY, int stepZ) {
        long blocks = 0;
        long runs = 0;
        for (int block = carved.nextSetBit(0); block >= 0; block = carved.nextSetBit(block + 1)) {
            int x = block % SIZE;
            int z = (block / SIZE) % SIZE;
            int y = block / (SIZE * SIZE);
            blocks++;
            int previousX = x - stepX;
            int previousY = y - stepY;
            int previousZ = z - stepZ;
            boolean previousInside = previousX >= 0 && previousY >= 0 && previousZ >= 0;
            if (!previousInside || !carved.get(index(previousX, previousY, previousZ))) {
                runs++;
            }
        }
        return blocks / (double) Math.max(1, runs);
    }

    private static double largestConnectedShare(BitSet carved) {
        BitSet seen = new BitSet(carved.size());
        ArrayDeque<Integer> open = new ArrayDeque<>();
        int largest = 0;
        for (int root = carved.nextSetBit(0); root >= 0; root = carved.nextSetBit(root + 1)) {
            if (seen.get(root)) {
                continue;
            }
            int size = 0;
            seen.set(root);
            open.add(root);
            while (!open.isEmpty()) {
                int block = open.poll();
                size++;
                int x = block % SIZE;
                int z = (block / SIZE) % SIZE;
                int y = block / (SIZE * SIZE);
                visit(carved, seen, open, x + 1, y, z);
                visit(carved, seen, open, x - 1, y, z);
                visit(carved, seen, open, x, y + 1, z);
                visit(carved, seen, open, x, y - 1, z);
                visit(carved, seen, open, x, y, z + 1);
                visit(carved, seen, open, x, y, z - 1);
            }
            largest = Math.max(largest, size);
        }
        return largest / (double) carved.cardinality();
    }

    private static void visit(BitSet carved, BitSet seen, ArrayDeque<Integer> open, int x, int y, int z) {
        if (x < 0 || z < 0 || y < 0 || x >= SIZE || z >= SIZE || y >= LAYERS) {
            return;
        }
        int block = index(x, y, z);
        if (carved.get(block) && !seen.get(block)) {
            seen.set(block);
            open.add(block);
        }
    }
}
