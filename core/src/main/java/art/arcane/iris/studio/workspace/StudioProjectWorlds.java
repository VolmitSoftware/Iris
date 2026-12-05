package art.arcane.iris.studio.workspace;

import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.ProgressFeedback;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.studio.StudioOpenCoordinator;
import art.arcane.iris.studio.StudioOpenKind;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.util.localization.MessageArgument;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Opens and closes the world of a Studio project through the open coordinator, reporting the open to the sender. */
public final class StudioProjectWorlds {
    private final StudioOpenCoordinator coordinator;
    private final StudioOpenProgressDisplay progressDisplay;

    public StudioProjectWorlds(StudioOpenCoordinator coordinator, StudioOpenProgressDisplay progressDisplay) {
        this.coordinator = coordinator;
        this.progressDisplay = progressDisplay;
    }

    public CompletableFuture<StudioOpenCoordinator.StudioOpenResult> open(
            IrisProject project,
            ProgressFeedback sender,
            long seed,
            StudioOpenKind openKind,
            Consumer<NativeWorld> onDone,
            long requestedAtNanos
    ) {
        if (project.isOpen()) {
            return close(project).thenCompose(ignored -> openInternal(
                    project,
                    sender,
                    seed,
                    openKind,
                    onDone,
                    requestedAtNanos));
        }

        return openInternal(project, sender, seed, openKind, onDone, requestedAtNanos);
    }

    public CompletableFuture<StudioOpenCoordinator.StudioCloseResult> close(IrisProject project) {
        if (project.getActiveProvider() == null) {
            return CompletableFuture.completedFuture(StudioOpenCoordinator.StudioCloseResult.nothingToClose());
        }

        return coordinator.closeProject(project);
    }

    public CompletableFuture<Boolean> teleport(IrisProject project, UUID playerId) {
        return coordinator.teleportPlayerToProject(project, playerId);
    }

    private CompletableFuture<StudioOpenCoordinator.StudioOpenResult> openInternal(
            IrisProject project,
            ProgressFeedback sender,
            long seed,
            StudioOpenKind openKind,
            Consumer<NativeWorld> onDone,
            long requestedAtNanos
    ) {
        AtomicReference<String> stage = new AtomicReference<>("Queued");
        AtomicReference<Double> progress = new AtomicReference<>(0.01D);
        AtomicBoolean complete = new AtomicBoolean(false);
        AtomicBoolean failed = new AtomicBoolean(false);
        CompletableFuture<StudioOpenCoordinator.StudioOpenResult> future = coordinator.open(
                StudioOpenCoordinator.StudioOpenRequest.studioProject(
                        project,
                        sender,
                        seed,
                        openKind,
                        update -> {
                            if (update.stage() != null && !update.stage().isBlank()) {
                                stage.set(update.stage());
                            }
                            progress.set(Math.max(0D, Math.min(0.99D, update.progress())));
                        },
                        onDone,
                        requestedAtNanos
                )
        );
        progressDisplay.follow(sender, stage, progress, complete, failed);
        future.whenComplete((result, throwable) -> {
            try {
                if (throwable != null) {
                    failed.set(true);
                    Throwable error = throwable instanceof java.util.concurrent.CompletionException completionException && completionException.getCause() != null
                            ? completionException.getCause()
                            : throwable;
                    IrisLogging.reportError("Studio open failed for project \"" + project.getName() + "\".", error);
                    sender.sendMessage(IrisLanguage.text(BukkitRuntimeMessages.IRIS_PROJECT_STUDIO_OPEN_FAILED, MessageArgument.untrusted("error", String.valueOf(error.getMessage()))));
                    return;
                }
            } finally {
                complete.set(true);
            }
        });
        return future;
    }
}
