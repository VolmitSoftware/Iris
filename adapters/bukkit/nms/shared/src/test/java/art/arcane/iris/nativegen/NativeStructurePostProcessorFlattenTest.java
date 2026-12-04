package art.arcane.iris.nativegen;

import art.arcane.iris.structure.placement.IrisStructureTerrain;
import art.arcane.volmlib.nativelib.terrain.structure.StructureWater;
import art.arcane.volmlib.nativelib.terrain.structure.StructureWaterColumn;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureReferenceEnvelope;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureSurfaceFitter.SeaSurface;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureSurfaceFitter;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureSurfaceSupportBuilder;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureTemplateOccupancy;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureTerrainIntegrator;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureVerticalPlacer;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.WorldgenTerrainHeightmaps;
import art.arcane.volmlib.util.structure.StructureTerrainMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.structures.DesertPyramidPiece;
import net.minecraft.world.level.levelgen.structure.structures.DesertPyramidStructure;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentStructure;
import net.minecraft.world.level.levelgen.structure.structures.ShipwreckStructure;
import net.minecraft.world.level.levelgen.structure.structures.StrongholdStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NativeStructurePostProcessorFlattenTest extends NativeSurfaceTerrainSupport {
    @Test
    public void flattenCutsAndFillsSymmetricallyAcrossItsConfiguredBlend() {
        NativeStructureSurfaceFitter.FlattenAnchor anchor = new NativeStructureSurfaceFitter.FlattenAnchor(
                new NativeStructureSurfaceFitter.SurfaceAnchor(0, 0, 0, 0, 80, 2), 24, 48);
        List<NativeStructureSurfaceFitter.FlattenAnchor> anchors = List.of(anchor);
        assertEquals(80, NativeStructureSurfaceFitter.resolveFlattenSurface(anchors, 0, 0, 128).targetY());
        assertEquals(80, NativeStructureSurfaceFitter.resolveFlattenSurface(anchors, 0, 0, 32).targetY());
        assertEquals(152, NativeStructureSurfaceFitter.resolveFlattenSurface(anchors, 0, 0, 200).targetY());
        assertEquals(48, NativeStructureSurfaceFitter.resolveFlattenSurface(anchors, 0, 0, 0).targetY());
        int previousCut = 80;
        for (int x = 1; x <= 24; x++) {
            int cut = NativeStructureSurfaceFitter.resolveFlattenSurface(anchors, x, 0, 128).targetY();
            int fill = NativeStructureSurfaceFitter.resolveFlattenSurface(anchors, x, 0, 32).targetY();
            assertEquals(160, cut + fill);
            assertTrue(cut >= previousCut);
            assertTrue(cut - previousCut <= 3);
            previousCut = cut;
        }
        assertEquals(128, previousCut);
        assertEquals(0, NativeStructureSurfaceFitter.resolveFlattenSurface(anchors, 24, 0, 128).range());
    }

    @Test
    public void flattenBlendsNeighboringFoundationsWithoutOrderDependentRidges() {
        NativeStructureSurfaceFitter.FlattenAnchor left = new NativeStructureSurfaceFitter.FlattenAnchor(
                new NativeStructureSurfaceFitter.SurfaceAnchor(0, 0, 0, 0, 80, 2), 24, 64);
        NativeStructureSurfaceFitter.FlattenAnchor right = new NativeStructureSurfaceFitter.FlattenAnchor(
                new NativeStructureSurfaceFitter.SurfaceAnchor(8, 8, 0, 0, 80, 2), 24, 64);
        int previous = 80;
        for (int x = 0; x <= 8; x++) {
            NativeStructureSurfaceFitter.FlattenResolution forward = NativeStructureSurfaceFitter.resolveFlattenSurface(
                    List.of(left, right), x, 0, 104);
            assertEquals(forward, NativeStructureSurfaceFitter.resolveFlattenSurface(
                    List.of(right, left), x, 0, 104));
            assertTrue(forward.targetY() <= 82);
            assertTrue(Math.abs(forward.targetY() - previous) <= 1);
            previous = forward.targetY();
        }
    }

    @Test
    public void flattenBlendsAnElevatedRoadJunctionWithNearbyFoundations() {
        List<NativeStructureSurfaceFitter.FlattenAnchor> anchors = new ArrayList<>();
        for (int x : List.of(-3, 3)) {
            for (int z = -1; z <= 1; z++) {
                anchors.add(new NativeStructureSurfaceFitter.FlattenAnchor(
                        new NativeStructureSurfaceFitter.SurfaceAnchor(x, x, z, z, 64, 2), 24, 64));
            }
        }
        anchors.add(new NativeStructureSurfaceFitter.FlattenAnchor(
                new NativeStructureSurfaceFitter.SurfaceAnchor(0, 0, 0, 0, 105, 1), 24, 64));
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                NativeStructureSurfaceFitter.FlattenResolution grade =
                        NativeStructureSurfaceFitter.resolveFlattenSurface(anchors, x, z, 96);
                assertTrue(grade.targetY() >= 64 && grade.targetY() <= 72);
                assertEquals(grade, NativeStructureSurfaceFitter.resolveFlattenSurface(
                        anchors.reversed(), x, z, 96));
                if (x < 1) {
                    assertTrue(Math.abs(grade.targetY() - NativeStructureSurfaceFitter.resolveFlattenSurface(
                            anchors, x + 1, z, 96).targetY()) <= 1);
                }
                if (z < 1) {
                    assertTrue(Math.abs(grade.targetY() - NativeStructureSurfaceFitter.resolveFlattenSurface(
                            anchors, x, z + 1, 96).targetY()) <= 1);
                }
            }
        }
    }

    @Test
    public void flattenPreservesAnExactRigidFloorBesideAnElevatedJunction() {
        NativeStructureSurfaceFitter.FlattenAnchor rigid = new NativeStructureSurfaceFitter.FlattenAnchor(
                new NativeStructureSurfaceFitter.SurfaceAnchor(0, 0, 0, 0, 64, 2), 24, 64);
        NativeStructureSurfaceFitter.FlattenAnchor junction = new NativeStructureSurfaceFitter.FlattenAnchor(
                new NativeStructureSurfaceFitter.SurfaceAnchor(0, 0, 0, 0, 105, 1), 24, 64);
        assertEquals(64, NativeStructureSurfaceFitter.resolveFlattenSurface(
                List.of(rigid, junction), 0, 0, 96).targetY());
        assertEquals(64, NativeStructureSurfaceFitter.resolveFlattenSurface(
                List.of(junction, rigid), 0, 0, 96).targetY());
    }

    @Test
    public void flattenRetainsIsolatedJunctionSupportWithinItsConfiguredBounds() {
        for (int radius : List.of(0, 24)) {
            NativeStructureSurfaceFitter.FlattenAnchor junction = new NativeStructureSurfaceFitter.FlattenAnchor(
                    new NativeStructureSurfaceFitter.SurfaceAnchor(0, 0, 0, 0, 105, 1), radius, 8);
            List<NativeStructureSurfaceFitter.FlattenAnchor> anchors = List.of(junction);
            assertEquals(104, NativeStructureSurfaceFitter.resolveFlattenSurface(anchors, 0, 0, 96).targetY());
            assertEquals(8, NativeStructureSurfaceFitter.resolveFlattenSurface(anchors, 0, 0, 96).range());
            int outside = Math.max(1, radius);
            assertEquals(96, NativeStructureSurfaceFitter.resolveFlattenSurface(anchors, outside, 0, 96).targetY());
            assertEquals(0, NativeStructureSurfaceFitter.resolveFlattenSurface(anchors, outside, 0, 96).range());
        }
    }

    @Test
    public void flattenLevelsNonJigsawFoundationsAndRemovesDetachedRoofs() {
        StructureStart start = desertStart();
        int groundY = start.getBoundingBox().minY() - 1;
        BoundingBox area = new BoundingBox(0, 0, 0, 3, 127, 0);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (int x = 0; x <= 3; x++) {
            int sourceY = x < 2 ? groundY - 32 : groundY + 32;
            put(blocks, x, 12, 0, Blocks.STONE.defaultBlockState());
            put(blocks, x, sourceY - 1, 0, Blocks.DIRT.defaultBlockState());
            put(blocks, x, sourceY, 0, Blocks.GRASS_BLOCK.defaultBlockState());
        }
        assertTrue(NativeStructureSurfaceFitter.requiresFlattenTerrain(
                surfaceTarget(start, StructureTerrainMode.FLATTEN)));

        NativeStructureSurfaceFitter.prepareSurfaceStructures(world(blocks), area,
                List.of(surfaceTarget(start, StructureTerrainMode.FLATTEN)),
                (x, z) -> x < 2 ? groundY - 32 : groundY + 32, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);

        for (int x = 0; x <= 3; x++) {
            assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, x, groundY, 0));
            for (int y = groundY + 1; y <= groundY + 32; y++) {
                assertTrue("Roof at " + x + "," + y, state(blocks, x, y, 0).isAir());
            }
            int supportY = x < 2 ? groundY - 33 : 12;
            for (int y = supportY; y < groundY; y++) {
                assertTrue("Missing foundation at " + x + "," + y, legacySolid(state(blocks, x, y, 0)));
            }
            if (x < 2) {
                for (int y = 13; y < supportY; y++) {
                    assertTrue("Cave beneath support at " + x + "," + y, state(blocks, x, y, 0).isAir());
                }
            }
        }
    }

    @Test
    public void flattenRestoresAnUnchangedFoundationSurfaceOverADeepAirGap() {
        StructureStart start = desertStart();
        int groundY = start.getBoundingBox().minY() - 1;
        BoundingBox area = new BoundingBox(0, 0, 0, 0, 127, 0);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        put(blocks, 0, groundY - 19, 0, Blocks.DIRT.defaultBlockState());

        NativeStructureSurfaceFitter.prepareSurfaceStructures(world(blocks), area,
                List.of(surfaceTarget(start, StructureTerrainMode.FLATTEN)), (x, z) -> groundY, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);

        assertEquals(Blocks.DIRT.defaultBlockState(), state(blocks, 0, groundY - 19, 0));
        for (int y = groundY - 18; y <= groundY; y++) {
            assertEquals(PlainSurfaceStrata.at(groundY, y), state(blocks, 0, y, 0));
        }
        assertTrue(state(blocks, 0, groundY + 1, 0).isAir());
    }

    @Test
    public void flattenPreservesCavesBelowIntactGroundAtTheSkirtEdge() {
        StructureStart start = desertStart();
        int groundY = start.getBoundingBox().minY() - 1;
        int x = start.getBoundingBox().maxX() + 23;
        int z = start.getBoundingBox().minZ();
        BoundingBox area = new BoundingBox(x, 0, z, x, 127, z);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (int y = groundY - 35; y <= groundY; y++) {
            BlockState block = y >= groundY - 34 && y <= groundY - 13
                    ? Blocks.CAVE_AIR.defaultBlockState() : Blocks.STONE.defaultBlockState();
            put(blocks, x, y, z, block);
        }
        put(blocks, x, groundY - 1, z, Blocks.DIRT.defaultBlockState());
        put(blocks, x, groundY, z, Blocks.GRASS_BLOCK.defaultBlockState());
        NativeStructureTerrainIntegrator.TerrainTarget target = surfaceTarget(start, StructureTerrainMode.FLATTEN);
        ((IrisStructureTerrain) target.terrain()).setHorizontalPadding(24).setFlattenRange(64);

        NativeStructureSurfaceFitter.prepareSurfaceStructures(world(blocks), area, List.of(target), (px, pz) -> groundY, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);

        for (int y = groundY - 34; y <= groundY - 13; y++) {
            assertEquals("Cave at " + y, Blocks.CAVE_AIR.defaultBlockState(), state(blocks, x, y, z));
        }
        assertEquals(Blocks.DIRT.defaultBlockState(), state(blocks, x, groundY - 1, z));
    }

    @Test
    public void flattenBridgesTheFoundationGapWithoutFillingACaveBelowItsSupport() {
        StructureStart start = desertStart();
        int groundY = start.getBoundingBox().minY() - 1;
        BoundingBox area = new BoundingBox(0, 0, 0, 0, 127, 0);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        put(blocks, 0, groundY, 0, Blocks.GRASS_BLOCK.defaultBlockState());
        for (int y = groundY - 11; y <= groundY - 9; y++) {
            put(blocks, 0, y, 0, Blocks.STONE.defaultBlockState());
        }
        for (int y = groundY - 20; y <= groundY - 12; y++) {
            put(blocks, 0, y, 0, Blocks.CAVE_AIR.defaultBlockState());
        }

        NativeStructureSurfaceFitter.prepareSurfaceStructures(world(blocks), area,
                List.of(surfaceTarget(start, StructureTerrainMode.FLATTEN)), (x, z) -> groundY, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);

        for (int y = groundY - 8; y < groundY; y++) {
            assertEquals("Foundation at " + y, PlainSurfaceStrata.at(groundY, y), state(blocks, 0, y, 0));
        }
        for (int y = groundY - 20; y <= groundY - 12; y++) {
            assertEquals("Cave at " + y, Blocks.CAVE_AIR.defaultBlockState(), state(blocks, 0, y, 0));
        }
    }

    @Test
    public void flattenLeavesBuriedAndSubmergedInstancesUntouched() {
        StructureStart start = desertStart();
        int groundY = start.getBoundingBox().minY() - 1;
        BoundingBox area = new BoundingBox(0, 0, 0, 0, 127, 0);
        Map<BlockPos, BlockState> buried = flatTerrain(area, 100);
        Map<BlockPos, BlockState> originalBuried = new HashMap<>(buried);
        Map<BlockPos, BlockState> submerged = flatTerrain(area, groundY - 8);
        put(submerged, 0, groundY - 7, 0, Blocks.WATER.defaultBlockState());
        Map<BlockPos, BlockState> originalSubmerged = new HashMap<>(submerged);

        NativeStructureSurfaceFitter.prepareSurfaceStructures(world(buried), area,
                List.of(surfaceTarget(start, StructureTerrainMode.FLATTEN)), (x, z) -> 100, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);
        NativeStructureSurfaceFitter.prepareSurfaceStructures(world(submerged), area,
                List.of(surfaceTarget(start, StructureTerrainMode.FLATTEN)), (x, z) -> groundY - 8, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);

        assertEquals(originalBuried, buried);
        assertEquals(originalSubmerged, submerged);
    }

    @Test
    public void flattenExemptsUndergroundAndSubmergedStructureTypes() {
        Structure.StructureSettings surface = new Structure.StructureSettings(
                HolderSet.empty(), Map.of(), GenerationStep.Decoration.SURFACE_STRUCTURES, TerrainAdjustment.NONE);
        Structure.StructureSettings underground = new Structure.StructureSettings(
                HolderSet.empty(), Map.of(), GenerationStep.Decoration.UNDERGROUND_STRUCTURES, TerrainAdjustment.NONE);
        List<Structure> exempt = List.of(new StrongholdStructure(surface), new OceanMonumentStructure(surface),
                new ShipwreckStructure(surface, false), new DesertPyramidStructure(underground));
        for (Structure structure : exempt) {
            StructureStart start = new StructureStart(structure, new ChunkPos(0, 0), 0,
                    new PiecesContainer(desertStart().getPieces()));
            assertFalse(NativeStructureSurfaceFitter.requiresFlattenTerrain(
                    surfaceTarget(start, StructureTerrainMode.FLATTEN)));
        }
        assertFalse(NativeStructureSurfaceFitter.requiresFlattenTerrain(
                surfaceTarget(desertStart(TerrainAdjustment.BURY), StructureTerrainMode.FLATTEN)));
        assertFalse(NativeStructureSurfaceFitter.requiresFlattenTerrain(
                surfaceTarget(desertStart(TerrainAdjustment.ENCAPSULATE), StructureTerrainMode.FLATTEN)));
    }

    @Test
    public void flattenFoundationReadsAndWritesStayInsideConfiguredVerticalRange() throws Exception {
        PoolElementStructurePiece piece = rigidTemplatePiece(new InlineSinglePoolElement(template(List.of(
                        block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState())))),
                new BoundingBox(0, 128, 0, 0, 136, 0), 0, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(List.of(piece));
        NativeStructureTerrainIntegrator.TerrainTarget target = surfaceTarget(start, StructureTerrainMode.FLATTEN);
        ((IrisStructureTerrain) target.terrain()).setFlattenRange(32);
        BoundingBox area = new BoundingBox(0, 0, 0, 0, 255, 0);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        put(blocks, 0, 94, 0, Blocks.GOLD_BLOCK.defaultBlockState());
        WorldGenLevel delegate = world(blocks);
        WorldGenLevel bounded = (WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),
                new Class<?>[]{WorldGenLevel.class}, (proxy, method, arguments) -> {
                    if (method.getName().equals("getBlockState") || method.getName().equals("setBlock")) {
                        BlockPos position = (BlockPos) arguments[0];
                        assertTrue(position.toString(), position.getY() >= 95 && position.getY() <= 159);
                    }
                    return method.invoke(delegate, arguments);
                });

        NativeStructureSurfaceFitter.prepareSurfaceStructures(bounded, area, List.of(target), (x, z) -> 127, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);

        assertEquals(Blocks.GOLD_BLOCK.defaultBlockState(), state(blocks, 0, 94, 0));
        assertEquals(Blocks.STONE.defaultBlockState(), state(blocks, 0, 95, 0));
        assertEquals(Blocks.GRASS_BLOCK.defaultBlockState(), state(blocks, 0, 127, 0));
        assertTrue(state(blocks, 0, 128, 0).isAir());
    }

    @Test
    public void flattenKeepsDryBanksAtTheWaterSurface() {
        StructureStart start = desertStart();
        int groundY = start.getBoundingBox().minY() - 1;
        int streamX = start.getBoundingBox().maxX() + 6;
        NativeStructureTerrainIntegrator.TerrainTarget target = new NativeStructureTerrainIntegrator.TerrainTarget(
                "minecraft:village_plains", start,
                new IrisStructureTerrain().setMode(StructureTerrainMode.FLATTEN).setHorizontalPadding(24).setFlattenRange(64));
        assertStreamStaysBetweenItsBanks(target, streamX, start.getBoundingBox().minZ(), groundY + 8);
    }

    @Test
    public void sourceFittingKeepsDryBanksAtTheWaterSurface() {
        StructureStart start = desertStart(TerrainAdjustment.BEARD_THIN);
        BoundingBox piece = start.getPieces().getFirst().getBoundingBox();
        assertStreamStaysBetweenItsBanks(surfaceTarget(start, StructureTerrainMode.SOURCE), piece.maxX() + 3,
                piece.minZ(), piece.minY() + 7);
    }

    private static void assertStreamStaysBetweenItsBanks(
            NativeStructureTerrainIntegrator.TerrainTarget target, int streamX, int z, int bedY) {
        int waterY = bedY + 1;
        BoundingBox area = new BoundingBox(streamX - 1, 0, z, streamX + 1, 127, z);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (int x = streamX - 1; x <= streamX + 1; x++) {
            for (int y = 0; y <= (x == streamX ? bedY : waterY); y++) {
                put(blocks, x, y, z, Blocks.STONE.defaultBlockState());
            }
        }
        put(blocks, streamX, bedY, z, Blocks.SAND.defaultBlockState());
        put(blocks, streamX, waterY, z, Blocks.WATER.defaultBlockState());
        StructureWater water = (x, columnZ) -> x == streamX && columnZ == z
                ? new StructureWaterColumn(true, true, bedY, waterY) : StructureWaterColumn.DRY;

        NativeStructureSurfaceFitter.prepareSurfaceStructures(world(blocks), area, List.of(target),
                (x, columnZ) -> x == streamX && columnZ == z ? bedY : waterY, SeaSurface.NONE, water, PlainSurfaceStrata.STRATA);

        int top = waterY;
        while (top >= 0 && state(blocks, streamX, top, z).getFluidState().isEmpty()) {
            top--;
        }
        assertTrue("the stream goes down with its banks", top >= 0 && top < waterY);
        assertEquals(Blocks.SAND.defaultBlockState(), state(blocks, streamX, top - 1, z));
        assertTrue("nothing stands above the lowered water", state(blocks, streamX, waterY, z).isAir());
        assertFalse("west bank holds the water", state(blocks, streamX - 1, top, z).isAir());
        assertFalse("east bank holds the water", state(blocks, streamX + 1, top, z).isAir());
    }

    @Test
    public void flattenReferencesIncludeTheMaximumConfiguredFeather() throws Exception {
        PoolElementStructurePiece piece = rigidTemplatePiece(new InlineSinglePoolElement(template(List.of(
                        block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState())))),
                new BoundingBox(0, 64, 0, 0, 70, 0), 0, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(List.of(piece));
        IrisStructureTerrain terrain = new IrisStructureTerrain().setMode(StructureTerrainMode.FLATTEN)
                .setHorizontalPadding(128).setFlattenRange(128);

        BoundingBox references = NativeStructureReferenceEnvelope.referenceBounds(start, start.getStructure(), terrain);

        assertEquals(-128, references.minX());
        assertEquals(143, references.maxX());
        assertEquals(-128, references.minZ());
        assertEquals(143, references.maxZ());
        NativeStructureSurfaceFitter.FlattenAnchor anchor = new NativeStructureSurfaceFitter.FlattenAnchor(
                new NativeStructureSurfaceFitter.SurfaceAnchor(0, 0, 0, 0, 64, 2), 128, 128);
        assertTrue(NativeStructureSurfaceFitter.resolveFlattenSurface(List.of(anchor), 127, 0, 100).range() > 0);
        assertEquals(0, NativeStructureSurfaceFitter.resolveFlattenSurface(List.of(anchor), 128, 0, 100).range());
    }

    @Test
    public void flattenPreservesNativeVillageSupportBridges() throws Exception {
        PoolElementStructurePiece lower = rigidTemplatePiece(new InlineLegacyPoolElement(template(List.of(
                        block(0, 0, 0, Blocks.AIR.defaultBlockState())))),
                new BoundingBox(0, 62, 0, 0, 65, 0), 1, Rotation.NONE);
        PoolElementStructurePiece upper = rigidTemplatePiece(new InlineSinglePoolElement(template(List.of(
                        block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState())))),
                new BoundingBox(0, 64, 0, 0, 70, 0), 0, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(List.of(lower, upper));
        BoundingBox area = new BoundingBox(0, 58, 0, 0, 72, 0);
        Map<BlockPos, BlockState> blocks = supportTerrain(0, 0);

        Set<Long> written = NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(world(blocks), area,
                List.of(surfaceTarget(start, StructureTerrainMode.FLATTEN)),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager);

        assertEquals(Set.of(BlockPos.asLong(0, 63, 0)), written);
        assertEquals(Blocks.DIRT.defaultBlockState(), state(blocks, 0, 63, 0));
    }

    @Test
    public void flattenDoesNotBridgeACompletelyBuriedVillage() throws Exception {
        PoolElementStructurePiece lower = rigidTemplatePiece(new InlineLegacyPoolElement(template(List.of(
                        block(0, 0, 0, Blocks.AIR.defaultBlockState())))),
                new BoundingBox(0, 62, 0, 0, 65, 0), 1, Rotation.NONE);
        PoolElementStructurePiece upper = rigidTemplatePiece(new InlineSinglePoolElement(template(List.of(
                        block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState())))),
                new BoundingBox(0, 64, 0, 0, 70, 0), 0, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(List.of(lower, upper));
        BoundingBox area = new BoundingBox(0, 58, 0, 0, 90, 0);
        Map<BlockPos, BlockState> blocks = supportTerrain(0, 0);
        put(blocks, 0, 80, 0, Blocks.STONE.defaultBlockState());

        Set<Long> written = NativeStructureSurfaceSupportBuilder.bridgeRigidPieceSupport(world(blocks), area,
                List.of(surfaceTarget(start, StructureTerrainMode.FLATTEN)),
                NativeSurfaceTerrainSupport::forbiddenTemplateManager);

        assertTrue(written.isEmpty());
        assertTrue(state(blocks, 0, 63, 0).isAir());
    }

    @Test
    public void flattenKeepsPyramidPlacementAboveItsPreparedGround() {
        FlattenDesertPiece piece = new FlattenDesertPiece();
        StructureStart start = new StructureStart(desertStart().getStructure(), new ChunkPos(0, 0), 0,
                new PiecesContainer(List.of(piece)));
        BoundingBox footprint = piece.getBoundingBox();
        NativeStructureVerticalPlacer.applyVerticalPlacement(start, "minecraft:desert_pyramid", 0,
                63, 0, 256, false, false, null, (x, z) -> x == footprint.minX() ? 80 : 112);
        BoundingBox area = new BoundingBox(footprint.minX(), 0, footprint.minZ(),
                footprint.maxX(), 160, footprint.maxZ());
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (int x = footprint.minX(); x <= footprint.maxX(); x++) {
            for (int z = footprint.minZ(); z <= footprint.maxZ(); z++) {
                int surfaceY = x == footprint.minX() ? 80 : 112;
                put(blocks, x, surfaceY - 1, z, Blocks.DIRT.defaultBlockState());
                put(blocks, x, surfaceY, z, Blocks.GRASS_BLOCK.defaultBlockState());
            }
        }

        NativeStructureSurfaceFitter.prepareSurfaceStructures(world(blocks), area,
                List.of(surfaceTarget(start, StructureTerrainMode.FLATTEN)),
                (x, z) -> x == footprint.minX() ? 80 : 112, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);

        assertEquals(81, piece.getBoundingBox().minY());
        assertTrue(piece.attemptVanillaAlignment());
        assertEquals(81, piece.getBoundingBox().minY());
        assertTrue(legacySolid(state(blocks, footprint.maxX(), 80, footprint.maxZ())));
        assertTrue(state(blocks, footprint.maxX(), 81, footprint.maxZ()).isAir());
    }

    @Test
    public void flattenLetsTerrainMatchingPathsFollowThePreparedVillageGrade() throws Exception {
        StructureTemplate foundation = template(List.of(block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState())));
        PoolElementStructurePiece left = rigidTemplatePiece(new InlineSinglePoolElement(foundation),
                new BoundingBox(0, 65, 0, 0, 75, 0), 0, Rotation.NONE);
        PoolElementStructurePiece right = rigidTemplatePiece(new InlineSinglePoolElement(foundation),
                new BoundingBox(8, 65, 0, 8, 75, 0), 0, Rotation.NONE);
        PoolElementStructurePiece path = rigidTemplatePiece(new InlineSinglePoolElement(
                        template(List.of(block(0, 0, 0, Blocks.DIRT_PATH.defaultBlockState()))),
                        List.of(), StructureTemplatePool.Projection.TERRAIN_MATCHING),
                new BoundingBox(4, 65, 0, 4, 75, 0), 0, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(List.of(left, path, right));
        NativeStructureTerrainIntegrator.TerrainTarget target = surfaceTarget(start, StructureTerrainMode.FLATTEN);
        ((IrisStructureTerrain) target.terrain()).setHorizontalPadding(24);
        BoundingBox area = new BoundingBox(0, 0, 0, 8, 128, 0);
        Map<BlockPos, BlockState> blocks = flatTerrain(area, 96);
        for (int x : List.of(0, 8)) {
            blocks.remove(new BlockPos(x, 95, 0));
            blocks.remove(new BlockPos(x, 96, 0));
            put(blocks, x, 63, 0, Blocks.DIRT.defaultBlockState());
            put(blocks, x, 64, 0, Blocks.GRASS_BLOCK.defaultBlockState());
        }
        WorldGenLevel world = world(blocks);

        NativeStructureSurfaceFitter.prepareSurfaceStructures(world, area, List.of(target),
                (x, z) -> x == 0 || x == 8 ? 64 : 96, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);
        NativeStructureTemplateOccupancy.OccupancyResult occupancy = NativeStructureTemplateOccupancy.resolve(
                world, path, BlockPos.ZERO, area,
                NativeSurfaceTerrainSupport::forbiddenTemplateManager,
                area::isInside, cells -> {});
        Map<Long, NativeStructureTemplateOccupancy.LowestCell> pathGround =
                NativeStructureTemplateOccupancy.lowestFoundationCells(occupancy.cells());

        assertTrue(state(blocks, 4, 96, 0).isAir());
        assertEquals(1, pathGround.size());
        int pathY = pathGround.values().iterator().next().y();
        assertTrue("Path Y " + pathY, pathY >= 64 && pathY <= 67);
    }

    @Test
    public void flattenPublishesCutAndFillHeightsBeforeNativePathProjectionAtFeatures() throws Exception {
        ProtoChunk chunk = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.EMPTY,
                LevelHeightAccessor.create(0, 256), containerFactory(), null);
        chunk.setPersistedStatus(ChunkStatus.TERRAIN);
        for (int x = 0; x <= 8; x++) {
            int originalY = x < 4 ? 96 : 32;
            write(chunk, x, originalY - 1, 0, Blocks.DIRT.defaultBlockState());
            write(chunk, x, originalY, 0, Blocks.GRASS_BLOCK.defaultBlockState());
        }
        WorldgenTerrainHeightmaps.primeTerrain(chunk,
                (x, z) -> x == 15 ? 81 : x < 4 ? 97 : 33,
                (x, z) -> x == 15 ? 61 : x < 4 ? 97 : 33);
        StructureTemplate foundation = template(List.of(block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState())));
        PoolElementStructurePiece left = rigidTemplatePiece(new InlineSinglePoolElement(foundation),
                new BoundingBox(0, 65, 0, 0, 75, 0), 0, Rotation.NONE);
        PoolElementStructurePiece right = rigidTemplatePiece(new InlineSinglePoolElement(foundation),
                new BoundingBox(8, 65, 0, 8, 75, 0), 0, Rotation.NONE);
        PoolElementStructurePiece path = rigidTemplatePiece(new InlineSinglePoolElement(
                        template(List.of(block(0, 0, 0, Blocks.DIRT_PATH.defaultBlockState()),
                                block(8, 0, 0, Blocks.DIRT_PATH.defaultBlockState()))),
                        List.of(), StructureTemplatePool.Projection.TERRAIN_MATCHING),
                new BoundingBox(0, 65, 0, 8, 75, 0), 0, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(List.of(left, path, right));
        NativeStructureTerrainIntegrator.TerrainTarget target = surfaceTarget(start, StructureTerrainMode.FLATTEN);
        ((IrisStructureTerrain) target.terrain()).setHorizontalPadding(24);
        BoundingBox area = new BoundingBox(0, 0, 0, 8, 127, 0);
        WorldGenLevel world = world(chunk);

        NativeStructureSurfaceFitter.SurfaceTerrainPlan plan = NativeStructureSurfaceFitter.prepareSurfaceStructures(
                world, area, List.of(target), (x, z) -> x < 4 ? 96 : 32, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);

        assertEquals(96, chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, 0, 0));
        assertEquals(32, chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, 8, 0));
        plan.primeHeightmaps(chunk);
        chunk.setBlockState(new BlockPos(0, 85, 0), Blocks.OAK_PLANKS.defaultBlockState(), 2);
        NativeStructureTemplateOccupancy.OccupancyResult occupancy = NativeStructureTemplateOccupancy.resolve(
                world, path, BlockPos.ZERO, area,
                NativeSurfaceTerrainSupport::forbiddenTemplateManager,
                area::isInside, cells -> {});
        Map<Long, NativeStructureTemplateOccupancy.LowestCell> pathGround =
                NativeStructureTemplateOccupancy.lowestFoundationCells(occupancy.cells());

        assertEquals(2, pathGround.size());
        for (NativeStructureTemplateOccupancy.LowestCell cell : pathGround.values()) {
            assertEquals(64, cell.y());
            chunk.setBlockState(new BlockPos(cell.x(), cell.y(), cell.z()), cell.occupancy().state(), 2);
            assertTrue(legacySolid(chunk.getBlockState(new BlockPos(cell.x(), 63, cell.z()))));
            assertTrue(chunk.getBlockState(new BlockPos(cell.x(), 65, cell.z())).isAir());
            assertTrue(chunk.getBlockState(new BlockPos(cell.x(), 66, cell.z())).isAir());
            assertEquals(64, chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, cell.x(), cell.z()));
            assertEquals(64, chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, cell.x(), cell.z()));
        }
        assertEquals(80, chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, 15, 0));
        assertEquals(60, chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, 15, 0));
    }

    @Test
    public void flattenSupportsProjectedRoadsAndTheirSurroundingGradeAcrossRoofCavities() throws Exception {
        ProtoChunk chunk = new ProtoChunk(new ChunkPos(0, 0), UpgradeData.EMPTY,
                LevelHeightAccessor.create(0, 256), containerFactory(), null);
        chunk.setPersistedStatus(ChunkStatus.TERRAIN);
        for (int x = 0; x <= 8; x++) {
            int originalY = x == 0 || x == 8 ? 64 : 96;
            write(chunk, x, 20, 0, Blocks.STONE.defaultBlockState());
            write(chunk, x, originalY - 1, 0, Blocks.DIRT.defaultBlockState());
            write(chunk, x, originalY, 0, Blocks.GRASS_BLOCK.defaultBlockState());
        }
        write(chunk, 6, 50, 0, Blocks.WATER.defaultBlockState());
        WorldgenTerrainHeightmaps.primeTerrain(chunk,
                (x, z) -> x == 0 || x == 8 ? 65 : 97,
                (x, z) -> x == 0 || x == 8 ? 65 : 97);
        StructureTemplate foundation = template(List.of(block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState())));
        PoolElementStructurePiece left = rigidTemplatePiece(new InlineSinglePoolElement(foundation),
                new BoundingBox(0, 65, 0, 0, 75, 0), 0, Rotation.NONE);
        PoolElementStructurePiece right = rigidTemplatePiece(new InlineSinglePoolElement(foundation),
                new BoundingBox(8, 65, 0, 8, 75, 0), 0, Rotation.NONE);
        PoolElementStructurePiece path = rigidTemplatePiece(new InlineSinglePoolElement(
                        template(List.of(block(0, 0, 0, Blocks.DIRT_PATH.defaultBlockState()),
                                block(1, 0, 0, Blocks.AIR.defaultBlockState()),
                                block(2, 0, 0, Blocks.DIRT_PATH.defaultBlockState()))),
                        List.of(), StructureTemplatePool.Projection.TERRAIN_MATCHING),
                new BoundingBox(4, 65, 0, 6, 75, 0), 0, Rotation.NONE);
        StructureStart start = rigidSurfaceStart(List.of(left, path, right));
        NativeStructureTerrainIntegrator.TerrainTarget target = surfaceTarget(start, StructureTerrainMode.FLATTEN);
        ((IrisStructureTerrain) target.terrain()).setHorizontalPadding(24).setFlattenRange(32);
        BoundingBox area = new BoundingBox(0, 0, 0, 8, 127, 0);
        WorldGenLevel world = world(chunk);

        NativeStructureSurfaceFitter.SurfaceTerrainPlan plan = NativeStructureSurfaceFitter.prepareSurfaceStructures(
                world, area, List.of(target), (x, z) -> x == 0 || x == 8 ? 64 : 96, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);
        plan.primeHeightmaps(chunk);
        NativeStructureTemplateOccupancy.OccupancyResult occupancy = NativeStructureTemplateOccupancy.resolve(
                world, path, BlockPos.ZERO, area,
                NativeSurfaceTerrainSupport::forbiddenTemplateManager,
                area::isInside, cells -> {});
        Map<Long, NativeStructureTemplateOccupancy.LowestCell> pathGround =
                NativeStructureTemplateOccupancy.lowestFoundationCells(occupancy.cells());

        assertEquals(2, pathGround.size());
        for (NativeStructureTemplateOccupancy.LowestCell cell : pathGround.values()) {
            write(chunk, cell.x(), cell.y(), cell.z(), cell.occupancy().state());
            assertTrue(cell.y() > 64 && cell.y() < 72);
            assertTrue(legacySolid(chunk.getBlockState(new BlockPos(cell.x(), cell.y() - 1, cell.z()))));
            assertTrue(chunk.getBlockState(new BlockPos(cell.x(), cell.y() + 1, cell.z())).isAir());
        }
        int roadY = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, 4, 0);
        for (int y = roadY - 32; y < roadY; y++) {
            assertTrue("Missing road support at " + y, legacySolid(chunk.getBlockState(new BlockPos(4, y, 0))));
        }
        assertTrue(chunk.getBlockState(new BlockPos(4, roadY - 33, 0)).isAir());
        int adjacentY = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, 5, 0);
        for (int y = adjacentY - 32; y < adjacentY; y++) {
            assertTrue("Missing ground between road cells at " + y,
                    legacySolid(chunk.getBlockState(new BlockPos(5, y, 0))));
        }
        assertEquals(Blocks.WATER.defaultBlockState(), chunk.getBlockState(new BlockPos(6, 50, 0)));
        assertTrue(chunk.getBlockState(new BlockPos(6, 49, 0)).isAir());
    }

    @Test
    public void flattenBuildsAContinuousVillageGradeBetweenSparseFoundations() throws Exception {
        StructureTemplate foundation = template(List.of(block(0, 0, 0, Blocks.COBBLESTONE.defaultBlockState())));
        List<PoolElementStructurePiece> pieces = new ArrayList<>();
        for (int x : List.of(0, 8)) {
            for (int z : List.of(0, 8)) {
                pieces.add(rigidTemplatePiece(new InlineSinglePoolElement(foundation),
                        new BoundingBox(x, 65, z, x, 75, z), 0, Rotation.NONE));
            }
        }
        StructureStart start = rigidSurfaceStart(pieces);
        NativeStructureTerrainIntegrator.TerrainTarget target = surfaceTarget(start, StructureTerrainMode.FLATTEN);
        ((IrisStructureTerrain) target.terrain()).setHorizontalPadding(24).setFlattenRange(64);
        BoundingBox area = new BoundingBox(0, 0, 0, 8, 127, 8);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (int x = 0; x <= 8; x++) {
            for (int z = 0; z <= 8; z++) {
                int originalY = (x == 0 || x == 8) && (z == 0 || z == 8) ? 64 : 96;
                put(blocks, x, 20, z, Blocks.STONE.defaultBlockState());
                put(blocks, x, originalY - 1, z, Blocks.DIRT.defaultBlockState());
                put(blocks, x, originalY, z, Blocks.GRASS_BLOCK.defaultBlockState());
            }
        }
        NativeStructureSurfaceFitter.SurfaceTerrainPlan plan = NativeStructureSurfaceFitter.prepareSurfaceStructures(
                world(blocks), area, List.of(target),
                (x, z) -> (x == 0 || x == 8) && (z == 0 || z == 8) ? 64 : 96, SeaSurface.NONE, StructureWater.DRY, PlainSurfaceStrata.STRATA);

        for (int x = 0; x <= 8; x++) {
            for (int z = 0; z <= 8; z++) {
                int groundY = plan.flattenedHeights().get(NativeStructureTemplateOccupancy.columnKey(x, z)) - 1;
                assertTrue("Village grade at " + x + "," + z + ": " + groundY, groundY >= 64 && groundY <= 70);
                boolean originalFoundation = (x == 0 || x == 8) && (z == 0 || z == 8);
                int supportY = originalFoundation ? 63 : 20;
                for (int y = supportY; y <= groundY; y++) {
                    assertTrue("Disconnected village ground at " + x + "," + y + "," + z,
                            legacySolid(state(blocks, x, y, z)));
                }
                if (originalFoundation) {
                    for (int y = 21; y < supportY; y++) {
                        assertTrue("Cave beneath foundation at " + x + "," + y + "," + z,
                                state(blocks, x, y, z).isAir());
                    }
                }
                for (int y = groundY + 1; y <= 96; y++) {
                    assertTrue("Roof remains above village at " + x + "," + y + "," + z,
                            state(blocks, x, y, z).isAir());
                }
            }
        }
    }

    private static final class FlattenDesertPiece extends DesertPyramidPiece {
        private FlattenDesertPiece() {
            super(RandomSource.create(29L), 0, 0);
        }

        private boolean attemptVanillaAlignment() {
            return updateHeightPositionToLowestGroundHeight((LevelAccessor) null, -2);
        }
    }

    // Vanilla still uses this Mojang-deprecated API and offers no replacement; the test mirrors it.
    @SuppressWarnings("deprecation")
    private static boolean legacySolid(BlockState state) {
        return state.isSolid();
    }
}
