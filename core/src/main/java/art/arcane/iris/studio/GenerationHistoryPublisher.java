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
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.pack.BrokenPackException;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.datapack.ServerRestart;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.world.history.GenerationActivation;
import art.arcane.iris.world.history.GenerationEpoch;
import art.arcane.iris.world.history.GenerationEpochContractFactory;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.GenerationHistoryPaths;
import art.arcane.iris.world.history.GenerationPackFingerprint;
import art.arcane.iris.world.history.GenerationRegistryContract;
import art.arcane.iris.world.history.GenerationRegistryContractFactory;
import art.arcane.iris.world.task.Scheduling;
import art.arcane.volmlib.util.localization.MessageArgument;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes a pack into a world's generation history: a new world starts its history from the pack, an existing
 * world stages the pack as its next activation.
 */
final class GenerationHistoryPublisher {
    private GenerationHistoryPublisher() {
    }

    enum Mode {
        CREATE,
        STAGE_UPDATE
    }

    static WorldPackPublishing.GenerationPublication publish(
            FeedbackSink sender,
            IrisDimension dimension,
            File dimensionRoot,
            long worldSeed,
            Mode mode
    ) {
        if (Scheduling.isPrimaryThread()) {
            sender.sendMessage(IrisLanguage.text(BukkitRuntimeMessages.STUDIO_S_V_C_PACK_COPY_REQUIRES_ASYNC_THREAD));
            return null;
        }
        String dimensionKey = dimension.getLoadKey();
        try {
            Path source = PackStaging.resolveSafeSource(dimension.getLoader().getDataFolder());
            GenerationCandidate candidate = captureCandidate(source, dimensionKey,
                    GenerationRegistryContractFactory.CustomBiomeAliasPolicy.CONTENT_ADDRESSED_ONLY);
            Path root = Objects.requireNonNull(dimensionRoot, "dimensionRoot").toPath().toAbsolutePath().normalize();
            HistoryChange change = switch (mode) {
                case CREATE -> createHistory(root, source, worldSeed, candidate);
                case STAGE_UPDATE -> stageUpdate(root, source, dimensionKey, worldSeed, candidate);
            };
            IrisDimension installed = PublishedPackValidation.LIVE.loadInstalledDimension(
                    change.installedPackRoot(), source, dimensionKey);
            if (mode == Mode.STAGE_UPDATE) {
                reportStagedUpdate(sender, dimensionRoot, installed, change.restartRequired());
            }
            if (change.restartRequired()) {
                IrisServices.get(ServerRestart.class).restart("An Iris generation epoch update is pending activation.");
            }
            return new WorldPackPublishing.GenerationPublication(installed, change.history());
        } catch (Exception failure) {
            IrisLogging.reportError("Failed to publish generation history for dimension '"
                    + dimensionKey + "' into " + dimensionRoot.getPath(), failure);
            sender.sendMessage(IrisLanguage.text(
                    BukkitRuntimeMessages.STUDIO_S_V_C_PACK_INSTALL_FAILED,
                    MessageArgument.untrusted("dimension", dimensionKey),
                    MessageArgument.untrusted("error", FailureDetail.of(failure))
            ));
            return null;
        }
    }

    private static HistoryChange createHistory(
            Path root,
            Path source,
            long worldSeed,
            GenerationCandidate candidate
    ) throws IOException {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            Path parent = Objects.requireNonNull(root.getParent(), "dimensionRoot parent");
            Files.createDirectories(parent);
            Files.createDirectory(root);
        }
        GenerationHistory history = GenerationHistory.create(
                root,
                source,
                candidate.packFingerprint(),
                worldSeed,
                candidate.dimensionContract(),
                candidate.registryContract()
        );
        return new HistoryChange(history, history.activePackRoot(), false);
    }

    private static HistoryChange stageUpdate(
            Path root,
            Path source,
            String dimensionKey,
            long worldSeed,
            GenerationCandidate candidate
    ) throws IOException {
        GenerationHistory history = openOrAdoptHistory(root, dimensionKey, worldSeed);
        long previousActivationId = history.activeActivation().activationId();
        GenerationActivation activation = history.stageUpdate(
                source,
                candidate.packFingerprint(),
                candidate.dimensionContract(),
                candidate.registryContract(),
                IrisSettings.get().getGenerator().getGenerationTransitionWidthBlocks()
        );
        boolean restartRequired = activation.activationId() != previousActivationId;
        Path installedPack = history.pendingActivation().isPresent()
                ? history.packRoot(history.pendingActivation().orElseThrow().activationId())
                : history.activePackRoot();
        return new HistoryChange(history, installedPack, restartRequired);
    }

    private static GenerationHistory openOrAdoptHistory(
            Path dimensionRoot,
            String dimensionKey,
            long worldSeed
    ) throws IOException {
        Optional<GenerationHistory> current = GenerationHistory.openIfPresent(dimensionRoot, worldSeed);
        if (current.isPresent()) {
            return current.get();
        }
        Path legacyPack = GenerationHistoryPaths.forDimension(dimensionRoot).legacyPackRoot();
        PackValidationResult validation = PublishedPackValidation.LIVE.validate(legacyPack);
        if (!validation.isLoadable()) {
            throw new BrokenPackException(legacyPack.toString(), validation.getBlockingErrors());
        }
        GenerationCandidate legacy = captureCandidate(
                legacyPack,
                dimensionKey,
                GenerationRegistryContractFactory.CustomBiomeAliasPolicy.RETAIN_LEGACY_ALIASES
        );
        return GenerationHistory.adoptLegacyPack(
                dimensionRoot,
                legacy.packFingerprint(),
                worldSeed,
                legacy.dimensionContract(),
                legacy.registryContract()
        );
    }

    private static GenerationCandidate captureCandidate(
            Path packRoot,
            String dimensionKey,
            GenerationRegistryContractFactory.CustomBiomeAliasPolicy aliasPolicy
    ) throws IOException {
        String fingerprint = GenerationPackFingerprint.compute(packRoot, GenerationPackFingerprint.CURRENT_VERSION);
        PublishedPackValidation.LIVE.validateCandidate(packRoot, fingerprint);
        IrisData data = IrisData.openDatapackCompiler(packRoot.toFile());
        try {
            IrisDimension dimension = data.getDimensionLoader().load(dimensionKey, false);
            if (dimension == null) {
                throw new IOException("Generation pack does not contain a loadable dimension '"
                        + dimensionKey + "'.");
            }
            String dimensionTypeKey = dimension.dimensionTypeResourceKey(
                    IrisPlatforms.get().registries().generationRegistry(),
                    data.getDataFolder().getName()
            );
            GenerationEpoch.DimensionContract dimensionContract = GenerationEpochContractFactory.create(
                    dimension,
                    dimension.getLoadKey(),
                    dimensionTypeKey
            );
            GenerationRegistryContract registryContract = GenerationRegistryContractFactory.create(
                    data,
                    dimension,
                    fingerprint,
                    aliasPolicy
            );
            return new GenerationCandidate(fingerprint, dimensionContract, registryContract);
        } finally {
            data.close();
        }
    }

    private static void reportStagedUpdate(
            FeedbackSink sender,
            File dimensionRoot,
            IrisDimension installed,
            boolean restartRequired
    ) {
        sender.sendMessage(IrisLanguage.text(
                restartRequired
                        ? BukkitRuntimeMessages.COMMAND_PACK_UPDATE_WORLD_STAGED
                        : BukkitRuntimeMessages.COMMAND_PACK_UPDATE_WORLD_UNCHANGED,
                MessageArgument.untrusted("world", dimensionRoot.getName()),
                MessageArgument.untrusted("pack", installed.getLoadKey()),
                MessageArgument.untrusted("version", installed.getVersion())
        ));
    }

    private record GenerationCandidate(
            String packFingerprint,
            GenerationEpoch.DimensionContract dimensionContract,
            GenerationRegistryContract registryContract
    ) {
    }

    private record HistoryChange(GenerationHistory history, Path installedPackRoot, boolean restartRequired) {
    }
}
