package art.arcane.iris.nativegen;

import art.arcane.iris.structure.placement.IrisStructureTerrain;
import art.arcane.volmlib.nativelib.terrain.structure.StructureWater;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureSurfaceFitter.SeaSurface;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureSurfaceFitter;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureTerrainIntegrator;
import art.arcane.volmlib.util.structure.StructureTerrainMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.structures.DesertPyramidStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NativeStructurePostProcessorBeardFittingTest extends NativeSurfaceTerrainSupport {
    @Test
    public void sourceBeardAdjustmentsPrepareOnlyAtTheSurfaceStructuresStep() {
        assertTrue(NativeStructureSurfaceFitter.shouldPrepareSurfaceTerrain(
                TerrainAdjustment.BEARD_THIN, GenerationStep.Decoration.SURFACE_STRUCTURES));
        assertFalse(NativeStructureSurfaceFitter.shouldPrepareSurfaceTerrain(
                TerrainAdjustment.BEARD_BOX, GenerationStep.Decoration.FLUID_SPRINGS));
        assertFalse(NativeStructureSurfaceFitter.shouldPrepareSurfaceTerrain(
                TerrainAdjustment.BEARD_THIN, GenerationStep.Decoration.UNDERGROUND_STRUCTURES));
        assertFalse(NativeStructureSurfaceFitter.shouldPrepareSurfaceTerrain(
                TerrainAdjustment.BEARD_BOX, GenerationStep.Decoration.UNDERGROUND_DECORATION));
        assertFalse(NativeStructureSurfaceFitter.shouldPrepareSurfaceTerrain(
                TerrainAdjustment.BEARD_THIN, GenerationStep.Decoration.STRONGHOLDS));
    }

    @Test
    public void nonBeardAdjustmentsDoNotPrepareSurfaceTerrain() {
        assertFalse(NativeStructureSurfaceFitter.shouldPrepareSurfaceTerrain(
                TerrainAdjustment.BURY, GenerationStep.Decoration.SURFACE_STRUCTURES));
        assertFalse(NativeStructureSurfaceFitter.shouldPrepareSurfaceTerrain(
                TerrainAdjustment.ENCAPSULATE, GenerationStep.Decoration.SURFACE_STRUCTURES));
        assertFalse(NativeStructureSurfaceFitter.shouldPrepareSurfaceTerrain(
                TerrainAdjustment.NONE, GenerationStep.Decoration.FLUID_SPRINGS));
    }

    @Test
    public void shallowUndergroundBeardBoxDoesNotMutateTheTopSurface() throws Exception {
        PoolElementStructurePiece piece = rigidTemplatePiece(
                new InlineSinglePoolElement(template(List.of(
                        block(0, 1, 0, Blocks.DEEPSLATE_BRICKS.defaultBlockState())))),
                new BoundingBox(0, 67, 0, 0, 74, 0), 1, Rotation.NONE);
        Structure structure = new DesertPyramidStructure(
                new Structure.StructureSettings(
                        HolderSet.empty(), Map.of(),
                        GenerationStep.Decoration.UNDERGROUND_DECORATION,
                        TerrainAdjustment.BEARD_BOX));
        StructureStart start = new StructureStart(
                structure, new ChunkPos(0, 0), 0,
                new PiecesContainer(List.of(piece)));
        BoundingBox area = new BoundingBox(0, 48, 0, 0, 80, 0);
        Map<BlockPos, BlockState> blocks = flatTerrain(area, 64);
        Map<BlockPos, BlockState> before = new HashMap<>(blocks);

        NativeStructureSurfaceFitter.prepareSurfaceStructures(
                world(blocks), area, List.of(surfaceTarget(start)),
                (x, z) -> 64, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);

        assertEquals(before, blocks);
    }

    @Test
    public void explicitTerrainOverrideDisablesSourceBeardFitting() {
        StructureStart start = desertStart(TerrainAdjustment.BEARD_BOX);

        assertTrue(NativeStructureSurfaceFitter.requiresSurfaceTerrain(
                new NativeStructureTerrainIntegrator.TerrainTarget(
                        "test:beard_box", start,
                        new IrisStructureTerrain().setMode(StructureTerrainMode.SOURCE))));
        assertFalse(NativeStructureSurfaceFitter.requiresSurfaceTerrain(
                new NativeStructureTerrainIntegrator.TerrainTarget(
                        "test:beard_box", start,
                        new IrisStructureTerrain().setMode(StructureTerrainMode.PRESERVE))));
    }

    @Test
    public void explicitVacuumUsesIndependentTerrainFittingWithoutAuthoredAdaptation() {
        StructureStart none = desertStart(TerrainAdjustment.NONE);
        StructureStart box = desertStart(TerrainAdjustment.BEARD_BOX);
        NativeStructureTerrainIntegrator.TerrainTarget sourceNone =
                new NativeStructureTerrainIntegrator.TerrainTarget(
                        "test:none", none,
                        new IrisStructureTerrain().setMode(StructureTerrainMode.SOURCE));
        NativeStructureTerrainIntegrator.TerrainTarget vacuumNone =
                new NativeStructureTerrainIntegrator.TerrainTarget(
                        "test:none", none,
                        new IrisStructureTerrain().setMode(StructureTerrainMode.VACUUM));
        NativeStructureTerrainIntegrator.TerrainTarget vacuumBox =
                new NativeStructureTerrainIntegrator.TerrainTarget(
                        "test:box", box,
                        new IrisStructureTerrain().setMode(StructureTerrainMode.VACUUM));

        assertFalse(NativeStructureSurfaceFitter.requiresSurfaceTerrain(sourceNone));
        assertTrue(NativeStructureSurfaceFitter.requiresSurfaceTerrain(vacuumNone));
        assertTrue(NativeStructureSurfaceFitter.requiresSurfaceTerrain(vacuumBox));
        assertFalse(NativeStructureTerrainIntegrator.clearsLegacyTemplateAir(
                none, vacuumNone.terrain()));
    }

    @Test
    public void sourceSurfaceAnchorMeetsOneBlockBelowTheAuthoredGroundPlane() {
        BoundingBox bounds = new BoundingBox(0, 64, 0, 4, 90, 4);
        NativeStructureSurfaceFitter.SurfaceAnchor anchor =
                NativeStructureSurfaceFitter.surfaceAnchor(bounds, 68, 2);

        assertEquals(67, anchor.meetY());
        assertEquals(0, anchor.minX());
        assertEquals(4, anchor.maxX());
        assertEquals(0, anchor.minZ());
        assertEquals(4, anchor.maxZ());
    }

    @Test
    public void rigidFootprintsBoundTerrainAcrossGapsLargerThanTheBeardKernel() {
        NativeStructureSurfaceFitter.SurfaceAnchor rigid = anchor(72, 2);
        NativeStructureSurfaceFitter.SurfaceAnchor junction = anchor(72, 1);

        assertEquals(46, NativeStructureSurfaceFitter.resolveSurfaceTarget(
                List.of(rigid), 2, 2, 40));
        assertEquals(46, NativeStructureSurfaceFitter.resolveSurfaceTarget(
                List.of(junction), 2, 2, 40));
    }

    @Test
    public void beardSkirtBoundsAndGradesUpwardAndDownwardSymmetrically() {
        int originalY = 64;
        NativeStructureSurfaceFitter.SurfaceAnchor high = anchor(96, 2);
        NativeStructureSurfaceFitter.SurfaceAnchor low = anchor(32, 2);
        int[] raised = new int[13];
        int[] lowered = new int[13];
        for (int outset = 0; outset <= 12; outset++) {
            int x = 4 + outset;
            raised[outset] = NativeStructureSurfaceFitter.resolveSurfaceTarget(
                    List.of(high), x, 2, originalY);
            lowered[outset] = NativeStructureSurfaceFitter.resolveSurfaceTarget(
                    List.of(low), x, 2, originalY);
        }

        assertArrayEquals(
                new int[]{70, 69, 68, 67, 67, 66, 66, 65, 65, 64, 64, 64, 64},
                raised);
        assertArrayEquals(
                new int[]{58, 59, 60, 61, 61, 62, 62, 63, 63, 64, 64, 64, 64},
                lowered);
        for (int outset = 0; outset <= 12; outset++) {
            assertEquals(raised[outset] - originalY, originalY - lowered[outset]);
        }
    }

    @Test
    public void projectedCenterAndRigidChildrenUseProcessedFoundationCells() throws Exception {
        Structure structure = new DesertPyramidStructure(
                new Structure.StructureSettings(
                        HolderSet.empty(), Map.of(),
                        GenerationStep.Decoration.SURFACE_STRUCTURES,
                        TerrainAdjustment.BEARD_BOX));
        PoolElementStructurePiece center = rigidTemplatePiece(
                new InlineSinglePoolElement(template(List.of(
                        block(1, 1, 1, Blocks.COBBLESTONE.defaultBlockState())))),
                new BoundingBox(0, 71, 0, 3, 80, 3), 1, Rotation.NONE);
        PoolElementStructurePiece child = rigidTemplatePiece(
                new InlineSinglePoolElement(template(List.of(
                        block(1, 7, 1, Blocks.COBBLESTONE.defaultBlockState())))),
                new BoundingBox(10, 65, 0, 13, 76, 3), 7, Rotation.NONE);
        StructureStart start = new StructureStart(
                structure, new ChunkPos(0, 0), 0,
                new PiecesContainer(List.of(center, child)));
        BoundingBox area = new BoundingBox(0, 60, 0, 15, 90, 15);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                put(blocks, x, 64, z, Blocks.DIRT.defaultBlockState());
                put(blocks, x, 65, z, Blocks.GRASS_BLOCK.defaultBlockState());
            }
        }

        List<NativeStructureTerrainIntegrator.TerrainTarget> targets = List.of(
                new NativeStructureTerrainIntegrator.TerrainTarget(
                        "nova_structures:tavern_oak", start,
                        new IrisStructureTerrain().setMode(StructureTerrainMode.SOURCE)));
        NativeStructureSurfaceFitter.prepareSurfaceStructures(
                world(blocks), area, targets,
                (x, z) -> 65, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);

        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 1, 71, 1));
        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 11, 71, 1));
        assertEquals(Blocks.DIRT.defaultBlockState(), state(blocks, 11, 70, 1));
        assertEquals(Blocks.STONE.defaultBlockState(), state(blocks, 2, 65, 2));
        assertEquals(Blocks.STONE.defaultBlockState(), state(blocks, 12, 65, 2));
    }

    @Test
    public void sparseRigidFootprintsIgnoreAirAndSolidsAboveTheGroundPlane() throws Exception {
        StructureTemplate sparseTemplate = template(List.of(
                block(0, 1, 0, Blocks.COBBLESTONE.defaultBlockState()),
                block(15, 1, 0, Blocks.AIR.defaultBlockState()),
                block(30, 5, 0, Blocks.STONE.defaultBlockState())));
        PoolElementStructurePiece piece = rigidTemplatePiece(
                new InlineSinglePoolElement(sparseTemplate),
                new BoundingBox(0, 68, 0, 30, 76, 0), 1, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(
                List.of(piece), TerrainAdjustment.BEARD_THIN);
        BoundingBox area = new BoundingBox(0, 52, 0, 30, 80, 0);
        Map<BlockPos, BlockState> blocks = flatTerrain(area, 64);

        NativeStructureSurfaceFitter.prepareSurfaceStructures(
                world(blocks), area, List.of(surfaceTarget(start)),
                (x, z) -> 64, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);

        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 0, 68, 0));
        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 15, 64, 0));
        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 30, 64, 0));
    }

    @Test
    public void extremeRigidFoundationGapDoesNotCreateATerrainPillar() throws Exception {
        StructureTemplate template = template(List.of(
                block(0, 1, 0, Blocks.COBBLESTONE.defaultBlockState())));
        PoolElementStructurePiece piece = rigidTemplatePiece(
                new InlineSinglePoolElement(template),
                new BoundingBox(0, 90, 0, 0, 96, 0), 1, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(
                List.of(piece), TerrainAdjustment.BEARD_THIN);
        BoundingBox area = new BoundingBox(0, 30, 0, 0, 100, 0);
        Map<BlockPos, BlockState> blocks = flatTerrain(area, 40);

        NativeStructureSurfaceFitter.prepareSurfaceStructures(
                world(blocks), area, List.of(surfaceTarget(start)),
                (x, z) -> 40, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);

        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 0, 46, 0));
        assertEquals(Blocks.AIR.defaultBlockState(), state(blocks, 0, 47, 0));
        assertEquals(Blocks.AIR.defaultBlockState(), state(blocks, 0, 89, 0));
    }

    @Test
    public void terrainMatchingFootprintsFollowProcessedLowestSolidColumns() throws Exception {
        StructureTemplate pathTemplate = template(List.of(
                block(0, 0, 0, Blocks.AIR.defaultBlockState()),
                block(0, 2, 0, Blocks.DIRT.defaultBlockState()),
                block(15, 0, 0, Blocks.AIR.defaultBlockState()),
                block(30, 0, 0, Blocks.DIRT.defaultBlockState()),
                block(45, 0, 0, Blocks.DANDELION.defaultBlockState())));
        InlineSinglePoolElement element = new InlineSinglePoolElement(
                pathTemplate, List.of(), StructureTemplatePool.Projection.TERRAIN_MATCHING);
        PoolElementStructurePiece piece = rigidTemplatePiece(
                element, new BoundingBox(0, 68, 0, 45, 74, 0), 1, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(
                List.of(piece), TerrainAdjustment.BEARD_THIN);
        BoundingBox area = new BoundingBox(0, 52, 0, 45, 76, 0);
        Map<BlockPos, BlockState> blocks = flatTerrain(area, 64);
        blocks.remove(new BlockPos(0, 63, 0));
        blocks.remove(new BlockPos(0, 64, 0));
        put(blocks, 0, 59, 0, Blocks.DIRT.defaultBlockState());
        put(blocks, 0, 60, 0, Blocks.GRASS_BLOCK.defaultBlockState());
        put(blocks, 30, 71, 0, Blocks.DIRT.defaultBlockState());
        put(blocks, 30, 72, 0, Blocks.GRASS_BLOCK.defaultBlockState());

        NativeStructureSurfaceFitter.prepareSurfaceStructures(
                world(blocks), area, List.of(surfaceTarget(start)),
                (x, z) -> x == 0 ? 60 : x == 30 ? 72 : 64, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);

        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 0, 61, 0));
        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 30, 71, 0));
        assertEquals(Blocks.AIR.defaultBlockState(), state(blocks, 30, 72, 0));
        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 15, 64, 0));
        assertEquals(Blocks.AIR.defaultBlockState(), state(blocks, 15, 65, 0));
        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 45, 64, 0));
        assertEquals(Blocks.AIR.defaultBlockState(), state(blocks, 45, 65, 0));
    }
}
