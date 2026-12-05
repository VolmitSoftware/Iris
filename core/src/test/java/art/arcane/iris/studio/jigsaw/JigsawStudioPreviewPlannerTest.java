package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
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

    @Test
    public void connectorFinalStatesReplaceTheBlocksAtTheirPositions() throws Exception {
        IrisObject object = new IrisObject(3, 3, 3);
        object.setUnsigned(1, 1, 0, state("minecraft:stone"));
        object.setUnsigned(1, 1, 2, state("minecraft:stone"));
        IrisJigsawPiece jigsawPiece = new IrisJigsawPiece().setObject("preview").setConnectors(new KList<>());
        jigsawPiece.getConnectors().add(connector(1, 1, 0, "minecraft:oak_planks"));
        jigsawPiece.getConnectors().add(connector(1, 1, 2, "minecraft:air"));

        try (PlatformBinding binding = PlatformBinding.open()) {
            NativeBlockState planks = state("minecraft:oak_planks");
            NativeBlockState air = state("minecraft:air");
            when(binding.registries().blockOrNull("minecraft:oak_planks", false)).thenReturn(planks);
            when(binding.registries().blockOrNull("minecraft:air", false)).thenReturn(air);

            JigsawStudioPreviewPlanner.PreviewPlan plan = JigsawStudioPreviewPlanner.plan(List.of(
                    piece(jigsawPiece, object, 100, 70, -40, IrisObjectRotation.of(0, 0, 0))));

            assertEquals(Map.of(new JigsawStudioPreviewPlanner.BlockPosition(100, 70, -41), "minecraft:oak_planks"),
                    plan.blocks());
        }
    }

    @Test
    public void aConnectorWhoseFinalStateCannotBeResolvedFailsThePreview() {
        IrisJigsawPiece jigsawPiece = new IrisJigsawPiece().setObject("preview").setConnectors(new KList<>());
        jigsawPiece.getConnectors().add(connector(0, 0, 0, "mod:unknown_block"));

        try (PlatformBinding ignored = PlatformBinding.open()) {
            IOException failure = assertThrows(IOException.class, () -> JigsawStudioPreviewPlanner.plan(List.of(
                    piece(jigsawPiece, new IrisObject(1, 1, 1), 0, 64, 0, IrisObjectRotation.of(0, 0, 0)))));

            assertEquals("Jigsaw Studio preview could not resolve a connector final state", failure.getMessage());
        }
    }

    @Test
    public void incompletePiecesAndConnectorsFailThePreview() {
        IrisJigsawPiece unplacedConnector = new IrisJigsawPiece().setObject("preview").setConnectors(new KList<>());
        unplacedConnector.getConnectors().add(new IrisJigsawConnector().setPosition(null));
        PlacedStructurePiece withoutObject = piece(new IrisJigsawPiece(), null, 0, 64, 0, IrisObjectRotation.of(0, 0, 0));

        assertThrows(IOException.class, () -> JigsawStudioPreviewPlanner.plan(List.of(withoutObject)));
        assertThrows(IOException.class, () -> JigsawStudioPreviewPlanner.plan(List.of(
                piece(unplacedConnector, new IrisObject(1, 1, 1), 0, 64, 0, IrisObjectRotation.of(0, 0, 0)))));
    }

    @Test
    public void aPieceWithoutConnectorsPreviewsOnlyItsBlocks() throws Exception {
        IrisJigsawPiece withoutConnectors = new IrisJigsawPiece().setObject("preview").setConnectors(null);

        JigsawStudioPreviewPlanner.PreviewPlan plan = JigsawStudioPreviewPlanner.plan(List.of(
                piece(withoutConnectors, objectWith(state("minecraft:stone")), 0, 64, 0, IrisObjectRotation.of(0, 0, 0))));

        assertEquals(Map.of(new JigsawStudioPreviewPlanner.BlockPosition(0, 64, 0), "minecraft:stone"), plan.blocks());
    }

    @Test
    public void updatesCarryOnlyChangedBlocksGroupedByChunk() {
        JigsawStudioPreviewPlanner.BlockPosition kept = new JigsawStudioPreviewPlanner.BlockPosition(1, 64, 1);
        JigsawStudioPreviewPlanner.BlockPosition removed = new JigsawStudioPreviewPlanner.BlockPosition(17, 64, 1);
        JigsawStudioPreviewPlanner.BlockPosition added = new JigsawStudioPreviewPlanner.BlockPosition(40, 64, -3);

        Map<Long, List<JigsawStudioPreviewPlanner.BlockUpdate>> updates = JigsawStudioPreviewPlanner.updates(
                Map.of(kept, "minecraft:stone", removed, "minecraft:dirt"),
                Map.of(kept, "minecraft:stone", added, "minecraft:glass"),
                Set.of());

        assertEquals(Map.of(
                JigsawStudioCapture.chunkKey(1, 0), List.of(new JigsawStudioPreviewPlanner.BlockUpdate(removed, "minecraft:air")),
                JigsawStudioCapture.chunkKey(2, -1), List.of(new JigsawStudioPreviewPlanner.BlockUpdate(added, "minecraft:glass"))),
                updates);
    }

    @Test
    public void previewBoundsKnowTheirCentreAndWhatTheyHold() {
        JigsawStudioPreviewPlanner.PreviewBounds bounds = new JigsawStudioPreviewPlanner.PreviewBounds(-10, 60, 4, 10, 80, 9);
        JigsawStudioPreviewPlanner.PreviewBounds empty = JigsawStudioPreviewPlanner.PreviewBounds.empty();

        assertEquals(0, bounds.centerX());
        assertEquals(6, bounds.centerZ());
        assertTrue(bounds.contains(-10, 60, 9));
        assertFalse(bounds.contains(-11, 60, 9));
        assertFalse(bounds.contains(0, 81, 5));
        assertFalse(bounds.contains(0, 70, 3));
        assertTrue(empty.isEmpty());
        assertEquals(0, empty.centerX());
        assertEquals(0, empty.centerZ());
        assertFalse(empty.contains(0, 0, 0));
    }

    private static IrisObject objectWith(NativeBlockState state) {
        IrisObject object = new IrisObject(1, 1, 1);
        if (state != null) {
            object.setUnsigned(0, 0, 0, state);
        }
        return object;
    }

    private static NativeBlockState state(String key) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.key()).thenReturn(key);
        return state;
    }

    private static IrisJigsawConnector connector(int x, int y, int z, String finalState) {
        return new IrisJigsawConnector().setPosition(new IrisPosition(x, y, z)).setFinalState(finalState);
    }

    private static PlacedStructurePiece piece(
            IrisObject object,
            int x,
            int y,
            int z,
            IrisObjectRotation rotation
    ) {
        return piece(new IrisJigsawPiece().setObject("preview"), object, x, y, z, rotation);
    }

    private static PlacedStructurePiece piece(
            IrisJigsawPiece jigsawPiece,
            IrisObject object,
            int x,
            int y,
            int z,
            IrisObjectRotation rotation
    ) {
        if (object == null) {
            return new PlacedStructurePiece(jigsawPiece, null, x, y, z, rotation, x, y, z, x, y, z);
        }
        int minimumX = x - object.getW() / 2;
        int minimumY = y - object.getH() / 2;
        int minimumZ = z - object.getD() / 2;
        return new PlacedStructurePiece(
                jigsawPiece,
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
