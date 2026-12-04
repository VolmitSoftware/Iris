package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.IrisStyledRange;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;
import org.junit.Test;

import java.util.Arrays;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class IrisCaveCarver3DFluidTest extends IrisCaveCarver3DSupport {
    @Test
    public void genericFluidContractKeepsOverworldDefaults() {
        IrisCaveProfile profile = new IrisCaveProfile();
        IrisDimension dimension = new IrisDimension();

        assertTrue(profile.isAllowFluid());
        assertEquals(12, profile.getFluidMinDepthBelowSurface());
        assertTrue(profile.isFluidRequiresFloor());
        assertEquals("water", dimension.getFluidPalette().getPalette().get(0).getBlock());
    }

    @Test
    public void exactPathUsesExpectedLavaAndForcedAirBands() {
        Engine engine = createEngine(48, 46);
        double[] columnWeights = fullWeights();
        int[] precomputedSurfaceHeights = filledHeights(46);

        IrisCaveProfile lavaProfile = createProfile(false, false).setAllowLava(true).setAllowFluid(false);
        IrisCaveCarver3D lavaCarver = new IrisCaveCarver3D(engine, lavaProfile);
        WriterCapture lavaCapture = createWriterCapture(48);
        lavaCarver.carve(lavaCapture.writer, 0, 0, columnWeights, 0D, 0D, new IrisRange(0D, 80D), precomputedSurfaceHeights);

        IrisCaveProfile forcedAirProfile = createProfile(false, false).setAllowLava(false).setAllowFluid(false);
        IrisCaveCarver3D forcedAirCarver = new IrisCaveCarver3D(engine, forcedAirProfile);
        WriterCapture forcedAirCapture = createWriterCapture(48);
        forcedAirCarver.carve(forcedAirCapture.writer, 0, 0, columnWeights, 0D, 0D, new IrisRange(0D, 80D), precomputedSurfaceHeights);

        assertTrue(containsLiquidInRange(lavaCapture.carvedLiquids, 0, 18, (byte) 2));
        assertTrue(containsLiquidInRange(forcedAirCapture.carvedLiquids, 0, 18, (byte) 3));
        assertTrue(containsLiquidInRange(lavaCapture.carvedLiquids, 19, 47, (byte) 0));
        assertTrue(containsLiquidInRange(forcedAirCapture.carvedLiquids, 19, 47, (byte) 0));
    }

    @Test
    public void fluidPrecedesForcedAirWhenLavaIsDisabled() {
        Engine engine = createEngine(48, 46);
        int[] surfaceHeights = filledHeights(46);
        IrisCaveProfile wetProfile = createFluidProfile()
                .setVerticalRange(new IrisRange(2D, 18D))
                .setAllowLava(false)
                .setFluidRequiresFloor(false);
        WriterCapture wetCapture = createWriterCapture(48);
        new IrisCaveCarver3D(engine, wetProfile).carve(
                wetCapture.writer, 0, 0, fullWeights(), 0D, 0D, null, surfaceHeights);

        IrisCaveProfile dryProfile = createFluidProfile()
                .setVerticalRange(new IrisRange(2D, 18D))
                .setAllowFluid(false)
                .setAllowLava(false)
                .setFluidRequiresFloor(false);
        WriterCapture dryCapture = createWriterCapture(48);
        new IrisCaveCarver3D(engine, dryProfile).carve(
                dryCapture.writer, 0, 0, fullWeights(), 0D, 0D, null, surfaceHeights);

        assertEquals(wetCapture.carvedCells, dryCapture.carvedCells);
        assertTrue(containsLiquidInRange(wetCapture.carvedLiquids, 2, 18, (byte) 1));
        assertTrue(containsLiquidInRange(wetCapture.carvedLiquids, 2, 18, (byte) 3));
        assertEquals(0, countLiquid(dryCapture, (byte) 1));
        assertTrue(containsLiquidInRange(dryCapture.carvedLiquids, 2, 18, (byte) 3));
    }

    @Test
    public void fluidToggleAndMinimumDepthUseEachColumnsTerrainSurface() {
        Engine engine = createEngine(80, 70);
        int[] surfaceHeights = splitSurfaceHeights(40, 70);

        IrisCaveProfile enabledProfile = createFluidProfile().setAllowFluid(true).setFluidMinDepthBelowSurface(10);
        WriterCapture enabledCapture = createWriterCapture(80);
        new IrisCaveCarver3D(engine, enabledProfile).carve(
                enabledCapture.writer, 0, 0, fullWeights(), 0D, 0D, null, surfaceHeights);

        IrisCaveProfile disabledProfile = createFluidProfile().setAllowFluid(false).setFluidMinDepthBelowSurface(10);
        WriterCapture disabledCapture = createWriterCapture(80);
        new IrisCaveCarver3D(engine, disabledProfile).carve(
                disabledCapture.writer, 0, 0, fullWeights(), 0D, 0D, null, surfaceHeights);

        assertEquals(enabledCapture.carvedCells, disabledCapture.carvedCells);
        assertTrue(countLiquid(enabledCapture, (byte) 1) > 0);
        assertEquals(0, countLiquid(disabledCapture, (byte) 1));
        assertFluidRespectsSplitCutoff(enabledCapture, 30, 60);
        assertTrue(enabledCapture.carvedCells.contains(cellKey(0, 40, 0)));
        assertTrue(enabledCapture.carvedCells.contains(cellKey(15, 70, 0)));
    }

    @Test
    public void dimensionFluidHeightCapsFluidIntent() {
        Engine engine = createEngine(80, 70);
        IrisCaveProfile profile = createFluidProfile().setFluidMinDepthBelowSurface(0);
        WriterCapture capture = createWriterCapture(80);

        new IrisCaveCarver3D(engine, profile).carve(
                capture.writer, 0, 0, fullWeights(), 0D, 0D, null, filledHeights(70));

        assertTrue(countLiquid(capture, (byte) 1) > 0);
        assertLiquidAtOrBelow(capture, (byte) 1, 64);
        assertTrue(containsLiquidInRange(capture.carvedLiquids, 65, 70, (byte) 0));
    }

    @Test
    public void surfaceFluidBoundaryProtectsReservoirWithoutFloodingDeeperCaves() {
        assertSurfaceFluidBoundaryForProfile(createFluidProfile().setAdaptiveSampling(false).setSampleStep(1));
        assertSurfaceFluidBoundaryForProfile(createFluidProfile().setAdaptiveSampling(true).setSampleStep(1));
        assertSurfaceFluidBoundaryForProfile(createFluidProfile().setAdaptiveSampling(false).setSampleStep(4));
    }

    @Test
    public void floorRequiredFluidResolvesAfterTheCompleteCarveMask() {
        Engine engine = createEngine(80, 70);
        int[] surfaceHeights = filledHeights(70);
        int chunkX = -8;
        int chunkZ = -1;

        IrisStyledRange cupThreshold = new IrisStyledRange(0.15D, 0.15D, new IrisGeneratorStyle(NoiseStyle.FLAT));
        IrisCaveProfile supportedProfile = createFluidProfile()
                .setDensityThreshold(cupThreshold)
                .setFluidMinDepthBelowSurface(0)
                .setFluidRequiresFloor(true);
        WriterCapture firstCapture = createWriterCapture(80);
        CaveFluidSupportPlan supportPlan = new CaveFluidSupportPlan();
        new IrisCaveCarver3D(engine, supportedProfile).carve(
                firstCapture.writer, chunkX, chunkZ, fullWeights(), 0D, 0D, null, surfaceHeights, null, null, null, supportPlan);
        int candidateCount = countLiquid(firstCapture, (byte) 1);
        supportPlan.resolve(firstCapture.writer.acquireChunk(chunkX, chunkZ));

        IrisCaveProfile repeatedProfile = createFluidProfile()
                .setDensityThreshold(cupThreshold)
                .setFluidMinDepthBelowSurface(0)
                .setFluidRequiresFloor(true);
        WriterCapture secondCapture = createWriterCapture(80);
        new IrisCaveCarver3D(engine, repeatedProfile).carve(
                secondCapture.writer, chunkX, chunkZ, fullWeights(), 0D, 0D, null, surfaceHeights);

        IrisCaveProfile unrestrictedProfile = createFluidProfile()
                .setDensityThreshold(cupThreshold)
                .setFluidMinDepthBelowSurface(0)
                .setFluidRequiresFloor(false);
        WriterCapture unrestrictedCapture = createWriterCapture(80);
        new IrisCaveCarver3D(engine, unrestrictedProfile).carve(
                unrestrictedCapture.writer, chunkX, chunkZ, fullWeights(), 0D, 0D, null, surfaceHeights);

        assertTrue(candidateCount > 0);
        assertEquals(firstCapture.carvedLiquids, secondCapture.carvedLiquids);
        assertTrue(countLiquid(firstCapture, (byte) 1) > 0);
        assertTrue(countLiquid(firstCapture, (byte) 1) < countLiquid(unrestrictedCapture, (byte) 1));
        assertFluidCellsHaveSolidSupport(firstCapture);
    }

    @Test
    public void finalFluidSupportRejectsUnknownNeighborChunkEdges() {
        WriterCapture capture = createWriterCapture(80);
        MantleChunk<Matter> chunk = capture.writer.acquireChunk(0, 0);
        MatterSlice<MatterCavern> slice = chunk.getOrCreate(3).slice(MatterCavern.class);
        MatterCavern fluid = new MatterCavern(true, "", (byte) 1);
        MatterCavern air = new MatterCavern(true, "", (byte) 0);
        int y = 56;
        int z = 8;
        slice.set(0, y & 15, z, fluid);
        slice.set(8, y & 15, z, fluid);
        CaveFluidSupportPlan supportPlan = new CaveFluidSupportPlan();
        supportPlan.add(0, y, z, fluid, air);
        supportPlan.add(8, y, z, fluid, air);

        supportPlan.resolve(chunk);

        assertEquals(Byte.valueOf((byte) 0), capture.carvedLiquids.get(cellKey(0, y, z)));
        assertEquals(Byte.valueOf((byte) 1), capture.carvedLiquids.get(cellKey(8, y, z)));
    }

    @Test
    public void floorRequiredFluidSeesLaterProfileCarvePasses() {
        Engine engine = createEngine(80, 70);
        int[] surfaceHeights = filledHeights(70);
        WriterCapture capture = createWriterCapture(80);
        CaveFluidSupportPlan fluidSupportPlan = new CaveFluidSupportPlan();
        IrisCaveProfile fluidProfile = createFluidProfile()
                .setDensityThreshold(new IrisStyledRange(0.15D, 0.15D, new IrisGeneratorStyle(NoiseStyle.FLAT)))
                .setFluidRequiresFloor(true);
        IrisCaveProfile airProfile = createFluidProfile().setAllowFluid(false);

        new IrisCaveCarver3D(engine, fluidProfile).carve(
                capture.writer, 0, 0, fullWeights(), 0D, 0D, null, surfaceHeights,
                null, null, new IrisRange(20D, 64D), fluidSupportPlan);
        String fluidCell = firstCellWithLiquid(capture, (byte) 1);
        assertTrue(fluidCell != null);
        int fluidY = coordinate(fluidCell, 1);
        new IrisCaveCarver3D(engine, airProfile).carve(
                capture.writer, 0, 0, fullWeights(), 0D, 0D, null, surfaceHeights,
                null, null, new IrisRange(fluidY - 1D, fluidY - 1D), fluidSupportPlan);

        assertEquals(Byte.valueOf((byte) 1), capture.carvedLiquids.get(fluidCell));
        fluidSupportPlan.resolve(capture.writer.acquireChunk(0, 0));
        assertEquals(Byte.valueOf((byte) 0), capture.carvedLiquids.get(fluidCell));
    }

    private void assertSurfaceFluidBoundaryForProfile(IrisCaveProfile profile) {
        Engine engine = createEngine(80, 70);
        int[] surfaceHeights = filledHeights(70);
        surfaceHeights[0] = 60;
        long[] boundaries = new long[256];
        Arrays.fill(boundaries, SurfaceFluidBoundaryPlan.boundary(
                SurfaceFluidBoundaryPlan.NO_BOUNDARY, Integer.MIN_VALUE));
        boundaries[0] = SurfaceFluidBoundaryPlan.boundary(60, 64);
        boundaries[16] = SurfaceFluidBoundaryPlan.boundary(61, 64);
        WriterCapture capture = createWriterCapture(80);
        CaveFluidSupportPlan supportPlan = new CaveFluidSupportPlan();

        new IrisCaveCarver3D(engine, profile.setFluidMinDepthBelowSurface(0).setFluidRequiresFloor(false)).carve(
                capture.writer,
                0,
                0,
                fullWeights(),
                0D,
                0D,
                null,
                surfaceHeights,
                boundaries,
                null,
                null,
                supportPlan
        );

        assertTrue(capture.carvedCells.contains(cellKey(0, 56, 0)));
        assertFalse(capture.carvedCells.contains(cellKey(0, 60, 0)));
        assertTrue(capture.carvedCells.contains(cellKey(1, 60, 0)));
        for (int y = 61; y <= 64; y++) {
            assertFalse(capture.carvedCells.contains(cellKey(1, y, 0)));
        }
        assertTrue(capture.carvedCells.contains(cellKey(1, 65, 0)));
        assertTrue(capture.carvedCells.contains(cellKey(2, 64, 0)));
        assertTrue(countLiquid(capture, (byte) 1) > 0);
        assertTrue(countLiquid(capture, (byte) 0) > 0);
    }

    private int[] splitSurfaceHeights(int lowHeight, int highHeight) {
        int[] heights = new int[256];
        for (int localX = 0; localX < 16; localX++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                heights[(localX << 4) | localZ] = localX < 8 ? lowHeight : highHeight;
            }
        }
        return heights;
    }

    private void assertFluidCellsHaveSolidSupport(WriterCapture capture) {
        for (Map.Entry<String, Byte> entry : capture.carvedLiquids.entrySet()) {
            if (entry.getValue() != 1) {
                continue;
            }

            String[] split = entry.getKey().split(":");
            int x = Integer.parseInt(split[0]);
            int y = Integer.parseInt(split[1]);
            int z = Integer.parseInt(split[2]);
            assertFalse(capture.carvedCells.contains(cellKey(x, y - 1, z)));
            assertFalse(capture.carvedCells.contains(cellKey(x, y - 2, z)));
            int support = 0;
            if (!capture.carvedCells.contains(cellKey(x + 1, y, z))) {
                support++;
            }
            if (!capture.carvedCells.contains(cellKey(x - 1, y, z))) {
                support++;
            }
            if (!capture.carvedCells.contains(cellKey(x, y, z + 1))) {
                support++;
            }
            if (!capture.carvedCells.contains(cellKey(x, y, z - 1))) {
                support++;
            }
            if (!capture.carvedCells.contains(cellKey(x, y + 1, z))) {
                support++;
            }
            assertTrue(support >= 4);
        }
    }

    private void assertFluidRespectsSplitCutoff(WriterCapture capture, int lowCutoff, int highCutoff) {
        boolean lowFluid = false;
        boolean highFluid = false;
        for (Map.Entry<String, Byte> entry : capture.carvedLiquids.entrySet()) {
            if (entry.getValue() != 1) {
                continue;
            }
            int x = coordinate(entry.getKey(), 0);
            int y = coordinate(entry.getKey(), 1);
            if (x < 8) {
                assertTrue(y <= lowCutoff);
                lowFluid = true;
            } else {
                assertTrue(y <= highCutoff);
                highFluid = true;
            }
        }
        assertTrue(lowFluid);
        assertTrue(highFluid);
    }

    private void assertLiquidAtOrBelow(WriterCapture capture, byte liquid, int maxY) {
        for (Map.Entry<String, Byte> entry : capture.carvedLiquids.entrySet()) {
            if (entry.getValue() == liquid) {
                assertTrue(coordinate(entry.getKey(), 1) <= maxY);
            }
        }
    }

    private String firstCellWithLiquid(WriterCapture capture, byte liquid) {
        for (Map.Entry<String, Byte> entry : capture.carvedLiquids.entrySet()) {
            if (entry.getValue() == liquid) {
                return entry.getKey();
            }
        }
        return null;
    }

    private boolean containsLiquidInRange(Map<String, Byte> carvedLiquids, int minY, int maxY, byte liquid) {
        for (Map.Entry<String, Byte> entry : carvedLiquids.entrySet()) {
            if (entry.getValue() != liquid) {
                continue;
            }

            String[] split = entry.getKey().split(":");
            int y = Integer.parseInt(split[1]);
            if (y >= minY && y <= maxY) {
                return true;
            }
        }
        return false;
    }
}
