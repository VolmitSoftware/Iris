/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.pack.datapack;

import art.arcane.iris.pack.DefaultPackBootstrapProvisioner;
import art.arcane.iris.pack.datapack.DatapackIngestService.ReapplyOutcome;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration.IrisGeneratorBinding;
import art.arcane.volmlib.util.collection.KList;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Compiles the Iris packs into the Iris datapack of the server's level and publishes it, skipping the compile when
 * the compiler inputs match the last published datapack, and keeps the loaded-runtime pins in step with what it
 * published.
 */
public final class IrisDatapackInstaller {
    static final String COMPILER_INPUT_FINGERPRINT_CACHE = "datapack-compiler-input-fingerprint";
    private static final String TOTAL_PHASE = "datapack_install_if_changed_total";
    private static final String RECOVERY_PHASE = "datapack_external_recovery";
    private static final String FINGERPRINT_PHASE = "datapack_compiler_input_fingerprint";
    private static final String COMPILE_PHASE = "datapack_compile_publish";

    private final LoadedDatapackRuntime runtime;
    private final DatapackCompilerInputs inputs;
    private final DatapackLocations locations;
    private final Function<KList<File>, ReapplyOutcome> externalReapply;
    private final InstalledDatapackVerifier verifier;
    private final CompilerInputFingerprintCache fingerprintCache;

    IrisDatapackInstaller(
            LoadedDatapackRuntime runtime,
            DatapackCompilerInputs inputs,
            DatapackLocations locations,
            Function<KList<File>, ReapplyOutcome> externalReapply,
            InstalledDatapackVerifier verifier
    ) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.inputs = Objects.requireNonNull(inputs, "inputs");
        this.locations = Objects.requireNonNull(locations, "locations");
        this.externalReapply = Objects.requireNonNull(externalReapply, "externalReapply");
        this.verifier = Objects.requireNonNull(verifier, "verifier");
        this.fingerprintCache = new CompilerInputFingerprintCache(
                () -> locations.cacheFile(COMPILER_INPUT_FINGERPRINT_CACHE));
    }

    /**
     * Brings the datapack up to date for a fresh server start and records whether the runtime the server loaded can
     * create worlds without another restart.
     */
    public void installAtStartup() {
        runtime.beginStartup();
        if (DefaultPackBootstrapProvisioner.wasProvisionedThisStartup()) {
            runtime.markReady(!inputs.adjustVanillaHeight()
                    && pinCompilerInputs(DefaultPackBootstrapProvisioner.compilerInputFingerprintThisStartup())
                    && pinRegistryRequirements());
            IrisLogging.debug("Paper loaded the Iris datapack during bootstrap; skipping the legacy startup install.");
            return;
        }
        DatapackInstallResult result = installDataPacks(true);
        runtime.markReady(result.succeeded()
                && !result.restartRequired()
                && pinCompilerInputs(null)
                && pinRegistryRequirements());
        if (result.restartRequired()) {
            runtime.requireRestart();
            IrisLogging.warn("Iris datapack changes require another server restart before worlds can use them.");
        }
    }

    public DatapackInstallResult installDataPacks(boolean fullInstall) {
        return installDataPacks(inputs.dataFixer(), fullInstall);
    }

    public DatapackInstallResult installDataPacks(IDataFixer fixer, boolean fullInstall) {
        return runtime.exclusively(() -> installDataPacksLocked(fixer, fullInstall));
    }

    public DatapackInstallResult installDataPacksIfChanged(boolean fullInstall) {
        return installDataPacksIfChanged(fullInstall, null);
    }

    public DatapackInstallResult installDataPacksIfChanged(boolean fullInstall, BiConsumer<String, Long> timingConsumer) {
        InstallTimings timings = new InstallTimings(timingConsumer);
        return runtime.exclusively(() -> {
            long totalStart = System.nanoTime();
            DatapackInstallResult result = installIfChangedLocked(fullInstall, timings);
            timings.report(TOTAL_PHASE, totalStart);
            return result;
        });
    }

    private DatapackInstallResult installDataPacksLocked(IDataFixer fixer, boolean fullInstall) {
        if (fixer == null) {
            IrisLogging.error("Unable to install datapacks, fixer is null!");
            return DatapackInstallResult.failedResult();
        }
        ReapplyOutcome reapply = externalReapply.apply(locations.worldDatapackFolders());
        if (!reapply.succeeded()) {
            return DatapackInstallResult.failedResult();
        }
        return compileLocked(fixer, fullInstall, reapply);
    }

    private DatapackInstallResult installIfChangedLocked(boolean fullInstall, InstallTimings timings) {
        String cached = fingerprintCache.read();
        long recoveryStart = System.nanoTime();
        ReapplyOutcome reapply = externalReapply.apply(locations.worldDatapackFolders());
        timings.report(RECOVERY_PHASE, recoveryStart);
        if (!reapply.succeeded()) {
            return DatapackInstallResult.failedResult();
        }
        if (fullInstall && runtime.restartRequired()) {
            return DatapackInstallResult.restartRequiredResult();
        }
        long fingerprintStart = System.nanoTime();
        String current;
        try {
            current = currentFingerprint();
        } catch (IOException | RuntimeException exception) {
            timings.report(FINGERPRINT_PHASE, fingerprintStart);
            IrisLogging.reportError("Unable to fingerprint Iris datapack compiler inputs safely", exception);
            return DatapackInstallResult.failedResult();
        }
        timings.report(FINGERPRINT_PHASE, fingerprintStart);
        boolean registryRestartRequired = fullInstall
                && runtime.compilerInputsChangedSinceLoad(current)
                && currentRegistryRequiresRestart();
        if (!current.isEmpty() && current.equals(cached)) {
            return keepUnchanged(fullInstall, reapply, current, registryRestartRequired);
        }
        long compileStart = System.nanoTime();
        DatapackInstallResult result = compileChanged(fullInstall, reapply, current, registryRestartRequired);
        timings.report(COMPILE_PHASE, compileStart);
        return result;
    }

    private String currentFingerprint() throws IOException {
        String restored = runtime.restoredCompilerInputFingerprint();
        return restored.isBlank() ? inputs.currentFingerprint() : restored;
    }

    private DatapackInstallResult keepUnchanged(
            boolean fullInstall,
            ReapplyOutcome reapply,
            String current,
            boolean registryRestartRequired
    ) {
        IrisLogging.debug("Data packs unchanged, skipping install.");
        DatapackInstallResult result = registryRestartRequired
                ? DatapackInstallResult.restartRequiredResult()
                : resultForUnchangedFingerprint(fullInstall, reapply);
        if (result.restartRequired()) {
            runtime.requireRestart();
        } else if (result.succeeded()) {
            runtime.pinCompilerInputFingerprint(current);
        }
        return result;
    }

    private DatapackInstallResult compileChanged(
            boolean fullInstall,
            ReapplyOutcome reapply,
            String current,
            boolean registryRestartRequired
    ) {
        DatapackInstallResult result = compileLocked(inputs.dataFixer(), fullInstall, reapply);
        if (registryRestartRequired && result.succeeded()) {
            result = DatapackInstallResult.restartRequiredResult();
        }
        if (result.restartRequired()) {
            runtime.requireRestart();
        }
        if (result.succeeded() && !result.restartRequired()) {
            fingerprintCache.write(current);
            runtime.pinCompilerInputFingerprint(current);
        }
        return result;
    }

    private DatapackInstallResult compileLocked(IDataFixer fixer, boolean fullInstall, ReapplyOutcome reapply) {
        if (!Objects.requireNonNull(reapply, "External datapack reapply outcome").succeeded()) {
            return DatapackInstallResult.failedResult();
        }
        if (fixer == null) {
            IrisLogging.error("Unable to install datapacks, fixer is null!");
            return DatapackInstallResult.failedResult();
        }
        IrisLogging.debug("Checking Data Packs...");
        List<File> packRoots;
        List<IrisGeneratorBinding> bindings;
        try {
            packRoots = inputs.packRoots();
            bindings = inputs.levelStemBindings();
        } catch (IOException exception) {
            IrisLogging.reportError("Unable to resolve Iris datapack compiler inputs.", exception);
            return DatapackInstallResult.failedResult();
        }
        StagedDatapackPublication publication = new StagedDatapackPublication(locations.irisDatapackRoots());
        if (!publication.compileAndPublish(packRoots, bindings, fixer, inputs.adjustVanillaHeight())) {
            return DatapackInstallResult.failedResult();
        }
        IrisLogging.debug("Data Packs Setup!");

        boolean verifiedRestartRequired = fullInstall && verifier.restartRequiredAfterCompile();
        boolean restartRequired = fullInstall && (reapply.changed() || verifiedRestartRequired);
        return restartRequired
                ? DatapackInstallResult.restartRequiredResult()
                : DatapackInstallResult.readyResult();
    }

    private boolean currentRegistryRequiresRestart() {
        try {
            return runtime.registryRequiresRestart(inputs.registryRequirements());
        } catch (IOException | RuntimeException exception) {
            IrisLogging.reportError(
                    "Unable to compare loaded Iris datapack registry requirements.",
                    exception);
            return true;
        }
    }

    private boolean pinCompilerInputs(String expectedFingerprint) {
        if (runtime.restartRequired()) {
            return false;
        }
        try {
            String fingerprint = inputs.currentFingerprint();
            if (fingerprint.isBlank()
                    || expectedFingerprint != null
                    && !LoadedDatapackRuntime.reusableRuntimeFingerprint(expectedFingerprint, fingerprint)) {
                return false;
            }
            runtime.pinCompilerInputFingerprint(fingerprint);
            fingerprintCache.write(fingerprint);
            return true;
        } catch (IOException | RuntimeException exception) {
            runtime.pinCompilerInputFingerprint("");
            IrisLogging.reportError("Unable to pin loaded Iris datapack compiler inputs.", exception);
            return false;
        }
    }

    private boolean pinRegistryRequirements() {
        if (runtime.restartRequired()) {
            return false;
        }
        try {
            runtime.pinRegistryRequirements(inputs.registryRequirements());
            return true;
        } catch (IOException | RuntimeException exception) {
            runtime.pinRegistryRequirements(Map.of());
            IrisLogging.reportError("Unable to pin loaded Iris datapack registry requirements.", exception);
            return false;
        }
    }

    static DatapackInstallResult resultForUnchangedFingerprint(boolean fullInstall, ReapplyOutcome reapply) {
        if (!Objects.requireNonNull(reapply, "External datapack reapply outcome").succeeded()) {
            return DatapackInstallResult.failedResult();
        }
        if (!reapply.changed()) {
            return DatapackInstallResult.unchangedResult();
        }
        return fullInstall
                ? DatapackInstallResult.restartRequiredResult()
                : DatapackInstallResult.readyResult();
    }

    private record InstallTimings(BiConsumer<String, Long> consumer) {
        void report(String phase, long startedAtNanos) {
            if (consumer == null) {
                return;
            }
            try {
                consumer.accept(phase, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos));
            } catch (Exception exception) {
                IrisLogging.reportError("Datapack timing consumer failed during phase \"" + phase + "\".", exception);
            }
        }
    }
}
