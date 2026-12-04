package art.arcane.iris.pack.datapack;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class DatapackInstallPlannerTest extends DatapackIngestSupport {
    @Test
    public void freshInstallPublishesTheStagedContent() throws Exception {
        Fixture fixture = fixture("fresh");

        InstallPlan plan = fixture.prepare(false);

        assertFalse(plan.hadTarget());
        assertTrue(plan.publishRequired());
        assertTrue(plan.contentChanged());
        assertEquals("", plan.originalHash());
        assertEquals("absent", plan.originalMarkerHash());
        assertEquals("", plan.originalIdentity());
        assertEquals(fixture.stagedHash, plan.desiredHash());
        assertFalse(plan.desiredIdentity().isEmpty());
        assertFalse(plan.targetRootFileIdentity().isEmpty());
        assertNull(plan.legacyWorldAuthorization());
        assertTrue(plan.pending().isDirectory());
    }

    @Test
    public void nonDirectoryTargetIsRefusedAndItsScratchRemoved() throws Exception {
        Fixture fixture = fixture("file-target");
        Files.writeString(fixture.target().toPath(), "not a datapack", StandardCharsets.UTF_8);

        IOException refused = assertThrows(IOException.class, () -> fixture.prepare(true));

        assertEquals("Refusing to replace non-directory or symbolic-link datapack " + fixture.target().getPath(),
                refused.getMessage());
        assertScratchRemoved(fixture);
    }

    @Test
    public void identicalUnmanagedTargetIsAdoptedWithoutContentChange() throws Exception {
        Fixture fixture = fixture("identical-unmanaged");
        File target = fixture.target();
        assertTrue(target.mkdirs());
        Files.copy(new File(fixture.staging, "pack.mcmeta").toPath(), new File(target, "pack.mcmeta").toPath());
        Files.writeString(new File(target, "value.txt").toPath(), "same", StandardCharsets.UTF_8);

        InstallPlan plan = fixture.prepare(false);

        assertTrue(plan.hadTarget());
        assertTrue(plan.publishRequired());
        assertFalse(plan.contentChanged());
        assertEquals("absent", plan.originalMarkerHash());
        assertNull(plan.legacyWorldAuthorization());
    }

    @Test
    public void differingUnmanagedTargetIsRefusedWithoutAuthorization() throws Exception {
        Fixture fixture = fixture("differing-unmanaged");
        File target = fixture.target();
        assertTrue(target.mkdirs());
        Files.copy(new File(fixture.staging, "pack.mcmeta").toPath(), new File(target, "pack.mcmeta").toPath());
        Files.writeString(new File(target, "value.txt").toPath(), "unmanaged", StandardCharsets.UTF_8);

        IOException refused = assertThrows(IOException.class, () -> fixture.prepare(false));

        assertEquals("Refusing to replace unmanaged datapack at " + target.getPath(), refused.getMessage());
        assertScratchRemoved(fixture);
    }

    @Test
    public void managedTargetOfAnotherEntryIsRefused() throws Exception {
        Fixture fixture = fixture("foreign-managed");
        writeManagedDatapack(fixture.target(), entry("other", "v1", "1", "sha"), "same");

        IOException refused = assertThrows(IOException.class, () -> fixture.prepare(true));

        assertEquals("Datapack ownership mismatch at " + fixture.target().getPath(), refused.getMessage());
        assertScratchRemoved(fixture);
    }

    @Test
    public void modifiedManagedTargetIsRepaired() throws Exception {
        Fixture fixture = fixture("modified-managed");
        writeManagedDatapack(fixture.target(), fixture.entry, "same");
        Files.writeString(new File(fixture.target(), "extra.txt").toPath(), "tampered", StandardCharsets.UTF_8);

        InstallPlan plan = fixture.prepare(false);

        assertTrue(plan.hadTarget());
        assertTrue(plan.publishRequired());
        assertTrue(plan.contentChanged());
        assertFalse(plan.originalHash().equals(plan.desiredHash()));
    }

    private Fixture fixture(String name) throws Exception {
        DatapackIngestService.Entry entry = entry(name, "v1", "1", "sha");
        File staging = datapackDirectory(name + "-source");
        Files.writeString(new File(staging, "value.txt").toPath(), "same", StandardCharsets.UTF_8);
        DatapackOwnership.writeOwnership(staging, entry);
        File targetRoot = temporaryFolder.newFolder(name + "-target-root");
        File worldFolder = new File(targetRoot, "datapacks");
        assertTrue(worldFolder.mkdir());
        return new Fixture(entry, staging, worldFolder, ownershipHash(staging));
    }

    private static void assertScratchRemoved(Fixture fixture) {
        File scratch = DatapackInstall.installScratchRoot(fixture.worldFolder);
        String[] leftovers = scratch.list();
        assertTrue(leftovers == null || leftovers.length == 0);
    }

    private record Fixture(DatapackIngestService.Entry entry, File staging, File worldFolder, String stagedHash) {
        File target() {
            return new File(worldFolder, entry.id);
        }

        InstallPlan prepare(boolean stripOverrides) throws IOException {
            return DatapackInstallPlanner.prepareInstall(staging, worldFolder, entry, stagedHash, stripOverrides, null);
        }
    }
}
