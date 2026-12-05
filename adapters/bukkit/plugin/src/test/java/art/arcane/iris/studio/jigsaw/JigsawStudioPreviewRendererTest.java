package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectRotation;
import org.bukkit.World;
import org.junit.Test;

import java.util.List;
import java.util.UUID;
import art.arcane.iris.testsupport.FakeScheduler;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class JigsawStudioPreviewRendererTest {
    @Test
    public void spatialPreviewFloatsAboveThePlanarEditingFloor() {
        PlacedStructurePiece source = piece(
                new IrisObject(3, 3, 3),
                10,
                10,
                10,
                IrisObjectRotation.of(0, 0, 0));

        PlacedStructurePiece planar = JigsawStudioEvaluator.alignPreviewPieces(
                List.of(source),
                JigsawStudioMode.PLANAR_JIGSAW).getFirst();
        PlacedStructurePiece spatial = JigsawStudioEvaluator.alignPreviewPieces(
                List.of(source),
                JigsawStudioMode.SPATIAL_JIGSAW).getFirst();

        assertEquals(JigsawStudioLayout.FLOOR_Y + 1, planar.getMinY());
        assertEquals(JigsawStudioLayout.FLOOR_Y + 48, spatial.getMinY());
        assertEquals(planar.getMinX(), spatial.getMinX());
        assertEquals(planar.getMinZ(), spatial.getMinZ());
    }

    @Test
    public void forgettingARequestDropsTrackingWithoutWorldCleanup() {
        World world = mock(World.class);
        UUID worldId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID requestId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        when(world.getUID()).thenReturn(worldId);
        JigsawStudioPreviewRenderer renderer = new JigsawStudioPreviewRenderer(new FakeScheduler().ownNothing().rejectTasks());
        renderer.render(
                world,
                requestId,
                1L,
                JigsawStudioPreviewPlanner.PreviewPlan.empty(),
                ignored -> {
                });
        assertTrue(renderer.bounds(requestId).isEmpty());
        clearInvocations(world);

        renderer.forgetRequest(requestId);

        assertNull(renderer.bounds(requestId));
        verifyNoInteractions(world);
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
