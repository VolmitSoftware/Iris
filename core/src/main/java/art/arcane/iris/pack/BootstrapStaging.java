package art.arcane.iris.pack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The folders one provisioning run stages and publishes. Until the run commits, every publication can be rolled
 * back from its backup; temporary folders are always cleaned up.
 */
final class BootstrapStaging {
    private final BootstrapPaths paths;
    private final Consumer<String> feedback;
    private final Map<BootstrapPackPlan, Path> stagedPacks = new LinkedHashMap<>();
    private final List<Path> extractionRoots = new ArrayList<>();
    private final List<PackPublication> packPublications = new ArrayList<>();
    private Path compileContainer;
    private Path datapackBackup;
    private boolean datapackReplaced;
    private boolean committed;

    BootstrapStaging(BootstrapPaths paths, Consumer<String> feedback) {
        this.paths = paths;
        this.feedback = feedback;
    }

    /** Extracts the plan's archive and copies the pack it holds into a hidden folder beside the target. */
    void stagePack(BootstrapPackPlan plan) throws IOException {
        Path extractionRoot = paths.cacheRoot().resolve(".extract-" + plan.spec().key() + "-" + UUID.randomUUID());
        extractionRoots.add(extractionRoot);
        Files.createDirectories(extractionRoot);
        Path extractedPack = BootstrapPackArchive.extract(plan.archive().path(), extractionRoot, plan.spec());
        Path stagedPack = paths.packsRoot().resolve("." + plan.spec().key() + "-stage-" + UUID.randomUUID());
        BootstrapFiles.copyDirectory(extractedPack, stagedPack);
        BootstrapLayout.validatePackRoot(stagedPack, plan.spec());
        stagedPacks.put(plan, stagedPack);
    }

    void publishPacks() throws IOException {
        for (Map.Entry<BootstrapPackPlan, Path> entry : stagedPacks.entrySet()) {
            Path backup = BootstrapFiles.replaceWithBackup(entry.getValue(), entry.getKey().root());
            packPublications.add(new PackPublication(entry.getKey().root(), backup));
        }
    }

    boolean anyPackPublished() {
        return !packPublications.isEmpty();
    }

    Path createCompileContainer() throws IOException {
        compileContainer = paths.compileContainer(UUID.randomUUID().toString());
        Files.createDirectories(compileContainer);
        return compileContainer;
    }

    void publishDatapack() throws IOException {
        datapackBackup = BootstrapFiles.replaceWithBackup(compileContainer, paths.datapackRoot());
        compileContainer = null;
        datapackReplaced = true;
    }

    void markCommitted() {
        committed = true;
    }

    /** Drops the backups of a committed run, and the datapack folder older versions kept in the bootstrap folder. */
    void deleteBackups() {
        for (PackPublication publication : packPublications) {
            BootstrapFiles.deleteQuietly(publication.backup(), feedback);
        }
        BootstrapFiles.deleteQuietly(datapackBackup, feedback);
        BootstrapFiles.deleteQuietly(paths.legacyDatapackRoot(), feedback);
    }

    /** Restores what an uncommitted run replaced, attaching any restore failure to the original failure. */
    void rollBackUnlessCommitted(Throwable failure) {
        if (committed) {
            return;
        }
        IOException rollbackFailure = rollback();
        if (rollbackFailure != null) {
            failure.addSuppressed(rollbackFailure);
        }
    }

    void cleanUp() {
        for (Path stagedPack : stagedPacks.values()) {
            BootstrapFiles.deleteQuietly(stagedPack, feedback);
        }
        for (Path extractionRoot : extractionRoots) {
            BootstrapFiles.deleteQuietly(extractionRoot, feedback);
        }
        BootstrapFiles.deleteQuietly(compileContainer, feedback);
    }

    private IOException rollback() {
        IOException failure = null;
        try {
            BootstrapFiles.restore(paths.datapackRoot(), datapackBackup, datapackReplaced);
        } catch (IOException exception) {
            failure = exception;
        }
        for (int index = packPublications.size() - 1; index >= 0; index--) {
            PackPublication publication = packPublications.get(index);
            try {
                BootstrapFiles.restore(publication.root(), publication.backup(), true);
            } catch (IOException exception) {
                if (failure == null) {
                    failure = exception;
                } else {
                    failure.addSuppressed(exception);
                }
            }
        }
        return failure;
    }

    private record PackPublication(Path root, Path backup) {
    }
}
