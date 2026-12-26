package art.arcane.iris.generation.datapack.pack;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class PackMetaTest {
    @Test
    public void aPackIsReadInTheNewestFormatItSupports() {
        assertEquals(PackFormat.of(129), format("\"min_format\": 101, \"max_format\": 129"));
        assertEquals(PackFormat.of(129), format("\"min_format\": [129, 0], \"max_format\": [999, 0]"));
        assertEquals(new PackFormat(107, 1), format("\"min_format\": 101, \"max_format\": [107, 1]"));
        assertEquals(new PackFormat(121, Integer.MAX_VALUE), format("\"min_format\": 121, \"max_format\": 121"));
        assertEquals(PackFormat.of(48), format("\"pack_format\": 48"));
        assertEquals(PackFormat.of(81), format("\"pack_format\": 48, \"supported_formats\": [48, 81]"));
        assertEquals(PackFormat.of(61), format("\"pack_format\": 48, \"supported_formats\": {\"min_inclusive\": 48, \"max_inclusive\": 61}"));
    }

    @Test
    public void aPackForANewerGameIsRefused() {
        String message = assertThrows(DatapackException.class, () -> format("\"min_format\": 140, \"max_format\": 150")).getMessage();
        assertTrue(message, message.contains("140.0"));
    }

    @Test
    public void overlaysAreChosenForTheFormatOfThePack() {
        PackMeta meta = PackMeta.read("pack", """
                {"pack": {"min_format": 107, "max_format": 121}, "overlays": {"entries": [
                    {"min_format": 107, "max_format": 107, "directory": "old"},
                    {"min_format": 110, "max_format": 130, "directory": "Both"},
                    {"min_format": 129, "max_format": 130, "directory": "newer"},
                    {"formats": [100, 200], "directory": "last"}]}}
                """);

        assertEquals(List.of("Both", "last"), meta.overlays());
    }

    @Test
    public void anOverlayCannotLeaveThePack() {
        assertThrows(DatapackException.class, () -> PackMeta.read("pack", """
                {"pack": {"pack_format": 48}, "overlays": {"entries": [{"formats": 48, "directory": "../up"}]}}
                """));
    }

    private static PackFormat format(String fields) {
        return PackMeta.read("pack", "{\"pack\": {\"description\": \"\", " + fields + "}}").format();
    }
}
