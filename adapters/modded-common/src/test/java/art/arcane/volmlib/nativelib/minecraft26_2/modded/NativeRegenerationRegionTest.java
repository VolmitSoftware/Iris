package art.arcane.volmlib.nativelib.minecraft26_2.modded;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.shorts.ShortList;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pools.FeaturePoolElement;
import net.minecraft.world.level.levelgen.structure.structures.RuinedPortalPiece;
import net.minecraft.world.ticks.LevelTicks;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class NativeRegenerationRegionTest {
    private static final BlockPos INSIDE = new BlockPos(3, 4, 5);
    private static final BlockPos NEXT_CHUNK = new BlockPos(16, 4, 5);

    private final List<ChunkAccess> origins = new ArrayList<>();
    private RegenerationFixture world;
    private LevelChunk chunk;
    private NativeRegenerationRegion region;

    @BeforeClass
    public static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Before
    public void open() throws Exception {
        world = new RegenerationFixture();
        chunk = world.load(0, 0);
        region = NativeRegenerationRegion.open(world.level, chunk, origins);
    }

    @Test
    public void blocksStayOutOfTheWorldUntilTheyAreCommitted() {
        BlockState barrel = Blocks.BARREL.defaultBlockState();

        assertTrue(region.setBlock(INSIDE, barrel, 2));

        assertEquals(barrel, region.getBlockState(INSIDE));
        assertTrue(region.getBlockEntity(INSIDE) instanceof BarrelBlockEntity);
        assertEquals(Blocks.AIR.defaultBlockState(), chunk.getBlockState(INSIDE));
        assertTrue(chunk.getBlockEntities().isEmpty());
        verify(world.level, never()).updatePOIOnBlockStateChange(any(), any(), any());
    }

    @Test
    public void blockEntitiesOfReplacedTerrainAreForgotten() {
        region.setBlock(INSIDE, Blocks.BARREL.defaultBlockState(), 2);
        region.setBlock(INSIDE, Blocks.STONE.defaultBlockState(), 2);

        assertTrue(region.chunk().getBlockEntitiesPos().isEmpty());
    }

    @Test
    public void whatIsWrittenIntoANeighbourNeverReachesTheWorld() {
        LevelChunk neighbour = world.load(1, 0);
        neighbour.getSection(0).setBlockState(0, 4, 5, Blocks.LECTERN.defaultBlockState(), false);
        region = NativeRegenerationRegion.open(world.level, chunk, origins);
        neighbour.getSection(0).setBlockState(0, 4, 5, Blocks.GOLD_BLOCK.defaultBlockState(), false);

        assertTrue(region.hasChunk(1, 0));
        assertEquals(Blocks.LECTERN.defaultBlockState(), region.getBlockState(NEXT_CHUNK));
        assertTrue(region.setBlock(NEXT_CHUNK, Blocks.STONE.defaultBlockState(), 2));
        assertEquals(Blocks.STONE.defaultBlockState(), region.getBlockState(NEXT_CHUNK));
        assertEquals(Blocks.GOLD_BLOCK.defaultBlockState(), neighbour.getBlockState(NEXT_CHUNK));
        verify(world.level, never()).updatePOIOnBlockStateChange(any(), any(), any());
    }

    @Test
    public void nothingIsWrittenWhereNoChunkIsLoaded() {
        assertFalse(region.setBlock(NEXT_CHUNK, Blocks.STONE.defaultBlockState(), 2));
    }

    @Test
    public void aFeatureThatReachesInIsPlacedByItsOwnChunk() {
        world.load(1, 0);
        Structure village = mock(Structure.class);
        StructureStart start = start(feature(18));
        refer(village, start, 7);

        region = NativeRegenerationRegion.open(world.level, chunk, origins);

        List<NativeRegenerationRegion> spills = region.spills();
        assertEquals(1, spills.size());
        NativeRegenerationRegion spill = spills.getFirst();
        assertEquals(new ChunkPos(1, 0), spill.chunk().getPos());
        List<StructureStart> placed = new ArrayList<>();
        spill.structures().fillStartsForStructure(village, spill.chunk().getReferencesForStructure(village), placed::add);
        assertEquals(List.of(start), placed);
        assertTrue(spill.setBlock(INSIDE, Blocks.STONE.defaultBlockState(), 2));
        assertEquals(Blocks.STONE.defaultBlockState(), region.getBlockState(INSIDE));
    }

    @Test
    public void chunksThatPlaceAgainAlwaysComeInTheSameOrder() {
        world.load(1, 0);
        world.load(-1, 0);
        refer(mock(Structure.class), start(feature(18), feature(-3)), 7);

        region = NativeRegenerationRegion.open(world.level, chunk, origins);

        assertEquals(List.of(new ChunkPos(-1, 0), new ChunkPos(1, 0)),
                region.spills().stream().map(spill -> spill.chunk().getPos()).toList());
    }

    @Test
    public void onlyChunksThatPlaceSomethingInThisOneAreRepeated() {
        world.load(1, 0);
        refer(mock(Structure.class), start(feature(12), feature(24)), 7);

        region = NativeRegenerationRegion.open(world.level, chunk, origins);

        assertTrue(region.spills().isEmpty());
    }

    @Test
    public void aNeighbourThatIsNotFinishedYetPlacesItsPartToo() {
        ProtoChunk unfinished = new ProtoChunk(new ChunkPos(1, 0), UpgradeData.EMPTY, world.level, world.level.palettedContainerFactory(), null);
        unfinished.getSection(0).setBlockState(0, 4, 5, Blocks.LECTERN.defaultBlockState(), false);
        when(world.chunks.getChunkForLighting(1, 0)).thenReturn(unfinished);
        refer(mock(Structure.class), start(feature(18)), 7);

        region = NativeRegenerationRegion.open(world.level, chunk, origins);

        assertEquals(1, region.spills().size());
        assertEquals(Blocks.LECTERN.defaultBlockState(), region.getBlockState(NEXT_CHUNK));
    }

    @Test
    public void aNeighbourThatDoesNotExistPlacesNothingAndIsNotMade() {
        refer(mock(Structure.class), start(feature(18)), 7);

        region = NativeRegenerationRegion.open(world.level, chunk, origins);

        assertTrue(region.spills().isEmpty());
        verify(world.level, never()).getChunk(anyInt(), anyInt(), any());
        verify(world.level, never()).getChunk(anyInt(), anyInt(), any(), anyBoolean());
    }

    @Test
    public void aPortalIsPlacedByTheChunkOfItsCenter() {
        StructurePiece portal = mock(RuinedPortalPiece.class);
        when(portal.getBoundingBox()).thenReturn(new BoundingBox(14, 0, 3, 21, 9, 8));

        assertEquals(new ChunkPos(1, 0), NativeRegenerationRegion.placedBy(portal, new ChunkPos(0, 0)));
        assertNull(NativeRegenerationRegion.placedBy(portal, new ChunkPos(1, 0)));
        assertNull(NativeRegenerationRegion.placedBy(portal, new ChunkPos(2, 0)));
    }

    @Test
    public void neighboursKeepTheTerrainHeightsOfThePassToThemselves() {
        LevelChunk neighbour = world.load(1, 0);
        region = NativeRegenerationRegion.open(world.level, chunk, origins);
        region.getChunk(1, 0).getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG)
                .update(2, 8, 3, Blocks.STONE.defaultBlockState());

        assertEquals(8, region.getChunk(1, 0).getHeight(Heightmap.Types.WORLD_SURFACE_WG, 2, 3));
        assertFalse(neighbour.hasPrimedHeightmap(Heightmap.Types.WORLD_SURFACE_WG));
    }

    @Test
    public void unloadedNeighboursStayUnloaded() {
        assertFalse(region.hasChunk(1, 0));
        assertNull(region.getChunk(1, 0, ChunkStatus.FULL, false));
        verify(world.level, never()).getChunk(anyInt(), anyInt(), any());
        verify(world.level, never()).getChunk(anyInt(), anyInt(), any(), anyBoolean());
    }

    @Test
    public void aRegionKnowsTheStartsOfItsStructures() {
        Structure structure = mock(Structure.class);
        StructureStart start = mock(StructureStart.class);
        refer(structure, start, 7);

        region = NativeRegenerationRegion.open(world.level, chunk, origins);
        doThrow(new AssertionError("Only the server thread loads chunks."))
                .when(world.level).getChunk(anyInt(), anyInt(), any());

        assertSame(start, region.getChunk(7, 0, ChunkStatus.STRUCTURE_STARTS).getStartForStructure(structure));
        assertEquals(1, region.chunk().getReferencesForStructure(structure).size());
        assertFalse(region.hasChunk(7, 0));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void ticksAndUnfinishedShapesWaitForTheCommit() {
        LevelTicks<Block> running = mock(LevelTicks.class);
        when(world.level.getBlockTicks()).thenReturn(running);
        doReturn(FullChunkStatus.BLOCK_TICKING).when(chunk).getFullStatus();
        doNothing().when(chunk).postProcessGeneration(any());
        region.scheduleTick(INSIDE, Blocks.STONE, 3);
        region.chunk().markPosForPostProcessing(INSIDE);

        verify(running, never()).schedule(any());
        assertNull(chunk.getPostProcessing()[0]);

        region.commitUpdates(chunk);

        verify(running).schedule(argThat(tick -> tick.pos().equals(INSIDE) && tick.type() == Blocks.STONE));
        assertEquals(ShortList.of((short) (3 | 4 << 4 | 5 << 8)), chunk.getPostProcessing()[0]);
        verify(chunk).postProcessGeneration(world.level);
    }

    @Test
    public void shapesOfAChunkThatDoesNotTickAreLeftForLater() {
        doReturn(FullChunkStatus.FULL).when(chunk).getFullStatus();
        region.chunk().markPosForPostProcessing(INSIDE);

        region.commitUpdates(chunk);

        assertEquals(1, chunk.getPostProcessing()[0].size());
        verify(chunk, never()).postProcessGeneration(any());
    }

    private void refer(Structure structure, StructureStart start, int originX) {
        ChunkAccess origin = mock(ChunkAccess.class);
        when(origin.getPos()).thenReturn(new ChunkPos(originX, 0));
        when(origin.getAllStarts()).thenReturn(Map.of(structure, start));
        origins.add(origin);
        chunk.setAllReferences(Map.of(structure, new LongOpenHashSet(List.of(ChunkPos.pack(originX, 0)))));
    }

    private static StructureStart start(StructurePiece... pieces) {
        return new StructureStart(mock(Structure.class), new ChunkPos(7, 0), 0, new PiecesContainer(List.of(pieces)));
    }

    private static StructurePiece feature(int x) {
        PoolElementStructurePiece piece = mock(PoolElementStructurePiece.class);
        when(piece.getElement()).thenReturn(mock(FeaturePoolElement.class));
        when(piece.getBoundingBox()).thenReturn(new BoundingBox(x, 4, 5, x, 4, 5));
        return piece;
    }
}
