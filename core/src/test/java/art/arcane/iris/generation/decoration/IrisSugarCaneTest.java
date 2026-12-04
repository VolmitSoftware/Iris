package art.arcane.iris.generation.decoration;

import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class IrisSugarCaneTest {
    @Test
    public void localCaneRequiresSuitableSubstrateAndWaterAtItsBase() {
        Fixture fixture = new Fixture(3);
        fixture.output.set(1, 3, 1, fixture.soil);
        assertFalse(fixture.place(1, 1));
        fixture.output.set(0, 4, 1, fixture.water);
        assertFalse(fixture.place(1, 1));
        fixture.output.set(0, 3, 1, fixture.water);
        assertTrue(fixture.place(1, 1));
        when(fixture.cane.canPlaceOnto(fixture.soil)).thenReturn(false);
        assertFalse(fixture.place(1, 1));
        verifyNoInteractions(fixture.engine);
    }

    @Test
    public void lavaAndOrdinaryIceDoNotHydrateCane() {
        Fixture fixture = new Fixture(3);
        fixture.output.set(1, 3, 1, fixture.soil);
        for (String key : new String[]{"minecraft:lava", "minecraft:ice", "minecraft:stone"}) {
            fixture.output.set(0, 3, 1, state(key));
            assertFalse(key, fixture.place(1, 1));
        }
        fixture.output.set(0, 3, 1, state("minecraft:frosted_ice[age=0]"));
        assertTrue(fixture.place(1, 1));
        NativeBlockState waterlogged = state("minecraft:oak_stairs[waterlogged=true]");
        when(waterlogged.isWaterLogged()).thenReturn(true);
        fixture.output.set(0, 3, 1, waterlogged);
        assertTrue(fixture.place(1, 1));
    }

    @Test
    public void caneStackKeepsItsValidBaseAndCannotReplaceWater() {
        Fixture fixture = new Fixture(3);
        when(fixture.cane.canPlaceOnto(fixture.cane)).thenReturn(true);
        fixture.output.set(1, 3, 1, fixture.cane);
        assertFalse(fixture.place(1, 1));
        fixture.output.set(1, 2, 1, fixture.soil);
        fixture.output.set(0, 2, 1, fixture.water);
        assertTrue(fixture.place(1, 1));
        fixture.output.set(1, 4, 1, fixture.water);
        assertFalse(fixture.place(1, 1));
    }

    @Test
    public void crossChunkCaneGrowsBesideEveryWetRoleAtItsWaterLevel() {
        for (WaterRole role : WaterRole.values()) {
            if (!role.wet()) {
                continue;
            }
            Fixture fixture = new Fixture(1);
            fixture.plannedTerrain();
            fixture.output.set(0, 3, 0, fixture.soil);
            fixture.water(role, 1, 3);
            when(fixture.complex.resolveWaterFluid(-17, -16)).thenReturn(fixture.water);

            assertTrue(role.name(), fixture.place(0, 0));
            NativeBlockState lava = state("minecraft:lava");
            when(fixture.complex.resolveWaterFluid(-17, -16)).thenReturn(lava);
            assertFalse(role.name(), fixture.place(0, 0));
            when(fixture.complex.resolveWaterFluid(-17, -16)).thenReturn(fixture.water);
            fixture.water(role, 1, 2);
            assertFalse(role.name(), fixture.place(0, 0));
            fixture.water(role, 3, 5);
            assertFalse(role.name(), fixture.place(0, 0));
        }
    }

    @Test
    public void crossChunkDryRolesNeverReadAWaterFluid() {
        Fixture fixture = new Fixture(1);
        fixture.plannedTerrain();
        fixture.output.set(0, 3, 0, fixture.soil);
        fixture.water(WaterRole.BANK, 1, 3);
        IrisBiome biome = mock(IrisBiome.class);
        when(fixture.complex.getTrueBiomeStream()).thenReturn(
                ProceduralStream.of((x, z) -> biome, Interpolated.of(value -> 0D, value -> biome)));
        when(fixture.engine.getSeedManager()).thenReturn(mock(SeedManager.class));
        when(biome.generateSeaLayers(anyDouble(), anyDouble(), any(), anyInt(), any())).thenReturn(new KList<>());
        when(fixture.complex.resolveSeaFluid(-17, -16)).thenReturn(fixture.water);

        assertTrue(fixture.place(0, 0));
        verify(fixture.complex, never()).resolveWaterFluid(anyInt(), anyInt());
    }

    @Test
    public void localBlocksOverridePlannedWaterWithoutReadingAnotherChunk() {
        Fixture fixture = new Fixture(3);
        fixture.output.set(1, 3, 1, fixture.soil);
        fixture.output.set(0, 3, 1, state("minecraft:stone"));
        assertFalse(fixture.place(1, 1));
        verifyNoInteractions(fixture.engine);
    }

    @Test
    public void forcedSurfaceDecorationStillRejectsCaneOnStone() {
        Fixture fixture = new Fixture(3);
        IrisDecorator decorator = mock(IrisDecorator.class);
        NativeBlockState stone = state("minecraft:stone");
        NativeBlockState air = state("minecraft:air");
        when(air.isAir()).thenReturn(true);
        when(decorator.isForcePlace()).thenReturn(true);
        when(decorator.pickBlockData(any(), any(), anyDouble(), anyDouble())).thenReturn(fixture.cane);
        fixture.output.set(1, 3, 1, stone);
        fixture.output.set(1, 4, 1, air);
        fixture.output.set(0, 3, 1, fixture.water);

        DecoratorCore.placeSurfaceSingle(decorator, new DecorationColumn(fixture.output).moveTo(1, 1, -15, -15), 3, new RNG(3L), null, new DecoratorCore.PlaceOpts());

        assertSame(air, fixture.output.get(1, 4, 1));
    }

    @Test
    public void naturalCrossChunkWaterHonorsAuthoredSeaLayers() {
        Fixture fixture = new Fixture(1);
        fixture.plannedTerrain();
        fixture.output.set(0, 3, 0, fixture.soil);
        fixture.water(WaterRole.NONE, 1, 3);
        IrisBiome biome = mock(IrisBiome.class);
        when(fixture.complex.getTrueBiomeStream()).thenReturn(
                ProceduralStream.of((x, z) -> biome, Interpolated.of(value -> 0D, value -> biome)));
        when(fixture.engine.getSeedManager()).thenReturn(mock(SeedManager.class));
        NativeBlockState ice = state("minecraft:ice");
        when(biome.generateSeaLayers(anyDouble(), anyDouble(), any(), anyInt(), any()))
                .thenReturn(new KList<>(List.of(ice)));
        assertFalse(fixture.place(0, 0));
        when(biome.generateSeaLayers(anyDouble(), anyDouble(), any(), anyInt(), any()))
                .thenReturn(new KList<>(List.of(fixture.water)));
        assertTrue(fixture.place(0, 0));
    }

    private static NativeBlockState state(String key) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.key()).thenReturn(key);
        return state;
    }

    private static final class Fixture {
        private final Engine engine = mock(Engine.class);
        private final IrisComplex complex = mock(IrisComplex.class);
        private final NativeBlockState cane = state("minecraft:sugar_cane[age=0]");
        private final NativeBlockState soil = state("minecraft:dirt");
        private final NativeBlockState water = state("minecraft:water");
        private final Hunk<NativeBlockState> output;

        private Fixture(int size) {
            output = Hunk.newArrayHunk(size, 6, size);
            when(cane.canPlaceOnto(soil)).thenReturn(true);
            when(water.isWater()).thenReturn(true);
        }

        private void plannedTerrain() {
            when(engine.getComplex()).thenReturn(complex);
            water(WaterRole.NONE, 3, 0);
        }

        private void water(WaterRole role, int ground, int head) {
            when(complex.getHeightStream()).thenReturn(ProceduralStream.ofDouble((x, z) -> (double) ground));
            when(complex.getWaterHeadStream()).thenReturn(ProceduralStream.ofDouble((x, z) -> (double) head));
            when(complex.getWaterRoleStream()).thenReturn(ProceduralStream.of((x, z) -> role, Interpolated.of(value -> 0D, value -> role)));
        }

        private boolean place(int x, int z) {
            return IrisSugarCane.canPlace(cane, new DecorationColumn(output).moveTo(x, z, -16 + x, -16 + z), 4, engine);
        }
    }
}
