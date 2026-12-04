package art.arcane.iris.pack;

import art.arcane.iris.pack.DefaultPackBootstrapProvisioner.PackSpec;
import art.arcane.iris.pack.DefaultPackBootstrapProvisioner.ProvisionOptions;
import art.arcane.iris.pack.DefaultPackBootstrapProvisioner.ProvisionResult;
import art.arcane.iris.pack.DefaultPackBootstrapProvisioner.ProvisionStatus;
import art.arcane.iris.pack.datapack.IDataFixer;
import art.arcane.iris.pack.datapack.IrisDatapackCompiler;
import art.arcane.volmlib.util.collection.KList;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.function.Consumer;

/**
 * One provisioning run: plans every bootstrap pack, publishes the packs that changed, recompiles the world
 * datapack when its inputs changed, and records the result in the marker. Anything it replaced is restored when
 * it fails before the marker is written.
 */
final class BootstrapProvisioning {
    private final BootstrapPaths paths;
    private final Consumer<String> feedback;
    private final ProvisionOptions options;
    private final Consumer<String> committedInputFingerprint;
    private final BootstrapStaging staging;

    /** @param committedInputFingerprint receives the compiler input fingerprint once the marker is written */
    BootstrapProvisioning(BootstrapPaths paths, Consumer<String> feedback, ProvisionOptions options,
                          Consumer<String> committedInputFingerprint) {
        this.paths = paths;
        this.feedback = feedback;
        this.options = options;
        this.committedInputFingerprint = committedInputFingerprint;
        this.staging = new BootstrapStaging(paths, feedback);
    }

    ProvisionResult run() throws IOException {
        paths.createDirectories();
        Properties previousMarker = Files.isRegularFile(paths.markerFile())
                ? BootstrapFiles.loadProperties(paths.markerFile())
                : new Properties();
        boolean existingDatapack = BootstrapLayout.isDatapackRoot(paths.datapackRoot());
        List<BootstrapPackPlan> plans = planPacks(previousMarker);
        try {
            return publish(plans, previousMarker, existingDatapack);
        } catch (IOException failure) {
            staging.rollBackUnlessCommitted(failure);
            throw failure;
        } catch (RuntimeException | LinkageError failure) {
            staging.rollBackUnlessCommitted(failure);
            throw new IOException("Iris bootstrap provisioning failed", failure);
        } finally {
            staging.cleanUp();
        }
    }

    private List<BootstrapPackPlan> planPacks(Properties previousMarker) throws IOException {
        BootstrapArchiveSource archives = new BootstrapArchiveSource(paths.cacheRoot(), feedback, options);
        List<BootstrapPackPlan> plans = new ArrayList<>(options.packs().size());
        for (PackSpec spec : options.packs()) {
            plans.add(planPack(spec, previousMarker, archives));
        }
        return plans;
    }

    /** A pack is managed when Iris installed it and nobody changed it since; only managed packs are replaced. */
    private BootstrapPackPlan planPack(PackSpec spec, Properties previousMarker, BootstrapArchiveSource archives)
            throws IOException {
        Path packRoot = paths.packsRoot().resolve(spec.key()).normalize();
        if (!Objects.equals(packRoot.getParent(), paths.packsRoot())) {
            throw new IOException("Bootstrap pack target escapes the packs directory: " + packRoot);
        }
        boolean existingPack = BootstrapLayout.isPackRoot(packRoot, spec);
        String currentFingerprint = existingPack ? BootstrapFingerprints.directoryFingerprint(packRoot) : "";
        boolean markerOwned = "true".equals(BootstrapMarker.property(previousMarker, spec, "managed"));
        boolean unchangedManagedPack = markerOwned
                && currentFingerprint.equals(BootstrapMarker.property(previousMarker, spec, "fingerprint"));
        boolean managed = (!existingPack || unchangedManagedPack) && !Files.isSymbolicLink(packRoot);
        String retainedSourceSha = BootstrapMarker.property(previousMarker, spec, "sourceSha256");
        BootstrapArchive archive = managed
                ? archives.acquire(previousMarker, spec)
                : new BootstrapArchive(null, retainedSourceSha == null || retainedSourceSha.isBlank()
                ? currentFingerprint
                : retainedSourceSha);
        boolean replacePack = !existingPack || managed
                && (!archive.sha256().equals(BootstrapMarker.property(previousMarker, spec, "sourceSha256"))
                || !currentFingerprint.equals(BootstrapMarker.property(previousMarker, spec, "fingerprint")));
        return new BootstrapPackPlan(spec, packRoot, existingPack, managed, archive, replacePack);
    }

    private ProvisionResult publish(List<BootstrapPackPlan> plans, Properties previousMarker,
                                    boolean existingDatapack) throws IOException {
        for (BootstrapPackPlan plan : plans) {
            if (plan.replace()) {
                staging.stagePack(plan);
            }
        }
        staging.publishPacks();

        List<File> packRoots = IrisDatapackCompiler.collectPackRoots(paths.dataDirectory(), options.levelRoot());
        IDataFixer fixer = options.dataVersion().get();
        if (fixer == null) {
            throw new IOException("Selected Iris datapack fixer is unavailable during bootstrap");
        }
        String compilerIdentity = IrisDatapackCompiler.compilerIdentity(fixer);
        String aggregateFingerprint = BootstrapFingerprints.packRootsFingerprint(packRoots);
        String compilerInputFingerprint = IrisDatapackCompiler.computeInputFingerprint(
                packRoots,
                options.bindings(),
                fixer,
                false
        );
        boolean anyPackReplaced = staging.anyPackPublished();
        boolean rebuildDatapack = anyPackReplaced
                || !existingDatapack
                || !aggregateFingerprint.equals(previousMarker.getProperty("aggregateFingerprint"))
                || !compilerInputFingerprint.equals(previousMarker.getProperty("compilerInputFingerprint"))
                || !compilerIdentity.equals(previousMarker.getProperty("compilerIdentity"))
                || !paths.datapackRoot().toString().equals(previousMarker.getProperty("datapackPath"))
                || !BootstrapFingerprints.directoryFingerprint(paths.datapackRoot())
                .equals(previousMarker.getProperty("datapackFingerprint"));
        if (rebuildDatapack) {
            compileDatapack(packRoots, fixer);
        }

        String finalCompilerInputFingerprint = writeMarker(plans, fixer, compilerIdentity);
        staging.markCommitted();
        committedInputFingerprint.accept(finalCompilerInputFingerprint);
        staging.deleteBackups();
        ProvisionStatus status = status(plans, existingDatapack, anyPackReplaced || rebuildDatapack);
        return new ProvisionResult(provisionedPacks(plans), paths.datapackRoot(), status);
    }

    private void compileDatapack(List<File> packRoots, IDataFixer fixer) throws IOException {
        Path compileContainer = staging.createCompileContainer();
        KList<File> outputFolders = new KList<File>().qadd(compileContainer.toFile());
        IrisDatapackCompiler.compile(packRoots, outputFolders, options.bindings(), fixer, false);
        if (!BootstrapLayout.isDatapackRoot(compileContainer, !packRoots.isEmpty())) {
            throw new IOException("Canonical Iris datapack compiler produced incomplete output at " + compileContainer);
        }
        staging.publishDatapack();
    }

    /** Checks the published result, writes the marker that describes it, and returns its compiler input fingerprint. */
    private String writeMarker(List<BootstrapPackPlan> plans, IDataFixer fixer, String compilerIdentity)
            throws IOException {
        for (BootstrapPackPlan plan : plans) {
            BootstrapLayout.validatePackRoot(plan.root(), plan.spec());
        }
        Path datapackRoot = paths.datapackRoot();
        List<File> finalPackRoots = IrisDatapackCompiler.collectPackRoots(
                paths.dataDirectory(),
                options.levelRoot());
        if (!BootstrapLayout.isDatapackRoot(datapackRoot, !finalPackRoots.isEmpty())) {
            throw new IOException("Bootstrap datapack output is incomplete at " + datapackRoot);
        }
        String finalAggregateFingerprint = BootstrapFingerprints.packRootsFingerprint(finalPackRoots);
        String finalCompilerInputFingerprint = IrisDatapackCompiler.computeInputFingerprint(
                finalPackRoots,
                options.bindings(),
                fixer,
                false);
        String finalDatapackFingerprint = BootstrapFingerprints.directoryFingerprint(datapackRoot);
        Properties marker = new Properties();
        marker.setProperty("schema", Integer.toString(BootstrapMarker.SCHEMA));
        for (BootstrapPackPlan plan : plans) {
            marker.setProperty(BootstrapMarker.key(plan.spec(), "source"), plan.spec().source().toString());
            marker.setProperty(BootstrapMarker.key(plan.spec(), "sourceSha256"), plan.archive().sha256());
            marker.setProperty(BootstrapMarker.key(plan.spec(), "managed"), Boolean.toString(plan.managed()));
            marker.setProperty(BootstrapMarker.key(plan.spec(), "fingerprint"), BootstrapFingerprints.directoryFingerprint(plan.root()));
            marker.setProperty(BootstrapMarker.key(plan.spec(), "requiredDimension"), plan.spec().requiredDimension());
        }
        marker.setProperty("aggregateFingerprint", finalAggregateFingerprint);
        marker.setProperty("compilerIdentity", compilerIdentity);
        marker.setProperty("compilerInputFingerprint", finalCompilerInputFingerprint);
        marker.setProperty("datapackFingerprint", finalDatapackFingerprint);
        marker.setProperty("datapackPath", datapackRoot.toString());
        marker.setProperty("completedAt", Long.toString(options.clock().millis()));
        BootstrapFiles.storePropertiesAtomic(paths.markerFile(), marker);
        return finalCompilerInputFingerprint;
    }

    private static ProvisionStatus status(List<BootstrapPackPlan> plans, boolean existingDatapack, boolean changed) {
        boolean everyPackMissing = plans.stream().noneMatch(BootstrapPackPlan::existed);
        if (everyPackMissing && !existingDatapack) {
            return ProvisionStatus.INSTALLED;
        }
        return changed ? ProvisionStatus.UPDATED : ProvisionStatus.UNCHANGED;
    }

    private static Map<String, Path> provisionedPacks(List<BootstrapPackPlan> plans) {
        Map<String, Path> provisionedPacks = new LinkedHashMap<>();
        for (BootstrapPackPlan plan : plans) {
            provisionedPacks.put(plan.spec().key(), plan.root());
        }
        return provisionedPacks;
    }
}
