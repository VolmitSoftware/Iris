package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.decoration.HydrologyVegetation;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.function.IntPredicate;

import static art.arcane.iris.generation.stage.DecorantFixture.CHUNK_X;
import static art.arcane.iris.generation.stage.DecorantFixture.CHUNK_Z;
import static art.arcane.iris.generation.stage.DecorantFixture.SURFACE_Y;
import static art.arcane.iris.generation.stage.DecorantFixture.WORLD_HEIGHT;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class IrisDecorantActuatorColumnTest {
    private static final int LEDGE_FLOOR_Y = 30;
    private static final int LEDGE_CEILING_Y = 40;
    private static final int NO_DRY_LEVEL = -1;

    @Test
    public void dimensionWithDecorationOffLeavesTheChunkAlone() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE);
        decorant.dimension.setDecorate(false);

        decorant.actuate();

        verify(decorant.complex, never()).allowsNewDiscreteContentAt(anyInt(), anyInt());
        verify(decorant.surface, never()).decorate(anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), anyInt(), anyInt());
    }

    @Test
    public void everyColumnIsVisitedOnceAtItsWorldPosition() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE, 2, 3);

        decorant.actuate();

        verify(decorant.complex, times(6)).allowsNewDiscreteContentAt(anyInt(), anyInt());
        for (int i = 0; i < 2; i++) {
            for (int j = 0; j < 3; j++) {
                verify(decorant.complex).allowsNewDiscreteContentAt(CHUNK_X + i, CHUNK_Z + j);
            }
        }
    }

    @Test
    public void columnClosedToNewContentIsNotDecorated() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.SHORE);
        when(decorant.complex.allowsNewDiscreteContentAt(CHUNK_X, CHUNK_Z)).thenReturn(false);

        decorant.actuate();

        verify(decorant.vegetation, never()).decorate(any(), anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), any());
        verify(decorant.surface, never()).decorate(anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), anyInt(), anyInt());
    }

    @Test
    public void biomeWithoutDecoratorsIsSkipped() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.SHORE);
        when(decorant.biome.getDecorators()).thenReturn(new KList<>());

        decorant.actuate();

        verify(decorant.shore, never()).decorateAcceptedShore(anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), anyInt(), anyInt());
        verify(decorant.surface, never()).decorate(anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), anyInt(), anyInt());
    }

    @Test
    public void surfaceDecoratorGetsTheRoomLeftAboveTheSurface() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE);

        decorant.actuate();

        verifySurface(decorant, SURFACE_Y, WORLD_HEIGHT - SURFACE_Y);
    }

    @Test
    public void farOutChunksDecorateAtTheirExactWorldColumns() {
        int farX = 20_000_000;
        int farZ = -20_000_000;
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE, 2, 2);

        decorant.actuator.onActuate(farX, farZ, decorant.output, false, decorant.context);

        for (int x = 0; x < 2; x++) {
            for (int z = 0; z < 2; z++) {
                verify(decorant.complex).allowsNewDiscreteContentAt(farX + x, farZ + z);
            }
        }
    }

    @Test
    public void surfaceOutsideTheChunkSkipsSurfaceDecorationWithoutReadingPastIt() {
        for (int height : new int[]{-1, WORLD_HEIGHT}) {
            DecorantFixture decorant = new DecorantFixture(WaterRole.SHORE).height(height).waterHead(WORLD_HEIGHT + 10);

            decorant.actuate();

            verify(decorant.surface, never()).decorate(anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), anyInt(), anyInt());
            verify(decorant.shore, never()).decorateAcceptedShore(anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), anyInt(), anyInt());
            verify(decorant.seaSurface, never()).decorate(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                    any(), any(), anyInt(), anyInt());
        }
    }

    @Test
    public void caveRaysDecorateCaveBiomesEvenUnderBareSurfaces() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE);
        IrisBiome cave = caveBiome(decorant, true);
        when(decorant.biome.getDecorators()).thenReturn(new KList<>());
        decorant.output.set(0, 30, 0, DecorantFixture.stone());

        decorant.actuate();

        verify(decorant.surface).decorate(eq(0), eq(0), eq(CHUNK_X), eq(CHUNK_Z), same(decorant.output), same(cave), eq(30),
                eq(SURFACE_Y - 30 - 1));
    }

    @Test
    public void caveBiomeWithoutDecoratorsIsLeftAlone() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE);
        IrisBiome cave = caveBiome(decorant, false);
        decorant.output.set(0, 30, 0, DecorantFixture.stone());

        decorant.actuate();

        verify(decorant.surface, never()).decorate(anyInt(), anyInt(), anyInt(), anyInt(), any(), same(cave), anyInt(), anyInt());
        verifySurface(decorant, SURFACE_Y, WORLD_HEIGHT - SURFACE_Y);
    }

    @Test
    public void columnWithNoBiomeOrCaveDecoratorsIsSkipped() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE);
        caveBiome(decorant, false);
        when(decorant.biome.getDecorators()).thenReturn(new KList<>());

        decorant.actuate();

        verify(decorant.surface, never()).decorate(anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), anyInt(), anyInt());
    }

    @Test
    public void caveRaysAreOffByDefault() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE);

        decorant.actuate();

        verify(decorant.context, never()).getCave();
    }

    private static IrisBiome caveBiome(DecorantFixture decorant, boolean decorated) {
        IrisBiome cave = mock(IrisBiome.class);
        when(cave.getDecorators()).thenReturn(decorated ? new KList<>(mock(art.arcane.iris.generation.decoration.IrisDecorator.class)) : new KList<>());
        org.mockito.Mockito.doReturn(true).when(decorant.actuator).shouldRayDecorate();
        when(decorant.context.getCave()).thenReturn(new art.arcane.iris.generation.context.ChunkedDataCache<>(
                ProceduralStream.of((x, z) -> cave, art.arcane.volmlib.util.stream.interpolation.Interpolated.of(value -> 0D, value -> cave)),
                CHUNK_X, CHUNK_Z, false));
        return cave;
    }

    @Test
    public void surfaceAtTheBottomOfTheChunkStillDecorates() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE).height(0);
        decorant.output.set(0, 0, 0, DecorantFixture.stone());

        decorant.actuate();

        verifySurface(decorant, 0, WORLD_HEIGHT);
    }

    @Test
    public void surfaceAtTheTopOfTheChunkStillDecorates() {
        int topY = WORLD_HEIGHT - 1;
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE).height(topY);
        decorant.output.set(0, topY, 0, DecorantFixture.stone());

        decorant.actuate();

        verifySurface(decorant, topY, 1);
    }

    @Test
    public void acceptedShoreDecoratesAtTheColumnSurface() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.SHORE);

        decorant.actuate();

        verify(decorant.shore).decorateAcceptedShore(eq(0), eq(0), eq(CHUNK_X), eq(CHUNK_Z), same(decorant.output),
                same(decorant.biome), eq(SURFACE_Y), eq(WORLD_HEIGHT));
        verify(decorant.shore, never()).decorate(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                any(), any(), anyInt(), anyInt());
    }

    @Test
    public void legacyShoreSeesTheNeighbouringWorldColumns() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE).waterHead(SURFACE_Y);

        decorant.actuate();

        verify(decorant.shore).decorate(eq(0), eq(0), eq(CHUNK_X), eq(CHUNK_X + 1), eq(CHUNK_X - 1),
                eq(CHUNK_Z), eq(CHUNK_Z + 1), eq(CHUNK_Z - 1), same(decorant.output), same(decorant.biome),
                eq(SURFACE_Y), eq(WORLD_HEIGHT));
    }

    @Test
    public void dryLandGetsNoShore() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE);

        decorant.actuate();

        verify(decorant.shore, never()).decorate(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                any(), any(), anyInt(), anyInt());
        verify(decorant.shore, never()).decorateAcceptedShore(anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), anyInt(), anyInt());
    }

    @Test
    public void submergedFloorGetsSeaSurfaceAndSeaFloorDecoration() {
        int head = 70;
        DecorantFixture decorant = floodedFixture(head, NO_DRY_LEVEL);

        decorant.actuate();

        verify(decorant.seaSurface).decorate(eq(0), eq(0), eq(CHUNK_X), eq(CHUNK_X + 1), eq(CHUNK_X - 1),
                eq(CHUNK_Z), eq(CHUNK_Z + 1), eq(CHUNK_Z - 1), same(decorant.output), same(decorant.biome),
                eq(head), eq(WORLD_HEIGHT));
        verify(decorant.seaFloor).decorate(eq(0), eq(0), eq(CHUNK_X), eq(CHUNK_Z), same(decorant.output), same(decorant.biome),
                eq(SURFACE_Y + 1), eq(head + 1));
    }

    @Test
    public void seaFloorNeedsWaterConnectedAllTheWayDown() {
        DecorantFixture decorant = floodedFixture(70, SURFACE_Y + 2);

        decorant.actuate();

        verify(decorant.seaSurface).decorate(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                any(), any(), anyInt(), anyInt());
        verify(decorant.seaFloor, never()).decorate(anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), anyInt(), anyInt());
    }

    @Test
    public void seaSurfaceAquaticPlacementOnDryAirIsUndone() {
        int head = 70;
        DecorantFixture decorant = floodedFixture(head, NO_DRY_LEVEL);
        NativeBlockState air = DecorantFixture.state("minecraft:air");
        NativeBlockState seagrass = DecorantFixture.state("minecraft:seagrass");
        when(seagrass.isWaterLogged()).thenReturn(true);
        decorant.output.set(0, head + 1, 0, air);
        doAnswer(invocation -> {
            decorant.output.set(0, head + 1, 0, seagrass);
            return null;
        }).when(decorant.seaSurface).decorate(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                any(), any(), anyInt(), anyInt());

        decorant.actuate();

        assertSame(air, decorant.output.get(0, head + 1, 0));
    }

    @Test
    public void waterReachingTheChunkTopStillGetsSeaSurfaceDecoration() {
        int head = WORLD_HEIGHT - 1;
        DecorantFixture decorant = floodedFixture(head, NO_DRY_LEVEL);

        decorant.actuate();

        verify(decorant.seaSurface).decorate(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                any(), any(), eq(head), anyInt());
    }

    @Test
    public void terrainLedgeDecoratesItsFloorAndCeiling() {
        DecorantFixture decorant = ledgeFixture(y -> y <= LEDGE_FLOOR_Y || y >= LEDGE_CEILING_Y);
        int headroom = LEDGE_CEILING_Y - LEDGE_FLOOR_Y - 1;

        decorant.actuate();

        verifySurface(decorant, LEDGE_FLOOR_Y, headroom);
        verify(decorant.ceiling).decorate(eq(0), eq(0), eq(CHUNK_X), eq(CHUNK_Z), same(decorant.output), same(decorant.biome),
                eq(LEDGE_CEILING_Y - 1), eq(headroom));
    }

    @Test
    public void singleBlockLedgeGapIsStillDecorated() {
        DecorantFixture decorant = ledgeFixture(y -> y <= LEDGE_FLOOR_Y || y >= LEDGE_FLOOR_Y + 2);
        decorant.output.set(0, LEDGE_FLOOR_Y + 2, 0, DecorantFixture.stone());

        decorant.actuate();

        verifySurface(decorant, LEDGE_FLOOR_Y, 1);
    }

    @Test
    public void ledgeWithoutSolidFloorIsNotDecorated() {
        DecorantFixture decorant = ledgeFixture(y -> y <= LEDGE_FLOOR_Y || y >= LEDGE_CEILING_Y);
        decorant.output.set(0, LEDGE_FLOOR_Y, 0, null);

        decorant.actuate();

        verify(decorant.surface, never()).decorate(anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), eq(LEDGE_FLOOR_Y), anyInt());
        verify(decorant.ceiling, never()).decorate(anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), anyInt(), anyInt());
    }

    @Test
    public void ledgeWithoutSolidCeilingGetsNoCeilingDecoration() {
        DecorantFixture decorant = ledgeFixture(y -> y <= LEDGE_FLOOR_Y || y >= LEDGE_CEILING_Y);
        decorant.output.set(0, LEDGE_CEILING_Y, 0, null);

        decorant.actuate();

        verifySurface(decorant, LEDGE_FLOOR_Y, LEDGE_CEILING_Y - LEDGE_FLOOR_Y - 1);
        verify(decorant.ceiling, never()).decorate(anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), anyInt(), anyInt());
    }

    @Test
    public void blendedLedgeDecoratesOnlyWhereItMeetsANaturalOpening() {
        IntPredicate blendedSolid = y -> y <= LEDGE_FLOOR_Y || y >= LEDGE_CEILING_Y;
        DecorantFixture matching = ledgeFixture(y -> y <= LEDGE_FLOOR_Y + 2 || y >= LEDGE_CEILING_Y + 2);
        withTransition(matching, blendedSolid);
        DecorantFixture unrelated = ledgeFixture(y -> y <= 10 || y >= 15);
        withTransition(unrelated, blendedSolid);

        matching.actuate();
        unrelated.actuate();

        verifySurface(matching, LEDGE_FLOOR_Y, LEDGE_CEILING_Y - LEDGE_FLOOR_Y - 1);
        verify(unrelated.surface, never()).decorate(anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), eq(LEDGE_FLOOR_Y), anyInt());
    }

    @Test
    public void transitionColumnSuppliesTheWaterSurface() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE);
        when(decorant.context.getTransitionTerrain(0, 0)).thenReturn(new ChunkContext.TransitionTerrainColumn(
                Terrain3DColumn.fromOccupancy(SURFACE_Y, WORLD_HEIGHT, y -> y <= SURFACE_Y), SURFACE_Y));

        decorant.actuate();

        verify(decorant.shore).decorate(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                any(), any(), eq(SURFACE_Y), anyInt());
    }

    @Test
    public void decorationTimeIsRecorded() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE);

        decorant.actuate();

        assertEquals(1L, decorant.metrics.stageTotals().get("decoration").samples());
    }

    @Test
    public void hydrologyVegetationReadsWaterFromTheComplex() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.CHANNEL).waterHead(64.4D);
        HydrologyVegetation.Decorators decorators = mock(HydrologyVegetation.Decorators.class);
        when(decorant.complex.getHeightStream()).thenReturn(ProceduralStream.ofDouble((x, z) -> 61.6D));
        when(decorant.complex.getSlopeStream()).thenReturn(ProceduralStream.ofDouble((x, z) -> 0.25D));
        when(decorant.complex.resolveWaterDecorators(5, 6)).thenReturn(decorators);
        ArgumentCaptor<HydrologyVegetation.Water> water = ArgumentCaptor.forClass(HydrologyVegetation.Water.class);

        decorant.actuate();

        verify(decorant.vegetation).decorate(any(), anyInt(), anyInt(), anyInt(), anyInt(), any(), water.capture(), any());
        assertEquals(62, water.getValue().ground(5, 6));
        assertEquals(64, water.getValue().head(5, 6));
        assertEquals(0.25D, water.getValue().slope(5, 6), 0D);
        assertSame(decorators, water.getValue().decorators(5, 6));
    }

    @Test
    public void caveColumnNeverDecoratesTheBottomLayer() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE);
        decorant.output.set(0, 0, 0, DecorantFixture.stone());
        decorant.output.set(0, SURFACE_Y, 0, null);

        decorant.actuator.decorateCaveColumn(decorant.output, mock(IrisBiome.class), 0, 0, CHUNK_X, CHUNK_Z, 10);

        verify(decorant.surface, never()).decorate(anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), anyInt(), anyInt());
    }

    @Test
    public void caveColumnDecoratesOnlyFloorsWithAirAbove() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE);
        IrisBiome cave = mock(IrisBiome.class);
        decorant.output.set(0, 30, 0, DecorantFixture.stone());
        decorant.output.set(0, 31, 0, DecorantFixture.stone());

        decorant.actuator.decorateCaveColumn(decorant.output, cave, 0, 0, CHUNK_X, CHUNK_Z, SURFACE_Y);

        verify(decorant.surface).decorate(eq(0), eq(0), eq(CHUNK_X), eq(CHUNK_Z), same(decorant.output), same(cave), eq(31), eq(28));
        verify(decorant.surface, never()).decorate(anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), eq(30), anyInt());
    }

    @Test
    public void caveColumnTallerThanTheChunkStartsAtTheTop() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE);
        IrisBiome cave = mock(IrisBiome.class);
        decorant.output.set(0, SURFACE_Y, 0, null);
        decorant.output.set(0, 30, 0, DecorantFixture.stone());

        decorant.actuator.decorateCaveColumn(decorant.output, cave, 0, 0, CHUNK_X, CHUNK_Z, WORLD_HEIGHT + 50);

        verify(decorant.surface).decorate(eq(0), eq(0), eq(CHUNK_X), eq(CHUNK_Z), same(decorant.output), same(cave), eq(30),
                eq(WORLD_HEIGHT - 1 - 30));
    }

    @Test
    public void surfaceWaterMustStartAboveTheFloorAndInsideTheChunk() {
        Hunk<NativeBlockState> output = Hunk.newArrayHunk(2, 4, 1);
        for (int y = 0; y < 4; y++) {
            output.set(0, y, 0, DecorantFixture.water());
            output.set(1, y, 0, DecorantFixture.water());
        }

        assertTrue(IrisDecorantActuator.hasConnectedSurfaceWater(output, 0, 0, 1, 2));
        assertFalse(IrisDecorantActuator.hasConnectedSurfaceWater(output, 0, 0, 2, 2));
        assertFalse(IrisDecorantActuator.hasConnectedSurfaceWater(output, 0, 0, 3, 5));
    }

    @Test
    public void waterColumnIsClampedToTheChunk() {
        Hunk<NativeBlockState> output = Hunk.newArrayHunk(2, 4, 1);
        for (int y = 0; y < 4; y++) {
            output.set(0, y, 0, DecorantFixture.water());
            output.set(1, y, 0, DecorantFixture.water());
        }

        assertTrue(IrisDecorantActuator.hasConnectedWaterColumn(output, 0, 0, 2, 9));
        assertTrue(IrisDecorantActuator.hasConnectedWaterColumn(output, 0, 0, -3, 0));
        assertTrue(IrisDecorantActuator.hasConnectedWaterColumn(output, 0, 0, 3, 3));
        assertFalse(IrisDecorantActuator.hasConnectedWaterColumn(output, 0, 0, 3, 2));
        assertFalse(IrisDecorantActuator.hasConnectedWaterColumn(output, 0, 0, 5, 9));
    }

    private static void verifySurface(DecorantFixture decorant, int y, int max) {
        verify(decorant.surface).decorate(eq(0), eq(0), eq(CHUNK_X), eq(CHUNK_Z), same(decorant.output), same(decorant.biome),
                eq(y), eq(max));
    }

    /** Column 0,0 has stone at the surface and water up to the head; column 1,0 holds water at every level but dryNeighbourY. */
    private static DecorantFixture floodedFixture(int head, int dryNeighbourY) {
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE, 2, 1).waterHead(head);
        for (int y = SURFACE_Y + 1; y <= head; y++) {
            decorant.output.set(0, y, 0, DecorantFixture.water());
            if (y != dryNeighbourY) {
                decorant.output.set(1, y, 0, DecorantFixture.water());
            }
        }
        return decorant;
    }

    private static DecorantFixture ledgeFixture(IntPredicate naturalSolid) {
        DecorantFixture decorant = new DecorantFixture(WaterRole.NONE);
        when(decorant.complex.terrainColumn(CHUNK_X, CHUNK_Z))
                .thenReturn(Terrain3DColumn.fromOccupancy(SURFACE_Y, WORLD_HEIGHT, naturalSolid));
        decorant.output.set(0, LEDGE_FLOOR_Y, 0, DecorantFixture.stone());
        decorant.output.set(0, LEDGE_CEILING_Y, 0, DecorantFixture.stone());
        return decorant;
    }

    private static void withTransition(DecorantFixture decorant, IntPredicate blendedSolid) {
        when(decorant.context.getTransitionTerrain(0, 0)).thenReturn(new ChunkContext.TransitionTerrainColumn(
                Terrain3DColumn.fromOccupancy(SURFACE_Y, WORLD_HEIGHT, blendedSolid), (int) DecorantFixture.DEFAULT_WATER_HEAD));
    }
}
