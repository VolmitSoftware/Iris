package art.arcane.iris.platform.bukkit.nms;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MinecraftVersionTest {
    @Test
    public void rejectsPurpurApiBuildNumbersAsMinecraftVersion() {
        MinecraftVersion version = MinecraftVersion.fromBukkitVersion("26.2.build.2570-experimental");
        assertNull(version);
    }

    @Test
    public void parsesStandardBukkitSnapshotVersion() {
        MinecraftVersion version = MinecraftVersion.fromBukkitVersion("26.2-R0.1-SNAPSHOT");
        assertEquals("26.2", version.value());
        assertEquals(26, version.major());
        assertEquals(2, version.minor());
        assertEquals(0, version.patch());
    }

    @Test
    public void parsesThreePartNewSchemeVersion() {
        MinecraftVersion version = MinecraftVersion.fromBukkitVersion("26.1.2-R0.1-SNAPSHOT");
        assertEquals("26.1.2", version.value());
        assertEquals(26, version.major());
        assertEquals(1, version.minor());
        assertEquals(2, version.patch());
        assertTrue(version.isSameRelease(26, 1, 2));
        assertFalse(version.isSameRelease(26, 2, 0));
    }

    @Test
    public void comparesMajorBeforeMinor() {
        MinecraftVersion version = MinecraftVersion.fromBukkitVersion("26.2-R0.1-SNAPSHOT");
        assertFalse(version.isAtLeast(26, 2, 1));
        assertTrue(version.isAtLeast(26, 2, 0));
        assertTrue(version.isSameRelease(26, 2, 0));
    }
}
