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

import art.arcane.iris.localization.FeedbackSink;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.pack.AtomicDirectoryPublisher;
import art.arcane.iris.pack.BrokenPackException;
import art.arcane.iris.pack.PackFingerprints;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.datapack.ServerRestart;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.CleanupFailures;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.task.Scheduling;
import art.arcane.volmlib.util.localization.MessageArgument;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/**
 * One copy of a pack into a world's pack folder. The pack is staged and checked beside the target, swapped in
 * atomically and validated in place; until the install commits, a failure restores the previous pack, its
 * validation and its loaded data.
 */
final class WorldPackInstallation {
    private final Path source;
    private final Path target;
    private final String dimensionKey;
    private final boolean replaceExisting;
    private final IrisData previousData;
    private Path stage;
    private AtomicDirectoryPublisher.Publication publication;
    private PackValidationRegistry.RootMutation validationMutation;
    private IrisData createdData;
    private boolean refreshedPreviousData;
    private Outcome outcome = Outcome.PENDING;

    private enum Outcome {
        PENDING,
        INSTALLED,
        ROLLED_BACK
    }

    private WorldPackInstallation(Path source, Path target, String dimensionKey, boolean replaceExisting) {
        this.source = source;
        this.target = target;
        this.dimensionKey = dimensionKey;
        this.replaceExisting = replaceExisting;
        this.previousData = IrisData.getLoaded(target.toFile()).orElse(null);
    }

    static IrisDimension install(FeedbackSink sender, IrisDimension dimension, File folder, boolean replaceExisting) {
        if (Scheduling.isPrimaryThread()) {
            sender.sendMessage(IrisLanguage.text(BukkitRuntimeMessages.STUDIO_S_V_C_PACK_COPY_REQUIRES_ASYNC_THREAD));
            return null;
        }
        String dimensionKey = dimension.getLoadKey();
        Path source;
        try {
            source = PackStaging.resolveSafeSource(dimension.getLoader().getDataFolder());
        } catch (IOException e) {
            IrisLogging.reportError("Failed to inspect source dimension pack '" + dimensionKey + "'.", e);
            sendInstallFailure(sender, dimensionKey, e);
            return null;
        }
        Path target = folder.toPath().toAbsolutePath().normalize();
        WorldPackInstallation installation = new WorldPackInstallation(source, target, dimensionKey, replaceExisting);
        try {
            return installation.run(dimension);
        } catch (Exception e) {
            installation.rollBack(e);
            IrisLogging.reportError("Failed to install dimension pack '" + dimensionKey + "' into " + folder.getPath(), e);
            sendInstallFailure(sender, dimensionKey, e);
            return null;
        } finally {
            installation.release();
        }
    }

    static void requireSafePublicationTarget(Path target, boolean replaceExisting) throws IOException {
        if (Files.isSymbolicLink(target)) {
            throw new IOException("World pack target is a symbolic link: " + target);
        }
        if (!replaceExisting && Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new FileAlreadyExistsException(target.toString());
        }
    }

    static Throwable rollbackFailedPublication(
            IrisData createdData,
            AtomicDirectoryPublisher.Publication publication,
            Throwable failure
    ) {
        Throwable collected = failure;
        if (createdData != null) {
            collected = CleanupFailures.run(collected, createdData::close);
        }
        if (publication != null) {
            collected = CleanupFailures.run(collected, publication::close);
        }
        return collected;
    }

    private IrisDimension run(IrisDimension dimension) throws IOException {
        stageVerifiedCopy();
        publishStage();
        // Live engines attach to detached runtime loaders, never to the cached previousData, so only the registry
        // can tell whether a running world uses this pack.
        boolean activeRuntime = IrisData.hasActiveEngines(target.toFile());
        IrisData installedData = installedData(activeRuntime);
        IrisDimension installedDimension = activeRuntime
                ? dimension
                : installedData.getDimensionLoader().load(dimensionKey);
        if (installedDimension == null) {
            throw new IOException("Published pack does not contain a loadable dimension '" + dimensionKey + "'.");
        }
        commit();
        if (activeRuntime) {
            IrisServices.get(ServerRestart.class).restart("An active Iris world pack was replaced.");
        }
        return installedDimension;
    }

    private void stageVerifiedCopy() throws IOException {
        Path parent = target.getParent();
        if (parent == null) {
            throw new IOException("World pack target has no parent: " + target);
        }
        Files.createDirectories(parent);
        requireSafePublicationTarget(target, replaceExisting);
        stage = Files.createTempDirectory(parent, ".pack.installing-");
        PackStaging.copyPackTree(source, stage);
        IrisData stagedData = IrisData.openDatapackCompiler(stage.toFile());
        try {
            if (stagedData.getDimensionLoader().load(dimensionKey) == null) {
                throw new IOException("Copied pack does not contain a loadable dimension '" + dimensionKey + "'.");
            }
        } finally {
            stagedData.close();
        }
    }

    private void publishStage() throws IOException {
        validationMutation = PackValidationRegistry.beginRootMutation(target);
        requireSafePublicationTarget(target, replaceExisting);
        publication = AtomicDirectoryPublisher.publish(stage, target);
        stage = null;
        String copiedFingerprint = PackFingerprints.computePackTreeFingerprint(target.toFile());
        PackValidationResult publishedValidation = PublishedPackValidation.LIVE.stageCopyValidation(
                target, source, copiedFingerprint, validationMutation);
        if (!publishedValidation.isLoadable()) {
            throw new BrokenPackException(target.toString(), publishedValidation.getBlockingErrors());
        }
    }

    private IrisData installedData(boolean activeRuntime) {
        if (previousData == null) {
            createdData = IrisData.get(target.toFile());
            return createdData;
        }
        if (!activeRuntime) {
            previousData.hotloaded();
            refreshedPreviousData = true;
        }
        return previousData;
    }

    private void commit() {
        publication.commit();
        validationMutation.commit();
        outcome = Outcome.INSTALLED;
        try {
            publication.cleanupBackup();
        } catch (IOException cleanupFailure) {
            IrisLogging.warn("World pack was committed but its backup could not be removed: "
                    + cleanupFailure.getMessage());
        }
    }

    private void rollBack(Throwable failure) {
        Throwable collected = rollbackFailedPublication(createdData, publication, failure);
        if (publication != null) {
            PackValidationRegistry.remove(target);
        }
        if (refreshedPreviousData) {
            collected = CleanupFailures.run(collected, previousData::hotloaded);
        }
        outcome = Outcome.ROLLED_BACK;
        if (collected != null && collected != failure) {
            IrisLogging.reportError("Failed to roll back the abandoned world pack install into " + target, collected);
        }
    }

    private void release() {
        if (outcome == Outcome.PENDING) {
            rollBack(null);
        }
        if (validationMutation != null) {
            validationMutation.close();
        }
        if (stage == null) {
            return;
        }
        try {
            AtomicDirectoryPublisher.deleteTree(stage);
        } catch (IOException cleanupFailure) {
            IrisLogging.reportError("Failed to clean staged world pack " + stage, cleanupFailure);
        }
    }

    private static void sendInstallFailure(FeedbackSink sender, String dimensionKey, Throwable failure) {
        sender.sendMessage(IrisLanguage.text(
                BukkitRuntimeMessages.STUDIO_S_V_C_PACK_INSTALL_FAILED,
                MessageArgument.untrusted("dimension", dimensionKey),
                MessageArgument.untrusted("error", FailureDetail.of(failure))
        ));
    }
}
