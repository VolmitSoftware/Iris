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
import art.arcane.iris.integration.ExternalDataService;
import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.localization.ChatReport;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.pack.PackDownloader;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.iris.platform.bukkit.plugin.IrisService;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.studio.workspace.IrisCodeWorkspace;
import art.arcane.iris.studio.workspace.IrisPackageCompiler;
import art.arcane.iris.studio.jigsaw.JigsawStudioCloseGuard;
import art.arcane.iris.studio.workspace.IrisProject;
import art.arcane.iris.studio.workspace.StudioOpenProgressReporter;
import art.arcane.iris.studio.workspace.StudioProjectWorlds;
import art.arcane.iris.world.GeneratedWorlds;
import art.arcane.iris.world.IrisToolbelt;
import art.arcane.iris.world.WorldEvacuation;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;
import art.arcane.iris.world.task.LiveScheduler;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.util.exceptions.IrisException;
import art.arcane.volmlib.util.localization.MessageArgument;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.function.Consumer;
import java.util.function.Supplier;
import art.arcane.iris.world.ServerShutdownState;

public class StudioService implements IrisService, StudioProjects {
    public static final String WORKSPACE_NAME = "packs";
    private static final long DEFAULT_STUDIO_SEED = 1337L;

    private final ServerStudio studio;
    private final StudioPackDownloads downloads;
    private final StudioProjectCreator creator;
    private final ServerShutdownState serverShutdown;
    private final Supplier<IrisSettings> irisSettings;
    private final StudioWorldShutdown worldShutdown;

    public StudioService(Supplier<IrisSettings> irisSettings, DatapackServices datapacks, ServerShutdownState serverShutdown,
                     ExternalDataService externalData, GeneratedWorlds worlds, WorldEvacuation evacuation,
                     Supplier<INMSBinding> nativeBinding) {
        this.irisSettings = irisSettings;
        this.serverShutdown = serverShutdown;
        worldShutdown = new StudioWorldShutdown(worlds, evacuation);
        studio = new ServerStudio(
                name -> new File(workspaceFolder(), name),
                new StudioProjectWorlds(
                        new StudioOpenCoordinator(new BukkitStudioWorlds(nativeBinding, worlds, evacuation), Scheduler::runAsyncOnServerScheduler, ForkJoinPool.commonPool(), LiveScheduler.get()),
                        StudioOpenProgressReporter::follow),
                new JigsawStudioCloseGuard(),
                new StudioOpenAdmission(
                        IrisToolbelt::getDimension,
                        datapacks.runtime(),
                        () -> externalData),
                LiveScheduler.get());
        downloads = new StudioPackDownloads(StudioService::workspaceFolder, studio::hasActiveProject, datapacks.runtime());
        creator = new StudioProjectCreator(StudioService::workspaceFolder, datapacks.installer());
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
        LinkedHashSet<String> worldNamesToDelete = worldShutdown.closeStudioWorlds(studio.releaseForShutdown(),
                serverShutdown.isStopping());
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
        return studio.isProjectOpen();
    }

    @Override
    public IrisProject getActiveProject() {
        return studio.getActiveProject();
    }

    public CompletableFuture<Boolean> teleportToActiveProject(Player player) {
        return studio.teleport(Objects.requireNonNull(player, "Studio teleport player").getUniqueId());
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
        studio.open(sender, seed, dimm, openKind, onBukkitWorld(onDone));
    }

    public CompletableFuture<StudioOpenCoordinator.StudioOpenResult> openTracked(
            VolmitSender sender,
            long seed,
            String dimension,
            StudioOpenKind openKind,
            Runnable beforeOpen,
            Consumer<World> onDone
    ) {
        return studio.openTracked(sender, seed, dimension, openKind, beforeOpen, onBukkitWorld(onDone));
    }

    private static Consumer<NativeWorld> onBukkitWorld(Consumer<World> onDone) {
        return onDone == null ? null : world -> onDone.accept(BukkitPlatform.unwrapWorld(world));
    }

    @Override
    public CompletableFuture<StudioOpenCoordinator.StudioCloseResult> close() {
        return studio.close();
    }

    public void openVSCode(String dim) {
        new IrisCodeWorkspace(new IrisProject(new File(getWorkspaceFolder(), dim))).openVSCode();
    }

    public void updateWorkspace() {
        if (isProjectOpen()) {
            new IrisCodeWorkspace(studio.getActiveProject()).updateWorkspace();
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
            Scheduler.runAsync(work);
            return;
        }
        work.run();
    }
}
