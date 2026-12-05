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

import art.arcane.iris.pack.AtomicDirectoryPublisher;
import art.arcane.iris.pack.PackDirectoryResolver;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.CleanupFailures;
import art.arcane.iris.studio.workspace.IrisCodeWorkspace;
import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.iris.studio.workspace.IrisProjectCopier;
import art.arcane.iris.world.task.Scheduling;
import art.arcane.volmlib.util.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/**
 * Writes the files of a new Studio project, from the starter template or a copy of another pack, together with
 * its editor workspace, and removes them again when a later step rejects the project.
 */
final class StudioProjectScaffold {
    private static final String EDITOR_WORKSPACE_SUFFIX = ".code-workspace";

    private StudioProjectScaffold() {
    }

    static void createStarterProject(File workspace, String projectName) throws IOException {
        File safeWorkspace = StudioProjectNames.requireSafeWorkspace(workspace);
        String safeName = StudioProjectNames.normalize(projectName);
        Path target = safeWorkspace.toPath().resolve(safeName);
        publishStarterFiles(safeWorkspace.toPath(), target, safeName);
        try {
            writeEditorWorkspace(target, safeName);
        } catch (IOException | RuntimeException failure) {
            CleanupFailures.append(failure, rollbackCreatedProjectFiles(target.toFile()));
            throw failure instanceof IOException ioFailure
                    ? ioFailure
                    : new IOException("Failed to create starter project '" + safeName + "'.", failure);
        }
    }

    static void copyFromTemplate(
            File workspaceFolder,
            File sourcePack,
            String sourceDimensionKey,
            String newName
    ) throws IOException {
        if (Scheduling.isPrimaryThread()) {
            throw new IOException("Studio project copying cannot run on the Bukkit primary thread.");
        }
        String sourceKey = StudioProjectNames.normalize(sourceDimensionKey);
        String targetName = StudioProjectNames.normalize(newName);
        File workspace = StudioProjectNames.requireSafeWorkspace(workspaceFolder);
        Path newPack = new File(workspace, targetName).toPath();
        IrisProjectCopier.copyProject(sourcePack, workspace, sourceKey, targetName);
        try {
            writeEditorWorkspace(newPack, targetName);
        } catch (IOException | RuntimeException failure) {
            CleanupFailures.run(failure, () -> AtomicDirectoryPublisher.deleteTree(newPack));
            throw new IOException("Failed to create the editor workspace for project '" + targetName + "'.", failure);
        }
    }

    static boolean hasLoadableDimensionFile(File pack, String key) {
        Path packPath = pack.toPath().toAbsolutePath().normalize();
        Path dimension = packPath.resolve("dimensions").resolve(key + ".json").normalize();
        try {
            PackDirectoryResolver.requireSafePackTree(pack);
        } catch (IOException exception) {
            return false;
        }
        return dimension.startsWith(packPath)
                && Files.isDirectory(packPath)
                && !Files.isSymbolicLink(dimension)
                && Files.isRegularFile(dimension, LinkOption.NOFOLLOW_LINKS);
    }

    static Throwable rollbackCreatedProjectFiles(File project) {
        File target = project.toPath().toAbsolutePath().normalize().toFile();
        Throwable cleanupFailure = null;
        IrisData loadedData = IrisData.getLoaded(target).orElse(null);
        if (loadedData != null) {
            cleanupFailure = CleanupFailures.run(null, loadedData::close);
        }
        return CleanupFailures.run(cleanupFailure, () -> AtomicDirectoryPublisher.deleteTree(target.toPath()));
    }

    private static void publishStarterFiles(Path workspace, Path target, String safeName) throws IOException {
        Path stage = Files.createTempDirectory(workspace, ".iris-starter-" + safeName + "-");
        try {
            writeStarterFiles(stage, safeName);
            PackStaging.publishWithoutReplacing(stage, target);
        } catch (RuntimeException failure) {
            throw new IOException("Failed to create starter project '" + safeName + "'.", failure);
        } finally {
            AtomicDirectoryPublisher.deleteTree(stage);
        }
    }

    private static void writeStarterFiles(Path stage, String safeName) throws IOException {
        Files.createDirectories(stage.resolve("dimensions"));
        Files.createDirectories(stage.resolve("regions"));
        Files.createDirectories(stage.resolve("biomes"));
        Files.createDirectories(stage.resolve("generators"));
        Files.writeString(stage.resolve("dimensions/" + safeName + ".json"), """
                {
                  "name": "%s",
                  "version": 1,
                  "regions": ["starter"],
                  "logicalHeight": 384,
                  "dimensionHeight": {"min": -64, "max": 320}
                }
                """.formatted(safeName), StandardCharsets.UTF_8);
        Files.writeString(stage.resolve("regions/starter.json"), """
                {
                  "name": "Starter",
                  "landBiomes": ["starter"],
                  "seaBiomes": ["starter"],
                  "shoreBiomes": ["starter"]
                }
                """, StandardCharsets.UTF_8);
        Files.writeString(stage.resolve("biomes/starter.json"), """
                {
                  "name": "Starter Plains",
                  "layers": [{"palette": [{"block": "minecraft:grass_block"}]}],
                  "generators": [{"generator": "flat", "min": 96, "max": 96}],
                  "derivative": "minecraft:plains",
                  "vanillaDerivative": "minecraft:plains"
                }
                """, StandardCharsets.UTF_8);
        Files.writeString(stage.resolve("generators/flat.json"), """
                {
                  "interpolator": {"function": "NONE", "horizontalScale": 1},
                  "seed": 310,
                  "composite": [{"seed": 310, "style": {"style": "FLAT"}}]
                }
                """, StandardCharsets.UTF_8);
    }

    private static void writeEditorWorkspace(Path project, String projectName) throws IOException {
        JSONObject configuration = new IrisCodeWorkspace(new IrisProject(project.toFile())).createCodeWorkspaceConfig();
        Path target = project.resolve(projectName + EDITOR_WORKSPACE_SUFFIX);
        Path stage = Files.createTempFile(project, "." + projectName + ".workspace-", ".tmp");
        IOException operationFailure = null;
        try {
            Files.writeString(stage, configuration.toString(0), StandardCharsets.UTF_8);
            PackStaging.publishWithoutReplacing(stage, target);
        } catch (IOException e) {
            operationFailure = e;
            throw e;
        } finally {
            deleteWorkspaceStage(stage, operationFailure);
        }
    }

    private static void deleteWorkspaceStage(Path stage, IOException operationFailure) throws IOException {
        try {
            Files.deleteIfExists(stage);
        } catch (IOException cleanupFailure) {
            if (operationFailure == null) {
                throw cleanupFailure;
            }
            operationFailure.addSuppressed(cleanupFailure);
        }
    }
}
