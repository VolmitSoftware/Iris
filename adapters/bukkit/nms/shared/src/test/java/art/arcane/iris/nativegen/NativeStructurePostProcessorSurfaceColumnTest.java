package art.arcane.iris.nativegen;

import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureSurfaceFitter.SeaSurface;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureSurfaceFitter;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureVegetationClearer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class NativeStructurePostProcessorSurfaceColumnTest extends NativeSurfaceTerrainSupport {
    @Test
    public void surfaceColumnsMutateTerrainAndRemoveUnsupportedDecoration() {
        Map<BlockPos, BlockState> lowered = new HashMap<>();
        put(lowered, 0, 61, 0, Blocks.STONE.defaultBlockState());
        put(lowered, 0, 62, 0, Blocks.DIRT.defaultBlockState());
        put(lowered, 0, 63, 0, Blocks.DIRT.defaultBlockState());
        put(lowered, 0, 64, 0, Blocks.GRASS_BLOCK.defaultBlockState());
        put(lowered, 0, 65, 0, Blocks.DANDELION.defaultBlockState());

        NativeStructureSurfaceFitter.applySurfaceColumn(
                world(lowered), new BlockPos.MutableBlockPos(),
                0, 0, 64, 62, -64, 319, false, SeaSurface.NONE, PlainSurfaceStrata.STRATA);

        assertEquals(Blocks.DIRT.defaultBlockState(), state(lowered, 0, 61, 0));
        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(lowered, 0, 62, 0));
        assertEquals(Blocks.AIR.defaultBlockState(), state(lowered, 0, 63, 0));
        assertEquals(Blocks.AIR.defaultBlockState(), state(lowered, 0, 64, 0));
        assertEquals(Blocks.AIR.defaultBlockState(), state(lowered, 0, 65, 0));

        Map<BlockPos, BlockState> raised = new HashMap<>();
        put(raised, 0, 63, 0, Blocks.DIRT.defaultBlockState());
        put(raised, 0, 64, 0, Blocks.GRASS_BLOCK.defaultBlockState());
        put(raised, 0, 65, 0, Blocks.DANDELION.defaultBlockState());

        NativeStructureSurfaceFitter.applySurfaceColumn(
                world(raised), new BlockPos.MutableBlockPos(),
                0, 0, 64, 68, -64, 319, false, SeaSurface.NONE, PlainSurfaceStrata.STRATA);

        assertEquals(Blocks.STONE.defaultBlockState(), state(raised, 0, 65, 0));
        assertEquals(Blocks.DIRT.defaultBlockState(), state(raised, 0, 66, 0));
        assertEquals(Blocks.DIRT.defaultBlockState(), state(raised, 0, 67, 0));
        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(raised, 0, 68, 0));
    }

    @Test
    public void loweredSnowSurfaceRemovesSolidSlabDecoration() {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (int y = 82; y < 99; y++) {
            put(blocks, 0, y, 0, Blocks.STONE.defaultBlockState());
        }
        put(blocks, 0, 99, 0, Blocks.SNOW_BLOCK.defaultBlockState());
        put(blocks, 0, 100, 0, Blocks.COBBLESTONE_SLAB.defaultBlockState());

        NativeStructureSurfaceFitter.applySurfaceColumn(
                world(blocks), new BlockPos.MutableBlockPos(),
                0, 0, 99, 83, -64, 319, false, SeaSurface.NONE, PlainSurfaceStrata.STRATA);

        assertEquals(Blocks.DIRT.defaultBlockState(), state(blocks, 0, 82, 0));
        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 0, 83, 0));
        for (int y = 84; y <= 100; y++) {
            assertEquals(Blocks.AIR.defaultBlockState(), state(blocks, 0, y, 0));
        }
    }

    @Test
    public void loweredSurfaceRemovesStackedSolidDecorationUntilAir() {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        put(blocks, 0, 62, 0, Blocks.DIRT.defaultBlockState());
        put(blocks, 0, 63, 0, Blocks.DIRT.defaultBlockState());
        put(blocks, 0, 64, 0, Blocks.GRASS_BLOCK.defaultBlockState());
        put(blocks, 0, 65, 0, Blocks.COBBLESTONE.defaultBlockState());
        put(blocks, 0, 66, 0, Blocks.COBBLESTONE_STAIRS.defaultBlockState());
        put(blocks, 0, 67, 0, Blocks.COBBLESTONE_WALL.defaultBlockState());
        put(blocks, 0, 69, 0, Blocks.STONE.defaultBlockState());

        NativeStructureSurfaceFitter.applySurfaceColumn(
                world(blocks), new BlockPos.MutableBlockPos(),
                0, 0, 64, 62, -64, 319, false, SeaSurface.NONE, PlainSurfaceStrata.STRATA);

        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 0, 62, 0));
        for (int y = 63; y <= 68; y++) {
            assertEquals(Blocks.AIR.defaultBlockState(), state(blocks, 0, y, 0));
        }
        assertEquals(Blocks.STONE.defaultBlockState(), state(blocks, 0, 69, 0));
    }

    @Test
    public void loweredSurfacePreservesTreeDecorationBoundary() {
        for (BlockState tree : List.of(Blocks.OAK_LOG.defaultBlockState(), Blocks.OAK_LEAVES.defaultBlockState())) {
            Map<BlockPos, BlockState> blocks = new HashMap<>();
            put(blocks, 0, 62, 0, Blocks.DIRT.defaultBlockState());
            put(blocks, 0, 63, 0, Blocks.DIRT.defaultBlockState());
            put(blocks, 0, 64, 0, Blocks.GRASS_BLOCK.defaultBlockState());
            put(blocks, 0, 65, 0, Blocks.COBBLESTONE_SLAB.defaultBlockState());
            put(blocks, 0, 66, 0, tree);
            put(blocks, 0, 67, 0, Blocks.STONE.defaultBlockState());

            NativeStructureSurfaceFitter.applySurfaceColumn(
                    world(blocks), new BlockPos.MutableBlockPos(),
                    0, 0, 64, 62, -64, 319, false, SeaSurface.NONE, PlainSurfaceStrata.STRATA);

            assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 0, 62, 0));
            for (int y = 63; y <= 65; y++) {
                assertEquals(Blocks.AIR.defaultBlockState(), state(blocks, 0, y, 0));
            }
            assertEquals(tree, state(blocks, 0, 66, 0));
            assertEquals(Blocks.STONE.defaultBlockState(), state(blocks, 0, 67, 0));
        }
    }

    @Test
    public void rigidSurfaceBaseClosesAOneBlockSubsurfaceGap() {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        put(blocks, 0, 62, 0, Blocks.STONE.defaultBlockState());
        put(blocks, 0, 64, 0, Blocks.GRASS_BLOCK.defaultBlockState());

        NativeStructureSurfaceFitter.applySurfaceColumn(
                world(blocks), new BlockPos.MutableBlockPos(),
                0, 0, 64, 64, -64, 319, true, SeaSurface.NONE, PlainSurfaceStrata.STRATA);

        assertEquals(Blocks.DIRT.defaultBlockState(), state(blocks, 0, 63, 0));
        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 0, 64, 0));
    }

    @Test
    public void rigidSurfaceBaseReconstructsAMissingMeetLayer() {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        put(blocks, 0, 62, 0, Blocks.STONE.defaultBlockState());

        NativeStructureSurfaceFitter.applySurfaceColumn(
                world(blocks), new BlockPos.MutableBlockPos(),
                0, 0, 64, 64, -64, 319, true, SeaSurface.NONE, PlainSurfaceStrata.STRATA);

        assertEquals(Blocks.DIRT.defaultBlockState(), state(blocks, 0, 63, 0));
        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 0, 64, 0));
    }

    @Test
    public void rigidSurfaceBaseReconstructsAMissingMeetLayerAtTheWorldFloor() {
        Map<BlockPos, BlockState> blocks = new HashMap<>();

        NativeStructureSurfaceFitter.applySurfaceColumn(
                world(blocks), new BlockPos.MutableBlockPos(),
                0, 0, -64, -64, -64, 319, true, SeaSurface.NONE, PlainSurfaceStrata.STRATA);

        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 0, -64, 0));
    }

    @Test
    public void raisedSurfaceTerrainDoesNotSliceTreeBlocks() {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        BlockState log = Blocks.OAK_LOG.defaultBlockState();
        BlockState leaves = Blocks.OAK_LEAVES.defaultBlockState();
        put(blocks, 0, 63, 0, Blocks.DIRT.defaultBlockState());
        put(blocks, 0, 64, 0, Blocks.GRASS_BLOCK.defaultBlockState());
        put(blocks, 0, 66, 0, log);
        put(blocks, 0, 68, 0, leaves);

        NativeStructureSurfaceFitter.applySurfaceColumn(
                world(blocks), new BlockPos.MutableBlockPos(),
                0, 0, 64, 68, -64, 319, false, SeaSurface.NONE, PlainSurfaceStrata.STRATA);

        assertEquals(log, state(blocks, 0, 66, 0));
        assertEquals(leaves, state(blocks, 0, 68, 0));
    }

    @Test
    public void clearedIntersectingTreeCellsBecomeRaisedTerrainSupport() {
        ProtoChunk chunk = new ProtoChunk(
                new ChunkPos(0, 0), UpgradeData.EMPTY,
                LevelHeightAccessor.create(-64, 384), containerFactory(), null);
        write(chunk, 0, 63, 0, Blocks.DIRT.defaultBlockState());
        write(chunk, 0, 64, 0, Blocks.GRASS_BLOCK.defaultBlockState());
        write(chunk, 0, 66, 0, Blocks.OAK_LOG.defaultBlockState());
        write(chunk, 0, 68, 0, Blocks.OAK_LEAVES.defaultBlockState());
        WorldGenLevel world = world(chunk);
        BoundingBox area = new BoundingBox(0, 63, 0, 0, 68, 0);

        NativeStructureVegetationClearer.clearIntersectingVegetation(
                world, chunk, area, List.of(desertStart()));
        NativeStructureSurfaceFitter.applySurfaceColumn(
                world, new BlockPos.MutableBlockPos(),
                0, 0, 64, 68, -64, 319, false, SeaSurface.NONE, PlainSurfaceStrata.STRATA);

        assertEquals(Blocks.STONE.defaultBlockState(), chunk.getBlockState(new BlockPos(0, 65, 0)));
        assertEquals(Blocks.DIRT.defaultBlockState(), chunk.getBlockState(new BlockPos(0, 66, 0)));
        assertEquals(Blocks.DIRT.defaultBlockState(), chunk.getBlockState(new BlockPos(0, 67, 0)));
        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), chunk.getBlockState(new BlockPos(0, 68, 0)));
    }

    @Test
    public void loweredFluidColumnsRemainFluidFilled() {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        put(blocks, 0, 62, 0, Blocks.DIRT.defaultBlockState());
        put(blocks, 0, 63, 0, Blocks.DIRT.defaultBlockState());
        put(blocks, 0, 64, 0, Blocks.GRAVEL.defaultBlockState());
        put(blocks, 0, 65, 0, Blocks.WATER.defaultBlockState());

        NativeStructureSurfaceFitter.applySurfaceColumn(
                world(blocks), new BlockPos.MutableBlockPos(),
                0, 0, 64, 62, -64, 319, false, SeaSurface.NONE, PlainSurfaceStrata.STRATA);

        assertEquals(Blocks.WATER.defaultBlockState(), state(blocks, 0, 63, 0));
        assertEquals(Blocks.WATER.defaultBlockState(), state(blocks, 0, 64, 0));
        assertEquals(Blocks.WATER.defaultBlockState(), state(blocks, 0, 65, 0));
        assertEquals("a surface under the fluid takes submerged soil", Blocks.DIRT.defaultBlockState(), state(blocks, 0, 62, 0));
    }
}
