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

import art.arcane.iris.Iris;
import art.arcane.iris.platform.bootstrap.ServerProperties;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration.WorldGeneratorSnapshot;
import art.arcane.iris.world.lifecycle.WorldReplacementBootstrap;
import art.arcane.iris.world.lifecycle.WorldReplacementFilesystem;
import art.arcane.iris.world.lifecycle.WorldReplacementFilesystem.ReplacementPaths;
import art.arcane.iris.world.lifecycle.WorldReplacementJournal;
import art.arcane.iris.world.lifecycle.WorldReplacementJournal.Phase;
import art.arcane.iris.world.lifecycle.WorldReplacementJournal.Transaction;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Settles a replacement journal found at startup against bukkit.yml and the staged files: finishes or cancels what
 * it safely can, and throws {@link RestartBoundaryRequired} when only a full restart can carry it further.
 */
final class StartupReplacementRecovery {
    private StartupReplacementRecovery() {
    }

    static void settle(Transaction transaction, ExactWorldSlotPathPolicy.Target target, Path journalDirectory) throws IOException {
        ReplacementPaths paths = WorldReplacementFilesystem.paths(target, transaction.id());
        WorldGeneratorSnapshot current = BukkitWorldConfiguration.snapshot(
                ServerProperties.BUKKIT_YML,
                transaction.worldName()
        );
        WorldGeneratorSnapshot replacement = WorldReplacementBootstrap.replacementSnapshot(transaction);
        if (transaction.phase() == Phase.CLEANUP_PENDING) {
            if (!current.matchesGeneratorAndSeed(replacement)) {
                throw new IOException("A verified replacement no longer matches bukkit.yml.");
            }
            WorldReplacementFilesystem.validateCommittedTarget(paths, transaction.packFingerprint());
            return;
        }
        if (transaction.phase() == Phase.ROLLBACK_PENDING
                || transaction.phase() == Phase.ROLLBACK_CLEANUP
                || transaction.phase() == Phase.ARMED) {
            throw new RestartBoundaryRequired("The world-storage transaction has not reached its cold bootstrap.");
        }
        if (transaction.phase() == Phase.PREPARED) {
            if (current.matchesGeneratorAndSeed(transaction.originalConfiguration())) {
                WorldReplacementFilesystem.discardStage(paths);
                WorldReplacementJournal.delete(journalDirectory, transaction.id());
                Iris.warn("Cancelled incomplete Iris world replacement for " + transaction.worldKey() + ".");
                return;
            } else if (current.matchesGeneratorAndSeed(replacement)) {
                WorldReplacementJournal.write(journalDirectory, transaction.withPhase(Phase.ARMED));
                throw new RestartBoundaryRequired("The replacement was armed before its journal phase was durable.");
            } else {
                throw new IOException("bukkit.yml does not match the prepared replacement or its original state.");
            }
        }
        if (transaction.phase() == Phase.PUBLISHED) {
            if (!current.matchesGeneratorAndSeed(replacement)) {
                throw new IOException("bukkit.yml changed after the replacement was published.");
            }
            WorldReplacementFilesystem.validatePublishedTarget(
                    paths,
                    transaction.originalTargetPresent(),
                    transaction.packFingerprint()
            );
        }
    }

    static final class RestartBoundaryRequired extends IOException {
        private RestartBoundaryRequired(String message) {
            super(message);
        }
    }
}
