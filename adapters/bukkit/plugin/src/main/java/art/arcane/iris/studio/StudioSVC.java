/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

import art.arcane.iris.pack.datapack.DatapackServices;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.localization.ChatReport;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.pack.BrokenPackException;
import art.arcane.iris.pack.PackDownloader;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.plugin.IrisService;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.studio.object.StudioOpenCoordinator;
import art.arcane.iris.studio.workspace.IrisCodeWorkspace;
import art.arcane.iris.studio.workspace.IrisPackageCompiler;
import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.util.exceptions.IrisException;
import art.arcane.volmlib.util.localization.MessageArgument;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

public class StudioSVC implements IrisService, StudioProjects {
    public static final String WORKSPACE_NAME = "packs";
    private static final long DEFAULT_STUDIO_SEED = 1337L;

    private final StudioTransitionQueue studioTransitions = new StudioTransitionQueue();
    private final StudioProjectSession session = new StudioProjectSession(name -> new File(workspaceFolder(), name));
    private final StudioPackDownloads downloads;
    private final StudioProjectCreator creator;
    private final Supplier<IrisSettings> irisSettings;

    public StudioSVC(Supplier<IrisSettings> irisSettings, DatapackServices datapacks) {
        this.irisSettings = irisSettings;
        downloads = new StudioPackDownloads(StudioSVC::workspaceFolder, session::hasActiveProject, datapacks.runtime());
        creator = new StudioProjectCreator(StudioSVC::workspaceFolder, datapacks.installer());
    }

    public static void gateDownloadsOnStaleTempCleanup(CompletableFuture<Void> cleanup) {
        StudioPackDownloads.gateOnStaleTempCleanup(cleanup);
    }

    @Override
    public void onEnable() {
        downloads.openAdmission();
        MultiBurst.ioBurst.completeValueAsync(() -> {
            warnWhenDefaultPackMissing();
            return null;
        });
    }

    private void warnWhenDefaultPackMissing() {
        String configuredPack = irisSettings.get().getGenerator().getDefaultWorldType();
        if (PackDownloader.isPackPresent(getWorkspaceFolder(), configuredPack)) {
            return;
        }
        ChatReport.of(ChatReport.Tone.WARNING, "Default pack '" + configuredPack + "' isn't installed")
                .nextStep("Download it", PackDownloader.downloadCommandFor(configuredPack))
                .build()
                .log();
    }

    @Override
    public void onDisable() {
        quiesceDownloadsForShutdown();
        IrisLogging.debug("Studio Mode Active: Closing Projects");
        LinkedHashSet<String> worldNamesToDelete = StudioWorldShutdown.closeStudioWorlds(session.activeProject());
        session.forget();
        StudioWorldShutdown.scheduleDeletion(worldNamesToDelete);
    }

    public void downloadBuiltIn(VolmitSender sender, String key, boolean overwrite) {
        downloads.downloadBuiltIn(sender, key, overwrite);
    }

    public void downloadUrl(VolmitSender sender, String url, boolean overwrite) {
        downloads.downloadUrl(sender, url, overwrite);
    }

    public void quiesceDownloadsForShutdown() {
        downloads.quiesceForShutdown();
    }

    @Override
    public boolean isProjectOpen() {
        return session.isProjectOpen();
    }

    @Override
    public IrisProject getActiveProject() {
        return session.activeProject();
    }

    public CompletableFuture<Boolean> teleportToActiveProject(Player player) {
        Player target = Objects.requireNonNull(player, "Studio teleport player");
        return studioTransitions.submit(() -> session.teleport(target));
    }

    public void open(VolmitSender sender, String dimm) {
        open(sender, DEFAULT_STUDIO_SEED, dimm);
    }

    public void open(VolmitSender sender, long seed, String dimm) {
        open(sender, seed, dimm, false);
    }

    public void open(VolmitSender sender, long seed, String dimm, boolean force) {
        try {
            StudioOpenKind openKind = force
                    ? StudioOpenKind.FORCED_STANDARD
                    : StudioOpenKind.STANDARD;
            open(sender, seed, dimm, openKind, (w) -> {
            });
        } catch (Exception e) {
            IrisLogging.reportError("Failed to open studio world \"" + dimm + "\".", e);
            sender.sendError(IrisLanguage.text(BukkitRuntimeMessages.STUDIO_S_V_C_FAILED_OPEN_STUDIO_WORLD,MessageArgument.untrusted("error", String.valueOf(e.getMessage()))));
        }
    }

    public void open(VolmitSender sender, long seed, String dimm, Consumer<World> onDone) throws IrisException {
        open(sender, seed, dimm, StudioOpenKind.STANDARD, onDone);
    }

    public void open(
            VolmitSender sender,
            long seed,
            String dimm,
            StudioOpenKind openKind,
            Consumer<World> onDone
    ) throws IrisException {
        StudioOpenRequest request = new StudioOpenRequest(seed, dimm, openKind, onDone, System.nanoTime());
        Optional<CompletableFuture<Void>> blockPluginWait = StudioOpenAdmission.waitForBlockPlugins(sender, dimm);
        if (blockPluginWait.isPresent()) {
            blockPluginWait.get().thenRun(() -> Scheduler.s(() -> openAdmitted(sender, request)));
            return;
        }
        openAdmitted(sender, request);
    }

    private void openAdmitted(VolmitSender sender, StudioOpenRequest request) {
        if (StudioOpenAdmission.reportRefusal(sender, request.dimension(), request.openKind()) != null) {
            return;
        }
        StudioOpenAdmission.announceOpen(sender, request.dimension(), request.seed());
        Objects.requireNonNull(request.openKind(), "Studio open kind");
        studioTransitions.submit(() -> session.replace(sender, request))
                .whenComplete((ignored, throwable) -> {
                    if (throwable == null) {
                        return;
                    }
                    IrisLogging.reportError("Failed to replace the active studio project with \""
                            + request.dimension() + "\".", throwable);
                    StudioProjectSession.sendErrorOnPrimaryThread(sender,
                            BukkitRuntimeMessages.STUDIO_S_V_C_FAILED_OPEN_STUDIO_WORLD_2, throwable);
                });
    }

    public CompletableFuture<StudioOpenCoordinator.StudioOpenResult> openTracked(
            VolmitSender sender,
            long seed,
            String dimension,
            StudioOpenKind openKind,
            Runnable beforeOpen,
            Consumer<World> onDone
    ) {
        StudioOpenRequest request = new StudioOpenRequest(seed, dimension, openKind, onDone, System.nanoTime());
        Optional<CompletableFuture<Void>> blockPluginWait = StudioOpenAdmission.waitForBlockPlugins(sender, dimension);
        if (blockPluginWait.isPresent()) {
            return blockPluginWait.get()
                    .thenCompose(ignored -> Scheduler.sfut(() -> openTrackedAdmitted(sender, request, beforeOpen)))
                    .thenCompose(Function.identity());
        }
        return openTrackedAdmitted(sender, request, beforeOpen);
    }

    private CompletableFuture<StudioOpenCoordinator.StudioOpenResult> openTrackedAdmitted(
            VolmitSender sender,
            StudioOpenRequest request,
            Runnable beforeOpen
    ) {
        BrokenPackException failure = StudioOpenAdmission.reportRefusal(sender, request.dimension(), request.openKind());
        if (failure != null) {
            return CompletableFuture.failedFuture(failure);
        }
        return studioTransitions.submit(() -> {
            Objects.requireNonNull(request.openKind(), "Studio open kind");
            Runnable requiredBeforeOpen = Objects.requireNonNull(beforeOpen, "Studio before-open callback");
            Objects.requireNonNull(request.onDone(), "Studio open completion callback");
            return session.replaceTracked(sender, request, requiredBeforeOpen);
        });
    }

    @Override
    public CompletableFuture<StudioOpenCoordinator.StudioCloseResult> close() {
        return studioTransitions.submit(session::close);
    }

    public void openVSCode(String dim) {
        new IrisCodeWorkspace(new IrisProject(new File(getWorkspaceFolder(), dim))).openVSCode();
    }

    public void updateWorkspace() {
        if (isProjectOpen()) {
            new IrisCodeWorkspace(session.activeProject()).updateWorkspace();
        }
    }

    public File getWorkspaceFolder(String... sub) {
        return workspaceFolder(sub);
    }

    private static File workspaceFolder(String... sub) {
        return BukkitPlatform.volmitPlugin().getDataFolderList(WORKSPACE_NAME, sub);
    }

    public File getWorkspaceFile(String... sub) {
        return BukkitPlatform.volmitPlugin().getDataFileList(WORKSPACE_NAME, sub);
    }

    public File compilePackage(VolmitSender sender, String d, boolean obfuscate, boolean minify) {
        return new IrisPackageCompiler(new IrisProject(new File(getWorkspaceFolder(), d))).compilePackage(sender, obfuscate, minify);
    }

    public void create(VolmitSender sender, String s, String downloadable) {
        runOffPrimaryThread(() -> createAndOpen(sender, s, downloadable, null));
    }

    public void create(VolmitSender sender, String name, IrisDimension template) {
        IrisData loader = template == null ? null : template.getLoader();
        File sourcePack = loader == null ? null : loader.getDataFolder();
        String sourceKey = template == null ? null : template.getLoadKey();
        runOffPrimaryThread(() -> createAndOpen(sender, name, sourceKey, sourcePack));
    }

    public void create(VolmitSender sender, String s) {
        runOffPrimaryThread(() -> createAndOpen(sender, s, null, null));
    }

    private void createAndOpen(VolmitSender sender, String name, String template, File templatePack) {
        creator.create(sender, name, template, templatePack).ifPresent(created ->
                LifecycleOperationCoordinator.get().whenIdle(() -> open(sender, created)));
    }

    private void runOffPrimaryThread(Runnable work) {
        if (Scheduler.isPrimaryThread()) {
            Scheduler.a(work);
            return;
        }
        work.run();
    }

    static final class StudioTransitionQueue {
        private final Object monitor;
        private CompletableFuture<Void> tail;

        StudioTransitionQueue() {
            monitor = new Object();
            tail = CompletableFuture.completedFuture(null);
        }

        <T> CompletableFuture<T> submit(Supplier<CompletableFuture<T>> operation) {
            Supplier<CompletableFuture<T>> queuedOperation = Objects.requireNonNull(operation, "operation");
            CompletableFuture<T> result = new CompletableFuture<>();
            synchronized (monitor) {
                tail = tail.handle((ignored, previousFailure) -> null)
                        .thenCompose(ignored -> execute(queuedOperation, result));
            }
            return result;
        }

        private <T> CompletableFuture<Void> execute(
                Supplier<CompletableFuture<T>> operation,
                CompletableFuture<T> result
        ) {
            CompletableFuture<T> running;
            try {
                running = Objects.requireNonNull(operation.get(), "Studio transition returned no future.");
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
                return CompletableFuture.completedFuture(null);
            }
            return running.handle((value, failure) -> {
                if (failure == null) {
                    result.complete(value);
                } else {
                    result.completeExceptionally(failure);
                }
                return null;
            });
        }
    }
}
