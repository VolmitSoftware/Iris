package art.arcane.iris.generation.datapack.pack;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class PackVersionsTest {
    private static PackFormat format(String version) {
        return PackVersions.format(version, Map.of());
    }

    private static PackFormat format(String path, String text) {
        return PackVersions.format(null, Map.of(path, text.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void everyVersionOfALineHasOneFormat() {
        assertEquals(PackFormat.of(15), format("1.20.1"));
        for (String version : new String[]{"1.21", "1.21.1", " 1.21.11 "}) {
            assertEquals(version, PackFormat.of(48), format(version));
        }
        assertEquals(PackFormat.of(101), format("26.1"));
        assertEquals(PackFormat.of(107), format("26.2"));
        assertEquals(PackFormat.of(121), format("26.3.1"));
        assertEquals(PackFormat.of(129), format("26.4"));
    }

    @Test
    public void otherVersionsAreRefused() {
        for (String version : new String[]{"1.20.2", "26.5", "27.1", "2.1", "1.2"}) {
            String message = assertThrows(version, DatapackException.class, () -> format(version)).getMessage();
            assertTrue(message, message.contains(version) && message.contains("1.20.1"));
        }
        assertThrows(DatapackException.class, () -> format("[1.21,)"));
    }

    @Test
    public void filesWithoutAVersionTellTheirFormatWhenTheyCan() {
        assertEquals(PackFormat.of(129), format("data/a/worldgen/feature/tree.json", "{}"));
        assertEquals(PackFormat.of(121), format("data/a/worldgen/carver/cave.json", "{\"default_block\": \"stone\"}"));
        assertThrows(DatapackException.class, () -> format("data/a/worldgen/noise/n.json", "{}"));
    }
}
