package art.arcane.iris.nativegen;

import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureReflection;
import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureTerrainIntegrator;
import com.mojang.datafixers.util.Either;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NativeStructurePostProcessorTemplateAirTest extends NativeSurfaceTerrainSupport {
    @Test
    public void singlePoolTemplateFieldMatchesTheRuntimeContract() {
        Field field = NativeStructureReflection.resolveSinglePoolTemplateField();

        assertEquals(SinglePoolElement.class, field.getDeclaringClass());
        assertEquals(Either.class, field.getType());
        assertTrue(Modifier.isProtected(field.getModifiers()));
        assertTrue(Modifier.isFinal(field.getModifiers()));
        assertFalse(Modifier.isStatic(field.getModifiers()));
        assertTrue(field.trySetAccessible());
    }

    @Test
    public void runtimeTemplatesAndLegacyAirUseTheExactContract() {
        StructureTemplate runtimeTemplate = new StructureTemplate();

        assertEquals(runtimeTemplate, NativeStructureReflection.resolveTemplateReference(
                Either.right(runtimeTemplate), null));
        assertFalse(NativeStructureTerrainIntegrator.shouldClearLegacyAir(79, 80, false));
        assertTrue(NativeStructureTerrainIntegrator.shouldClearLegacyAir(80, 80, false));
        assertTrue(NativeStructureTerrainIntegrator.shouldClearLegacyAir(96, 80, false));
        assertFalse(NativeStructureTerrainIntegrator.shouldClearLegacyAir(96, 80, true));
    }

    @Test
    public void rotatedTemplateAirClearsOnlyInsideTheChunkAndAboveTheFloor() throws Exception {
        StructureTemplate.StructureBlockInfo clear = new StructureTemplate.StructureBlockInfo(
                new BlockPos(1, 0, 0), Blocks.AIR.defaultBlockState(), null);
        StructureTemplate.StructureBlockInfo belowFloor = new StructureTemplate.StructureBlockInfo(
                new BlockPos(0, -1, 0), Blocks.AIR.defaultBlockState(), null);
        StructureTemplate.StructureBlockInfo outsideChunk = new StructureTemplate.StructureBlockInfo(
                new BlockPos(3, 0, 0), Blocks.AIR.defaultBlockState(), null);
        StructureTemplate template = template(List.of(clear, belowFloor, outsideChunk));
        BlockPos origin = new BlockPos(10, 80, 10);
        StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(Rotation.CLOCKWISE_90);
        BlockPos clearPosition = origin.offset(StructureTemplate.calculateRelativePosition(settings, clear.pos()));
        BlockPos belowFloorPosition = origin.offset(
                StructureTemplate.calculateRelativePosition(settings, belowFloor.pos()));
        BlockPos outsidePosition = origin.offset(
                StructureTemplate.calculateRelativePosition(settings, outsideChunk.pos()));
        BoundingBox area = new BoundingBox(
                Math.min(clearPosition.getX(), belowFloorPosition.getX()),
                Math.min(clearPosition.getY(), belowFloorPosition.getY()),
                Math.min(clearPosition.getZ(), belowFloorPosition.getZ()),
                Math.max(clearPosition.getX(), belowFloorPosition.getX()),
                Math.max(clearPosition.getY(), belowFloorPosition.getY()),
                Math.max(clearPosition.getZ(), belowFloorPosition.getZ()));
        settings.setBoundingBox(area);
        assertFalse(area.isInside(outsidePosition));
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        blocks.put(clearPosition, Blocks.DIRT.defaultBlockState());
        blocks.put(belowFloorPosition, Blocks.DIRT.defaultBlockState());
        blocks.put(outsidePosition, Blocks.DIRT.defaultBlockState());

        NativeStructureTerrainIntegrator.clearTemplateAir(
                world(blocks), template, origin, 80, settings);

        assertEquals(Blocks.AIR.defaultBlockState(), blocks.get(clearPosition));
        assertEquals(Blocks.DIRT.defaultBlockState(), blocks.get(belowFloorPosition));
        assertEquals(Blocks.DIRT.defaultBlockState(), blocks.get(outsidePosition));
    }

    @Test
    public void unrelatedPieceBoundsAreRejectedBeforeTemplateScanning() {
        BoundingBox area = new BoundingBox(0, -64, 0, 15, 319, 15);

        assertTrue(NativeStructureTerrainIntegrator.intersects(
                new BoundingBox(15, 60, 15, 30, 90, 30), area));
        assertFalse(NativeStructureTerrainIntegrator.intersects(
                new BoundingBox(16, 60, 16, 30, 90, 30), area));
        assertFalse(NativeStructureTerrainIntegrator.intersects(
                new BoundingBox(0, 320, 0, 15, 350, 15), area));
    }

    @Test
    public void templateAirDoesNotEraseTreesInsideVillagePieces() throws Exception {
        BlockPos origin = new BlockPos(0, 80, 0);
        StructureTemplate template = template(List.of(
                new StructureTemplate.StructureBlockInfo(BlockPos.ZERO, Blocks.AIR.defaultBlockState(), null)));
        StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(Rotation.NONE);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        BlockState log = Blocks.OAK_LOG.defaultBlockState();
        blocks.put(origin, log);

        NativeStructureTerrainIntegrator.clearTemplateAir(
                world(blocks), template, origin, 80, settings);

        assertEquals(log, blocks.get(origin));
    }
}
