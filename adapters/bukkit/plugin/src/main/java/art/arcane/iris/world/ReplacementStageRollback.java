/*
 * Iris is a World Generator for Minecraft Servers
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

package art.arcane.iris.world;

import art.arcane.iris.platform.bootstrap.ServerProperties;
import art.arcane.iris.spi.CleanupFailures;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration.WorldGeneratorSnapshot;
import art.arcane.iris.world.lifecycle.WorldReplacementBootstrap;
import art.arcane.iris.world.lifecycle.WorldReplacementFilesystem;
import art.arcane.iris.world.lifecycle.WorldReplacementFilesystem.ReplacementPaths;
import art.arcane.iris.world.lifecycle.WorldReplacementJournal;
import art.arcane.iris.world.lifecycle.WorldReplacementJournal.Transaction;
import org.bukkit.NamespacedKey;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Undoes a replacement staging attempt that failed part-way. bukkit.yml is restored first; the staged files and the
 * journal go only when bukkit.yml is back on the original generator, so a world never points at a deleted stage.
 */
final class ReplacementStageRollback {
    private final ReplacementPaths paths;
    private final String worldName;
    private final WorldGeneratorSnapshot originalConfiguration;
    private final Path journalDirectory;
    private @Nullable UUID writtenJournal;
    private @Nullable Transaction appliedConfiguration;

    ReplacementStageRollback(
            ReplacementPaths paths,
            String worldName,
            WorldGeneratorSnapshot originalConfiguration,
            Path journalDirectory
    ) {
        this.paths = paths;
        this.worldName = worldName;
        this.originalConfiguration = originalConfiguration;
        this.journalDirectory = journalDirectory;
    }

    void journalWritten(UUID transactionId) {
        writtenJournal = transactionId;
    }

    void configurationApplied(Transaction transaction) {
        appliedConfiguration = transaction;
    }

    /** Rolls back what the attempt changed and returns the failure to throw, with every rollback failure attached. */
    IOException undo(Throwable failure, NamespacedKey worldKey) {
        if (appliedConfiguration != null) {
            CleanupFailures.run(failure, this::restoreConfiguration);
        }
        if (appliedConfiguration == null || configurationMatchesOriginal()) {
            CleanupFailures.run(failure, this::discardStage);
        }
        if (failure instanceof IOException ioFailure) {
            return ioFailure;
        }
        return new IOException("Failed to stage replacement for " + worldKey + ".", failure);
    }

    private void restoreConfiguration() throws IOException {
        WorldGeneratorSnapshot replacement = WorldReplacementBootstrap.replacementSnapshot(appliedConfiguration);
        if (!BukkitWorldConfiguration.restoreIfMatching(
                ServerProperties.BUKKIT_YML,
                worldName,
                replacement,
                originalConfiguration
        )) {
            throw new IOException("bukkit.yml changed before the failed replacement could be restored.");
        }
    }

    private boolean configurationMatchesOriginal() {
        try {
            return BukkitWorldConfiguration.snapshot(ServerProperties.BUKKIT_YML, worldName)
                    .matchesGeneratorAndSeed(originalConfiguration);
        } catch (IOException failure) {
            return false;
        }
    }

    private void discardStage() throws IOException {
        WorldReplacementFilesystem.discardStage(paths);
        if (writtenJournal != null) {
            WorldReplacementJournal.delete(journalDirectory, writtenJournal);
        }
    }
}
