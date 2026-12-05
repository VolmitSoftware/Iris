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

import art.arcane.iris.pack.AtomicDirectoryPublisher;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration.IrisGeneratorBinding;
import art.arcane.volmlib.util.collection.KList;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Compiles the Iris datapack into a scratch directory next to each live root and swaps every root in only after all
 * of them compiled, so a failed compile leaves the published datapack untouched.
 */
final class StagedDatapackPublication {
    private static final String STAGE_PREFIX = ".iris-compile-";

    private final List<File> liveRoots;
    private final KList<File> stagedRoots;
    private final List<Path> stagedPaths;
    private final List<AtomicDirectoryPublisher.Publication> publications;

    StagedDatapackPublication(List<File> liveRoots) {
        this.liveRoots = List.copyOf(liveRoots);
        this.stagedRoots = new KList<>();
        this.stagedPaths = new ArrayList<>(liveRoots.size());
        this.publications = new ArrayList<>(liveRoots.size());
    }

    /** Returns whether every live root now holds the freshly compiled datapack. */
    boolean compileAndPublish(List<File> packRoots, List<IrisGeneratorBinding> bindings, IDataFixer fixer,
                              boolean adjustVanillaHeight) {
        try {
            stageRoots();
            IrisDatapackCompiler.compile(packRoots, stagedRoots, bindings, fixer, adjustVanillaHeight);
            publish();
            return true;
        } catch (IOException | RuntimeException e) {
            closePublications(e);
            IrisLogging.reportError("Unable to compile Iris datapacks", e);
            return false;
        } finally {
            deleteStages();
        }
    }

    private void stageRoots() throws IOException {
        for (File liveRoot : liveRoots) {
            Path target = liveRoot.toPath().toAbsolutePath().normalize();
            Path parent = target.getParent();
            if (parent == null) {
                throw new IOException("Iris datapack root has no parent: " + target);
            }
            Files.createDirectories(parent);
            Path staged = parent.resolve(STAGE_PREFIX + UUID.randomUUID());
            Files.createDirectories(staged);
            stagedPaths.add(staged);
            stagedRoots.add(staged.toFile());
        }
    }

    private void publish() throws IOException {
        for (int i = 0; i < liveRoots.size(); i++) {
            publications.add(AtomicDirectoryPublisher.publish(
                    stagedRoots.get(i).toPath(),
                    liveRoots.get(i).toPath()
            ));
        }
        for (AtomicDirectoryPublisher.Publication publication : publications) {
            publication.commit();
            try {
                publication.cleanupBackup();
            } catch (IOException cleanupFailure) {
                IrisLogging.warn("Iris datapack was committed but its backup could not be removed: "
                        + cleanupFailure.getMessage());
            }
        }
    }

    private void closePublications(Throwable failure) {
        for (int i = publications.size() - 1; i >= 0; i--) {
            try {
                publications.get(i).close();
            } catch (IOException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
        }
    }

    private void deleteStages() {
        for (Path stagedPath : stagedPaths) {
            try {
                AtomicDirectoryPublisher.deleteTree(stagedPath);
            } catch (IOException cleanupFailure) {
                IrisLogging.warn("Failed to clean Iris datapack compilation stage " + stagedPath + ": "
                        + cleanupFailure.getMessage());
            }
        }
    }
}
