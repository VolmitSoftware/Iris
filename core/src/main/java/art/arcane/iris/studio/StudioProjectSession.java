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

import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.studio.jigsaw.JigsawStudioActivation;
import art.arcane.iris.studio.jigsaw.JigsawStudioService;
import art.arcane.iris.studio.object.StudioOpenCoordinator;
import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.util.exceptions.IrisException;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.localization.MessageKey;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * The one Studio project that may be open at a time. Each method is one transition; callers serialize them so a
 * close and the open that replaces it never interleave.
 */
final class StudioProjectSession {
    private static final String CLOSED_WITHOUT_RESULT = "Studio close completed without a result.";

    private final Function<String, File> projectFolders;
    private volatile IrisProject activeProject;

    StudioProjectSession(Function<String, File> projectFolders) {
        this.projectFolders = projectFolders;
    }

    IrisProject activeProject() {
        return activeProject;
    }

    boolean hasActiveProject() {
        return activeProject != null;
    }

    boolean isProjectOpen() {
        IrisProject project = activeProject;
        return project != null && project.isOpen();
    }

    void adopt(IrisProject project) {
        activeProject = project;
    }

    void forget() {
        activeProject = null;
    }

    CompletableFuture<Boolean> teleport(Player player) {
        IrisProject project = activeProject;
        if (project == null || !project.isOpen()) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "No active Studio project is available for teleport."));
        }
        return StudioOpenCoordinator.get().teleportPlayerToProject(project, player);
    }

    CompletableFuture<Void> replace(VolmitSender sender, StudioOpenRequest request) {
        return closeForReplacement(sender)
                .handle((closeResult, closeThrowable) -> closedForReplacement(
                        sender, request.dimension(), closeResult, closeThrowable))
                .thenCompose(closed -> closed
                        ? open(sender, request)
                        : CompletableFuture.completedFuture(null));
    }

    CompletableFuture<StudioOpenCoordinator.StudioOpenResult> replaceTracked(
            VolmitSender sender,
            StudioOpenRequest request,
            Runnable beforeOpen
    ) {
        return close().thenCompose(closeResult -> {
            Throwable failure = closeFailure(closeResult, null);
            if (failure != null) {
                return CompletableFuture.failedFuture(failure);
            }
            beforeOpen.run();
            return openTracked(sender, request);
        });
    }

    CompletableFuture<StudioOpenCoordinator.StudioCloseResult> closeForReplacement(VolmitSender sender) {
        IrisProject project = activeProject;
        if (project == null) {
            return close();
        }
        JigsawStudioActivation.Request request = JigsawStudioActivation.getRequest(project.getName());
        if (request == null || !sender.isPlayer()) {
            return close();
        }
        UUID ownerId = sender.player().getUniqueId();
        return JigsawStudioService.get()
                .awaitCloseForReplacement(request.requestId(), ownerId)
                .thenCompose(ignored -> {
                    if (activeProject != project) {
                        return CompletableFuture.failedFuture(new IllegalStateException(
                                "The active Studio project changed while replacement was waiting to close."));
                    }
                    return close();
                });
    }

    CompletableFuture<StudioOpenCoordinator.StudioCloseResult> close() {
        IrisProject project = activeProject;
        if (project == null) {
            return CompletableFuture.completedFuture(new StudioOpenCoordinator.StudioCloseResult(
                    null,
                    true,
                    true,
                    false,
                    null
            ));
        }
        String protectionFailure = jigsawCloseProtectionFailure(project);
        if (protectionFailure != null) {
            return CompletableFuture.failedFuture(new IllegalStateException(protectionFailure));
        }
        IrisLogging.debug("Closing Active Project");
        return project.close().whenComplete((result, throwable) -> {
            if (throwable == null
                    && result != null
                    && result.failureCause() == null
                    && activeProject == project) {
                activeProject = null;
            }
        });
    }

    private static String jigsawCloseProtectionFailure(IrisProject project) {
        JigsawStudioActivation.Request jigsawRequest = JigsawStudioActivation.getRequest(project.getName());
        if (jigsawRequest == null) {
            return null;
        }
        return JigsawStudioService.get().closeProtectionFailure(jigsawRequest.requestId());
    }

    private static boolean closedForReplacement(
            VolmitSender sender,
            String dimension,
            StudioOpenCoordinator.StudioCloseResult closeResult,
            Throwable closeThrowable
    ) {
        Throwable failure = closeFailure(closeResult, closeThrowable);
        if (failure == null) {
            return true;
        }
        IrisLogging.reportError("Failed while closing an existing studio project before opening \"" + dimension + "\".", failure);
        MessageKey message = closeThrowable != null
                ? BukkitRuntimeMessages.STUDIO_S_V_C_FAILED_CLOSE_EXISTING_STUDIO_PROJECT
                : BukkitRuntimeMessages.STUDIO_S_V_C_FAILED_CLOSE_EXISTING_STUDIO_PROJECT_2;
        sendErrorOnPrimaryThread(sender, message, failure);
        return false;
    }

    private static Throwable closeFailure(StudioOpenCoordinator.StudioCloseResult closeResult, Throwable closeThrowable) {
        if (closeThrowable != null) {
            return closeThrowable;
        }
        if (closeResult == null) {
            return new IllegalStateException(CLOSED_WITHOUT_RESULT);
        }
        return closeResult.failureCause();
    }

    private CompletableFuture<Void> open(VolmitSender sender, StudioOpenRequest request) {
        CompletableFuture<StudioOpenCoordinator.StudioOpenResult> opening;
        try {
            opening = startOpening(sender, request);
        } catch (IrisException e) {
            sendErrorOnPrimaryThread(sender, BukkitRuntimeMessages.STUDIO_S_V_C_FAILED_OPEN_STUDIO_WORLD_2, e);
            return CompletableFuture.completedFuture(null);
        }
        return opening.handle((result, throwable) -> null);
    }

    private CompletableFuture<StudioOpenCoordinator.StudioOpenResult> openTracked(
            VolmitSender sender,
            StudioOpenRequest request
    ) {
        try {
            return startOpening(sender, request);
        } catch (IrisException exception) {
            return CompletableFuture.failedFuture(exception);
        }
    }

    private CompletableFuture<StudioOpenCoordinator.StudioOpenResult> startOpening(
            VolmitSender sender,
            StudioOpenRequest request
    ) throws IrisException {
        IrisProject project = new IrisProject(projectFolders.apply(request.dimension()));
        activeProject = project;
        CompletableFuture<StudioOpenCoordinator.StudioOpenResult> opening;
        try {
            opening = project.open(
                    sender,
                    request.seed(),
                    request.openKind(),
                    request.onDone(),
                    request.requestedAtNanos());
        } catch (IrisException e) {
            forgetIfActive(project);
            throw e;
        }
        return opening.thenApply(result -> Objects.requireNonNull(result, "Studio open completed without a result."))
                .whenComplete((result, throwable) -> {
                    if (throwable != null && !project.isOpen()) {
                        forgetIfActive(project);
                    }
                });
    }

    private void forgetIfActive(IrisProject project) {
        if (activeProject == project) {
            activeProject = null;
        }
    }

    static void sendErrorOnPrimaryThread(VolmitSender sender, MessageKey message, Throwable failure) {
        Scheduler.s(() -> sender.sendError(IrisLanguage.text(
                message,
                MessageArgument.untrusted("error", String.valueOf(FailureDetail.of(failure))))));
    }
}
