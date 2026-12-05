package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class JigsawStudioPreviewPlannerTest {
    @Test
    public void planUsesPlacedPieceCenterAndExactBlockState() throws Exception {
        NativeBlockState stone = mock(NativeBlockState.class);
        when(stone.key()).thenReturn("minecraft:stone");
        IrisObject object = new IrisObject(3, 3, 3);
        object.setUnsigned(2, 1, 0, stone);
        PlacedStructurePiece piece = piece(object, 100, 70, -40, IrisObjectRotation.of(0, 0, 0));

        JigsawStudioPreviewPlanner.PreviewPlan plan = JigsawStudioPreviewPlanner.plan(List.of(piece));

        assertEquals(1, plan.blocks().size());
        assertEquals(
                "minecraft:stone",
                plan.blocks().get(new JigsawStudioPreviewPlanner.BlockPosition(101, 70, -41)));
        assertEquals(99, plan.bounds().minimumX());
        assertEquals(101, plan.bounds().maximumX());
        assertEquals(-41, plan.bounds().minimumZ());
        assertEquals(-39, plan.bounds().maximumZ());
    }

    @Test
    public void structureVoidRemovesAPreviouslyAuthoredPreviewCell() throws Exception {
        NativeBlockState stone = mock(NativeBlockState.class);
        when(stone.key()).thenReturn("minecraft:stone");
        NativeBlockState structureVoid = mock(NativeBlockState.class);
        when(structureVoid.key()).thenReturn("minecraft:structure_void");
        IrisObject object = new IrisObject(1, 1, 1);
        object.setUnsigned(0, 0, 0, stone);
        object.setUnsigned(0, 0, 0, structureVoid);

        JigsawStudioPreviewPlanner.PreviewPlan plan = JigsawStudioPreviewPlanner.plan(List.of(
                piece(object, 0, 65, 0, IrisObjectRotation.of(0, 0, 0))));

        assertTrue(plan.blocks().isEmpty());
        assertFalse(plan.bounds().isEmpty());
    }

    @Test
    public void emptyAssemblyProducesAnEmptyPlan() throws Exception {
        JigsawStudioPreviewPlanner.PreviewPlan plan = JigsawStudioPreviewPlanner.plan(List.of());

        assertTrue(plan.blocks().isEmpty());
        assertTrue(plan.bounds().isEmpty());
    }

    @Test
    public void uncertainPositionIsReappliedWhenSuccessivePlansMatch() {
        JigsawStudioPreviewPlanner.BlockPosition position =
                new JigsawStudioPreviewPlanner.BlockPosition(4, 70, 9);

        assertTrue(JigsawStudioPreviewPlanner.requiresUpdate(
                position,
                Map.of(position, "minecraft:stone"),
                Map.of(position, "minecraft:stone"),
                Set.of(position)));
        assertFalse(JigsawStudioPreviewPlanner.requiresUpdate(
                position,
                Map.of(position, "minecraft:stone"),
                Map.of(position, "minecraft:stone"),
                Set.of()));
    }

    private static PlacedStructurePiece piece(
            IrisObject object,
            int x,
            int y,
            int z,
            IrisObjectRotation rotation
    ) {
        int minimumX = x - object.getW() / 2;
        int minimumY = y - object.getH() / 2;
        int minimumZ = z - object.getD() / 2;
        return new PlacedStructurePiece(
                new IrisJigsawPiece().setObject("preview"),
                object,
                x,
                y,
                z,
                rotation,
                minimumX,
                minimumY,
                minimumZ,
                minimumX + object.getW() - 1,
                minimumY + object.getH() - 1,
                minimumZ + object.getD() - 1);
    }
}
