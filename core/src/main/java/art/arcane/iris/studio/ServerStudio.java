package art.arcane.iris.studio;

import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.localization.ProgressFeedback;
import art.arcane.iris.pack.BrokenPackException;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.iris.studio.workspace.StudioProjectWorlds;
import art.arcane.iris.world.task.TaskScheduler;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;

import java.io.File;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The one Studio project a server may have open. Opens, closes and teleports wait their turn, so a close and the open
 * that replaces it never interleave.
 */
public final class ServerStudio implements StudioProjects {
    private static final String SERVER_STUDIO = "server";

    private final StudioTransitionQueue<String> studioTransitions = new StudioTransitionQueue<>();
    private final StudioProjectSession session;
    private final StudioOpenAdmission admission;
    private final TaskScheduler scheduler;

    public ServerStudio(
            Function<String, File> projectFolders,
            StudioProjectWorlds projectWorlds,
            StudioCloseGuard closeGuard,
            StudioOpenAdmission admission,
            TaskScheduler scheduler
    ) {
        this.session = new StudioProjectSession(projectFolders, projectWorlds, closeGuard, scheduler);
        this.admission = admission;
        this.scheduler = scheduler;
    }

    public boolean hasActiveProject() {
        return session.hasActiveProject();
    }

    @Override
    public boolean isProjectOpen() {
        return session.isProjectOpen();
    }

    @Override
    public IrisProject getActiveProject() {
        return session.activeProject();
    }

    /** Hands the open project to shutdown, which tears its world down without the transition queue. */
    public IrisProject releaseForShutdown() {
        IrisProject project = session.activeProject();
        session.forget();
        return project;
    }

    public CompletableFuture<Boolean> teleport(UUID playerId) {
        return studioTransitions.submit(SERVER_STUDIO, () -> session.teleport(playerId));
    }

    public void open(
            ProgressFeedback sender,
            long seed,
            String dimension,
            StudioOpenKind openKind,
            Consumer<NativeWorld> onDone
    ) {
        StudioOpenRequest request = new StudioOpenRequest(seed, dimension, openKind, onDone, System.nanoTime());
        Optional<CompletableFuture<Void>> blockPluginWait = admission.waitForBlockPlugins(sender, dimension);
        if (blockPluginWait.isPresent()) {
            blockPluginWait.get().thenRun(() -> scheduler.runOnServerThread(() -> openAdmitted(sender, request)));
            return;
        }
        openAdmitted(sender, request);
    }

    private void openAdmitted(ProgressFeedback sender, StudioOpenRequest request) {
        if (admission.reportRefusal(sender, request.dimension(), request.openKind()) != null) {
            return;
        }
        admission.announceOpen(sender, request.dimension(), request.seed());
        Objects.requireNonNull(request.openKind(), "Studio open kind");
        studioTransitions.submit(SERVER_STUDIO, () -> session.replace(sender, request))
                .whenComplete((ignored, throwable) -> {
                    if (throwable == null) {
                        return;
                    }
                    IrisLogging.reportError("Failed to replace the active studio project with \""
                            + request.dimension() + "\".", throwable);
                    session.sendErrorOnPrimaryThread(sender,
                            BukkitRuntimeMessages.STUDIO_S_V_C_FAILED_OPEN_STUDIO_WORLD_2, throwable);
                });
    }

    public CompletableFuture<StudioOpenCoordinator.StudioOpenResult> openTracked(
            ProgressFeedback sender,
            long seed,
            String dimension,
            StudioOpenKind openKind,
            Runnable beforeOpen,
            Consumer<NativeWorld> onDone
    ) {
        StudioOpenRequest request = new StudioOpenRequest(seed, dimension, openKind, onDone, System.nanoTime());
        Optional<CompletableFuture<Void>> blockPluginWait = admission.waitForBlockPlugins(sender, dimension);
        if (blockPluginWait.isPresent()) {
            return blockPluginWait.get()
                    .thenCompose(ignored -> scheduler.supplyOnServerThread(
                            () -> openTrackedAdmitted(sender, request, beforeOpen)))
                    .thenCompose(Function.identity());
        }
        return openTrackedAdmitted(sender, request, beforeOpen);
    }

    private CompletableFuture<StudioOpenCoordinator.StudioOpenResult> openTrackedAdmitted(
            ProgressFeedback sender,
            StudioOpenRequest request,
            Runnable beforeOpen
    ) {
        BrokenPackException failure = admission.reportRefusal(sender, request.dimension(), request.openKind());
        if (failure != null) {
            return CompletableFuture.failedFuture(failure);
        }
        return studioTransitions.submit(SERVER_STUDIO, () -> {
            Objects.requireNonNull(request.openKind(), "Studio open kind");
            Runnable requiredBeforeOpen = Objects.requireNonNull(beforeOpen, "Studio before-open callback");
            Objects.requireNonNull(request.onDone(), "Studio open completion callback");
            return session.replaceTracked(sender, request, requiredBeforeOpen);
        });
    }

    @Override
    public CompletableFuture<StudioOpenCoordinator.StudioCloseResult> close() {
        return studioTransitions.submit(SERVER_STUDIO, session::close);
    }
}
