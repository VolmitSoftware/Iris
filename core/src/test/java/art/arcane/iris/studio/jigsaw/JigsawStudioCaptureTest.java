package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.JigsawJoint;
import art.arcane.iris.studio.jigsaw.JigsawStudioCapture.CapturedBlock;
import art.arcane.iris.studio.jigsaw.JigsawStudioCapture.CapturedConnector;
import art.arcane.iris.studio.jigsaw.JigsawStudioCapture.ChunkCaptureArea;
import art.arcane.iris.studio.jigsaw.JigsawStudioCapture.ChunkSnapshot;
import art.arcane.iris.studio.jigsaw.JigsawStudioCapture.LocalPosition;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class JigsawStudioCaptureTest {
    private static final JigsawStudioCellDimensions WORKCELL = new JigsawStudioCellDimensions(16, 16, 16);

    @Test
    public void planarSaveRequiresTheCanonicalWorkcellConnectorOrientation() throws IOException {
        JigsawStudioLayout layout = JigsawStudioLayout.create(
                JigsawStudioMode.PLANAR_JIGSAW,
                WORKCELL,
                JigsawStudioVariantCatalog.empty());
        IrisJigsawConnector eastSource = connector().setDirection(IrisDirection.EAST_POSITIVE_X);
        IrisJigsawConnector southDisplayed = connector().setDirection(IrisDirection.SOUTH_POSITIVE_Z);

        JigsawStudioCapture.requireWorkcellTopology(
                layout.get("workcell/end"),
                List.of(eastSource),
                3);
        JigsawStudioCapture.WorkcellTopologyException wrongDirection = assertThrows(
                JigsawStudioCapture.WorkcellTopologyException.class,
                () -> JigsawStudioCapture.requireWorkcellTopology(
                        layout.get("workcell/end"),
                        List.of(southDisplayed),
                        0));
        assertTrue(wrongDirection.getMessage().contains("south end (1 horizontal connector)"));
        assertTrue(wrongDirection.getMessage().contains("Reset Connector Blocks"));

        JigsawStudioCapture.WorkcellTopologyException missingTee = assertThrows(
                JigsawStudioCapture.WorkcellTopologyException.class,
                () -> JigsawStudioCapture.requireWorkcellTopology(
                        layout.get("workcell/tee"),
                        List.of(),
                        0));
        assertTrue(missingTee.getMessage().contains("north east west tee (3 horizontal connectors)"));
        assertTrue(missingTee.getMessage().contains("blank (0 horizontal connectors)"));
    }

    @Test
    public void aPlanarWorkcellRefusesAVerticalConnector() {
        JigsawStudioLayout layout = JigsawStudioLayout.create(
                JigsawStudioMode.PLANAR_JIGSAW,
                WORKCELL,
                JigsawStudioVariantCatalog.empty());

        JigsawStudioCapture.WorkcellTopologyException vertical = assertThrows(
                JigsawStudioCapture.WorkcellTopologyException.class,
                () -> JigsawStudioCapture.requireWorkcellTopology(
                        layout.get("workcell/end"),
                        List.of(connector().setDirection(IrisDirection.UP_POSITIVE_Y)),
                        0));

        assertTrue(vertical.getMessage().contains("cannot save a vertical connector"));
    }

    @Test
    public void aSpatialWorkcellAcceptsAnyConnectors() throws IOException {
        JigsawStudioBay spatial = new JigsawStudioBay(
                JigsawStudioLayout.SPATIAL_WORKCELL_ID,
                JigsawStudioBayKind.SPATIAL_WORKCELL,
                Optional.empty(),
                "",
                new JigsawStudioBounds(0, 64, 0, WORKCELL));

        JigsawStudioCapture.requireWorkcellTopology(
                spatial,
                List.of(connector().setDirection(IrisDirection.DOWN_NEGATIVE_Y)),
                1);
    }

    @Test
    public void noOpTeeAndCrossCapturePreservesCreatorOrderForSeededAssembly() throws IOException {
        List<List<IrisDirection>> authoredOrders = List.of(
                List.of(
                        IrisDirection.NORTH_NEGATIVE_Z,
                        IrisDirection.EAST_POSITIVE_X,
                        IrisDirection.WEST_NEGATIVE_X),
                List.of(
                        IrisDirection.NORTH_NEGATIVE_Z,
                        IrisDirection.EAST_POSITIVE_X,
                        IrisDirection.SOUTH_POSITIVE_Z,
                        IrisDirection.WEST_NEGATIVE_X));
        List<List<IrisDirection>> captureOrders = List.of(
                List.of(
                        IrisDirection.WEST_NEGATIVE_X,
                        IrisDirection.NORTH_NEGATIVE_Z,
                        IrisDirection.EAST_POSITIVE_X),
                List.of(
                        IrisDirection.WEST_NEGATIVE_X,
                        IrisDirection.NORTH_NEGATIVE_Z,
                        IrisDirection.SOUTH_POSITIVE_Z,
                        IrisDirection.EAST_POSITIVE_X));

        for (int index = 0; index < authoredOrders.size(); index++) {
            IrisJigsawPiece source = pieceWithPlanarConnectors(authoredOrders.get(index));
            List<IrisJigsawConnector> captured = planarConnectors(captureOrders.get(index));

            List<IrisJigsawConnector> ordered = JigsawStudioCapture.preserveCapturedConnectorOrder(
                    source,
                    captured);

            assertEquals(authoredOrders.get(index), connectorDirections(ordered));
        }
    }

    @Test
    public void connectorMetadataEditsAtTheSamePositionKeepAuthoredOrder() throws IOException {
        IrisJigsawPiece source = pieceWithPlanarConnectors(List.of(
                IrisDirection.NORTH_NEGATIVE_Z,
                IrisDirection.EAST_POSITIVE_X));
        IrisJigsawConnector capturedNorth = planarConnector(IrisDirection.NORTH_NEGATIVE_Z)
                .setPool("changed/pool")
                .setName("changed:name")
                .setTargetName("changed:target")
                .setChannel("changed-channel")
                .setJoint(JigsawJoint.ROLLABLE)
                .setFinalState("minecraft:stone")
                .setSelectionPriority(9)
                .setPlacementPriority(-4);
        IrisJigsawConnector capturedEast = planarConnector(IrisDirection.EAST_POSITIVE_X);

        List<IrisJigsawConnector> ordered = JigsawStudioCapture.preserveCapturedConnectorOrder(
                source,
                List.of(capturedEast, capturedNorth));

        assertSame(capturedNorth, ordered.getFirst());
        assertSame(capturedEast, ordered.getLast());
        assertEquals("changed/pool", ordered.getFirst().getPool());
        assertEquals(9, ordered.getFirst().getSelectionPriority());
    }

    @Test
    public void removedConnectorsDisappearWithoutReorderingSurvivors() throws IOException {
        IrisJigsawPiece source = pieceWithPlanarConnectors(List.of(
                IrisDirection.NORTH_NEGATIVE_Z,
                IrisDirection.EAST_POSITIVE_X,
                IrisDirection.WEST_NEGATIVE_X));
        IrisJigsawConnector capturedWest = planarConnector(IrisDirection.WEST_NEGATIVE_X);
        IrisJigsawConnector capturedNorth = planarConnector(IrisDirection.NORTH_NEGATIVE_Z);

        List<IrisJigsawConnector> ordered = JigsawStudioCapture.preserveCapturedConnectorOrder(
                source,
                List.of(capturedWest, capturedNorth));

        assertEquals(List.of(
                IrisDirection.NORTH_NEGATIVE_Z,
                IrisDirection.WEST_NEGATIVE_X), connectorDirections(ordered));
    }

    @Test
    public void newAndMovedConnectorsAppendInDeterministicSourcePositionOrder() throws IOException {
        IrisJigsawPiece source = pieceWithPlanarConnectors(List.of(IrisDirection.NORTH_NEGATIVE_Z));
        IrisJigsawConnector capturedNorth = planarConnector(IrisDirection.NORTH_NEGATIVE_Z);
        IrisJigsawConnector highY = connectorAt(2, 5, 9);
        IrisJigsawConnector highZ = connectorAt(2, 3, 10);
        IrisJigsawConnector lowZ = connectorAt(2, 3, 4);

        List<IrisJigsawConnector> ordered = JigsawStudioCapture.preserveCapturedConnectorOrder(
                source,
                List.of(highY, capturedNorth, highZ, lowZ));

        assertSame(capturedNorth, ordered.get(0));
        assertSame(lowZ, ordered.get(1));
        assertSame(highZ, ordered.get(2));
        assertSame(highY, ordered.get(3));
    }

    @Test
    public void duplicateSourceOrCapturedConnectorPositionsAreRejected() {
        IrisJigsawConnector first = connectorAt(1, 2, 3);
        IrisJigsawConnector second = connectorAt(1, 2, 3)
                .setDirection(IrisDirection.SOUTH_POSITIVE_Z);
        IrisJigsawPiece duplicateSource = piece(first, second);
        IrisJigsawPiece emptySource = piece();

        assertThrows(IOException.class, () -> JigsawStudioCapture.preserveCapturedConnectorOrder(
                duplicateSource,
                List.of(first)));
        assertThrows(IOException.class, () -> JigsawStudioCapture.preserveCapturedConnectorOrder(
                emptySource,
                List.of(first, second)));
    }

    @Test
    public void aSourceWithoutConnectorsOrAConnectorWithoutAPositionCannotBeOrdered() {
        IrisJigsawPiece noConnectorList = new IrisJigsawPiece().setConnectors(null);
        IrisJigsawConnector unplaced = connector().setPosition(null);

        IOException noList = assertThrows(IOException.class,
                () -> JigsawStudioCapture.preserveCapturedConnectorOrder(noConnectorList, List.of()));
        IOException noPosition = assertThrows(IOException.class,
                () -> JigsawStudioCapture.preserveCapturedConnectorOrder(piece(), List.of(unplaced)));

        assertEquals("Jigsaw Studio source piece has no connector list", noList.getMessage());
        assertEquals("Jigsaw Studio captured contains a connector without a position", noPosition.getMessage());
    }

    @Test
    public void chunkIntersectionsCoverNegativeAndPositiveCoordinatesExactlyOnce() {
        JigsawStudioBounds bounds = new JigsawStudioBounds(
                -5,
                64,
                9,
                new JigsawStudioCellDimensions(25, 3, 20));

        List<ChunkCaptureArea> areas = JigsawStudioCapture.chunkIntersections(bounds);

        assertEquals(List.of(
                new ChunkCaptureArea(-1, 0, 0, 5, 0, 7),
                new ChunkCaptureArea(-1, 1, 0, 5, 7, 20),
                new ChunkCaptureArea(0, 0, 5, 21, 0, 7),
                new ChunkCaptureArea(0, 1, 5, 21, 7, 20),
                new ChunkCaptureArea(1, 0, 21, 25, 0, 7),
                new ChunkCaptureArea(1, 1, 21, 25, 7, 20)
        ), areas);
        for (int x = 0; x < bounds.dimensions().width(); x++) {
            for (int z = 0; z < bounds.dimensions().depth(); z++) {
                int matches = 0;
                for (ChunkCaptureArea area : areas) {
                    if (area.contains(x, z)) {
                        matches++;
                    }
                }
                assertEquals(1, matches);
            }
        }
    }

    @Test
    public void anEmptyOrInvertedChunkIntersectionIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new ChunkCaptureArea(0, 0, 4, 4, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new ChunkCaptureArea(0, 0, 0, 1, 3, 2));
        assertThrows(IllegalArgumentException.class, () -> new ChunkCaptureArea(0, 0, -1, 1, 0, 1));
    }

    @Test
    public void chunkKeysSeparateNegativeCoordinates() {
        assertEquals(JigsawStudioCapture.chunkKey(-1, 1), JigsawStudioCapture.chunkKey(-1, 1));
        assertFalse(JigsawStudioCapture.chunkKey(-1, 1) == JigsawStudioCapture.chunkKey(1, -1));
        assertEquals(-1, JigsawStudioPreviewPlanner.chunkX(JigsawStudioCapture.chunkKey(-1, 7)));
        assertEquals(-7, JigsawStudioPreviewPlanner.chunkZ(JigsawStudioCapture.chunkKey(3, -7)));
    }

    @Test
    public void chunkSnapshotsAggregateDeterministicallyAndRequireEveryIntersection() throws IOException {
        JigsawStudioBounds bounds = new JigsawStudioBounds(
                8,
                64,
                0,
                new JigsawStudioCellDimensions(20, 2, 1));
        List<ChunkCaptureArea> areas = JigsawStudioCapture.chunkIntersections(bounds);
        NativeBlockState stone = state("minecraft:stone");
        ChunkSnapshot first = new ChunkSnapshot(
                areas.getFirst(),
                List.of(new CapturedBlock(0, 0, 0, stone, null)),
                List.of());
        ChunkSnapshot second = new ChunkSnapshot(
                areas.getLast(),
                List.of(new CapturedBlock(8, 1, 0, stone, null)),
                List.of());

        JigsawStudioCapture.Capture forward = JigsawStudioCapture.aggregateSnapshots(
                bounds, areas, List.of(first, second));
        JigsawStudioCapture.Capture reverse = JigsawStudioCapture.aggregateSnapshots(
                bounds, areas, List.of(second, first));

        assertArrayEquals(forward.objectContent(), reverse.objectContent());
        assertFalse(forward.hasBlockEntities());
        assertTrue(forward.connectors().isEmpty());
        assertThrows(IOException.class,
                () -> JigsawStudioCapture.aggregateSnapshots(bounds, areas, List.of(first)));
    }

    @Test
    public void aCaptureRefusesSnapshotsThatDoNotMatchItsChunks() {
        JigsawStudioBounds bounds = new JigsawStudioBounds(8, 64, 0, new JigsawStudioCellDimensions(20, 2, 1));
        List<ChunkCaptureArea> areas = JigsawStudioCapture.chunkIntersections(bounds);
        ChunkSnapshot first = emptySnapshot(areas.getFirst());
        ChunkSnapshot stranger = emptySnapshot(new ChunkCaptureArea(5, 5, 0, 1, 0, 1));

        assertCaptureFails("Duplicate required bay chunk 0,0",
                bounds, List.of(areas.getFirst(), areas.getFirst()), List.of(first, first));
        assertCaptureFails("Unexpected bay chunk intersection for 5,5", bounds, areas, List.of(first, stranger));
        assertCaptureFails("Duplicate bay chunk snapshot 0,0", bounds, areas, List.of(first, first));
    }

    @Test
    public void aCaptureRefusesBlocksAndConnectorsOutsideOrOnTopOfEachOther() {
        JigsawStudioBounds bounds = new JigsawStudioBounds(0, 64, 0, new JigsawStudioCellDimensions(4, 2, 4));
        List<ChunkCaptureArea> areas = JigsawStudioCapture.chunkIntersections(bounds);
        ChunkCaptureArea area = areas.getFirst();
        NativeBlockState stone = state("minecraft:stone");
        CapturedConnector door = capturedConnector(1, 0, 1);

        assertCaptureFails("Captured block falls outside bay chunk 0,0", bounds, areas, List.of(
                new ChunkSnapshot(area, List.of(new CapturedBlock(0, 2, 0, stone, null)), List.of())));
        assertCaptureFails("Duplicate captured block at 1,1,1", bounds, areas, List.of(new ChunkSnapshot(area,
                List.of(new CapturedBlock(1, 1, 1, stone, null), new CapturedBlock(1, 1, 1, stone, null)), List.of())));
        assertCaptureFails("Captured connector falls outside bay chunk 0,0", bounds, areas, List.of(
                new ChunkSnapshot(area, List.of(), List.of(capturedConnector(4, 0, 0)))));
        assertCaptureFails("Duplicate captured connector at 1,0,1", bounds, areas, List.of(
                new ChunkSnapshot(area, List.of(), List.of(door, door))));
    }

    @Test
    public void aCaptureKeepsBlockEntitiesAndConnectorMetadata() throws IOException {
        JigsawStudioBounds bounds = new JigsawStudioBounds(0, 64, 0, new JigsawStudioCellDimensions(4, 2, 4));
        List<ChunkCaptureArea> areas = JigsawStudioCapture.chunkIntersections(bounds);
        TileData chest = new TileData("minecraft:chest", new KMap<>());
        ChunkSnapshot snapshot = new ChunkSnapshot(areas.getFirst(),
                List.of(new CapturedBlock(2, 1, 3, state("minecraft:chest"), chest)),
                List.of(capturedConnector(1, 0, 1)));

        JigsawStudioCapture.Capture capture = JigsawStudioCapture.aggregateSnapshots(bounds, areas, List.of(snapshot));

        assertTrue(capture.hasBlockEntities());
        IrisJigsawConnector door = capture.connectors().getFirst();
        assertEquals(new IrisPosition(1, 0, 1), door.getPosition());
        assertEquals("castle/door", door.getChannel());
        assertEquals(-2, door.getSelectionPriority());
        assertEquals(5, door.getPlacementPriority());
        assertNotSame("the capture hands out copies of its content", capture.objectContent(), capture.objectContent());
    }

    @Test
    public void aRotatedCaptureReturnsConnectorsToTheirSourcePositionAndFacing() throws IOException {
        JigsawStudioBounds bounds = new JigsawStudioBounds(0, 64, 0, new JigsawStudioCellDimensions(5, 1, 3));
        List<ChunkCaptureArea> areas = JigsawStudioCapture.chunkIntersections(bounds);
        NativeBlockState observer = state("minecraft:observer");
        CapturedConnector displayed = new CapturedConnector(4, 0, 2, IrisDirection.EAST_POSITIVE_X,
                IrisDirection.UP_POSITIVE_Y, "fort/start", "iris:door", "iris:door", null, JigsawJoint.ALIGNED,
                "minecraft:observer", 0, 0);

        try (PlatformBinding binding = PlatformBinding.open()) {
            when(binding.registries().blockOrNull("minecraft:observer", false)).thenReturn(observer);
            JigsawStudioCapture.Capture capture = JigsawStudioCapture.aggregateSnapshots(bounds, areas,
                    List.of(new ChunkSnapshot(areas.getFirst(), List.of(new CapturedBlock(4, 0, 2, observer, null)),
                            List.of(displayed))), 2);

            IrisJigsawConnector source = capture.connectors().getFirst();
            assertEquals(new IrisPosition(0, 0, 0), source.getPosition());
            assertEquals(IrisDirection.WEST_NEGATIVE_X, source.getDirection());
            assertEquals("minecraft:observer", source.getFinalState());
            assertEquals("", source.getChannel());
        }
    }

    @Test
    public void aRotatedConnectorWithAnUnknownFinalStateCannotBeCaptured() {
        JigsawStudioBounds bounds = new JigsawStudioBounds(0, 64, 0, new JigsawStudioCellDimensions(3, 1, 3));
        List<ChunkCaptureArea> areas = JigsawStudioCapture.chunkIntersections(bounds);

        try (PlatformBinding ignored = PlatformBinding.open()) {
            IOException failure = assertThrows(IOException.class, () -> JigsawStudioCapture.aggregateSnapshots(bounds,
                    areas, List.of(new ChunkSnapshot(areas.getFirst(), List.of(), List.of(capturedConnector(1, 0, 1)))), 1));

            assertEquals("Captured connector final state cannot be parsed at 1,0,1", failure.getMessage());
        }
    }

    @Test
    public void displayRotationsAreUndoneByTheInverseRotation() {
        int width = 5;
        int depth = 3;
        for (int quarterTurns = -1; quarterTurns <= 4; quarterTurns++) {
            int displayedWidth = Math.floorMod(quarterTurns, 2) == 0 ? width : depth;
            int displayedDepth = Math.floorMod(quarterTurns, 2) == 0 ? depth : width;
            for (int x = 0; x < width; x++) {
                for (int z = 0; z < depth; z++) {
                    LocalPosition displayed = JigsawStudioCapture.forwardPosition(x, 7, z, width, depth, quarterTurns);
                    assertTrue(displayed.x() >= 0 && displayed.x() < displayedWidth);
                    assertTrue(displayed.z() >= 0 && displayed.z() < displayedDepth);
                    assertEquals(new LocalPosition(x, 7, z), JigsawStudioCapture.inversePosition(
                            displayed.x(), displayed.y(), displayed.z(), width, depth, quarterTurns));
                }
            }
        }
    }

    @Test
    public void displayedSourceConnectorsTurnWithTheDisplay() throws IOException {
        IrisJigsawPiece source = piece(connectorAt(0, 0, 1).setDirection(IrisDirection.NORTH_NEGATIVE_Z));

        Map<LocalPosition, IrisJigsawConnector> unturned = JigsawStudioCapture.displayedSourceConnectors(
                source, new JigsawStudioCellDimensions(5, 1, 3), 0);
        Map<LocalPosition, IrisJigsawConnector> turned = JigsawStudioCapture.displayedSourceConnectors(
                source, new JigsawStudioCellDimensions(3, 1, 5), 1);

        assertEquals(IrisDirection.NORTH_NEGATIVE_Z, unturned.get(new LocalPosition(0, 0, 1)).getDirection());
        IrisJigsawConnector displayed = turned.get(new LocalPosition(1, 0, 0));
        assertEquals(new IrisPosition(1, 0, 0), displayed.getPosition());
        assertEquals("iris:door", displayed.getName());
    }

    @Test
    public void displayedSourceConnectorsNeedDistinctPositions() {
        IrisJigsawPiece duplicates = piece(connectorAt(1, 0, 1), connectorAt(1, 0, 1));

        assertThrows(IOException.class, () -> JigsawStudioCapture.displayedSourceConnectors(
                duplicates, new JigsawStudioCellDimensions(3, 1, 3), 0));
        assertThrows(IOException.class, () -> JigsawStudioCapture.displayedSourceConnectors(
                new IrisJigsawPiece().setConnectors(null), new JigsawStudioCellDimensions(3, 1, 3), 0));
    }

    @Test
    public void capturedBlocksKeepTheirOwnCopyOfTileData() {
        KMap<String, Object> properties = new KMap<>();
        properties.put("CustomName", "Chest");
        TileData tile = new TileData("minecraft:chest", properties);

        CapturedBlock block = new CapturedBlock(0, 0, 0, state("minecraft:chest"), tile);

        assertEquals(tile, block.tileData());
        assertNotSame(tile, block.tileData());
        assertNull(new CapturedBlock(0, 0, 0, state("minecraft:stone"), null).tileData());
    }

    private static void assertCaptureFails(
            String message,
            JigsawStudioBounds bounds,
            List<ChunkCaptureArea> areas,
            List<ChunkSnapshot> snapshots
    ) {
        IOException failure = assertThrows(IOException.class,
                () -> JigsawStudioCapture.aggregateSnapshots(bounds, areas, snapshots));
        assertEquals(message, failure.getMessage());
    }

    private static ChunkSnapshot emptySnapshot(ChunkCaptureArea area) {
        return new ChunkSnapshot(area, List.of(), List.of());
    }

    private static NativeBlockState state(String key) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.key()).thenReturn(key);
        return state;
    }

    private static CapturedConnector capturedConnector(int x, int y, int z) {
        return new CapturedConnector(x, y, z, IrisDirection.NORTH_NEGATIVE_Z, IrisDirection.UP_POSITIVE_Y,
                "fort/start", "iris:door", "iris:door", "castle/door", JigsawJoint.ALIGNED, "minecraft:air", -2, 5);
    }

    private static IrisJigsawConnector connector() {
        return new IrisJigsawConnector()
                .setPosition(new IrisPosition(0, 0, 0))
                .setDirection(IrisDirection.NORTH_NEGATIVE_Z)
                .setTop(IrisDirection.UP_POSITIVE_Y)
                .setPool("fort/start")
                .setName("iris:door")
                .setTargetName("iris:door")
                .setJoint(JigsawJoint.ALIGNED)
                .setFinalState("minecraft:air");
    }

    private static IrisJigsawConnector connectorAt(int x, int y, int z) {
        return connector().setPosition(new IrisPosition(x, y, z));
    }

    private static IrisJigsawPiece piece(IrisJigsawConnector... connectors) {
        IrisJigsawPiece piece = new IrisJigsawPiece().setConnectors(new KList<>());
        piece.getConnectors().addAll(List.of(connectors));
        return piece;
    }

    private static IrisJigsawConnector planarConnector(IrisDirection direction) {
        IrisPosition size = new IrisPosition(WORKCELL.width(), WORKCELL.height(), WORKCELL.depth());
        return connector()
                .setPosition(IrisJigsawConnector.canonicalPlanarPosition(size, direction))
                .setDirection(direction);
    }

    private static List<IrisJigsawConnector> planarConnectors(List<IrisDirection> directions) {
        List<IrisJigsawConnector> connectors = new ArrayList<>(directions.size());
        for (IrisDirection direction : directions) {
            connectors.add(planarConnector(direction));
        }
        return connectors;
    }

    private static IrisJigsawPiece pieceWithPlanarConnectors(List<IrisDirection> directions) {
        return piece(planarConnectors(directions).toArray(IrisJigsawConnector[]::new));
    }

    private static List<IrisDirection> connectorDirections(List<IrisJigsawConnector> connectors) {
        List<IrisDirection> directions = new ArrayList<>(connectors.size());
        for (IrisJigsawConnector connector : connectors) {
            directions.add(connector.getDirection());
        }
        return directions;
    }
}
