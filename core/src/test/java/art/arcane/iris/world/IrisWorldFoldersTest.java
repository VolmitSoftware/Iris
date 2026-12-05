package art.arcane.iris.world;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class IrisWorldFoldersTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void vanillaSlotsStartUnderTheLevelFolderNames() {
        assertEquals("world", IrisWorldFolders.configuredWorldName(WorldSlotKey.minecraft("overworld"), " world "));
        assertEquals("world_nether", IrisWorldFolders.configuredWorldName(WorldSlotKey.minecraft("the_nether"), "world"));
        assertEquals("world_the_end", IrisWorldFolders.configuredWorldName(WorldSlotKey.minecraft("the_end"), "world"));
    }

    @Test
    public void irisWorldsStartUnderTheLevelPrefixedName() {
        assertEquals("world_iris_moon", IrisWorldFolders.configuredWorldName(new WorldSlotKey("iris", "moon"), "world"));
    }

    @Test
    public void otherWorldsAndUnsafeKeysHaveNoStartupName() {
        assertThrows(IllegalArgumentException.class,
                () -> IrisWorldFolders.configuredWorldName(new WorldSlotKey("example", "moon"), "world"));
        assertThrows(IllegalArgumentException.class,
                () -> IrisWorldFolders.configuredWorldName(new WorldSlotKey("iris", "moon/base"), "world"));
        assertThrows(IllegalArgumentException.class,
                () -> IrisWorldFolders.configuredWorldName(new WorldSlotKey("iris", "moon"), " "));
    }

    @Test
    public void aFolderHoldingOnlyOperatingSystemMetadataHoldsNoIrisContent() throws IOException {
        Path dimensionRoot = temporaryFolder.newFolder("moon").toPath();
        assertFalse(IrisWorldFolders.holdsIrisContent(dimensionRoot));

        Files.createDirectory(dimensionRoot.resolve("iris"));
        Files.writeString(dimensionRoot.resolve("iris").resolve(".DS_Store"), "");
        assertFalse(IrisWorldFolders.holdsIrisContent(dimensionRoot));

        Files.writeString(dimensionRoot.resolve("iris").resolve("engine-data.json"), "{}");
        assertTrue(IrisWorldFolders.holdsIrisContent(dimensionRoot));
    }
}
