package art.arcane.iris.pack.datapack;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DatapackEditableImportTest extends DatapackIngestSupport {
    @Test
    public void installedStructureScopeReadsEffectiveStructureSetsWithoutManifestMigration() throws Exception {
        DatapackIngestService.Entry entry = entry("managed", "v1", "1", "sha");
        File installed = datapackDirectory("effective-scope");
        Path set = new File(installed,
                "data/nova_structures/worldgen/structure_set/illager_barracks.json").toPath();
        Files.createDirectories(set.getParent());
        Files.writeString(set, "{}", StandardCharsets.UTF_8);
        DatapackOwnership.writeOwnership(installed, entry);

        DatapackIngestService.StructureScopeResources resources =
                DatapackIngestService.scanInstalledStructureScope(installed, entry);

        assertEquals(entry.url, resources.source());
        assertEquals(List.of(), resources.structureKeys());
        assertEquals(List.of("nova_structures:illager_barracks"), resources.structureSetKeys());
    }

    @Test
    public void installedStructureScopeDoesNotClaimOverridesStrippedFromEffectiveCopy() throws Exception {
        DatapackIngestService.Entry entry = entry("managed-stripped", "v1", "1", "sha");
        File installed = datapackDirectory("effective-stripped-scope");
        Path retained = new File(installed,
                "data/nova_structures/worldgen/structure_set/taverns.json").toPath();
        Files.createDirectories(retained.getParent());
        Files.writeString(retained, "{}", StandardCharsets.UTF_8);
        Files.writeString(new File(installed, ".iris-overrides-stripped").toPath(), "", StandardCharsets.UTF_8);
        DatapackOwnership.writeOwnership(installed, entry);

        DatapackIngestService.StructureScopeResources resources =
                DatapackIngestService.scanInstalledStructureScope(installed, entry);

        assertEquals(List.of("nova_structures:taverns"), resources.structureSetKeys());
        assertFalse(resources.structureSetKeys().contains("minecraft:villages"));
    }

    @Test
    public void editableImportInventoryTracksOnlySourceOwnedBundleKeys() {
        DatapackIngestService.Entry entry = new DatapackIngestService.Entry();
        entry.structureKeys = List.of("nova_structures:tavern/oak");
        entry.templateKeys = List.of("nova_structures:building/house");

        Map<String, String> inventory = DatapackStructureImports.importBundleInventory(entry);

        assertEquals("nova_structures:tavern/oak", inventory.get("iris:nova_structures_tavern_oak"));
        assertEquals("nova_structures:building/house", inventory.get("iris:nova_structures/building/house"));
        assertEquals(2, inventory.size());
    }

    @Test
    public void recoveryInventoryProtectsPriorAndDesiredBundlesBeforeImport() {
        DatapackIngestService.Entry entry = entry("managed", "v2", "2", "new-sha");
        entry.structureKeys = List.of("test:castle", "test:new");
        entry.importedTargets.put("pack", "old-revision");
        entry.importedBundles.put("pack", Map.of(
                "iris:test_castle", "old:castle",
                "iris:stale", "old:stale"
        ));
        entry.structuresImported = true;

        DatapackStructureImports.prepareImportRecoveryInventory(entry, "pack");

        assertEquals(Map.of(
                "iris:test_castle", "old:castle",
                "iris:test_new", "test:new",
                "iris:stale", "old:stale"
        ), entry.importedBundles.get("pack"));
        assertFalse(entry.importedTargets.containsKey("pack"));
        assertFalse(entry.structuresImported);
    }

    @Test
    public void deterministicPartialImportIsRetainedWithoutRetryingSameRevision() {
        DatapackIngestService.Entry entry = entry("managed", "v2", "2", "sha-two");
        entry.importedBundles.put("pack", Map.of("iris:test_castle", "test:castle"));

        DatapackStructureImports.recordDeterministicImportAttempt(entry, "pack");

        assertFalse(DatapackStructureImports.importPending(entry, "pack"));
        assertEquals(Map.of("iris:test_castle", "test:castle"), entry.importedBundles.get("pack"));
        assertFalse(entry.importedTargets.containsKey("pack"));
    }

    @Test
    public void changedSourceRevisionRetriesDeterministicImportAttempt() {
        DatapackIngestService.Entry entry = entry("managed", "v2", "2", "sha-two");
        DatapackStructureImports.recordDeterministicImportAttempt(entry, "pack");

        entry.sha1 = "sha-three";

        assertTrue(DatapackStructureImports.importPending(entry, "pack"));
    }

    @Test
    public void changedImporterFormatRetriesDeterministicImportAttempt() {
        DatapackIngestService.Entry entry = entry("managed", "v2", "2", "sha-two");
        entry.importAttempts.put("pack", DatapackStructureImports.importRevision(entry, 1));

        assertTrue(DatapackStructureImports.importPending(entry, "pack"));
    }

    @Test
    public void provenanceImportFormatRetriesVersionTwoEditableImports() {
        DatapackIngestService.Entry entry = entry("managed", "v2", "2", "sha-two");
        entry.importedTargets.put("pack", DatapackStructureImports.importRevision(entry, 2));

        assertTrue(DatapackStructureImports.importPending(entry, "pack"));
    }

    @Test
    public void newTargetRetriesDeterministicImportAttempt() {
        DatapackIngestService.Entry entry = entry("managed", "v2", "2", "sha-two");
        DatapackStructureImports.recordDeterministicImportAttempt(entry, "pack-one");

        assertTrue(DatapackStructureImports.importPending(entry, "pack-two"));
    }

    @Test
    public void retryableImportPreparationClearsPriorAttempt() {
        DatapackIngestService.Entry entry = entry("managed", "v2", "2", "sha-two");
        DatapackStructureImports.recordDeterministicImportAttempt(entry, "pack");

        DatapackStructureImports.prepareImportRecoveryInventory(entry, "pack");

        assertTrue(DatapackStructureImports.importPending(entry, "pack"));
        assertFalse(entry.importAttempts.containsKey("pack"));
    }

    @Test
    public void successfulImportReplacesDeterministicAttempt() {
        DatapackIngestService.Entry entry = entry("managed", "v2", "2", "sha-two");
        DatapackStructureImports.recordDeterministicImportAttempt(entry, "pack");

        DatapackStructureImports.recordSuccessfulImport(entry, "pack");

        assertFalse(DatapackStructureImports.importPending(entry, "pack"));
        assertEquals(DatapackStructureImports.importRevision(entry), entry.importedTargets.get("pack"));
        assertFalse(entry.importAttempts.containsKey("pack"));
    }
}
