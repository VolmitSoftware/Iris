package art.arcane.iris.generation.stage;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.generation.mantle.CaveTerrainSnapshot;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.iris.world.storage.matter.IrisMatterSupport;
import art.arcane.volmlib.util.matter.IrisMatter;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class IrisCarveModifierBoundarySupportTest {
    @Test
    @SuppressWarnings("unchecked")
    public void boundaryBiomeUsesCustomMatterAtItsOwnY() {
        IrisBiome customFloor = mock(IrisBiome.class);
        IrisBiome resolvedCeiling = mock(IrisBiome.class);
        IrisData data = mock(IrisData.class);
        ResourceLoader<IrisBiome> biomeLoader = mock(ResourceLoader.class);
        doReturn(biomeLoader).when(data).getBiomeLoader();
        doReturn(customFloor).when(biomeLoader).load("custom/floor");

        Engine engine = mock(Engine.class);
        doReturn(data).when(engine).getData();
        doReturn(resolvedCeiling).when(engine).getCaveBiome(anyInt(), eq(42), anyInt(), any(IrisDimensionCarvingResolver.State.class));

        doReturn(mock(IrisComplex.class)).when(engine).getComplex();

        IrisMatterSupport.ensureRegistered();
        Matter floorMatter = new IrisMatter(16, 16, 16);
        Matter ceilingMatter = new IrisMatter(16, 16, 16);
        floorMatter.slice(MatterCavern.class).set(1, 6, 2, new MatterCavern(true, "custom/floor", (byte) 0));
        ceilingMatter.slice(MatterCavern.class).set(1, 11, 2, new MatterCavern(true, "custom/other", (byte) 0));
        MantleChunk<Matter> mantleChunk = mock(MantleChunk.class);
        doReturn(3).when(mantleChunk).sectionCount();
        doReturn(true).when(mantleChunk).exists(0);
        doReturn(true).when(mantleChunk).exists(2);
        doReturn(floorMatter).when(mantleChunk).get(0);
        doReturn(ceilingMatter).when(mantleChunk).get(2);
        CaveTerrainSnapshot terrain = CaveTerrainSnapshot.capture(mantleChunk, 2, 2);

        Long2ObjectOpenHashMap<IrisBiome> caveBiomeCache = new Long2ObjectOpenHashMap<>();
        Map<String, IrisBiome> customBiomeCache = new HashMap<>();
        CaveBiomeLookup biomes = new CaveBiomeLookup(new CaveInputs(engine), 71L, caveBiomeCache, customBiomeCache);

        IrisBiome floor = biomes.boundaryBiome(terrain, 1, 6, 2, 40, 44);
        IrisBiome ceiling = biomes.boundaryBiome(terrain, 1, 42, 2, 40, 44);

        assertSame(customFloor, floor);
        assertSame(resolvedCeiling, ceiling);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void authoredRoomKeepsItsBiomeInsideNaturalTerrainOpening() {
        IrisBiome room = new IrisBiome();
        IrisBiome surface = new IrisBiome();
        IrisComplex complex = mock(IrisComplex.class);
        ProceduralStream<IrisBiome> biomes = mock(ProceduralStream.class);
        doReturn(true).when(complex).isTerrain3DOpening(40, 42, 44);
        doReturn(biomes).when(complex).getTrueBiomeStream();
        doReturn(surface).when(biomes).get(40, 44);
        Engine engine = mock(Engine.class);
        doReturn(complex).when(engine).getComplex();
        doReturn(room).when(engine).getSubterrainBiome(40, 42, 44);
        CaveInputs inputs = new CaveInputs(engine);

        assertSame(room, new CaveBiomeLookup(inputs, 0L, new Long2ObjectOpenHashMap<>(), new HashMap<>())
                .cavernBiome(new MatterCavern(true, "carving/other", (byte) 0), 40, 42, 44));
        assertSame(room, new CaveBiomeLookup(inputs, 0L, new Long2ObjectOpenHashMap<>(), new HashMap<>())
                .cavernBiome(null, 40, 42, 44));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void terrainOpeningKeepsItsSurfaceBiomeOverCaveMatter() {
        IrisBiome surface = new IrisBiome();
        IrisComplex complex = mock(IrisComplex.class);
        ProceduralStream<IrisBiome> biomes = mock(ProceduralStream.class);
        doReturn(true).when(complex).isTerrain3DOpening(40, 42, 44);
        doReturn(biomes).when(complex).getTrueBiomeStream();
        doReturn(surface).when(biomes).get(40, 44);
        Engine engine = mock(Engine.class);
        doReturn(complex).when(engine).getComplex();

        IrisBiome biome = new CaveBiomeLookup(new CaveInputs(engine), 0L, new Long2ObjectOpenHashMap<>(), new HashMap<>())
                .cavernBiome(new MatterCavern(true, "carving/deep", (byte) 0), 40, 42, 44);

        assertSame(surface, biome);
    }

    @Test
    public void naturalOpeningsComeFromTheNaturalColumnUnlessHydrologyOwnsIt() {
        IrisComplex complex = mock(IrisComplex.class);
        Terrain3DColumn natural = Terrain3DColumn.fromOccupancy(31, 32, y -> y < 4 || y > 8);
        doReturn(natural).when(complex).naturalTerrainColumn(anyInt(), anyInt());
        doReturn(true).when(complex).hydrologyOwnsTerrain(40, 44);

        assertNull(CaveBiomeLookup.naturalOpeningColumn(complex, 40, 44));
        assertSame(natural, CaveBiomeLookup.naturalOpeningColumn(complex, 41, 44));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void unsupportedSurfaceOresOverWaterColumnsStayInPlace() {
        Hunk<NativeBlockState> output = mock(Hunk.class);
        NativeBlockState ore = mock(NativeBlockState.class);
        NativeBlockState air = state("minecraft:cave_air", false);
        NativeBlockState caveAir = state("minecraft:cave_air", false);
        doReturn(true).when(ore).isOre();
        doReturn(true).when(ore).isSolid();
        doReturn(128).when(output).getHeight();
        doReturn(ore).when(output).getRaw(anyInt(), eq(60), anyInt());
        doReturn(air).when(output).getRaw(anyInt(), eq(59), anyInt());
        int[] surfaceHeights = new int[256];
        CarveColumnMask[] columnMasks = new CarveColumnMask[256];
        CarveColumnMask[] boundaryMasks = new CarveColumnMask[256];
        for (int index = 0; index < 256; index++) {
            columnMasks[index] = new CarveColumnMask();
            boundaryMasks[index] = new CarveColumnMask();
        }
        int wet = PowerOfTwoCoordinates.packLocal16(0, 0);
        int dry = PowerOfTwoCoordinates.packLocal16(1, 0);
        surfaceHeights[wet] = 60;
        surfaceHeights[dry] = 60;
        columnMasks[wet].add(59);
        columnMasks[dry].add(59);
        ChunkWaterRaster water = mock(ChunkWaterRaster.class);
        doReturn(Integer.MAX_VALUE).when(water).caveCeiling(anyInt(), anyInt());
        doReturn(59).when(water).caveCeiling(0, 0);

        IrisCarveModifier.clearUnsupportedSurfaceOres(output, surfaceHeights, columnMasks, boundaryMasks, water, caveAir);

        verify(output).setRaw(1, 60, 0, caveAir);
        verify(output, never()).setRaw(0, 60, 0, caveAir);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void gravityFloorLayerRequiresSolidSupportBelowItsTarget() {
        Hunk<NativeBlockState> output = mock(Hunk.class);
        NativeBlockState air = state("minecraft:cave_air", false);
        NativeBlockState solid = state("minecraft:stone", true);
        NativeBlockState sand = state("minecraft:sand", true);
        NativeBlockState stone = state("minecraft:stone", true);

        doReturn(air).when(output).getRaw(0, 4, 0);
        assertFalse(CaveZonePainter.canReplaceCaveFloorLayer(output, 0, 5, 0, sand));
        assertTrue(CaveZonePainter.canReplaceCaveFloorLayer(output, 0, 5, 0, stone));

        doReturn(solid).when(output).getRaw(0, 4, 0);
        assertTrue(CaveZonePainter.canReplaceCaveFloorLayer(output, 0, 5, 0, sand));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void gravityFloorDoesNotReceiveDecoratorsOverLowerCaveAir() {
        Hunk<NativeBlockState> output = mock(Hunk.class);
        NativeBlockState air = state("minecraft:cave_air", false);
        NativeBlockState sand = state("minecraft:sand", true);
        NativeBlockState stone = state("minecraft:stone", true);

        doReturn(sand).when(output).getRaw(0, 5, 0);
        doReturn(air).when(output).getRaw(0, 4, 0);
        assertFalse(IrisCarveModifier.hasStableCaveFloorSupport(output, 0, 6, 0));

        doReturn(stone).when(output).getRaw(0, 4, 0);
        assertTrue(IrisCarveModifier.hasStableCaveFloorSupport(output, 0, 6, 0));
    }

    @Test
    public void hydrologyGuardOnlyAcceptsStableSolidBoundaryLayers() {
        HydrologyCaveCell guard = new HydrologyCaveCell(HydrologyCaveAction.SEAL_GUARD, "water");
        NativeBlockState stone = state("minecraft:stone", true);
        NativeBlockState sand = state("minecraft:sand", true);
        NativeBlockState water = state("minecraft:water", false, true);

        assertTrue(CaveZonePainter.canReplaceHydrologyGuard(guard, stone));
        assertFalse(CaveZonePainter.canReplaceHydrologyGuard(guard, sand));
        assertFalse(CaveZonePainter.canReplaceHydrologyGuard(guard, water));
        assertTrue(CaveZonePainter.canReplaceHydrologyGuard(null, sand));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void submergedCaveFloorUsesBuriedSubstrateInsteadOfVegetatedSurface() {
        Hunk<NativeBlockState> output = mock(Hunk.class);
        NativeBlockState grass = state("minecraft:grass_block", true);
        NativeBlockState dirt = state("minecraft:dirt", true);
        NativeBlockState moss = state("minecraft:moss_block", true);
        HydrologyCaveCell wet = new HydrologyCaveCell(HydrologyCaveAction.WET_SOURCE, "water");

        doReturn(dirt).when(output).getRaw(0, 4, 0);

        assertSame(dirt, CaveZonePainter.resolveSubmergedCaveFloorLayer(
                output, 0, 5, 0, grass, wet));
        assertSame(dirt, CaveZonePainter.resolveSubmergedCaveFloorLayer(
                output, 0, 5, 0, moss, wet));
        assertSame(grass, CaveZonePainter.resolveSubmergedCaveFloorLayer(
                output, 0, 5, 0, grass, new HydrologyCaveCell(HydrologyCaveAction.DRY_AIR, "water")));
    }

    private NativeBlockState state(String key, boolean solid) {
        return state(key, solid, false);
    }

    private NativeBlockState state(String key, boolean solid, boolean fluid) {
        NativeBlockState state = mock(NativeBlockState.class);
        doReturn(key).when(state).key();
        doReturn(solid).when(state).isSolid();
        doReturn(fluid).when(state).isFluid();
        return state;
    }
}
