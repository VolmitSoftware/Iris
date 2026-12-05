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
import art.arcane.iris.integration.ExternalDataSVC;
import art.arcane.iris.localization.BukkitCommandMessagesExtended;
import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.localization.ChatReport;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.pack.BrokenPackException;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.datapack.LoadedDatapackRuntime;
import art.arcane.volmlib.util.localization.MessageArgument;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Decides whether a pack may be opened in Studio: the server must allow world creation and the pack must have
 * passed validation, waiting a bounded time for block plugins the pack depends on.
 */
final class StudioOpenAdmission {
    private static final long BLOCK_PLUGIN_WAIT_SECONDS = 120L;

    private final Function<String, IrisDimension> installedDimensions;
    private final LoadedDatapackRuntime datapackRuntime;
    private final Supplier<ExternalDataSVC> externalData;

    /**
     * @param installedDimensions finds an installed dimension by the name a command gives, or null
     * @param externalData        the block plugin integration, or null while it is not running
     */
    StudioOpenAdmission(
            Function<String, IrisDimension> installedDimensions,
            LoadedDatapackRuntime datapackRuntime,
            Supplier<ExternalDataSVC> externalData
    ) {
        this.installedDimensions = installedDimensions;
        this.datapackRuntime = datapackRuntime;
        this.externalData = externalData;
    }

    /** Holds a Studio open while the pack only misses blocks of a plugin that is still loading or not yet revalidated. */
    Optional<CompletableFuture<Void>> waitForBlockPlugins(FeedbackSink sender, String dimension) {
        String packName = packNameOf(dimension);
        CompletableFuture<PackValidationResult> revalidated = PackValidationRegistry.nextResult(packName);
        PackValidationResult validation = PackValidationRegistry.get(packName);
        if (!awaitsBlockPlugins(validation) && !predatesBlockPlugins(validation)) {
            return Optional.empty();
        }
        sender.sendInfo(IrisLanguage.text(BukkitRuntimeMessages.STUDIO_S_V_C_WAITING_FOR_BLOCK_PLUGINS,
                MessageArgument.untrusted("dimm", packName)));
        long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(BLOCK_PLUGIN_WAIT_SECONDS);
        return Optional.of(untilDeadline(revalidated, deadlineNanos)
                .thenCompose(ignored -> blockPluginsLoaded(packName, deadlineNanos)));
    }

    /** Tells the sender why the pack cannot open and returns that failure, or returns null when it may open. */
    BrokenPackException reportRefusal(
            FeedbackSink sender,
            String dimension,
            StudioOpenKind openKind
    ) {
        boolean force = openKind == StudioOpenKind.FORCED_STANDARD;
        Optional<String> unforcedStartupDenial = datapackRuntime.worldCreationDenialReason(false);
        Optional<String> startupDenial = datapackRuntime.worldCreationDenialReason(force);
        String packName = packNameOf(dimension);
        BrokenPackException failure = resolveFailure(packName, startupDenial, PackValidationRegistry.get(packName));
        if (failure == null) {
            if (force && unforcedStartupDenial.isPresent()) {
                sender.sendMessage(ChatReport.Tone.WARNING.paint("Force-opening Studio with the currently loaded registry state. The open may fail; restart remains required."));
            }
            return null;
        }
        String title = IrisLanguage.text(BukkitRuntimeMessages.STUDIO_S_V_C_CANNOT_OPEN_STUDIO_PACK_HAS_BLOCKING_ERRORS,
                MessageArgument.untrusted("dimm", packName));
        if (startupDenial.isPresent()) {
            sender.sendReport(ChatReport.of(ChatReport.Tone.ERROR, title).item(startupDenial.get()).build());
            return failure;
        }
        String validateCommand = "/iris pack validate " + packName;
        sender.sendReport(ChatReport.of(ChatReport.Tone.ERROR, title)
                .items(failure.getReasons())
                .hint(IrisLanguage.text(BukkitRuntimeMessages.STUDIO_S_V_C_FIX_PACK_RUN_IRIS_PACK_VALIDATE_REVALIDATE,
                        MessageArgument.untrusted("dimm", packName)), validateCommand)
                .build());
        return failure;
    }

    static BrokenPackException resolveFailure(
            String packName,
            Optional<String> startupDenial,
            PackValidationResult validation
    ) {
        if (startupDenial.isPresent()) {
            return new BrokenPackException(packName, List.of(startupDenial.get()));
        }
        if (validation != null && validation.isLoadable()) {
            return null;
        }
        List<String> failures = validation == null
                ? List.of("Required pack validation has not completed. Studio creation fails closed until validation succeeds.")
                : validation.getBlockingErrors();
        return new BrokenPackException(packName, failures);
    }

    void announceOpen(FeedbackSink sender, String dimension, long seed) {
        IrisDimension loaded = installedDimensions.apply(dimension);
        String displayName = loaded == null ? dimension : loaded.getName();
        sender.sendInfo(IrisLanguage.text(BukkitCommandMessagesExtended.COMMAND_STUDIO_OPENING_STUDIO_PACK_SEED,
                MessageArgument.untrusted("value", displayName), MessageArgument.untrusted("seed", seed)));
    }

    private String packNameOf(String dimension) {
        IrisDimension loaded = installedDimensions.apply(dimension);
        return loaded == null || loaded.getLoader() == null
                ? dimension
                : loaded.getLoader().getDataFolder().getName();
    }

    private boolean awaitsBlockPlugins(PackValidationResult validation) {
        ExternalDataSVC external = externalData.get();
        return validation != null && !validation.isLoadable() && external != null && external.awaitsBlocksFor(validation);
    }

    private boolean predatesBlockPlugins(PackValidationResult validation) {
        ExternalDataSVC external = externalData.get();
        return validation != null && !validation.isLoadable() && external != null
                && external.providesBlocksMissingFrom(validation);
    }

    /** Completes once revalidation no longer waits on a block plugin, or when the deadline passes. */
    private CompletableFuture<Void> blockPluginsLoaded(String packName, long deadlineNanos) {
        CompletableFuture<PackValidationResult> revalidated = PackValidationRegistry.nextResult(packName);
        if (System.nanoTime() >= deadlineNanos || !awaitsBlockPlugins(PackValidationRegistry.get(packName))) {
            return CompletableFuture.completedFuture(null);
        }
        return untilDeadline(revalidated, deadlineNanos)
                .thenCompose(ignored -> blockPluginsLoaded(packName, deadlineNanos));
    }

    private static CompletableFuture<PackValidationResult> untilDeadline(
            CompletableFuture<PackValidationResult> revalidated,
            long deadlineNanos
    ) {
        long remainingNanos = Math.max(0L, deadlineNanos - System.nanoTime());
        return revalidated.copy().completeOnTimeout(null, remainingNanos, TimeUnit.NANOSECONDS);
    }
}
