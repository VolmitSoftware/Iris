package art.arcane.iris.nativegen;

import art.arcane.volmlib.nativelib.terrain.structure.StructureWater;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureSurfaceFitter.SeaSurface;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureSurfaceFitter;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureSurfaceSupportBuilder;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureTerrainIntegrator;
import art.arcane.volmlib.util.structure.StructureTerrainMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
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
import net.minecraft.world.level.levelgen.structure.pools.ListPoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.structures.DesertPyramidStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class NativeStructurePostProcessorSurfaceSupportTest extends NativeSurfaceTerrainSupport {
    @Test
    public void surfaceAnchorCapsInsideAndIsUnchangedAtRadius() {
        NativeStructureSurfaceFitter.SurfaceAnchor anchor = anchor(72, 2);

        assertEquals(70, NativeStructureSurfaceFitter.resolveSurfaceTarget(
                List.of(anchor), 2, 2, 64));
        assertEquals(64, NativeStructureSurfaceFitter.resolveSurfaceTarget(
                List.of(anchor), 16, 2, 64));
        assertEquals(64, NativeStructureSurfaceFitter.resolveSurfaceTarget(
                List.of(anchor), 17, 2, 64));
    }

    @Test
    public void surfaceAnchorRaisesAndLowersThroughTheTaper() {
        NativeStructureSurfaceFitter.SurfaceAnchor raised = anchor(68, 2);
        NativeStructureSurfaceFitter.SurfaceAnchor lowered = anchor(64, 2);

        assertEquals(65, NativeStructureSurfaceFitter.resolveSurfaceTarget(
                List.of(raised), 10, 2, 64));
        assertEquals(67, NativeStructureSurfaceFitter.resolveSurfaceTarget(
                List.of(lowered), 10, 2, 68));
    }

    @Test
    public void containingRigidFloorsHaveDeterministicPriority() {
        NativeStructureSurfaceFitter.SurfaceAnchor rigid = anchor(70, 2);
        NativeStructureSurfaceFitter.SurfaceAnchor junction = anchor(74, 1);

        assertEquals(70, NativeStructureSurfaceFitter.resolveSurfaceTarget(
                List.of(rigid, junction), 2, 2, 64));
        assertEquals(70, NativeStructureSurfaceFitter.resolveSurfaceTarget(
                List.of(junction, rigid), 2, 2, 64));

        NativeStructureSurfaceFitter.SurfaceAnchor weakTie = anchor(58, 1);
        NativeStructureSurfaceFitter.SurfaceAnchor strongTie = anchor(70, 2);
        assertEquals(70, NativeStructureSurfaceFitter.resolveSurfaceTarget(
                List.of(weakTie, strongTie), 2, 2, 64));
        assertEquals(70, NativeStructureSurfaceFitter.resolveSurfaceTarget(
                List.of(strongTie, weakTie), 2, 2, 64));
    }

    @Test
    public void postClearSupportUsesUpperOccupancyOverLowerLegacyAir() throws Exception {
        StructureTemplate lowerTemplate = template(List.of(
                block(0, 0, 0, Blocks.AIR.defaultBlockState()),
                block(1, 0, 0, Blocks.AIR.defaultBlockState())));
        StructureTemplate upperTemplate = template(List.of(
                block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState()),
                block(1, 0, 0, Blocks.COBBLESTONE.defaultBlockState())));
        PoolElementStructurePiece lower = rigidTemplatePiece(
                new InlineLegacyPoolElement(lowerTemplate),
                new BoundingBox(0, 62, 0, 1, 65, 0), 1, Rotation.NONE);
        PoolElementStructurePiece upper = rigidTemplatePiece(
                new InlineLegacyPoolElement(upperTemplate),
                new BoundingBox(0, 64, 0, 1, 70, 0), 1, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(List.of(lower, upper));
        BoundingBox area = new BoundingBox(0, 58, 0, 1, 72, 0);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (int x = 0; x <= 1; x++) {
            put(blocks, x, 61, 0, Blocks.DIRT.defaultBlockState());
            put(blocks, x, 62, 0, Blocks.GRASS_BLOCK.defaultBlockState());
        }
        put(blocks, 1, 63, 0, Blocks.DIRT.defaultBlockState());

        Set<Long> written = NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                world(blocks), area, List.of(surfaceTarget(start)),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager);

        assertEquals(Set.of(BlockPos.asLong(0, 63, 0)), written);
        assertEquals(Blocks.DIRT.defaultBlockState(), state(blocks, 0, 63, 0));
        assertEquals(Blocks.DIRT.defaultBlockState(), state(blocks, 1, 63, 0));
    }

    @Test
    public void rotatedLowestAuthoredVoidFluidAirAndJigsawColumnsRemainOpen() throws Exception {
        List<StructureTemplate.StructureBlockInfo> upperBlocks = new ArrayList<>();
        upperBlocks.add(block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState()));
        upperBlocks.add(block(1, 0, 0, Blocks.AIR.defaultBlockState()));
        upperBlocks.add(block(2, 0, 0, Blocks.STRUCTURE_VOID.defaultBlockState()));
        upperBlocks.add(block(3, 0, 0, Blocks.WATER.defaultBlockState()));
        upperBlocks.add(block(4, 0, 0, Blocks.JIGSAW.defaultBlockState()));
        for (int x = 1; x <= 4; x++) {
            upperBlocks.add(block(x, 1, 0, Blocks.STONE.defaultBlockState()));
        }
        StructureTemplate upperTemplate = template(upperBlocks);
        PoolElementStructurePiece lower = rigidTemplatePiece(
                new InlineLegacyPoolElement(template(List.of(
                        block(0, 0, 0, Blocks.AIR.defaultBlockState())))),
                new BoundingBox(10, 62, 10, 10, 65, 14), 1, Rotation.NONE);
        PoolElementStructurePiece upper = rigidTemplatePiece(
                new InlineSinglePoolElement(upperTemplate),
                new BoundingBox(10, 64, 10, 10, 70, 14), 1,
                Rotation.CLOCKWISE_90);
        StructureStart start = rigidSurfaceStart(List.of(lower, upper));
        BoundingBox area = new BoundingBox(10, 58, 10, 10, 72, 14);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (int z = 10; z <= 14; z++) {
            put(blocks, 10, 61, z, Blocks.DIRT.defaultBlockState());
            put(blocks, 10, 62, z, Blocks.GRASS_BLOCK.defaultBlockState());
        }

        Set<Long> written = NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                world(blocks), area, List.of(surfaceTarget(start)),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager);

        StructurePlaceSettings settings = new StructurePlaceSettings()
                .setRotation(Rotation.CLOCKWISE_90);
        BlockPos origin = upper.getPosition();
        BlockPos supportedBase = origin.offset(
                StructureTemplate.calculateRelativePosition(settings, BlockPos.ZERO));
        assertEquals(Set.of(supportedBase.below().asLong()), written);
        assertEquals(Blocks.DIRT.defaultBlockState(), state(
                blocks, supportedBase.getX(), supportedBase.getY() - 1, supportedBase.getZ()));
        for (int localX = 1; localX <= 4; localX++) {
            BlockPos vetoedBase = origin.offset(StructureTemplate.calculateRelativePosition(
                    settings, new BlockPos(localX, 0, 0)));
            assertEquals(Blocks.AIR.defaultBlockState(), state(
                    blocks, vetoedBase.getX(), vetoedBase.getY() - 1, vetoedBase.getZ()));
        }
    }

    @Test
    public void listElementsUseDeclaredOverlayOrderForLowestAuthoredCells() throws Exception {
        InlineLegacyPoolElement legacy = new InlineLegacyPoolElement(template(List.of(
                block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState()),
                block(1, 0, 0, Blocks.COBBLESTONE.defaultBlockState()))));
        InlineSinglePoolElement single = new InlineSinglePoolElement(template(List.of(
                block(0, 0, 0, Blocks.AIR.defaultBlockState()),
                block(1, 0, 0, Blocks.STONE.defaultBlockState()))));
        ListPoolElement list = new ListPoolElement(
                List.of(legacy, single), StructureTemplatePool.Projection.RIGID);
        PoolElementStructurePiece lower = rigidTemplatePiece(
                new InlineLegacyPoolElement(template(List.of(
                        block(0, 0, 0, Blocks.AIR.defaultBlockState())))),
                new BoundingBox(0, 62, 0, 1, 65, 0), 1, Rotation.NONE);
        PoolElementStructurePiece upper = rigidTemplatePiece(
                list, new BoundingBox(0, 64, 0, 1, 70, 0), 1, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(List.of(lower, upper));
        BoundingBox area = new BoundingBox(0, 58, 0, 1, 72, 0);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (int x = 0; x <= 1; x++) {
            put(blocks, x, 61, 0, Blocks.DIRT.defaultBlockState());
            put(blocks, x, 62, 0, Blocks.GRASS_BLOCK.defaultBlockState());
        }

        Set<Long> written = NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                world(blocks), area, List.of(surfaceTarget(start)),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager);

        assertEquals(Set.of(BlockPos.asLong(1, 63, 0)), written);
        assertEquals(Blocks.AIR.defaultBlockState(), state(blocks, 0, 63, 0));
        assertEquals(Blocks.DIRT.defaultBlockState(), state(blocks, 1, 63, 0));
    }

    @Test
    public void surfaceSupportIsChunkClippedAndStableAcrossSplitAreas() throws Exception {
        StructureTemplate upperTemplate = template(List.of(
                block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState()),
                block(1, 0, 0, Blocks.COBBLESTONE.defaultBlockState())));
        PoolElementStructurePiece lower = rigidTemplatePiece(
                new InlineLegacyPoolElement(template(List.of(
                        block(0, 0, 0, Blocks.AIR.defaultBlockState())))),
                new BoundingBox(15, 62, 0, 16, 65, 0), 1, Rotation.NONE);
        PoolElementStructurePiece upper = rigidTemplatePiece(
                new InlineSinglePoolElement(upperTemplate),
                new BoundingBox(15, 64, 0, 16, 70, 0), 1, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(List.of(lower, upper));
        BoundingBox wideArea = new BoundingBox(0, 58, 0, 31, 72, 15);
        BoundingBox westArea = new BoundingBox(0, 58, 0, 15, 72, 15);
        BoundingBox eastArea = new BoundingBox(16, 58, 0, 31, 72, 15);
        Map<BlockPos, BlockState> wideBlocks = supportTerrain(15, 16);
        Map<BlockPos, BlockState> splitBlocks = supportTerrain(15, 16);

        Set<Long> wide = NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                world(wideBlocks), wideArea, List.of(surfaceTarget(start)),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager);
        Set<Long> split = new HashSet<>(
                NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                        world(splitBlocks), westArea, List.of(surfaceTarget(start)),
                        NativeSurfaceTerrainSupport::forbiddenTemplateManager));
        assertEquals(Blocks.AIR.defaultBlockState(), state(splitBlocks, 16, 63, 0));
        split.addAll(NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                world(splitBlocks), eastArea, List.of(surfaceTarget(start)),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager));

        assertEquals(Set.of(
                BlockPos.asLong(15, 63, 0), BlockPos.asLong(16, 63, 0)), wide);
        assertEquals(wide, split);
        assertEquals(wideBlocks, splitBlocks);
    }

    @Test
    public void supportNeverPairsRigidAnchorsAcrossStarts() throws Exception {
        PoolElementStructurePiece lower = rigidTemplatePiece(
                new InlineLegacyPoolElement(template(List.of(
                        block(0, 0, 0, Blocks.AIR.defaultBlockState())))),
                new BoundingBox(0, 62, 0, 0, 65, 0), 1, Rotation.NONE);
        PoolElementStructurePiece upper = rigidTemplatePiece(
                new InlineSinglePoolElement(template(List.of(
                        block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState())))),
                new BoundingBox(0, 64, 0, 0, 70, 0), 1, Rotation.NONE);
        StructureStart lowerStart = rigidSurfaceStart(List.of(lower));
        StructureStart upperStart = rigidSurfaceStart(List.of(upper));
        BoundingBox area = new BoundingBox(0, 58, 0, 0, 72, 0);
        Map<BlockPos, BlockState> blocks = supportTerrain(0, 0);

        assertTrue(NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                world(blocks), area, List.of(surfaceTarget(lowerStart)),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager).isEmpty());
        assertTrue(NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                world(blocks), area, List.of(surfaceTarget(upperStart)),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager).isEmpty());
        assertEquals(Blocks.AIR.defaultBlockState(), state(blocks, 0, 63, 0));
    }

    @Test
    public void vacuumSupportsUnauthoredTerrainModesButLongMeetGapsRemainOpen() throws Exception {
        StructureTemplate upperTemplate = template(List.of(
                block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState())));
        PoolElementStructurePiece lower = rigidTemplatePiece(
                new InlineLegacyPoolElement(template(List.of(
                        block(0, 0, 0, Blocks.AIR.defaultBlockState())))),
                new BoundingBox(0, 62, 0, 0, 65, 0), 1, Rotation.NONE);
        PoolElementStructurePiece upper = rigidTemplatePiece(
                new InlineSinglePoolElement(upperTemplate),
                new BoundingBox(0, 64, 0, 0, 70, 0), 1, Rotation.NONE);
        StructureStart vacuumStart = rigidSurfaceStart(
                List.of(lower, upper), TerrainAdjustment.NONE);
        BoundingBox area = new BoundingBox(0, 58, 0, 0, 72, 0);
        Map<BlockPos, BlockState> vacuumBlocks = supportTerrain(0, 0);

        Set<Long> vacuumWritten = NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                world(vacuumBlocks), area,
                List.of(surfaceTarget(vacuumStart, StructureTerrainMode.VACUUM)),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager);

        assertEquals(Set.of(BlockPos.asLong(0, 63, 0)), vacuumWritten);
        assertTrue(NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                world(supportTerrain(0, 0)), area,
                List.of(surfaceTarget(vacuumStart, StructureTerrainMode.SOURCE)),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager).isEmpty());

        PoolElementStructurePiece distantUpper = rigidTemplatePiece(
                new InlineSinglePoolElement(upperTemplate),
                new BoundingBox(0, 65, 0, 0, 71, 0), 1, Rotation.NONE);
        StructureStart distantStart = rigidSurfaceStart(
                List.of(lower, distantUpper), TerrainAdjustment.NONE);
        assertTrue(NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                world(supportTerrain(0, 0)), area,
                List.of(surfaceTarget(distantStart, StructureTerrainMode.VACUUM)),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager).isEmpty());
    }

    @Test
    public void threeRigidPlanesCannotBuildAnUpwardSupportChain() throws Exception {
        PoolElementStructurePiece lower = rigidTemplatePiece(
                new InlineLegacyPoolElement(template(List.of(
                        block(0, 0, 0, Blocks.AIR.defaultBlockState())))),
                new BoundingBox(0, 62, 0, 0, 65, 0), 1, Rotation.NONE);
        PoolElementStructurePiece middle = rigidTemplatePiece(
                new InlineSinglePoolElement(template(List.of(
                        block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState())))),
                new BoundingBox(0, 64, 0, 0, 69, 0), 0, Rotation.NONE);
        PoolElementStructurePiece upper = rigidTemplatePiece(
                new InlineSinglePoolElement(template(List.of(
                        block(0, 0, 0, Blocks.STONE.defaultBlockState())))),
                new BoundingBox(0, 65, 0, 0, 70, 0), 0, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(List.of(lower, middle, upper));
        BoundingBox area = new BoundingBox(0, 58, 0, 0, 72, 0);
        Map<BlockPos, BlockState> blocks = supportTerrain(0, 0);

        Set<Long> written = NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                world(blocks), area, List.of(surfaceTarget(start)),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager);

        assertEquals(Set.of(BlockPos.asLong(0, 63, 0)), written);
        assertEquals(Blocks.DIRT.defaultBlockState(), state(blocks, 0, 63, 0));
        assertEquals(Blocks.AIR.defaultBlockState(), state(blocks, 0, 64, 0));
    }

    @Test
    public void reversingTargetsCannotCreateCrossStartSupportChains() throws Exception {
        PoolElementStructurePiece ground = rigidTemplatePiece(
                new InlineLegacyPoolElement(template(List.of(
                        block(0, 0, 0, Blocks.AIR.defaultBlockState())))),
                new BoundingBox(0, 62, 0, 0, 65, 0), 1, Rotation.NONE);
        PoolElementStructurePiece middle = rigidTemplatePiece(
                new InlineSinglePoolElement(template(List.of(
                        block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState())))),
                new BoundingBox(0, 64, 0, 0, 69, 0), 0, Rotation.NONE);
        PoolElementStructurePiece raisedGround = rigidTemplatePiece(
                new InlineLegacyPoolElement(template(List.of(
                        block(0, 0, 0, Blocks.AIR.defaultBlockState())))),
                new BoundingBox(0, 64, 0, 0, 69, 0), 0, Rotation.NONE);
        PoolElementStructurePiece upper = rigidTemplatePiece(
                new InlineSinglePoolElement(template(List.of(
                        block(0, 0, 0, Blocks.STONE.defaultBlockState())))),
                new BoundingBox(0, 65, 0, 0, 70, 0), 0, Rotation.NONE);
        StructureStart lowerStart = rigidSurfaceStart(List.of(ground, middle));
        StructureStart upperStart = rigidSurfaceStart(List.of(raisedGround, upper));
        BoundingBox area = new BoundingBox(0, 58, 0, 0, 72, 0);
        Map<BlockPos, BlockState> forwardBlocks = supportTerrain(0, 0);
        Map<BlockPos, BlockState> reverseBlocks = supportTerrain(0, 0);
        NativeStructureTerrainIntegrator.TerrainTarget lowerTarget = surfaceTarget(lowerStart);
        NativeStructureTerrainIntegrator.TerrainTarget upperTarget = surfaceTarget(upperStart);

        Set<Long> forward = NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                world(forwardBlocks), area, List.of(lowerTarget, upperTarget),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager);
        Set<Long> reverse = NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                world(reverseBlocks), area, List.of(upperTarget, lowerTarget),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager);

        assertEquals(Set.of(BlockPos.asLong(0, 63, 0)), forward);
        assertEquals(forward, reverse);
        assertEquals(forwardBlocks, reverseBlocks);
        assertEquals(Blocks.AIR.defaultBlockState(), state(forwardBlocks, 0, 64, 0));
    }

    @Test
    public void preserveDuplicateCannotSuppressVacuumSupport() throws Exception {
        PoolElementStructurePiece lower = rigidTemplatePiece(
                new InlineLegacyPoolElement(template(List.of(
                        block(0, 0, 0, Blocks.AIR.defaultBlockState())))),
                new BoundingBox(0, 62, 0, 0, 65, 0), 1, Rotation.NONE);
        PoolElementStructurePiece upper = rigidTemplatePiece(
                new InlineSinglePoolElement(template(List.of(
                        block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState())))),
                new BoundingBox(0, 64, 0, 0, 70, 0), 1, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(
                List.of(lower, upper), TerrainAdjustment.NONE);
        BoundingBox area = new BoundingBox(0, 58, 0, 0, 72, 0);
        Map<BlockPos, BlockState> blocks = supportTerrain(0, 0);

        Set<Long> written = NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                world(blocks), area, List.of(
                        surfaceTarget(start, StructureTerrainMode.PRESERVE),
                        surfaceTarget(start, StructureTerrainMode.VACUUM)),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager);

        assertEquals(Set.of(BlockPos.asLong(0, 63, 0)), written);
    }

    @Test
    public void processorCreatedAirAndFluidVetoSurfaceSupport() throws Exception {
        StructureTemplate upperTemplate = template(List.of(
                block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState()),
                block(1, 0, 0, Blocks.STONE.defaultBlockState())));
        InlineSinglePoolElement upperElement = new InlineSinglePoolElement(
                upperTemplate, List.of(
                replaceBlockProcessor(
                        Blocks.COBBLESTONE.defaultBlockState(),
                        Blocks.AIR.defaultBlockState()),
                replaceBlockProcessor(
                        Blocks.STONE.defaultBlockState(),
                        Blocks.WATER.defaultBlockState())));
        PoolElementStructurePiece lower = rigidTemplatePiece(
                new InlineLegacyPoolElement(template(List.of(
                        block(0, 0, 0, Blocks.AIR.defaultBlockState())))),
                new BoundingBox(0, 62, 0, 1, 65, 0), 1, Rotation.NONE);
        PoolElementStructurePiece upper = rigidTemplatePiece(
                upperElement, new BoundingBox(0, 64, 0, 1, 70, 0),
                1, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(List.of(lower, upper));
        BoundingBox area = new BoundingBox(0, 58, 0, 1, 72, 0);
        Map<BlockPos, BlockState> blocks = supportTerrain(0, 1);

        Set<Long> written = NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                world(blocks), area, List.of(surfaceTarget(start)),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager);

        assertTrue(written.isEmpty());
        assertEquals(Blocks.AIR.defaultBlockState(), state(blocks, 0, 63, 0));
        assertEquals(Blocks.AIR.defaultBlockState(), state(blocks, 1, 63, 0));
    }

    @Test
    public void solidJigsawFinalStateCreatesSurfaceSupport() throws Exception {
        CompoundTag jigsawData = new CompoundTag();
        jigsawData.putString("final_state", "minecraft:cobblestone");
        StructureTemplate upperTemplate = template(List.of(
                new StructureTemplate.StructureBlockInfo(
                        BlockPos.ZERO, Blocks.JIGSAW.defaultBlockState(), jigsawData)));
        PoolElementStructurePiece lower = rigidTemplatePiece(
                new InlineLegacyPoolElement(template(List.of(
                        block(0, 0, 0, Blocks.AIR.defaultBlockState())))),
                new BoundingBox(0, 62, 0, 0, 65, 0), 1, Rotation.NONE);
        PoolElementStructurePiece upper = rigidTemplatePiece(
                new InlineSinglePoolElement(upperTemplate),
                new BoundingBox(0, 64, 0, 0, 70, 0), 1, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(List.of(lower, upper));
        BoundingBox area = new BoundingBox(0, 58, 0, 0, 72, 0);
        Map<BlockPos, BlockState> blocks = supportTerrain(0, 0);

        Set<Long> written = NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                world(blocks), area, List.of(surfaceTarget(start)),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager);

        assertEquals(Set.of(BlockPos.asLong(0, 63, 0)), written);
        assertEquals(Blocks.DIRT.defaultBlockState(), state(blocks, 0, 63, 0));
    }

    @Test
    public void laterLegacyAirDoesNotOverlayEarlierListSolid() throws Exception {
        InlineSinglePoolElement solid = new InlineSinglePoolElement(template(List.of(
                block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState()))));
        InlineLegacyPoolElement legacyAir = new InlineLegacyPoolElement(template(List.of(
                block(0, 0, 0, Blocks.AIR.defaultBlockState()))));
        ListPoolElement list = new ListPoolElement(
                List.of(solid, legacyAir), StructureTemplatePool.Projection.RIGID);
        PoolElementStructurePiece lower = rigidTemplatePiece(
                new InlineLegacyPoolElement(template(List.of(
                        block(0, 0, 0, Blocks.AIR.defaultBlockState())))),
                new BoundingBox(0, 62, 0, 0, 65, 0), 1, Rotation.NONE);
        PoolElementStructurePiece upper = rigidTemplatePiece(
                list, new BoundingBox(0, 64, 0, 0, 70, 0), 1, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(List.of(lower, upper));
        BoundingBox area = new BoundingBox(0, 58, 0, 0, 72, 0);
        Map<BlockPos, BlockState> blocks = supportTerrain(0, 0);

        Set<Long> written = NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(
                world(blocks), area, List.of(surfaceTarget(start)),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager);

        assertEquals(Set.of(BlockPos.asLong(0, 63, 0)), written);
    }

    @Test
    public void stackedRigidPiecesPreserveTheLowerProcessedFoundation() throws Exception {
        Structure structure = new DesertPyramidStructure(
                new Structure.StructureSettings(
                        HolderSet.empty(), Map.of(),
                        GenerationStep.Decoration.SURFACE_STRUCTURES,
                        TerrainAdjustment.BEARD_BOX));
        PoolElementStructurePiece lower = rigidTemplatePiece(
                new InlineSinglePoolElement(template(List.of(
                        block(2, 1, 2, Blocks.COBBLESTONE.defaultBlockState())))),
                new BoundingBox(0, 62, 0, 4, 65, 4), 1, Rotation.NONE);
        PoolElementStructurePiece upper = rigidTemplatePiece(
                new InlineSinglePoolElement(template(List.of(
                        block(2, 1, 2, Blocks.COBBLESTONE.defaultBlockState())))),
                new BoundingBox(0, 66, 0, 4, 78, 4), 1, Rotation.NONE);
        StructureStart start = new StructureStart(
                structure, new ChunkPos(0, 0), 0,
                new PiecesContainer(List.of(upper, lower)));
        BoundingBox area = new BoundingBox(0, 58, 0, 4, 78, 4);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                put(blocks, x, 59, z, Blocks.DIRT.defaultBlockState());
                put(blocks, x, 60, z, Blocks.GRASS_BLOCK.defaultBlockState());
            }
        }

        WorldGenLevel world = world(blocks);
        List<NativeStructureTerrainIntegrator.TerrainTarget> targets =
                List.of(surfaceTarget(start));
        NativeStructureSurfaceFitter.prepareSurfaceStructures(
                world, area, targets, (x, z) -> 60, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);

        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 2, 62, 2));
        assertEquals(Blocks.AIR.defaultBlockState(), state(blocks, 2, 65, 2));
    }

    @Test
    public void containingFootprintOverridesAnAdjacentPiecesFalloff() {
        NativeStructureSurfaceFitter.SurfaceAnchor local =
                new NativeStructureSurfaceFitter.SurfaceAnchor(0, 4, 0, 4, 66, 2);
        NativeStructureSurfaceFitter.SurfaceAnchor adjacent =
                new NativeStructureSurfaceFitter.SurfaceAnchor(5, 9, 0, 4, 70, 2);

        assertEquals(69, NativeStructureSurfaceFitter.resolveSurfaceTarget(
                List.of(adjacent), 4, 2, 64));
        assertEquals(66, NativeStructureSurfaceFitter.resolveSurfaceTarget(
                List.of(local, adjacent), 4, 2, 64));
        assertEquals(66, NativeStructureSurfaceFitter.resolveSurfaceTarget(
                List.of(adjacent, local), 4, 2, 64));
    }

    @Test
    public void opposingFalloffsBlendWithoutAnAbruptMidpointSeam() {
        NativeStructureSurfaceFitter.SurfaceAnchor high =
                new NativeStructureSurfaceFitter.SurfaceAnchor(0, 0, 0, 0, 70, 2);
        NativeStructureSurfaceFitter.SurfaceAnchor low =
                new NativeStructureSurfaceFitter.SurfaceAnchor(12, 12, 0, 0, 58, 2);
        int previous = NativeStructureSurfaceFitter.resolveSurfaceTarget(
                List.of(high, low), 0, 0, 64);

        for (int x = 1; x <= 12; x++) {
            int forward = NativeStructureSurfaceFitter.resolveSurfaceTarget(
                    List.of(high, low), x, 0, 64);
            int reversed = NativeStructureSurfaceFitter.resolveSurfaceTarget(
                    List.of(low, high), x, 0, 64);
            assertEquals(forward, reversed);
            assertTrue(Math.abs(forward - previous) <= 6);
            previous = forward;
        }
        assertEquals(64, NativeStructureSurfaceFitter.resolveSurfaceTarget(
                List.of(high, low), 6, 0, 64));
    }
}
