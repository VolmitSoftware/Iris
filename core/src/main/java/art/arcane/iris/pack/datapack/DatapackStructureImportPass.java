package art.arcane.iris.pack.datapack;

import art.arcane.iris.pack.datapack.DatapackIngestService.Entry;
import art.arcane.iris.localization.ProgressFeedback;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.BulkStructureImporter;
import art.arcane.iris.structure.StructureImporter;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;

/**
 * One pass of automatic editable structure imports over the managed datapack manifest: cleans up sources a pack no
 * longer configures, imports pending sources into each pack, and records the outcome per source in the manifest.
 */
final class DatapackStructureImportPass {
    private final File root;
    private final Manifest manifest;
    private final boolean autoImportEnabled;
    private final DatapackImportSources importSources;
    private final Supplier<ProgressFeedback> console;
    private final ServerWorldgenRegistry worldgenRegistry;
    private final Map<String, Entry> manifestEntriesByUrl = new HashMap<>();
    private final Map<String, Entry> entriesByUrl = new HashMap<>();
    private final Set<String> completedUrls = new HashSet<>();
    private final Set<String> failedUrls = new HashSet<>();
    private boolean stagingStateChanged;
    private boolean manifestStagingMetadataChanged;
    private int attemptedPacks;
    private int completedPacks;
    private int cleanupTargets;

    DatapackStructureImportPass(File root, Manifest manifest, boolean autoImportEnabled,
                                DatapackImportSources importSources, Supplier<ProgressFeedback> console,
                                ServerWorldgenRegistry worldgenRegistry) {
        this.root = root;
        this.manifest = manifest;
        this.autoImportEnabled = autoImportEnabled;
        this.importSources = importSources;
        this.console = console;
        this.worldgenRegistry = worldgenRegistry;
        for (Entry entry : manifest.entries) {
            if (entry.url != null) {
                manifestEntriesByUrl.put(entry.url, entry);
            }
        }
    }

    /** Whether the pass changed anything on disk, counting the transaction recovery that ran before it. */
    boolean run(List<IrisData> packs, boolean recovered) {
        if (!autoImportEnabled && !hasRemovedImportState(packs)) {
            return recovered;
        }
        indexUsableStaging();
        for (IrisData data : packs) {
            reconcilePack(data);
        }
        applySourceOutcomes();
        return persist(recovered);
    }

    private boolean hasRemovedImportState(List<IrisData> packs) {
        for (IrisData data : packs) {
            Set<String> configured = importSources.configuredImports(data);
            String targetId = data.getDataFolder().toPath().toAbsolutePath().normalize().toString();
            for (Entry entry : manifest.entries) {
                if (!configured.contains(entry.url) && DatapackStructureImports.hasImportState(entry, targetId)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void indexUsableStaging() {
        File stagingRoot = new File(root, "staging");
        for (Entry entry : manifest.entries) {
            if (entry.url == null) {
                continue;
            }
            StagingInspection inspection = DatapackStagingGuard.inspectUsableStaging(new File(stagingRoot, entry.id), entry);
            stagingStateChanged |= inspection.ownershipCorrected();
            manifestStagingMetadataChanged |= inspection.manifestChanged();
            if (inspection.usable()) {
                entriesByUrl.put(entry.url, entry);
            }
        }
    }

    private void reconcilePack(IrisData data) {
        Set<String> configured = importSources.configuredImports(data);
        String targetId = data.getDataFolder().toPath().toAbsolutePath().normalize().toString();
        cleanupRemovedSources(data, targetId, configured);
        if (!autoImportEnabled) {
            return;
        }
        Set<String> pendingUrls = pendingUrls(configured, targetId);
        if (pendingUrls.isEmpty()) {
            return;
        }
        if (!persistRecoveryInventory(data, targetId, pendingUrls)) {
            return;
        }
        importPendingSources(data, targetId, configured, pendingUrls);
    }

    private void cleanupRemovedSources(IrisData data, String targetId, Set<String> configured) {
        cleanupTargets += removedSourceUrls(targetId, configured).size();
        if (!DatapackStructureImports.cleanupRemovedImports(data, targetId, configured, manifest.entries, manifestEntriesByUrl)) {
            failedUrls.addAll(removedSourceUrls(targetId, configured));
        }
    }

    private List<String> removedSourceUrls(String targetId, Set<String> configured) {
        return manifest.entries.stream()
                .filter(entry -> !configured.contains(entry.url) && DatapackStructureImports.hasImportState(entry, targetId))
                .map(entry -> entry.url)
                .toList();
    }

    private Set<String> pendingUrls(Set<String> configured, String targetId) {
        Set<String> pendingUrls = new HashSet<>();
        for (String url : configured) {
            Entry entry = entriesByUrl.get(url);
            if (entry != null && DatapackStructureImports.importPending(entry, targetId)) {
                pendingUrls.add(url);
            }
        }
        return pendingUrls;
    }

    /** Records what an interrupted import could leave behind before importing, so a crash can still clean it up. */
    private boolean persistRecoveryInventory(IrisData data, String targetId, Set<String> pendingUrls) {
        for (String pendingUrl : pendingUrls) {
            DatapackStructureImports.prepareImportRecoveryInventory(entriesByUrl.get(pendingUrl), targetId);
        }
        try {
            DatapackManifestStore.writeManifestChecked(root, manifest);
            return true;
        } catch (IOException e) {
            failedUrls.addAll(pendingUrls);
            IrisLogging.reportError("Datapack structure import for pack '"
                    + data.getDataFolder().getPath()
                    + "' was blocked because its recovery inventory could not be persisted.", e);
            return false;
        }
    }

    private void importPendingSources(IrisData data, String targetId, Set<String> configured, Set<String> pendingUrls) {
        Set<String> structureKeys = new TreeSet<>();
        Set<String> templateKeys = new TreeSet<>();
        for (Entry entry : manifest.entries) {
            if (configured.contains(entry.url)) {
                structureKeys.addAll(DatapackManifestStore.copyList(entry.structureKeys));
                templateKeys.addAll(DatapackManifestStore.copyList(entry.templateKeys));
            }
        }
        attemptedPacks++;
        try {
            BulkStructureImporter.Report report = BulkStructureImporter.importManagedDatapackStructures(
                    data,
                    StructureImporter.Mode.OVERWRITE,
                    console.get(),
                    worldgenRegistry.structureKeys(),
                    structureKeys,
                    templateKeys
            );
            Set<String> successfulPendingUrls = settleIncompleteImports(data, targetId, pendingUrls, report);
            if (recordCompletedImports(data, targetId, configured, successfulPendingUrls)) {
                completedPacks++;
            }
        } catch (RuntimeException e) {
            failedUrls.addAll(pendingUrls);
            IrisLogging.reportError("Datapack structure import failed for pack '"
                    + data.getDataFolder().getPath() + "'; the manifest remains pending for retry.", e);
            DatapackStructureImports.reconcileFailedImportInventories(root, manifest, data, targetId, pendingUrls, entriesByUrl);
        }
    }

    /** Settles the sources the report did not fully import and returns the ones it did. */
    private Set<String> settleIncompleteImports(IrisData data, String targetId, Set<String> pendingUrls,
                                                BulkStructureImporter.Report report) {
        Set<String> successfulPendingUrls = new HashSet<>(pendingUrls);
        Set<String> incompleteUrls = new HashSet<>();
        for (String pendingUrl : pendingUrls) {
            Map<String, String> desired = DatapackStructureImports.importBundleInventory(entriesByUrl.get(pendingUrl));
            if (!report.successfulBundles().entrySet().containsAll(desired.entrySet())) {
                successfulPendingUrls.remove(pendingUrl);
                incompleteUrls.add(pendingUrl);
                failedUrls.add(pendingUrl);
            }
        }
        if (report.failed() > 0 && incompleteUrls.isEmpty()) {
            successfulPendingUrls.clear();
            incompleteUrls.addAll(pendingUrls);
            failedUrls.addAll(pendingUrls);
        }
        if (!incompleteUrls.isEmpty()) {
            recordIncompleteImports(data, targetId, incompleteUrls, report.retryRequired());
        }
        return successfulPendingUrls;
    }

    /** Retryable failures stay pending; deterministic ones are recorded so they are not retried for the same revision. */
    private void recordIncompleteImports(IrisData data, String targetId, Set<String> incompleteUrls, boolean retryRequired) {
        boolean reconciled = DatapackStructureImports.reconcileFailedImportInventories(
                root, manifest, data, targetId, incompleteUrls, entriesByUrl);
        if (retryRequired || !reconciled) {
            IrisLogging.error("Datapack structure import for pack '%s' reported %d incomplete source(s) and remains pending because a retryable runtime failure occurred.",
                    data.getDataFolder().getPath(), incompleteUrls.size());
            return;
        }
        if (DatapackStructureImports.recordDeterministicImportAttempts(root, manifest, targetId, incompleteUrls, entriesByUrl)) {
            IrisLogging.warn("Datapack structure import for pack '"
                    + data.getDataFolder().getPath() + "' left " + incompleteUrls.size()
                    + " source(s) incomplete after deterministic validation failures. Iris will retain the partial editable imports without retrying until the datapack source, importer format, or target pack changes.");
        }
    }

    /** Removes bundles a completed source no longer produces and records its new inventory; true if any completed. */
    private boolean recordCompletedImports(IrisData data, String targetId, Set<String> configured,
                                           Set<String> successfulPendingUrls) {
        Map<String, String> sharedBundles = DatapackStructureImports.desiredBundles(configured, entriesByUrl);
        boolean packCompleted = false;
        for (String pendingUrl : successfulPendingUrls) {
            Entry entry = entriesByUrl.get(pendingUrl);
            Map<String, String> desired = DatapackStructureImports.importBundleInventory(entry);
            Map<String, String> previous = entry.importedBundles.getOrDefault(targetId, Map.of());
            Map<String, String> stale = new TreeMap<>(previous);
            stale.keySet().removeAll(desired.keySet());
            stale.keySet().removeAll(sharedBundles.keySet());
            Map<String, String> remaining = DatapackStructureImports.cleanupImportedBundles(data, stale);
            if (!remaining.isEmpty()) {
                failedUrls.add(pendingUrl);
                continue;
            }
            entry.importedBundles.put(targetId, desired);
            DatapackStructureImports.recordSuccessfulImport(entry, targetId);
            completedUrls.add(pendingUrl);
            packCompleted = true;
        }
        return packCompleted;
    }

    private void applySourceOutcomes() {
        for (Entry entry : manifest.entries) {
            if (failedUrls.contains(entry.url)) {
                entry.structuresImported = false;
            } else if (completedUrls.contains(entry.url)) {
                entry.structuresImported = true;
            }
        }
    }

    private boolean persist(boolean recovered) {
        if (attemptedPacks == 0 && cleanupTargets == 0) {
            if (manifestStagingMetadataChanged) {
                DatapackManifestStore.writeManifest(root, manifest);
            }
            return recovered || stagingStateChanged || manifestStagingMetadataChanged;
        }
        DatapackManifestStore.writeManifest(root, manifest);
        if (attemptedPacks == 0) {
            IrisLogging.info("Datapack editable-import cleanup reconciled " + cleanupTargets + " removed source target(s).");
            return true;
        }
        IrisLogging.info("Datapack structure import refreshed " + completedUrls.size() + " source(s) across "
                + completedPacks + "/" + attemptedPacks
                + " pack(s). Reference the imported keys from a 'structures' placement to position them manually.");
        return true;
    }
}
