package art.arcane.iris.pack.datapack;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.BulkStructureImporter;
import art.arcane.iris.structure.StructureImporter;
import art.arcane.volmlib.util.collection.KList;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

public class DatapackStructureAutoImportTest extends DatapackIngestSupport {
    private static final String STRUCTURE = "nova_structures:tavern/oak";
    private static final String TEMPLATE = "nova_structures:building/house";

    private final List<String> importCalls = new ArrayList<>();
    private MockedStatic<IrisSettings> settings;
    private MockedStatic<ServerConfigurator> server;
    private MockedStatic<BukkitPlatform> bukkit;
    private MockedStatic<BulkStructureImporter> importer;
    private MockedStatic<DatapackStagingGuard> staging;
    private MockedStatic<DatapackScratchRecovery> recovery;
    private MockedStatic<DatapackImportSources> sources;
    private MockedStatic<IrisLogging> logging;
    private IrisSettings irisSettings;
    private File root;
    private IrisData pack;
    private String targetId;
    private BulkStructureImporter.Report report;
    private RuntimeException importFailure;

    @Before
    public void bindServer() throws Exception {
        root = temporaryFolder.newFolder("datapacks");
        File packFolder = temporaryFolder.newFolder("pack");
        targetId = packFolder.toPath().toAbsolutePath().normalize().toString();
        pack = mock(IrisData.class);
        when(pack.getDataFolder()).thenReturn(packFolder);
        IrisPlatforms.unbind();
        IrisPlatform platform = mock(IrisPlatform.class);
        when(platform.dataFolder("datapacks")).thenReturn(root);
        IrisPlatforms.bind(platform);
        irisSettings = new IrisSettings();
        irisSettings.getGeneral().autoImportDatapackStructures = true;
        settings = mockStatic(IrisSettings.class);
        settings.when(IrisSettings::get).thenReturn(irisSettings);
        server = mockStatic(ServerConfigurator.class);
        server.when(ServerConfigurator::getDatapacksFolder).thenReturn(new KList<File>());
        server.when(ServerConfigurator::allPacks).thenAnswer(invocation -> Stream.of(pack));
        bukkit = mockStatic(BukkitPlatform.class);
        importer = mockStatic(BulkStructureImporter.class);
        importer.when(() -> BulkStructureImporter.importManagedDatapackStructures(
                eq(pack), eq(StructureImporter.Mode.OVERWRITE), any(), anySet(), anySet())).thenAnswer(invocation -> {
            importCalls.add(invocation.getArgument(3) + " " + invocation.getArgument(4));
            if (importFailure != null) {
                throw importFailure;
            }
            return report;
        });
        importer.when(() -> BulkStructureImporter.templateNameFor(any())).thenCallRealMethod();
        staging = mockStatic(DatapackStagingGuard.class);
        staging.when(() -> DatapackStagingGuard.inspectUsableStaging(any(), any()))
                .thenReturn(new StagingInspection(true, false, false));
        recovery = mockStatic(DatapackScratchRecovery.class);
        recovery.when(() -> DatapackScratchRecovery.recoverTransactions(any(), any())).thenReturn(false);
        sources = mockStatic(DatapackImportSources.class);
        sources.when(() -> DatapackImportSources.configuredImports(pack)).thenReturn(Set.of(url("configured")));
        logging = mockStatic(IrisLogging.class);
    }

    @After
    public void unbindServer() {
        logging.close();
        sources.close();
        recovery.close();
        staging.close();
        importer.close();
        bukkit.close();
        server.close();
        settings.close();
        IrisPlatforms.unbind();
    }

    @Test
    public void emptyManifestReportsOnlyRecovery() {
        writeEntries();

        assertFalse(DatapackStructureImports.autoImportDatapackStructuresLocked());
        assertEquals(List.of(), importCalls);
    }

    @Test
    public void disabledImportWithoutRemovedStateLeavesTheManifestAlone() throws Exception {
        irisSettings.getGeneral().autoImportDatapackStructures = false;
        writeEntries(source("configured"));

        assertFalse(DatapackStructureImports.autoImportDatapackStructuresLocked());
        assertEquals(List.of(), importCalls);
        importer.verify(() -> BulkStructureImporter.importManagedDatapackStructures(any(), any(), any(), anySet(), anySet()), never());
    }

    @Test
    public void disabledImportStillCleansUpRemovedSources() throws Exception {
        irisSettings.getGeneral().autoImportDatapackStructures = false;
        DatapackIngestService.Entry removed = source("removed");
        removed.importedTargets.put("other-pack", "kept");
        removed.importedTargets.put(targetId, "v3:old:old");
        removed.structuresImported = true;
        writeEntries(source("configured"), removed);

        assertTrue(DatapackStructureImports.autoImportDatapackStructuresLocked());

        assertEquals(List.of(), importCalls);
        assertEquals("""
                https://example.test/configured.zip imported=false targets={} attempts={} bundles={}
                https://example.test/removed.zip imported=true targets={other-pack=kept} attempts={} bundles={}
                """, manifestState());
    }

    @Test
    public void successfulImportRecordsTheBundleInventory() throws Exception {
        DatapackIngestService.Entry removed = source("removed");
        removed.importedTargets.put(targetId, "v3:old:old");
        writeEntries(source("configured"), removed);
        report = new BulkStructureImporter.Report(2, 2, 0, 0,
                DatapackStructureImports.importBundleInventory(source("configured")), false, Set.of());

        assertTrue(DatapackStructureImports.autoImportDatapackStructuresLocked());

        assertEquals(List.of("[" + STRUCTURE + "] [" + TEMPLATE + "]"), importCalls);
        assertEquals(("""
                https://example.test/configured.zip imported=true targets={TARGET=v3:v1:sha} attempts={} bundles={TARGET={iris:nova_structures/building/house=nova_structures:building/house, iris:nova_structures_tavern_oak=nova_structures:tavern/oak}}
                https://example.test/removed.zip imported=false targets={} attempts={} bundles={}
                """).replace("TARGET", targetId), manifestState());
    }

    @Test
    public void deterministicFailureRecordsAnAttemptInsteadOfRetrying() throws Exception {
        writeEntries(source("configured"));
        report = new BulkStructureImporter.Report(2, 1, 0, 1, Map.of(), false, Set.of());

        assertTrue(DatapackStructureImports.autoImportDatapackStructuresLocked());

        assertEquals(("""
                https://example.test/configured.zip imported=false targets={} attempts={TARGET=v3:v1:sha} bundles={}
                """).replace("TARGET", targetId), manifestState());
    }

    @Test
    public void retryableFailureLeavesTheSourcePending() throws Exception {
        writeEntries(source("configured"));
        report = new BulkStructureImporter.Report(2, 1, 0, 1, Map.of(), true, Set.of());

        assertTrue(DatapackStructureImports.autoImportDatapackStructuresLocked());

        assertEquals("""
                https://example.test/configured.zip imported=false targets={} attempts={} bundles={}
                """, manifestState());
    }

    @Test
    public void importerExceptionLeavesTheSourcePending() throws Exception {
        DatapackIngestService.Entry configured = source("configured");
        configured.structuresImported = true;
        writeEntries(configured);
        importFailure = new IllegalStateException("registry frozen");

        assertTrue(DatapackStructureImports.autoImportDatapackStructuresLocked());

        assertEquals("""
                https://example.test/configured.zip imported=false targets={} attempts={} bundles={}
                """, manifestState());
    }

    @Test
    public void alreadyImportedRevisionIsNotImportedAgain() throws Exception {
        DatapackIngestService.Entry configured = source("configured");
        configured.importedTargets.put(targetId, DatapackStructureImports.importRevision(configured));
        configured.structuresImported = true;
        writeEntries(configured);

        assertFalse(DatapackStructureImports.autoImportDatapackStructuresLocked());

        assertEquals(List.of(), importCalls);
    }

    private static String url(String id) {
        return "https://example.test/" + id + ".zip";
    }

    private DatapackIngestService.Entry source(String id) {
        DatapackIngestService.Entry entry = entry(id, "v1", "1", "sha");
        entry.structureKeys = List.of(STRUCTURE);
        entry.templateKeys = List.of(TEMPLATE);
        return entry;
    }

    private void writeEntries(DatapackIngestService.Entry... entries) {
        Manifest manifest = new Manifest();
        manifest.entries.addAll(List.of(entries));
        DatapackManifestStore.writeManifest(root, manifest);
    }

    private String manifestState() {
        StringBuilder state = new StringBuilder();
        for (DatapackIngestService.Entry entry : DatapackManifestStore.readManifest(root).entries) {
            Map<String, Map<String, String>> bundles = new TreeMap<>();
            entry.importedBundles.forEach((target, inventory) -> bundles.put(target, new TreeMap<>(inventory)));
            state.append(entry.url)
                    .append(" imported=").append(entry.structuresImported)
                    .append(" targets=").append(new TreeMap<>(entry.importedTargets))
                    .append(" attempts=").append(new TreeMap<>(entry.importAttempts))
                    .append(" bundles=").append(bundles)
                    .append('\n');
        }
        return state.toString();
    }
}
