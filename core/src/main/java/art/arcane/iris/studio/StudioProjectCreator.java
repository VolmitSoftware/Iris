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
import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.localization.ChatReport;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.pack.datapack.DatapackInstallResult;
import art.arcane.iris.pack.datapack.IrisDatapackInstaller;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.IrisStartupValidation;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;
import art.arcane.volmlib.util.localization.MessageArgument;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Creates a Studio project in the pack workspace, validates it and installs its datapacks, rolling the project
 * back when any of that fails.
 */
final class StudioProjectCreator {
    private static final String RESERVED_STUDIO_NAME = "studio";
    private static final String REFUSED = "Studio project creation refused: ";

    private final Supplier<File> workspaceFolder;
    private final IrisDatapackInstaller datapackInstaller;

    StudioProjectCreator(Supplier<File> workspaceFolder, IrisDatapackInstaller datapackInstaller) {
        this.workspaceFolder = workspaceFolder;
        this.datapackInstaller = datapackInstaller;
    }

    /** Returns the created project's name when it can be opened right away. */
    Optional<String> create(
            FeedbackSink sender,
            String requestedName,
            String requestedTemplate,
            File selectedTemplatePack
    ) {
        Optional<String> startupDenial = IrisStartupValidation.denialReason();
        if (startupDenial.isPresent()) {
            sender.sendMessage(ChatReport.Tone.ERROR.paint(REFUSED + startupDenial.get()));
            return Optional.empty();
        }
        ProjectCreation creation;
        try {
            creation = new ProjectCreation(
                    sender,
                    StudioProjectNames.normalize(requestedName),
                    requestedTemplate == null ? null : StudioProjectNames.normalize(requestedTemplate),
                    StudioProjectNames.requireSafeWorkspace(workspaceFolder.get()),
                    selectedTemplatePack,
                    datapackInstaller
            );
        } catch (IOException e) {
            sender.sendMessage(ChatReport.Tone.ERROR.paint(REFUSED + FailureDetail.of(e)));
            return Optional.empty();
        }
        Optional<LifecycleOperationCoordinator.Lease> lease = PackMutationLeases.acquire(
                sender, LifecycleOperationCoordinator.OperationKind.PACK_CREATE, creation.projectName);
        if (lease.isEmpty()) {
            return Optional.empty();
        }
        try {
            return creation.run();
        } finally {
            PackMutationLeases.release(lease.get());
        }
    }

    private enum CreationOutcome {
        FAILED,
        OPEN,
        RESTART
    }

    private static final class ProjectCreation {
        private final FeedbackSink sender;
        private final File workspace;
        private final String templateName;
        private final File selectedTemplatePack;
        private final IrisDatapackInstaller datapackInstaller;
        private String projectName;
        private File projectPack;
        private boolean published;

        private ProjectCreation(
                FeedbackSink sender,
                String projectName,
                String templateName,
                File workspace,
                File selectedTemplatePack,
                IrisDatapackInstaller datapackInstaller
        ) {
            this.sender = sender;
            this.datapackInstaller = datapackInstaller;
            this.workspace = workspace;
            this.projectName = projectName;
            this.templateName = templateName;
            this.selectedTemplatePack = selectedTemplatePack;
        }

        private Optional<String> run() {
            try {
                return createdOutcome() == CreationOutcome.OPEN ? Optional.of(projectName) : Optional.empty();
            } catch (IOException | RuntimeException e) {
                if (published) {
                    rollBack("Studio project creation failed; the new project was rolled back.", List.of());
                }
                IrisLogging.reportError("Failed to create studio project '" + projectName + "'.", e);
                sender.sendMessage(ChatReport.Tone.ERROR.paint("Studio project creation failed: " + FailureDetail.of(e)));
                return Optional.empty();
            }
        }

        private CreationOutcome createdOutcome() throws IOException {
            if (RESERVED_STUDIO_NAME.equals(projectName)) {
                projectName = StudioProjectNames.nextAvailable(workspace, projectName);
            }
            projectPack = new File(workspace, projectName);
            if (Files.exists(projectPack.toPath(), LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(projectPack.toPath())) {
                sender.sendMessage(ChatReport.Tone.WARNING.paint("Studio project '" + projectName + "' already exists; nothing was changed."));
                return CreationOutcome.FAILED;
            }
            if (!writeProjectFiles()) {
                return CreationOutcome.FAILED;
            }
            published = true;
            if (!validateCreatedProject()) {
                return CreationOutcome.FAILED;
            }
            CreationOutcome outcome = installDatapacks();
            if (outcome == CreationOutcome.FAILED) {
                rollBack("Datapack installation failed; the new project was rolled back.", List.of());
                return outcome;
            }
            sendCreated(outcome == CreationOutcome.RESTART);
            return outcome;
        }

        private boolean writeProjectFiles() throws IOException {
            if (templateName == null) {
                StudioProjectScaffold.createStarterProject(workspace, projectName);
                return true;
            }
            File importPack = selectedTemplatePack == null ? new File(workspace, templateName) : selectedTemplatePack;
            if (!StudioProjectScaffold.hasLoadableDimensionFile(importPack, templateName)) {
                sender.sendReport(ChatReport.of(ChatReport.Tone.ERROR,
                                IrisLanguage.text(BukkitRuntimeMessages.STUDIO_S_V_C_COULDN_T_FIND_PACK_CREATE_NEW_DIMENSION_FROM))
                        .item(IrisLanguage.text(BukkitRuntimeMessages.STUDIO_S_V_C_MISSING_IMPORTED_DIMENSION_FILE))
                        .build());
                return false;
            }
            PackValidationRegistry.requireLoadable(importPack.getName());
            sender.sendInfo(IrisLanguage.text(BukkitRuntimeMessages.STUDIO_S_V_C_IMPORTING_INTO_NEW_PROJECT,
                    MessageArgument.untrusted("downloadable", String.valueOf(templateName)),
                    MessageArgument.untrusted("s", String.valueOf(projectName))));
            StudioProjectScaffold.copyFromTemplate(workspace, importPack, templateName, projectName);
            return true;
        }

        private boolean validateCreatedProject() {
            PackValidationResult validation = PackValidator.validate(projectPack);
            PackValidationRegistry.publish(validation);
            if (validation.isLoadable()) {
                return true;
            }
            rollBack("Studio project validation failed; the new project was rolled back", validation.getBlockingErrors());
            return false;
        }

        private CreationOutcome installDatapacks() {
            DatapackInstallResult installResult = datapackInstaller.installDataPacksIfChanged(true);
            return switch (installResult.status()) {
                case FAILED -> CreationOutcome.FAILED;
                case RESTART_REQUIRED -> CreationOutcome.RESTART;
                case READY, UNCHANGED -> CreationOutcome.OPEN;
            };
        }

        private void sendCreated(boolean restartRequired) {
            String openCommand = "/iris studio open " + projectName;
            ChatReport.Builder report = ChatReport.of(ChatReport.Tone.SUCCESS, "Created Studio project " + projectName)
                    .entry("Folder", projectPack.getAbsolutePath());
            if (restartRequired) {
                report.hint("Restart the server, then run " + openCommand, openCommand);
            } else {
                report.hint("Open it: " + openCommand, openCommand);
            }
            sender.sendReport(report.build());
        }

        private void rollBack(String message, List<String> reasons) {
            ChatReport.Builder report = ChatReport.of(ChatReport.Tone.ERROR, message).items(reasons);
            Throwable cleanupFailure = StudioProjectScaffold.rollbackCreatedProjectFiles(projectPack);
            if (cleanupFailure != null) {
                IrisLogging.reportError("Failed to fully roll back studio project " + projectPack.getPath(), cleanupFailure);
                report.hint("Cleanup was incomplete; check the console and " + projectPack.getAbsolutePath(), null);
            }
            sender.sendReport(report.build());
        }
    }
}
