package art.arcane.iris.studio.jigsaw;

import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.JigsawJoint;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class JigsawStudioMarkerMetadataTest {
    @Test
    public void markerHydrationUsesValidIdentifiersAndCaptureRestoresIrisKeysAndChannels() {
        IrisJigsawConnector source = connector()
                .setPool("fort/start")
                .setName("door")
                .setTargetName("door")
                .setChannel("castle/door")
                .setSelectionPriority(-4)
                .setPlacementPriority(17);
        IrisJigsawPiece piece = piece(source);

        KMap<String, Object> nbt = JigsawStudioMarkerMetadata.markerNbt(source);
        assertEquals("iris:fort/start", nbt.get("pool"));
        assertEquals("iris:door", nbt.get("name"));
        assertEquals(-4, nbt.get("selection_priority"));
        assertEquals(17, nbt.get("placement_priority"));
        assertFalse(nbt.containsKey("channel"));

        IrisJigsawConnector captured = connector()
                .setPool("fort/start")
                .setName("iris:door")
                .setTargetName("iris:door");
        JigsawStudioMarkerMetadata.restoreCapturedMetadata(captured, piece);

        assertEquals("fort/start", captured.getPool());
        assertEquals("door", captured.getName());
        assertEquals("door", captured.getTargetName());
        assertEquals("castle/door", captured.getChannel());
    }

    @Test
    public void markerNbtKeepsNamespacedIdentifiersAndTheJoint() {
        KMap<String, Object> nbt = JigsawStudioMarkerMetadata.markerNbt(connector()
                .setName(" minecraft:bottom ")
                .setJoint(JigsawJoint.ROLLABLE)
                .setFinalState("minecraft:stone"));

        assertEquals("minecraft:bottom", nbt.get("name"));
        assertEquals("rollable", nbt.get("joint"));
        assertEquals("minecraft:stone", nbt.get("final_state"));
    }

    @Test
    public void hydratedMarkersMatchWhenEveryExpectedValueIsThere() {
        Map<String, Object> expected = Map.of("name", "iris:door", "selection_priority", 3);

        assertTrue(JigsawStudioMarkerMetadata.markerNbtMatches(expected,
                Map.of("name", "iris:door", "selection_priority", 3L, "extra", "ignored")));
        assertFalse(JigsawStudioMarkerMetadata.markerNbtMatches(expected,
                Map.of("name", "iris:door", "selection_priority", "3")));
        assertFalse(JigsawStudioMarkerMetadata.markerNbtMatches(expected,
                Map.of("name", "iris:window", "selection_priority", 3)));
        assertFalse(JigsawStudioMarkerMetadata.markerNbtMatches(expected,
                Map.of("name", "iris:door", "selection_priority", 4)));
        assertFalse(JigsawStudioMarkerMetadata.markerNbtMatches(expected, null));
    }

    @Test
    public void nbtContainsComparesNumbersByValue() {
        assertTrue(JigsawStudioMarkerMetadata.nbtContains((byte) 1, 1L));
        assertTrue(JigsawStudioMarkerMetadata.nbtContains(1.5F, 1.5D));
        assertFalse(JigsawStudioMarkerMetadata.nbtContains(1, 1.5D));
        assertFalse(JigsawStudioMarkerMetadata.nbtContains((short) 2, 3));
        assertFalse(JigsawStudioMarkerMetadata.nbtContains(1, "1"));
    }

    @Test
    public void nbtContainsLooksIntoNestedCompoundsAndLists() {
        Map<String, Object> expected = Map.of("display", Map.of("Name", "Gate"), "Items", List.of(1, 2));

        assertTrue(JigsawStudioMarkerMetadata.nbtContains(expected,
                Map.of("display", Map.of("Name", "Gate", "Lore", "extra"), "Items", List.of(1L, 2L), "id", "chest")));
        assertFalse(JigsawStudioMarkerMetadata.nbtContains(expected,
                Map.of("display", Map.of("Name", "Gate"))));
        assertFalse(JigsawStudioMarkerMetadata.nbtContains(expected,
                Map.of("display", Map.of("Name", "Door"), "Items", List.of(1, 2))));
        assertFalse(JigsawStudioMarkerMetadata.nbtContains(expected,
                Map.of("display", "Gate", "Items", List.of(1, 2))));
        assertFalse(JigsawStudioMarkerMetadata.nbtContains(expected,
                Map.of("display", Map.of("Name", "Gate"), "Items", List.of(1))));
        assertFalse(JigsawStudioMarkerMetadata.nbtContains(expected,
                Map.of("display", Map.of("Name", "Gate"), "Items", List.of(1, 3))));
        assertFalse(JigsawStudioMarkerMetadata.nbtContains(List.of(1), "1"));
        assertTrue(JigsawStudioMarkerMetadata.nbtContains("text", "text"));
    }

    @Test
    public void capturedIdentifiersThatChangedAreKept() {
        IrisJigsawPiece piece = piece(connector().setName("door").setTargetName("door").setChannel(null));
        IrisJigsawConnector captured = connector().setName("iris:window").setTargetName("iris:door");

        JigsawStudioMarkerMetadata.restoreCapturedMetadata(captured, piece);

        assertEquals("iris:window", captured.getName());
        assertEquals("door", captured.getTargetName());
        assertEquals("", captured.getChannel());
    }

    @Test
    public void aCapturedConnectorWithoutASourceKeepsItsOwnMetadata() {
        IrisJigsawConnector captured = connector().setPosition(new IrisPosition(9, 9, 9)).setName("iris:door")
                .setChannel("own");

        JigsawStudioMarkerMetadata.restoreCapturedMetadata(captured, piece(connector()));
        JigsawStudioMarkerMetadata.restoreCapturedMetadata(captured, null);
        JigsawStudioMarkerMetadata.restoreCapturedMetadata(captured, new IrisJigsawPiece().setConnectors(null));

        assertEquals("iris:door", captured.getName());
        assertEquals("own", captured.getChannel());
    }

    @Test
    public void aRotatedDisplayFindsItsSourceConnectorByTheInversePosition() {
        IrisJigsawPiece piece = piece(connector()
                .setPosition(new IrisPosition(0, 0, 1))
                .setName("door")
                .setTargetName("door")
                .setChannel("castle/door"));
        IrisJigsawConnector displayed = connector()
                .setPosition(new IrisPosition(1, 0, 0))
                .setDirection(IrisDirection.EAST_POSITIVE_X)
                .setName("iris:door")
                .setTargetName("iris:door");

        JigsawStudioMarkerMetadata.restoreCapturedMetadataForDisplay(displayed, piece,
                new JigsawStudioCellDimensions(3, 1, 5), 1);

        assertEquals("door", displayed.getName());
        assertEquals("door", displayed.getTargetName());
        assertEquals("castle/door", displayed.getChannel());
        assertEquals("the display keeps its own position", new IrisPosition(1, 0, 0), displayed.getPosition());
    }

    @Test
    public void anUnturnedDisplayRestoresInPlace() {
        IrisJigsawPiece piece = piece(connector().setName("door").setChannel("castle/door"));
        IrisJigsawConnector displayed = connector().setName("iris:door");

        JigsawStudioMarkerMetadata.restoreCapturedMetadataForDisplay(displayed, piece,
                new JigsawStudioCellDimensions(3, 1, 3), 4);

        assertEquals("door", displayed.getName());
        assertEquals("castle/door", displayed.getChannel());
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

    private static IrisJigsawPiece piece(IrisJigsawConnector... connectors) {
        IrisJigsawPiece piece = new IrisJigsawPiece().setConnectors(new KList<>());
        piece.getConnectors().addAll(List.of(connectors));
        return piece;
    }
}
