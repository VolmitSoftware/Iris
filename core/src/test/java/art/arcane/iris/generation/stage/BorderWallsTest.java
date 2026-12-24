package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomePaletteLayer;
import art.arcane.iris.generation.biome.PaletteLayerRuntime;
import art.arcane.iris.generation.decoration.WallSide;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineMode;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.runtime.SubterrainChunkCells;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainRoom;
import art.arcane.iris.generation.subterrain.SubterrainSurfaceMaterials;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.world.IrisWorld;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.iris.testsupport.PlantBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.runtime.TectonicPlate;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

public class BorderWallsTest {
    private static final PlantBlockState STONE = PlantBlockState.of("minecraft:stone");
    private static final PlantBlockState ANDESITE = PlantBlockState.of("minecraft:andesite");
    private static final PlantBlockState CALCITE = PlantBlockState.of("minecraft:calcite");
    private static final PlantBlockState CLAY = PlantBlockState.of("minecraft:clay");
    private static final PlantBlockState MOSS = PlantBlockState.of("minecraft:moss_block");
    private static final PlantBlockState SAND = PlantBlockState.of("minecraft:sand");
    private static final PlantBlockState AIR = PlantBlockState.of("minecraft:air");
    private static final MatterCavern CAVE = new MatterCavern(true, "", (byte) 0);
    private static final int EAST_X = 48;

    @Test
    public void onlyAKnownCarvedNeighbourHasWalls() {
        Fixture fixture = new Fixture();
        assertTrue(fixture.walls().mayStand(WallSide.EAST, 5, 20));
        assertFalse("no neighbour chunk", fixture.walls().mayStand(WallSide.WEST, 5, 20));

        doReturn(false).when(fixture.neighbour).isFlagged(MantleFlag.CARVED);
        assertFalse("not carved yet", fixture.walls().mayStand(WallSide.EAST, 5, 20));
        doReturn(true).when(fixture.neighbour).isFlagged(MantleFlag.CARVED);
        doReturn(true).when(fixture.neighbour).isFlagged(MantleFlag.CLEANED);
        assertFalse("carving already dropped", fixture.walls().mayStand(WallSide.EAST, 5, 20));
        doReturn(false).when(fixture.neighbour).isFlagged(MantleFlag.CLEANED);
        doReturn(false).when(fixture.complex).allowsMantleChunkWrite(3, 4);
        assertFalse("saved by an older pack", fixture.walls().mayStand(WallSide.EAST, 5, 20));
        doReturn(true).when(fixture.complex).allowsMantleChunkWrite(3, 4);
        fixture.disabled.add(ReservedFlag.OBJECT);
        assertFalse("nothing carves the neighbours first", fixture.walls().mayStand(WallSide.EAST, 5, 20));
    }

    @Test
    public void releasedFacesLeaveNothingBehindForTheNextChunk() {
        Fixture carved = new Fixture();
        carved.carve(24, 27);
        BorderWalls walls = carved.walls();
        assertFalse(walls.mayStand(WallSide.EAST, 5, 24));
        walls.release();

        assertTrue(new Fixture().walls().mayStand(WallSide.EAST, 5, 24));
    }

    @Test
    public void aCarvedOrEmptyNeighbourBlockIsNoWall() {
        Fixture fixture = new Fixture();
        doReturn(true).when(fixture.engineMantle).isCarved(EAST_X, 20, 69);
        assertNull(fixture.walls().block(WallSide.EAST, EAST_X, 20, 69, 4, CAVE));
        assertNull("above the terrain", fixture.walls().block(WallSide.EAST, EAST_X, 61, 69, 4, CAVE));
    }

    @Test
    public void theWallWearsThePaintOfTheCaveBesideIt() {
        Fixture fixture = new Fixture();
        assertSame(CALCITE, fixture.walls().block(WallSide.EAST, EAST_X, 20, 69, 4, CAVE));
        assertSame("terrain and galleries paint no cave walls", STONE, fixture.walls().block(WallSide.EAST, EAST_X, 20, 69, 4, null));
        fixture.wallBiome = null;
        assertSame(STONE, fixture.walls().block(WallSide.EAST, EAST_X, 20, 69, 4, CAVE));
    }

    @Test
    public void theFloorAndCeilingLayersOfTheNeighbourCaveCoverItsWalls() {
        Fixture fixture = new Fixture();
        fixture.floorLayers.qadd(CLAY).qadd(ANDESITE);
        fixture.ceilingLayers.qadd(MOSS);
        fixture.carve(24, 27);
        BorderWalls walls = fixture.walls();
        assertSame(CLAY, walls.block(WallSide.EAST, EAST_X, 23, 69, 4, CAVE));
        assertSame(ANDESITE, walls.block(WallSide.EAST, EAST_X, 22, 69, 4, CAVE));
        assertSame("below the layers", CALCITE, walls.block(WallSide.EAST, EAST_X, 21, 69, 4, CAVE));
        assertSame(MOSS, walls.block(WallSide.EAST, EAST_X, 28, 69, 4, CAVE));
        assertSame("above the layers", CALCITE, walls.block(WallSide.EAST, EAST_X, 29, 69, 4, CAVE));
    }

    @Test
    public void aThinLedgeInTheNeighbourWearsTheFloorLayersOfTheCaveAboveIt() {
        Fixture fixture = new Fixture();
        fixture.floorLayers.qadd(CLAY);
        fixture.ceilingLayers.qadd(MOSS);
        fixture.carve(17, 21);
        fixture.carve(23, 26);
        assertSame(CLAY, fixture.walls().block(WallSide.EAST, EAST_X, 22, 69, 4, CAVE));
    }

    @Test
    public void aGapTooLowForAFloorAndSandWithNothingBelowLayNoLayers() {
        Fixture fixture = new Fixture();
        fixture.floorLayers.qadd(CLAY);
        fixture.carve(24, 25);
        assertSame("two open blocks", CALCITE, fixture.walls().block(WallSide.EAST, EAST_X, 23, 69, 4, CAVE));

        Fixture sand = new Fixture();
        sand.floorLayers.qadd(SAND);
        sand.carve(17, 21);
        sand.carve(23, 26);
        assertSame("sand over open air", CALCITE, sand.walls().block(WallSide.EAST, EAST_X, 22, 69, 4, CAVE));
    }

    @Test
    public void galleryWallsUseTheirOwnMaterial() {
        Fixture fixture = new Fixture();
        SubterrainRoom room = mock(SubterrainRoom.class);
        SubterrainCell cell = new SubterrainCell(SubterrainCell.Kind.SOLID, "minecraft:stone", room);
        doReturn(cell).when(fixture.engine).getSubterrainCell(EAST_X, 20, 69);
        doReturn(ANDESITE).when(fixture.materials).state(EAST_X, 20 - 64, 69, cell);
        assertSame(ANDESITE, fixture.walls().block(WallSide.EAST, EAST_X, 20, 69, 4, CAVE));
    }

    @Test
    public void aColumnIsPaintedOnceFromItsLowestBlock() {
        Fixture fixture = new Fixture();
        BorderWalls walls = fixture.walls();
        for (int y = 30; y >= 4; y--) {
            assertEquals(CALCITE, walls.block(WallSide.EAST, EAST_X, y, 69, 4, CAVE));
        }
        verify(fixture.mode, times(1)).paintTerrainColumn(anyInt(), anyInt(), anyInt(), any());
    }

    /** Chunk 2,4 with a carved neighbour to its east and none anywhere else. */
    private static final class Fixture {
        private final Engine engine = mock(Engine.class);
        private final IrisComplex complex = mock(IrisComplex.class);
        private final EngineMantle engineMantle = mock(EngineMantle.class);
        private final EngineMode mode = mock(EngineMode.class);
        private final SubterrainSurfaceMaterials materials = mock(SubterrainSurfaceMaterials.class);
        private final KList<MantleFlag> disabled = new KList<>();
        private final MantleChunk<Matter> neighbour;
        private final MatterSlice<MatterCavern> carved;
        private final KList<NativeBlockState> floorLayers = new KList<>();
        private final KList<NativeBlockState> ceilingLayers = new KList<>();
        private IrisBiome wallBiome = mock(IrisBiome.class);

        @SuppressWarnings("unchecked")
        private Fixture() {
            IrisDimension dimension = mock(IrisDimension.class);
            IrisWorld world = mock(IrisWorld.class);
            IrisData data = MockPackData.create();
            Mantle<Matter> mantle = mock(Mantle.class);
            TectonicPlate<Matter> plate = mock(TectonicPlate.class);
            neighbour = mock(MantleChunk.class);
            carved = mock(MatterSlice.class);
            Matter section = mock(Matter.class);
            doReturn(true).when(neighbour).exists(1);
            doReturn(section).when(neighbour).get(1);
            doReturn(carved).when(section).getSlice(MatterCavern.class);
            ProceduralStream<Integer> surface = mock(ProceduralStream.class);
            IrisBiomePaletteLayer paint = mock(IrisBiomePaletteLayer.class);
            doReturn(64).when(engine).getHeight();
            doReturn(new SeedManager(1337L)).when(engine).getSeedManager();
            doReturn(dimension).when(engine).getDimension();
            doReturn(disabled).when(dimension).getDisabledComponents();
            doReturn(complex).when(engine).getComplex();
            doReturn(true).when(complex).allowsMantleChunkWrite(anyInt(), anyInt());
            doReturn(surface).when(complex).getRoundedHeighteightStream();
            doReturn(60).when(surface).get(anyDouble(), anyDouble());
            doReturn(world).when(engine).getWorld();
            doReturn(-64).when(world).minHeight();
            doReturn(data).when(engine).getData();
            doReturn(mode).when(engine).getMode();
            doReturn(SubterrainCell.OUTSIDE).when(engine).getSubterrainCell(anyInt(), anyInt(), anyInt());
            doReturn(engineMantle).when(engine).getMantle();
            doReturn(mantle).when(engineMantle).getMantle();
            doReturn(plate).when(mantle).getLoadedRegion(0, 0);
            doReturn(neighbour).when(plate).get(3, 4);
            doReturn(true).when(neighbour).isFlagged(MantleFlag.CARVED);
            doAnswer(call -> {
                Hunk<NativeBlockState> column = call.getArgument(3);
                for (int y = call.getArgument(2); y < 64; y++) {
                    column.setRaw(0, y, 0, y <= 60 ? STONE : AIR);
                }
                return null;
            }).when(mode).paintTerrainColumn(anyInt(), anyInt(), anyInt(), any());
            doReturn(paint).when(wallBiome).getWall();
            doReturn(CALCITE).when(paint).get(any(), anyInt(), anyDouble(), anyDouble(), anyDouble(), any(PaletteLayerRuntime.class));
        }

        /** Opens the neighbour column at z 69 between two heights of its second section. */
        private void carve(int fromY, int toY) {
            for (int y = fromY; y <= toY; y++) {
                doReturn(CAVE).when(carved).get(0, y & 15, 5);
            }
        }

        private BorderWalls walls() {
            return new BorderWalls(engine, new BorderWalls.CavePaint() {
                @Override
                public IrisBiome wallBiome(MatterCavern opening, int worldX, int y, int worldZ) {
                    return wallBiome;
                }

                @Override
                public KList<NativeBlockState> floorLayers(MatterCavern opening, int worldX, int y, int worldZ) {
                    assertSame(CAVE, opening);
                    return floorLayers;
                }

                @Override
                public KList<NativeBlockState> ceilingLayers(MatterCavern opening, int worldX, int y, int worldZ) {
                    assertSame(CAVE, opening);
                    return ceilingLayers;
                }

                @Override
                public SubterrainSurfaceMaterials galleryMaterials(int chunkX, int chunkZ) {
                    assertEquals(3, chunkX);
                    assertEquals(4, chunkZ);
                    return materials;
                }
            }, SubterrainChunkCells.delegated(engine), 2, 4);
        }
    }
}
