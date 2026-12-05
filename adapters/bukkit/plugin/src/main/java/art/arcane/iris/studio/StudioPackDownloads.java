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

package art.arcane.iris.studio;

import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.PackDownloadMessages;
import art.arcane.iris.pack.PackDownloadExecution;
import art.arcane.iris.pack.PackDownloader;
import art.arcane.iris.pack.datapack.LoadedDatapackRuntime;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.TaskBoundary;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;

import java.io.File;
import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Downloads packs into the workspace one at a time. Admission closes at shutdown, which then waits for the
 * download in flight to cancel or finish publishing.
 */
final class StudioPackDownloads {
    private static final long SHUTDOWN_POLL_SECONDS = 15L;
    private static final long STALE_TEMP_CLEANUP_TIMEOUT_SECONDS = 120L;
    private static final String REMOTE_ZIP_TARGET = "remote-zip";
    private static final String UNSPECIFIED_TARGET = "unspecified-pack";
    private static volatile CompletableFuture<Void> staleTempCleanup = CompletableFuture.completedFuture(null);

    private final Supplier<File> workspaceFolder;
    private final BooleanSupplier studioActive;
    private final LoadedDatapackRuntime datapackRuntime;
    private final Object admissionMonitor = new Object();
    private PackDownloadExecution activeDownload;
    private boolean admissionOpen;

    StudioPackDownloads(Supplier<File> workspaceFolder, BooleanSupplier studioActive, LoadedDatapackRuntime datapackRuntime) {
        this.workspaceFolder = workspaceFolder;
        this.studioActive = studioActive;
        this.datapackRuntime = datapackRuntime;
    }

    static void gateOnStaleTempCleanup(CompletableFuture<Void> cleanup) {
        staleTempCleanup = cleanup == null ? CompletableFuture.completedFuture(null) : cleanup;
    }

    void retainPackRestartRequirement(PackDownloader.PackInstallResult result) {
        if (result != null && result.restartRequired()) {
            datapackRuntime.requireWorldCreationRestart();
        }
    }

    void openAdmission() {
        synchronized (admissionMonitor) {
            activeDownload = null;
            admissionOpen = true;
        }
    }

    void downloadBuiltIn(VolmitSender sender, String key, boolean overwrite) {
        if (!PackDownloader.isBuiltInPack(key)) {
            sender.sendMessage(IrisLanguage.text(PackDownloadMessages.INVALID_BUILT_IN));
            return;
        }
        PackDownloadProgressReporter reporter = new PackDownloadProgressReporter(sender, key);
        run(sender, key, reporter, cancellation -> {
            requireClosedStudioForOverwrite(overwrite);
            finish(reporter, downloadBuiltInIfNeeded(key, overwrite, cancellation, reporter));
        }, "Failed to download built-in Iris pack '" + key + "'.");
    }

    void downloadUrl(VolmitSender sender, String url, boolean overwrite) {
        if (!PackDownloader.isDirectZipUrl(url)) {
            sender.sendMessage(IrisLanguage.text(PackDownloadMessages.INVALID_URL));
            return;
        }
        PackDownloadProgressReporter reporter = new PackDownloadProgressReporter(
                sender,
                IrisLanguage.text(PackDownloadMessages.PROGRESS_SOURCE_REMOTE),
                url
        );
        run(sender, REMOTE_ZIP_TARGET, reporter, cancellation -> {
            requireClosedStudioForOverwrite(overwrite);
            finish(reporter, PackDownloader.downloadUrl(
                    workspaceFolder.get(),
                    url,
                    overwrite,
                    reporter::detail,
                    cancellation,
                    reporter
            ));
        }, "Failed to download Iris pack.");
    }

    void quiesceForShutdown() {
        PackDownloadExecution execution;
        synchronized (admissionMonitor) {
            admissionOpen = false;
            execution = activeDownload;
        }
        if (execution == null) {
            return;
        }
        execution.cancel();
        if (awaitCompletion(execution)) {
            Thread.currentThread().interrupt();
        }
    }

    private static boolean awaitCompletion(PackDownloadExecution execution) {
        boolean interrupted = false;
        boolean warned = false;
        while (!execution.isComplete()) {
            try {
                if (!execution.await(SHUTDOWN_POLL_SECONDS, TimeUnit.SECONDS) && !warned) {
                    warned = true;
                    IrisLogging.warn(execution.isPublishing()
                            ? "Waiting for atomic pack publication to finish before Iris shutdown."
                            : "Waiting for the active pack download to cancel before Iris shutdown.");
                }
            } catch (InterruptedException e) {
                interrupted = true;
                execution.cancel();
            }
        }
        return interrupted;
    }

    private PackDownloader.PackInstallResult downloadBuiltInIfNeeded(
            String key,
            boolean overwrite,
            PackDownloader.DownloadCancellation cancellation,
            PackDownloadProgressReporter reporter
    ) throws IOException {
        if (!overwrite && PackDownloader.isBuiltInPackPresent(workspaceFolder.get(), key)) {
            return new PackDownloader.PackInstallResult(key, false, false);
        }
        return PackDownloader.downloadBuiltIn(
                workspaceFolder.get(),
                key,
                overwrite,
                reporter::detail,
                cancellation,
                reporter
        );
    }

    private void requireClosedStudioForOverwrite(boolean overwrite) throws IOException {
        if (overwrite && studioActive.getAsBoolean()) {
            throw new IOException(IrisLanguage.plain(PackDownloadMessages.CLOSE_STUDIO));
        }
    }

    private void finish(PackDownloadProgressReporter reporter, PackDownloader.PackInstallResult result) {
        if (result == null) {
            reporter.fail(null);
            return;
        }
        retainPackRestartRequirement(result);
        reporter.succeed(result);
    }

    private void run(
            VolmitSender sender,
            String target,
            PackDownloadProgressReporter reporter,
            PackMutation mutation,
            String failureMessage
    ) {
        Optional<PackDownloadExecution> admitted = admit(sender, target, reporter, mutation, failureMessage);
        if (admitted.isEmpty()) {
            return;
        }
        PackDownloadExecution execution = admitted.get();
        boolean started = false;
        try {
            reporter.start();
            execution.bind(MultiBurst.ioBurst.submit(execution));
            started = true;
        } catch (RuntimeException e) {
            TaskBoundary.run("Failed to report an Iris pack download startup failure.", () -> {
                IrisLogging.reportError(failureMessage, e);
                reporter.fail(e);
            });
        } finally {
            if (!started) {
                execution.cancel();
            }
        }
    }

    private Optional<PackDownloadExecution> admit(
            VolmitSender sender,
            String target,
            PackDownloadProgressReporter reporter,
            PackMutation mutation,
            String failureMessage
    ) {
        String operationTarget = target == null || target.isBlank() ? UNSPECIFIED_TARGET : target.trim();
        synchronized (admissionMonitor) {
            if (!admissionOpen) {
                sender.sendMessage(IrisLanguage.text(PackDownloadMessages.SHUTTING_DOWN));
                return Optional.empty();
            }
            Optional<LifecycleOperationCoordinator.Lease> lease = PackMutationLeases.acquire(
                    sender, LifecycleOperationCoordinator.OperationKind.PACK_DOWNLOAD, operationTarget);
            if (lease.isEmpty()) {
                return Optional.empty();
            }
            PackDownloadExecution execution = new PackDownloadExecution(lease.get(), cancellation -> {
                awaitStaleTempCleanup();
                execute(mutation, reporter, failureMessage, cancellation);
            });
            execution.onCompletion(() -> {
                clearActiveDownload(execution);
                reporter.executionComplete();
            });
            activeDownload = execution;
            return Optional.of(execution);
        }
    }

    private static void execute(
            PackMutation mutation,
            PackDownloadProgressReporter reporter,
            String failureMessage,
            PackDownloader.DownloadCancellation cancellation
    ) throws PackDownloader.PackDownloadCancelledException {
        try {
            mutation.run(cancellation);
        } catch (PackDownloader.PackDownloadCancelledException e) {
            reporter.cancel();
            throw e;
        } catch (PackDownloader.PackDownloadBusyException e) {
            reporter.fail(e);
        } catch (Exception e) {
            IrisLogging.reportError(failureMessage, e);
            reporter.fail(e);
        }
    }

    private void clearActiveDownload(PackDownloadExecution execution) {
        synchronized (admissionMonitor) {
            if (activeDownload == execution) {
                activeDownload = null;
            }
        }
    }

    private static void awaitStaleTempCleanup() {
        CompletableFuture<Void> cleanup = staleTempCleanup;
        if (cleanup.isDone()) {
            return;
        }
        try {
            cleanup.get(STALE_TEMP_CLEANUP_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            IrisLogging.reportError("Interrupted while waiting for the stale Iris temp sweep to finish.", interrupted);
        } catch (ExecutionException | TimeoutException failure) {
            IrisLogging.reportError("The stale Iris temp sweep did not finish; this pack import may race it.", failure);
        }
    }

    @FunctionalInterface
    private interface PackMutation {
        void run(PackDownloader.DownloadCancellation cancellation) throws Exception;
    }
}
