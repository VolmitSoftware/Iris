package art.arcane.iris.nativegen;

import art.arcane.iris.structure.placement.IrisStructureTerrain;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureFoundationBuilder;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureReferenceEnvelope;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureSurfaceFitter;
import art.arcane.volmlib.util.structure.StructureTerrainMode;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NativeStructurePostProcessorTerrainEnvelopeTest extends NativeSurfaceTerrainSupport {
    @Test
    public void sparseStiltGridIsDeterministicAndPreflightsGround() {
        assertTrue(NativeStructureFoundationBuilder.isStiltColumn(0, 0, 4));
        assertTrue(NativeStructureFoundationBuilder.isStiltColumn(-4, 8, 4));
        assertFalse(NativeStructureFoundationBuilder.isStiltColumn(1, 0, 4));
        assertTrue(NativeStructureFoundationBuilder.isStiltColumn(1, 1, 1));

        Map<BlockPos, BlockState> blocks = new HashMap<>();
        put(blocks, 0, 7, 0, Blocks.DEEPSLATE.defaultBlockState());
        put(blocks, 0, 8, 0, Blocks.SCULK_VEIN.defaultBlockState());
        BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();

        assertEquals(7, NativeStructureFoundationBuilder.findStiltAnchorY(
                world(blocks), 0, 0, 10, 2, -64, -64, position));
        assertEquals(Integer.MIN_VALUE, NativeStructureFoundationBuilder.findStiltAnchorY(
                world(blocks), 0, 0, 10, 1, -64, -64, position));
        assertEquals(Integer.MIN_VALUE, NativeStructureFoundationBuilder.findStiltAnchorY(
                world(new HashMap<>()), 0, 0, 10, 64, -64, -64, position));
    }

    @Test
    public void nativeTerrainEnvelopePersistsHorizontalReferenceCoverage() {
        StructureStart generated = desertStart();
        BoundingBox content = generated.getBoundingBox();
        IrisStructureTerrain terrain = new IrisStructureTerrain()
                .setMode(StructureTerrainMode.FORCE_CARVE)
                .setHorizontalPadding(24);

        StructureStart wrapped = NativeStructureReferenceEnvelope.wrap(
                generated,
                generated.getStructure(),
                0,
                terrain);
        BoundingBox referenceBounds = NativeStructureReferenceEnvelope.referenceBounds(
                wrapped, wrapped.getStructure(), terrain);

        assertEquals(content, NativeStructureReferenceEnvelope.contentBounds(wrapped));
        assertEquals(content, wrapped.getBoundingBox());
        assertEquals(content.minX() - 24, referenceBounds.minX());
        assertEquals(content.minZ() - 24, referenceBounds.minZ());
        assertEquals(content.maxX() + 24, referenceBounds.maxX());
        assertEquals(content.maxZ() + 24, referenceBounds.maxZ());
        assertEquals(generated.getPieces().size(), wrapped.getPieces().size());
    }

    @Test
    public void nativeVacuumReservesItsFixedSurfaceFalloff() {
        StructureStart generated = desertStart(TerrainAdjustment.NONE);
        BoundingBox content = NativeStructureReferenceEnvelope.contentBounds(generated);
        IrisStructureTerrain terrain = new IrisStructureTerrain()
                .setMode(StructureTerrainMode.VACUUM)
                .setHorizontalPadding(64);

        BoundingBox references = NativeStructureReferenceEnvelope.referenceBounds(
                generated, generated.getStructure(), terrain);

        assertEquals(content.minX() - NativeStructureSurfaceFitter.surfaceTerrainRadius(),
                references.minX());
        assertEquals(content.maxX() + NativeStructureSurfaceFitter.surfaceTerrainRadius(),
                references.maxX());
        assertEquals(content.minZ() - NativeStructureSurfaceFitter.surfaceTerrainRadius(),
                references.minZ());
        assertEquals(content.maxZ() + NativeStructureSurfaceFitter.surfaceTerrainRadius(),
                references.maxZ());
    }

    @Test
    public void nativeTerrainEnvelopeClipsOptionalCoverageWithoutDroppingContent() {
        StructureStart generated = desertStart();
        ChunkPos origin = generated.getChunkPos();
        BoundingBox content = NativeStructureReferenceEnvelope.contentBounds(generated);
        IrisStructureTerrain terrain = new IrisStructureTerrain()
                .setMode(StructureTerrainMode.FORCE_CARVE)
                .setHorizontalPadding(124);

        BoundingBox references = NativeStructureReferenceEnvelope.referenceBounds(
                generated, generated.getStructure(), terrain, "test:clipped_terrain");
        StructureStart published = NativeStructureReferenceEnvelope.wrapForPublication(
                generated, generated.getStructure(), 0, terrain, "test:clipped_terrain");

        assertEquals(Math.max(content.minX() - 124, (origin.x() - 8) << 4), references.minX());
        assertEquals(Math.min(content.maxX() + 124, ((origin.x() + 8) << 4) + 15), references.maxX());
        assertEquals(Math.max(content.minZ() - 124, (origin.z() - 8) << 4), references.minZ());
        assertEquals(Math.min(content.maxZ() + 124, ((origin.z() + 8) << 4) + 15), references.maxZ());
        assertTrue(references.isInside(content.getCenter()));
        assertTrue(published.isValid());
        assertEquals(1, generated.getPieces().size());
    }
}
