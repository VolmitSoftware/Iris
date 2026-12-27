package art.arcane.iris.structure.placement;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class StructurePlacementMarkerTest {
    @Test
    public void structureMarkerRoundTripsDelimiterSafeKeys() {
        String objectKey = "pieces/room@east:alpha/樹";
        String structureKey = "structures/village@night:beta/城";

        String encoded = StructurePlacementMarker.encodeStructure(objectKey, 918273, structureKey);
        StructurePlacementMarker.Decoded decoded = StructurePlacementMarker.decode(encoded);

        assertTrue(encoded.startsWith("@iris-structure:v1:"));
        assertEquals(objectKey, decoded.objectKey());
        assertEquals(918273, decoded.placementId());
        assertEquals(structureKey, decoded.structureKey());
        assertTrue(decoded.structureAware());
    }

    @Test
    public void legacyMarkerDecodesWithoutChangingFields() {
        StructurePlacementMarker.Decoded decoded = StructurePlacementMarker.decode("objects/oak_tree@42");

        assertEquals("objects/oak_tree", decoded.objectKey());
        assertEquals(42, decoded.placementId());
        assertNull(decoded.structureKey());
        assertFalse(decoded.structureAware());
    }

    @Test
    public void ordinaryMarkersAreSeparatedFromStructureMarkers() {
        assertTrue(StructurePlacementMarker.isObject("trees/oak@42"));
        assertFalse(StructurePlacementMarker.isObject("@iris-structure:v1:dHJlZXMvb2Fr:42:bWluZWNyYWZ0Om1hbnNpb24"));
        assertFalse(StructurePlacementMarker.isObject("not-a-marker"));
        assertFalse(StructurePlacementMarker.isObject(null));
    }

    @Test
    public void aMarkerCarriesTheLootOfItsOwnContainer() {
        String structure = StructurePlacementMarker.encodeStructure("procedural/house#1", 7, "town/north");
        for (String plain : List.of("procedural/crypt#3@42", structure)) {
            for (String table : List.of("minecraft:chests/simple_dungeon", "crypt/rare@best!")) {
                StructurePlacementMarker.Decoded expected = StructurePlacementMarker.decode(plain);
                String marker = StructurePlacementMarker.withLoot(plain, expected.objectKey(), table);
                StructurePlacementMarker.Decoded decoded = StructurePlacementMarker.decode(marker);

                assertEquals(expected.objectKey(), decoded.objectKey());
                assertEquals(expected.placementId(), decoded.placementId());
                assertEquals(expected.structureKey(), decoded.structureKey());
                assertEquals(table, decoded.loot());
                assertEquals(plain, StructurePlacementMarker.withoutLoot(marker));
                assertEquals("loot is replaced, not stacked", marker, StructurePlacementMarker.withLoot(marker, expected.objectKey(), table));
            }
        }
        for (String missing : Arrays.asList(null, "trees/oak@4")) {
            assertEquals("a marker of whatever stood here before is no use", "procedural/crypt", StructurePlacementMarker.decode(
                    StructurePlacementMarker.withLoot(missing, "procedural/crypt", "crypt/rare")).objectKey());
        }
        assertNull(StructurePlacementMarker.decode("procedural/crypt#3@42").loot());
        assertNull(StructurePlacementMarker.withoutLoot(null));
    }

    @Test
    public void malformedAndUnknownMarkersFailSafely() {
        assertNull(StructurePlacementMarker.decode(null));
        assertNull(StructurePlacementMarker.decode(""));
        assertNull(StructurePlacementMarker.decode("objects/oak_tree"));
        assertNull(StructurePlacementMarker.decode("objects/oak_tree@not-an-id"));
        assertNull(StructurePlacementMarker.decode("objects/oak_tree@42@extra"));
        assertNull(StructurePlacementMarker.decode("@iris-structure:v2:b2JqZWN0:42:c3RydWN0dXJl"));
        assertNull(StructurePlacementMarker.decode("@iris-structure:v1:not%base64:42:c3RydWN0dXJl"));
        assertNull(StructurePlacementMarker.decode("@iris-structure:v1:b2JqZWN0:42:"));
        assertNull(StructurePlacementMarker.decode("objects/oak_tree@42!not%base64"));
        assertNull(StructurePlacementMarker.decode("objects/oak_tree@42!"));
    }
}
