package art.arcane.iris.world.runtime;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.LinkedHashSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

public class TransientWorldCleanupSupportTest {
    private static final String BASE_NAME = "iris-123e4567-e89b-12d3-a456-426614174000";

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void missingOrBlankNamesHaveNoTransientBase() {
        assertNull(TransientWorldCleanupSupport.transientStudioBaseWorldName(null));
        assertNull(TransientWorldCleanupSupport.transientStudioBaseWorldName("   "));
    }

    @Test
    public void missingOrBlankNamesHaveNoWorldFamily() {
        assertEquals(List.of(), TransientWorldCleanupSupport.worldFamilyNames(null));
        assertEquals(List.of(), TransientWorldCleanupSupport.worldFamilyNames("   "));
        assertEquals(List.of("world", "world_nether", "world_the_end"), TransientWorldCleanupSupport.worldFamilyNames(" world "));
    }

    @Test
    public void levelWithoutDimensionsHasNoTransientWorlds() throws IOException {
        assertThrows(NullPointerException.class, () -> TransientWorldCleanupSupport.collectTransientStudioWorldNames(null));
        assertEquals(new LinkedHashSet<String>(), TransientWorldCleanupSupport.collectTransientStudioWorldNames(folder.newFolder("level")));
    }

    @Test
    public void findsTransientWorldsNestedUnderWorldKeyFolders() throws IOException {
        File level = folder.newFolder("level");
        assertTrue(new File(level, "dimensions/iris/studio/" + BASE_NAME).mkdirs());

        assertEquals(new LinkedHashSet<>(List.of(BASE_NAME)), TransientWorldCleanupSupport.collectTransientStudioWorldNames(level));
    }

    @Test
    public void ignoresLinkedDimensionsAndPermanentWorlds() throws IOException {
        File level = folder.newFolder("level");
        File namespace = new File(level, "dimensions/iris");
        assertTrue(new File(namespace, BASE_NAME + "_backup").mkdirs());
        File permanent = folder.newFolder("world");
        assertTrue(new File(permanent, BASE_NAME).mkdirs());
        Files.createSymbolicLink(namespace.toPath().resolve("linked"), permanent.toPath());
        Files.createSymbolicLink(namespace.toPath().resolve(BASE_NAME), permanent.toPath());
        assertTrue(TransientWorldCleanupSupport.collectTransientStudioWorldNames(level).isEmpty());
        assertTrue(permanent.isDirectory());
    }

    @Test
    public void skipsFoldersItCannotList() throws IOException {
        File level = folder.newFolder("level");
        File unreadable = new File(level, "dimensions/minecraft/locked");
        assertTrue(unreadable.mkdirs());
        assertTrue(new File(level, "dimensions/minecraft/" + BASE_NAME).mkdirs());
        assertTrue(new File(unreadable, BASE_NAME + "_nether").mkdir());
        assumeTrue("This filesystem cannot revoke directory reads", unreadable.setReadable(false));
        try {
            assumeTrue("The test account can still list this directory", unreadable.list() == null);
            assertEquals(new LinkedHashSet<>(List.of(BASE_NAME)), TransientWorldCleanupSupport.collectTransientStudioWorldNames(level));
        } finally {
            unreadable.setReadable(true);
        }
    }

    @Test
    public void identifiesTransientStudioBaseNamesAndSidecars() {
        String baseName = "iris-123e4567-e89b-12d3-a456-426614174000";

        assertEquals(baseName, TransientWorldCleanupSupport.transientStudioBaseWorldName(baseName));
        assertEquals(baseName, TransientWorldCleanupSupport.transientStudioBaseWorldName(baseName + "_nether"));
        assertEquals(baseName, TransientWorldCleanupSupport.transientStudioBaseWorldName(baseName + "_the_end"));
        assertNull(TransientWorldCleanupSupport.transientStudioBaseWorldName("iris-smoke-studio-deadbeef"));
        assertNull(TransientWorldCleanupSupport.transientStudioBaseWorldName("overworld"));
    }

    @Test
    public void expandsWorldFamilyNamesForDeletion() {
        String baseName = "iris-123e4567-e89b-12d3-a456-426614174000";

        List<String> names = TransientWorldCleanupSupport.worldFamilyNames(baseName);

        assertEquals(List.of(baseName, baseName + "_nether", baseName + "_the_end"), names);
    }

    @Test
    public void collectsOnlyTransientStudioWorldFamiliesFromContainer() throws IOException {
        File container = Files.createTempDirectory("transient-world-cleanup-test").toFile();
        String baseName = "iris-123e4567-e89b-12d3-a456-426614174000";
        File namespace = new File(container, "dimensions/minecraft");
        File baseFolder = new File(namespace, baseName);
        File netherFolder = new File(namespace, baseName + "_nether");
        File smokeFolder = new File(namespace, "iris-smoke-studio-deadbeef");
        File regularFolder = new File(namespace, "overworld");
        baseFolder.mkdirs();
        netherFolder.mkdirs();
        smokeFolder.mkdirs();
        regularFolder.mkdirs();

        try {
            LinkedHashSet<String> names = TransientWorldCleanupSupport.collectTransientStudioWorldNames(container);

            assertEquals(new LinkedHashSet<>(List.of(baseName)), names);
        } finally {
            Files.deleteIfExists(baseFolder.toPath());
            Files.deleteIfExists(netherFolder.toPath());
            Files.deleteIfExists(smokeFolder.toPath());
            Files.deleteIfExists(regularFolder.toPath());
            Files.deleteIfExists(namespace.toPath());
            Files.deleteIfExists(namespace.getParentFile().toPath());
            Files.deleteIfExists(container.toPath());
        }
    }
}
