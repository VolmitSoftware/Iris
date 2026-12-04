package art.arcane.iris.nativegen;

import art.arcane.iris.structure.placement.IrisStructureTerrain;
import art.arcane.volmlib.nativelib.terrain.structure.StructureWater;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureTerrainIntegrator;
import art.arcane.volmlib.util.structure.StructureCarveShape;
import art.arcane.volmlib.util.structure.StructureCarvingFootprint;
import art.arcane.volmlib.util.structure.StructureTerrainMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.structures.DesertPyramidPiece;
import net.minecraft.world.level.levelgen.structure.structures.DesertPyramidStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class NativeStructurePostProcessorForceCarveTest extends NativeSurfaceTerrainSupport {
    private static final int SLAB_DEPTH = 512;

    private static final int SLAB_MIN_Y = 64;

    private static final int SLAB_PADDING = 14;

    private static final int SLAB_WIDTH = 16;

    @Test
    public void nativeVacuumLeavesPieceBlocksForSurfaceFitting() {
        StructureStart start = desertStart();
        BoundingBox bounds = start.getPieces().getFirst().getBoundingBox();
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        put(blocks, bounds.minX(), bounds.minY(), bounds.minZ(), Blocks.STONE.defaultBlockState());

        NativeStructureTerrainIntegrator.integrateTerrain(
                world(blocks), bounds, "minecraft:desert_pyramid", start,
                new IrisStructureTerrain().setMode(StructureTerrainMode.VACUUM), null, StructureWater.DRY);

        assertEquals(Blocks.STONE.defaultBlockState(),
                state(blocks, bounds.minX(), bounds.minY(), bounds.minZ()));
    }

    @Test
    public void nativeForceCarveHonorsConfiguredPadding() {
        StructureStart start = desertStart();
        BoundingBox bounds = start.getPieces().getFirst().getBoundingBox();
        BoundingBox area = new BoundingBox(
                bounds.minX() - 1, bounds.minY(), bounds.minZ() - 1,
                bounds.maxX() + 1, bounds.maxY() + 1, bounds.maxZ() + 1);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        put(blocks, bounds.maxX() + 1, bounds.minY(), bounds.maxZ(),
                Blocks.STONE.defaultBlockState());
        put(blocks, bounds.maxX(), bounds.maxY() + 1, bounds.maxZ(),
                Blocks.STONE.defaultBlockState());

        NativeStructureTerrainIntegrator.integrateTerrain(
                world(blocks), area, "minecraft:desert_pyramid", start,
                new IrisStructureTerrain()
                        .setMode(StructureTerrainMode.FORCE_CARVE)
                        .setHorizontalPadding(1)
                        .setCeilingPadding(1), null, StructureWater.DRY);

        assertEquals(Blocks.AIR.defaultBlockState(),
                state(blocks, bounds.maxX() + 1, bounds.minY(), bounds.maxZ()));
        assertEquals(Blocks.AIR.defaultBlockState(),
                state(blocks, bounds.maxX(), bounds.maxY() + 1, bounds.maxZ()));
    }

    @Test
    public void nativeForceCarveUsesPieceUnionInsteadOfCombinedBounds() {
        Structure structure = new DesertPyramidStructure(
                new Structure.StructureSettings(HolderSet.empty()));
        DesertPyramidPiece first = new DesertPyramidPiece(RandomSource.create(7L), 0, 0);
        DesertPyramidPiece second = new DesertPyramidPiece(RandomSource.create(8L), 0, 0);
        second.move(64, 0, 0);
        StructureStart start = new StructureStart(
                structure, new ChunkPos(0, 0), 0,
                new PiecesContainer(List.of(first, second)));
        BoundingBox firstBounds = first.getBoundingBox();
        BoundingBox secondBounds = second.getBoundingBox();
        int gapX = (firstBounds.maxX() + secondBounds.minX()) / 2;
        int y = firstBounds.minY();
        int z = firstBounds.minZ();
        BoundingBox area = new BoundingBox(
                firstBounds.minX(), y, z,
                secondBounds.maxX(), y, z);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        put(blocks, firstBounds.minX(), y, z, Blocks.STONE.defaultBlockState());
        put(blocks, gapX, y, z, Blocks.STONE.defaultBlockState());

        NativeStructureTerrainIntegrator.integrateTerrain(
                world(blocks), area, "minecraft:ancient_city", start,
                new IrisStructureTerrain().setMode(StructureTerrainMode.FORCE_CARVE), null, StructureWater.DRY);

        assertEquals(Blocks.AIR.defaultBlockState(),
                state(blocks, firstBounds.minX(), y, z));
        assertEquals(Blocks.STONE.defaultBlockState(),
                state(blocks, gapX, y, z));
    }

    @Test
    public void templateBackedColumnsUseTheTemplateAirComplement() throws Exception {
        StructureTemplate template = template(List.of(
                new StructureTemplate.StructureBlockInfo(
                        new BlockPos(0, 0, 0), Blocks.AIR.defaultBlockState(), null),
                new StructureTemplate.StructureBlockInfo(
                        new BlockPos(0, 1, 0), Blocks.AIR.defaultBlockState(), null),
                new StructureTemplate.StructureBlockInfo(
                        new BlockPos(0, 2, 0), Blocks.DEEPSLATE_BRICKS.defaultBlockState(), null),
                new StructureTemplate.StructureBlockInfo(
                        new BlockPos(1, 0, 0), Blocks.STRUCTURE_VOID.defaultBlockState(), null),
                new StructureTemplate.StructureBlockInfo(
                        new BlockPos(1, 1, 0), Blocks.DEEPSLATE.defaultBlockState(), null),
                new StructureTemplate.StructureBlockInfo(
                        new BlockPos(1, 2, 0), Blocks.DEEPSLATE.defaultBlockState(), null)));
        Map<Long, int[]> columns = new HashMap<>();

        assertTrue(NativeStructureTerrainIntegrator.emitTemplateColumns(
                List.of(template), new BlockPos(0, 0, 0), Rotation.NONE,
                new BoundingBox(0, 0, 0, 1, 2, 0),
                (x, z, minY, maxY) -> columns.put((long) x << 32 | z & 0xffffffffL,
                        new int[]{minY, maxY})));

        assertEquals(2, columns.size());
        assertArrayEquals(new int[]{2, 2}, columns.get(0L));
        assertArrayEquals(new int[]{1, 2}, columns.get(1L << 32));
    }

    @Test
    public void fullyVoidTemplateColumnsAreNotCarveSources() throws Exception {
        StructureTemplate template = template(List.of(
                new StructureTemplate.StructureBlockInfo(
                        new BlockPos(0, 0, 0), Blocks.AIR.defaultBlockState(), null),
                new StructureTemplate.StructureBlockInfo(
                        new BlockPos(0, 1, 0), Blocks.STRUCTURE_VOID.defaultBlockState(), null)));
        Map<Long, int[]> columns = new HashMap<>();

        assertTrue(NativeStructureTerrainIntegrator.emitTemplateColumns(
                List.of(template), new BlockPos(0, 0, 0), Rotation.NONE,
                new BoundingBox(0, 0, 0, 0, 1, 0),
                (x, z, minY, maxY) -> columns.put((long) x << 32 | z & 0xffffffffL,
                        new int[]{minY, maxY})));

        assertTrue(columns.isEmpty());
    }

    @Test
    public void nonTemplatePiecesFallBackToTheirBoundingBoxColumns() {
        StructureStart start = desertStart();
        BoundingBox bounds = start.getPieces().getFirst().getBoundingBox();

        StructureCarvingFootprint footprint = NativeStructureTerrainIntegrator.carveFootprint(
                start, 4, NativeSurfaceTerrainSupport::forbiddenTemplateManager);

        assertEquals(bounds.minX() - 4, footprint.minX());
        assertEquals(bounds.maxX() + 4, footprint.maxX());
        assertEquals(bounds.minZ() - 4, footprint.minZ());
        assertEquals(bounds.maxZ() + 4, footprint.maxZ());
        assertEquals(0L, footprint.distanceSquaredAt(bounds.minX(), bounds.minZ()));
        assertEquals(32L, footprint.distanceSquaredAt(bounds.minX() - 4, bounds.minZ() - 4));
        assertEquals(bounds.minY(), footprint.sourceMinYAt(bounds.minX(), bounds.minZ()));
        assertEquals(bounds.maxY(), footprint.sourceMaxYAt(bounds.minX(), bounds.minZ()));
    }

    @Test
    public void carveFootprintIsComputedOncePerStartAndPadding() {
        StructureStart start = desertStart();

        StructureCarvingFootprint first = NativeStructureTerrainIntegrator.carveFootprint(
                start, 6, NativeSurfaceTerrainSupport::forbiddenTemplateManager);
        StructureCarvingFootprint repeated = NativeStructureTerrainIntegrator.carveFootprint(
                start, 6, NativeSurfaceTerrainSupport::forbiddenTemplateManager);
        StructureCarvingFootprint widened = NativeStructureTerrainIntegrator.carveFootprint(
                start, 7, NativeSurfaceTerrainSupport::forbiddenTemplateManager);
        StructureCarvingFootprint other = NativeStructureTerrainIntegrator.carveFootprint(
                desertStart(), 6, NativeSurfaceTerrainSupport::forbiddenTemplateManager);

        assertSame(first, repeated);
        assertNotSame(first, widened);
        assertNotSame(first, other);
    }

    @Test
    public void concurrentCarveRequestsShareOneFootprintBuild() throws Exception {
        StructureStart start = desertStart();
        int requestCount = 16;
        ExecutorService executor = Executors.newFixedThreadPool(requestCount);
        CountDownLatch ready = new CountDownLatch(requestCount);
        CountDownLatch release = new CountDownLatch(1);
        List<Future<StructureCarvingFootprint>> futures = new ArrayList<>();
        try {
            for (int request = 0; request < requestCount; request++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    release.await();
                    return NativeStructureTerrainIntegrator.carveFootprint(
                            start, 11,
                            NativeSurfaceTerrainSupport::forbiddenTemplateManager);
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            release.countDown();
            StructureCarvingFootprint expected = futures.getFirst().get();
            for (Future<StructureCarvingFootprint> future : futures) {
                assertSame(expected, future.get());
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    public void carveFootprintCacheStaysInsideItsCellBudget() {
        for (int index = 0; index < 40; index++) {
            NativeStructureTerrainIntegrator.carveFootprint(
                    desertStart(), 128,
                    NativeSurfaceTerrainSupport::forbiddenTemplateManager);
        }

        assertTrue(NativeStructureTerrainIntegrator.cachedCarveFootprintCells()
                <= NativeStructureTerrainIntegrator.maximumCachedCarveFootprintCells());
    }

    @Test
    public void organicCarveNeverCutsBelowTheColumnSupportingFloor() {
        StructureStart start = desertStart();
        BoundingBox bounds = start.getPieces().getFirst().getBoundingBox();
        NativeStructureTerrainIntegrator.OrganicCarve carve = organicCarve(start, 6);
        BoundingBox area = new BoundingBox(
                bounds.minX() - 6, bounds.minY() - 4, bounds.minZ() - 6,
                bounds.maxX() + 6, bounds.maxY() + 12, bounds.maxZ() + 6);
        Map<BlockPos, BlockState> blocks = fill(area);

        NativeStructureTerrainIntegrator.carveOrganicColumns(world(blocks), area, StructureWater.DRY, carve);

        int centerX = bounds.minX() + bounds.getXSpan() / 2;
        int centerZ = bounds.minZ() + bounds.getZSpan() / 2;
        assertEquals(Blocks.AIR.defaultBlockState(), state(blocks, centerX, bounds.minY(), centerZ));
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                for (int y = area.minY(); y < bounds.minY(); y++) {
                    assertEquals(Blocks.STONE.defaultBlockState(), state(blocks, x, y, z));
                }
            }
        }
    }

    @Test
    public void lobedCarveStaysInsideTheUniformCarveAndRemovesLess() {
        StructureStart start = desertStart();
        BoundingBox bounds = start.getPieces().getFirst().getBoundingBox();
        BoundingBox area = new BoundingBox(
                bounds.minX() - 10, bounds.minY(), bounds.minZ() - 10,
                bounds.maxX() + 10, bounds.maxY() + 12, bounds.maxZ() + 10);
        Map<BlockPos, BlockState> uniformBlocks = fill(area);
        Map<BlockPos, BlockState> lobedBlocks = fill(area);

        NativeStructureTerrainIntegrator.carveOrganicColumns(
                world(uniformBlocks), area, StructureWater.DRY, organicCarve(start, 10, 0D));
        NativeStructureTerrainIntegrator.carveOrganicColumns(
                world(lobedBlocks), area, StructureWater.DRY, organicCarve(start, 10, 0.85D));

        int uniform = 0;
        int lobed = 0;
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                for (int y = area.minY(); y <= area.maxY(); y++) {
                    boolean uniformAir = state(uniformBlocks, x, y, z).isAir();
                    boolean lobedAir = state(lobedBlocks, x, y, z).isAir();
                    assertTrue("lobe carved outside the uniform padding at "
                            + x + "," + y + "," + z, uniformAir || !lobedAir);
                    uniform += uniformAir ? 1 : 0;
                    lobed += lobedAir ? 1 : 0;
                }
            }
        }

        assertTrue(lobed > 0);
        assertTrue("uniform " + uniform + " lobed " + lobed, lobed < uniform);
    }

    @Test
    public void lobedCarveDepthWandersAlongAStraightFootprintEdge() {
        int[] uniform = slabEdgeCarveDepths(0D);
        int[] lobed = slabEdgeCarveDepths(0.85D);

        assertTrue("uniform depths wander " + span(uniform), span(uniform) <= 2);
        assertTrue("lobed depths wander " + span(lobed), span(lobed) >= 6);
        for (int depth : lobed) {
            assertTrue(depth >= 0 && depth <= SLAB_PADDING);
        }
    }

    @Test
    public void organicCarveIsIdenticalAcrossNeighboringChunkContexts() {
        StructureStart start = desertStart();
        BoundingBox bounds = start.getPieces().getFirst().getBoundingBox();
        BoundingBox wide = new BoundingBox(
                bounds.minX() - 6, bounds.minY(), bounds.minZ() - 6,
                bounds.maxX() + 6, bounds.maxY() + 12, bounds.maxZ() + 6);
        BoundingBox narrow = new BoundingBox(
                bounds.maxX() - 3, bounds.minY(), bounds.maxZ() - 3,
                bounds.maxX() + 6, bounds.maxY() + 12, bounds.maxZ() + 6);
        Map<BlockPos, BlockState> wideBlocks = fill(wide);
        Map<BlockPos, BlockState> narrowBlocks = fill(narrow);

        // Each chunk context rebuilds its own noise channels from the shared start identity.
        NativeStructureTerrainIntegrator.carveOrganicColumns(
                world(wideBlocks), wide, StructureWater.DRY, organicCarve(start, 6));
        NativeStructureTerrainIntegrator.carveOrganicColumns(
                world(narrowBlocks), narrow, StructureWater.DRY, organicCarve(start, 6));

        int carved = 0;
        for (int x = narrow.minX(); x <= narrow.maxX(); x++) {
            for (int z = narrow.minZ(); z <= narrow.maxZ(); z++) {
                for (int y = narrow.minY(); y <= narrow.maxY(); y++) {
                    BlockState expected = state(wideBlocks, x, y, z);
                    assertEquals(expected, state(narrowBlocks, x, y, z));
                    if (expected.isAir()) {
                        carved++;
                    }
                }
            }
        }
        assertTrue(carved > 0);
    }

    @Test
    public void erodedForceCarveShrinkwrapsWithoutUnderminingTheFloor() {
        StructureStart start = desertStart();
        BoundingBox bounds = start.getPieces().getFirst().getBoundingBox();
        BoundingBox area = new BoundingBox(
                bounds.minX() - 6, bounds.minY() - 2, bounds.minZ() - 6,
                bounds.maxX() + 6, bounds.maxY() + 12, bounds.maxZ() + 6);
        Map<BlockPos, BlockState> blocks = fill(area);
        int centerX = bounds.minX() + bounds.getXSpan() / 2;
        int centerZ = bounds.minZ() + bounds.getZSpan() / 2;

        NativeStructureTerrainIntegrator.integrateTerrain(
                world(blocks), area, "minecraft:ancient_city", start,
                new IrisStructureTerrain()
                        .setMode(StructureTerrainMode.FORCE_CARVE)
                        .setShape(StructureCarveShape.ERODED)
                        .setHorizontalPadding(6)
                        .setCeilingPadding(8)
                        .setFloorPadding(0)
                        .setErosionStrength(1D)
                        .setErosionFrequency(0.05D), null, StructureWater.DRY);

        assertEquals(Blocks.AIR.defaultBlockState(), state(blocks, centerX, bounds.minY(), centerZ));
        assertEquals(Blocks.STONE.defaultBlockState(),
                state(blocks, centerX, bounds.minY() - 1, centerZ));
        assertEquals(Blocks.STONE.defaultBlockState(),
                state(blocks, area.minX(), area.maxY(), area.minZ()));
    }

    private static NativeStructureTerrainIntegrator.OrganicCarve organicCarve(
            StructureStart start, int horizontalPadding) {
        return organicCarve(start, horizontalPadding, 0.85D);
    }

    private static NativeStructureTerrainIntegrator.OrganicCarve organicCarve(
            StructureStart start, int horizontalPadding, double lobeStrength) {
        IrisStructureTerrain terrain = new IrisStructureTerrain()
                .setMode(StructureTerrainMode.FORCE_CARVE)
                .setShape(StructureCarveShape.ERODED)
                .setHorizontalPadding(horizontalPadding)
                .setCeilingPadding(8)
                .setFloorPadding(0)
                .setErosionStrength(1D)
                .setErosionFrequency(0.05D)
                .setLobeStrength(lobeStrength);
        return NativeStructureTerrainIntegrator.organicCarve(
                NativeStructureTerrainIntegrator.carveFootprint(start, horizontalPadding,
                        NativeSurfaceTerrainSupport::forbiddenTemplateManager),
                terrain, StructureCarveShape.ERODED, TEST_SEED);
    }

    /**
     * Outward carve depth for every column along the straight +X edge of a slab footprint, measured
     * inside the source vertical span so the boundary is decided purely by the horizontal threshold.
     * The slab spans several lobe wavelengths so a lobed boundary is distinguishable from a uniform one.
     */
    private static int[] slabEdgeCarveDepths(double lobeStrength) {
        StructureCarvingFootprint footprint = StructureCarvingFootprint.fromColumns(sink -> {
            for (int x = 0; x < SLAB_WIDTH; x++) {
                for (int z = 0; z < SLAB_DEPTH; z++) {
                    sink.column(x, z, SLAB_MIN_Y, SLAB_MIN_Y + 8);
                }
            }
            return true;
        }, SLAB_PADDING, 1_000_000);
        IrisStructureTerrain terrain = new IrisStructureTerrain()
                .setMode(StructureTerrainMode.FORCE_CARVE)
                .setShape(StructureCarveShape.ERODED)
                .setHorizontalPadding(SLAB_PADDING)
                .setCeilingPadding(8)
                .setFloorPadding(0)
                .setErosionStrength(1D)
                .setErosionFrequency(0.05D)
                .setLobeStrength(lobeStrength);
        int transectY = SLAB_MIN_Y + 4;
        BoundingBox area = new BoundingBox(
                SLAB_WIDTH, transectY, 0,
                SLAB_WIDTH - 1 + SLAB_PADDING, transectY, SLAB_DEPTH - 1);
        Map<BlockPos, BlockState> blocks = fill(area);

        NativeStructureTerrainIntegrator.carveOrganicColumns(world(blocks), area, StructureWater.DRY,
                NativeStructureTerrainIntegrator.organicCarve(
                        footprint, terrain, StructureCarveShape.ERODED, TEST_SEED));

        int[] depths = new int[SLAB_DEPTH];
        for (int z = 0; z < SLAB_DEPTH; z++) {
            int depth = 0;
            while (depth < SLAB_PADDING
                    && state(blocks, SLAB_WIDTH + depth, transectY, z).isAir()) {
                depth++;
            }
            depths[z] = depth;
        }
        return depths;
    }

    private static int span(int[] values) {
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        for (int value : values) {
            lowest = Math.min(lowest, value);
            highest = Math.max(highest, value);
        }
        return highest - lowest;
    }
}
