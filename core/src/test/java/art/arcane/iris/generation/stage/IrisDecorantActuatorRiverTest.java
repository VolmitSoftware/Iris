package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.decoration.HydrologyVegetation;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.hunk.Hunk;
import org.junit.Test;
import org.mockito.InOrder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class IrisDecorantActuatorRiverTest {
    @Test
    public void waterRoleControlsShorelineDecoration() {
        for (WaterRole role : WaterRole.values()) {
            IrisDecorantActuator.ShorelineDecorationMode expected = switch (role) {
                case NONE -> IrisDecorantActuator.ShorelineDecorationMode.LEGACY;
                case SHORE, POND_SHORE -> IrisDecorantActuator.ShorelineDecorationMode.ACCEPTED;
                case CHANNEL, BANK, POND, DAM, MOUTH, CASCADE, WATERFALL, INLET -> IrisDecorantActuator.ShorelineDecorationMode.NONE;
            };
            assertEquals(role.name(), expected, IrisDecorantActuator.shorelineDecorationMode(role, 65, 65));
        }
        assertEquals(IrisDecorantActuator.ShorelineDecorationMode.NONE, IrisDecorantActuator.shorelineDecorationMode(WaterRole.NONE, 64, 65));
        assertEquals(IrisDecorantActuator.ShorelineDecorationMode.ACCEPTED, IrisDecorantActuator.shorelineDecorationMode(WaterRole.SHORE, 62, 65));
    }

    @Test
    public void channelPondAndFallColumnsAreNeverDecorated() {
        for (WaterRole role : WaterRole.values()) {
            boolean skipped = role == WaterRole.CHANNEL || role == WaterRole.POND || role == WaterRole.CASCADE || role == WaterRole.WATERFALL;
            assertEquals(role.name(), skipped, IrisDecorantActuator.skipsDecoration(role));
            DecorantFixture decorant = new DecorantFixture(role);

            decorant.actuate();

            verify(decorant.surface, times(skipped ? 0 : 1)).decorate(eq(0), eq(0), eq(11), eq(-4), same(decorant.output),
                    same(decorant.biome), eq(60), anyInt());
        }
    }

    @Test
    public void waterPlantsGrowOnEveryHydrologyColumnBeforeTheBiomeDecorates() {
        for (WaterRole role : WaterRole.values()) {
            for (boolean biomeDecorated : new boolean[]{true, false}) {
                DecorantFixture decorant = new DecorantFixture(role);
                if (!biomeDecorated) {
                    when(decorant.biome.getDecorators()).thenReturn(new KList<>());
                }

                decorant.actuate();

                verify(decorant.vegetation, times(role == WaterRole.NONE ? 0 : 1)).decorate(same(decorant.output), eq(0), eq(0), eq(11), eq(-4),
                        eq(role), any(HydrologyVegetation.Water.class), any());
                if (role != WaterRole.NONE && biomeDecorated && !IrisDecorantActuator.skipsDecoration(role)) {
                    InOrder order = inOrder(decorant.vegetation, decorant.surface);
                    order.verify(decorant.vegetation).decorate(same(decorant.output), eq(0), eq(0), eq(11), eq(-4), eq(role), any(), any());
                    order.verify(decorant.surface).decorate(eq(0), eq(0), eq(11), eq(-4), same(decorant.output), same(decorant.biome), eq(60),
                            anyInt());
                }
            }
        }
        DecorantFixture hydrologyOff = new DecorantFixture(WaterRole.NONE);
        hydrologyOff.actuate();
        verify(hydrologyOff.vegetation, never()).decorate(any(), anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), any());
    }

    @Test
    public void cavesBelowWaterColumnsKeepTheirCaveDecoration() {
        DecorantFixture decorant = new DecorantFixture(WaterRole.CHANNEL);
        NativeBlockState floor = state("minecraft:stone");
        when(floor.isSolid()).thenReturn(true);
        decorant.output.set(0, 30, 0, floor);
        for (int y = 61; y <= 64; y++) {
            decorant.output.set(0, y, 0, waterState());
        }
        IrisBiome cave = mock(IrisBiome.class);

        decorant.actuator.decorateCaveColumn(decorant.output, cave, 0, 0, 11, -4, 60);

        verify(decorant.surface).decorate(eq(0), eq(0), eq(11), eq(-4), same(decorant.output), same(cave), eq(30), eq(29));
        verify(decorant.ceiling).decorate(eq(0), eq(0), eq(11), eq(-4), same(decorant.output), same(cave), eq(59), eq(29));
    }

    @Test
    public void seaDecoratorsRequireConnectedWaterBelowTheConfiguredSurface() {
        Hunk<NativeBlockState> output = Hunk.newArrayHunk(3, 4, 1);
        NativeBlockState water = mock(NativeBlockState.class);
        NativeBlockState adjacentWater = mock(NativeBlockState.class);
        doReturn(true).when(water).isWater();
        doReturn(true).when(adjacentWater).isWater();
        output.set(1, 1, 0, water);

        assertFalse(IrisDecorantActuator.hasConnectedSurfaceWater(output, 1, 0, 0, 1));
        assertFalse(IrisDecorantActuator.hasConnectedSurfaceWater(output, 1, 0, 0, 2));

        output.set(0, 1, 0, adjacentWater);
        assertTrue(IrisDecorantActuator.hasConnectedSurfaceWater(output, 1, 0, 0, 2));
    }

    @Test
    public void seaDecoratorStacksRequireConnectedWaterAtEveryPlacedLevel() {
        Hunk<NativeBlockState> output = Hunk.newArrayHunk(3, 4, 1);
        NativeBlockState lowerWater = waterState();
        NativeBlockState upperWater = waterState();
        NativeBlockState adjacentWater = waterState();
        output.set(1, 1, 0, lowerWater);
        output.set(1, 2, 0, upperWater);
        output.set(0, 1, 0, adjacentWater);

        assertFalse(IrisDecorantActuator.hasConnectedWaterColumn(output, 1, 0, 1, 2));

        output.set(0, 2, 0, waterState());
        assertTrue(IrisDecorantActuator.hasConnectedWaterColumn(output, 1, 0, 1, 2));
    }

    @Test
    public void dryAquaticSeaSurfacePlacementRestoresTheOriginalBlock() {
        Hunk<NativeBlockState> output = Hunk.newArrayHunk(3, 3, 1);
        NativeBlockState air = state("minecraft:air");
        NativeBlockState seagrass = state("minecraft:seagrass");
        output.set(1, 1, 0, air);

        output.set(1, 1, 0, seagrass);
        IrisDecorantActuator.restoreUnsupportedAquaticPlacement(output, 1, 1, 0, air);

        assertSame(air, output.get(1, 1, 0));
    }

    private static NativeBlockState waterState() {
        return DecorantFixture.water();
    }

    private static NativeBlockState state(String key) {
        return DecorantFixture.state(key);
    }
}
