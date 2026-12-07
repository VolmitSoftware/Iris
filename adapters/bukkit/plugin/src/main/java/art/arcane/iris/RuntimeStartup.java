package art.arcane.iris;

import java.util.function.Supplier;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.configuration.SettingsHotloadWatch;
import art.arcane.iris.diagnostics.BuildChannel;
import art.arcane.iris.diagnostics.DiagnosticsReport;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.generation.simd.SimdSupport;
import art.arcane.iris.integration.ExternalDataService;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.pack.datapack.DatapackIngestService.StartupValidationOutcome;
import art.arcane.iris.platform.agent.AttachSignal;
import art.arcane.iris.platform.bootstrap.Bindings;
import art.arcane.iris.platform.bootstrap.SlimJar;
import art.arcane.iris.platform.bukkit.BukkitBiomeWriter;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.BukkitPlatformHooks;
import art.arcane.iris.platform.bukkit.BukkitRegistries;
import art.arcane.iris.platform.bukkit.BukkitScheduler;
import art.arcane.iris.platform.bukkit.BukkitStructureHooks;
import art.arcane.iris.platform.bukkit.BukkitServerRestart;
import art.arcane.iris.platform.bukkit.BukkitServerTimeouts;
import art.arcane.iris.platform.bukkit.chunk.ChunkTickets;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.platform.bukkit.nms.NmsBindingSelection;
import art.arcane.iris.spi.LifecycleService;
import art.arcane.iris.platform.bukkit.plugin.VolmitPlugin;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.studio.StudioService;
import art.arcane.iris.studio.view.BukkitGuiHost;
import art.arcane.iris.update.IrisUpdateNotifier;
import art.arcane.iris.world.IrisStartupAdmissionListener;
import art.arcane.iris.world.IrisStartupValidation;
import art.arcane.iris.world.IrisToolbelt;
import art.arcane.iris.world.IrisWorldGeneratorResolver;
import art.arcane.iris.world.lifecycle.MissingWorldStorageLog;
import art.arcane.iris.world.lifecycle.PaperLibBootstrap;
import art.arcane.iris.world.safeguard.IrisSafeguard;
import art.arcane.iris.world.safeguard.RuntimeLockNotice;
import art.arcane.iris.world.task.RegionScheduler;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.util.diagnostics.DebugDumpContributor;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.diagnostics.BukkitDebugDump;
import art.arcane.volmlib.util.director.help.DirectorMiniMenu;
import art.arcane.volmlib.util.exceptions.IrisException;
import art.arcane.volmlib.util.hud.HudActionBar;
import art.arcane.volmlib.util.hud.HudBossBarLane;
import art.arcane.volmlib.util.io.IO;
import art.arcane.volmlib.util.localization.BukkitLanguageSwitcher;
import art.arcane.iris.spi.TaskBoundary;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import java.util.List;

/**
 * The enable sequence: binds the platform, refuses what this server cannot run, starts the services the
 * composition root builds and schedules the work that waits for the server thread. A failed enable on a server
 * with Iris worlds locks Iris instead of disabling it.
 */
final class RuntimeStartup {
    private static final int POST_STARTUP_DATAPACK_DELAY_TICKS = 60;
    private static final int SETTINGS_HOTLOAD_INTERVAL_TICKS = 10;

    private final Iris plugin;
    private final RegionScheduler scheduler;
    private final Supplier<IrisSettings> settings;
    private final RuntimeSession session;
    private final ShutdownProtection protection;
    private final StartupWorlds worlds;
    private final StartupSplash splash;

    RuntimeStartup(Iris plugin, RegionScheduler scheduler, Supplier<IrisSettings> settings, RuntimeSession session,
                   ShutdownProtection protection, StartupWorlds worlds, StartupSplash splash) {
        this.plugin = plugin;
        this.scheduler = scheduler;
        this.settings = settings;
        this.session = session;
        this.protection = protection;
        this.worlds = worlds;
        this.splash = splash;
    }

    void hostPlugin() {
        Iris.instance = plugin;
        BukkitPlatform.hostPlugin(plugin);
        BukkitPlatform.hostConsoleSender(IrisConsole::getSender);
        BukkitPlatform.hostBridge(new BukkitPlatform.HostBridge(
                IrisConsole::bridgeLog,
                IrisConsole::msg,
                IrisErrorReports::report,
                IrisErrorReports::report,
                (event) -> IrisPluginRuntime.callEvent((Event) event),
                plugin::getDataFolder,
                plugin::getDataFile,
                plugin::getJarFile,
                () -> IrisVersions.irisVersion(VolmitPlugin.versionOf(plugin)),
                IrisVersions::minecraftVersion));
        SlimJar.load();
        INMS.install(NmsBindingSelection::select);
        restoreAttachSignal();
    }

    void enable(Supplier<List<LifecycleService>> serviceGraph, Runnable onJvmShutdown) {
        RuntimeLifecycle lifecycle = session.lifecycle();
        lifecycle.beginEnable();
        protection.forgetInstallation();
        IrisStartupValidation.begin();
        Bukkit.getPluginManager().registerEvents(new IrisStartupAdmissionListener(), plugin);
        try {
            worlds.refuseUnservedWorlds(plugin);
            IrisPlatforms.bind(new BukkitPlatform(new BukkitRegistries(() -> session.service(ExternalDataService.class)), new BukkitScheduler(), new BukkitStructureHooks(), new BukkitBiomeWriter()));
            BukkitPlatformHooks.bind();
            worlds.listenForReplacements(plugin);
            if (!INMS.isBound()) {
                refuseUnsupportedServer();
                return;
            }
            protection.install();
            startRuntime(serviceGraph, onJvmShutdown);
        } catch (Throwable failure) {
            lifecycle.markEnableFailed();
            if (!FailedEnableLock.engage(failure, FailedEnableLock.irisWorldsPresent(), worlds.startupWorldsCreated())) {
                throw failure;
            }
            return;
        }
        BukkitGuiHost.install(plugin, scheduler);
        // super.onEnable() already registers this instance as a listener.
        plugin.enablePlugin();
        if (IrisStartupValidation.isRestartRequired()) {
            String restartReason = IrisStartupValidation.denialReason()
                    .orElse("Iris startup validation requires a restart.");
            lifecycle.markRestartingAtStartupBoundary();
            BukkitServerRestart.restartAtStartupBoundary(restartReason);
            return;
        }
        lifecycle.markEnabled();
        session.placeholders().activate();
        reportLockedRuntime();
    }

    private void startRuntime(Supplier<List<LifecycleService>> serviceGraph, Runnable onJvmShutdown) {
        EnableTimings timings = new EnableTimings();
        session.beginRuntimeCycle();
        openSharedRuntime();
        timings.mark("bootstrap");
        List<LifecycleService> orderedServices = adoptServices(serviceGraph);
        timings.mark("services");
        applyServerConfiguration();
        timings.mark("serverConfig");
        StartupValidationOutcome datapackValidation = worlds.validateDatapacks();
        timings.mark("datapacks");
        IrisSafeguard.execute();
        timings.mark("safeguard");
        printStartupReports();
        timings.mark("splash");
        session.issueTickets(new ChunkTickets());
        SettingsHotloadWatch settingsWatch = new SettingsHotloadWatch(plugin.getDataFile("iris.json"));
        session.watchSettings(settingsWatch);
        sweepStaleTemp();
        timings.mark("tempSweep");
        enableServices(orderedServices, timings);
        timings.mark("serviceEnable");
        if (datapackValidation == StartupValidationOutcome.READY) {
            worlds.validatePacks(session.service(ExternalDataService.class));
        }
        timings.mark("packValidation");
        protection.captureServerShutdownBoundary();
        protection.addJvmShutdownHook(onJvmShutdown);
        worlds.processPendingJournals();
        scheduleServerThreadStartup(settingsWatch);
        timings.mark("startupTasks");
        IrisLanguage.checkUpstream();
        timings.report();
        if (BuildChannel.current().isDevelopment()) {
            Scheduler.attempt(RuntimeStartup::printDiagnostics);
        }
    }

    private void openSharedRuntime() {
        MultiBurst.burst.reopen();
        MultiBurst.hydrology.reopen();
        MultiBurst.ioBurst.reopen();
        IrisLanguage.initialize();
        BukkitDebugDump debugDump = BukkitDebugDump.create(plugin, new BukkitDebugDump.Options(
                () -> true,
                RuntimeStartup::captureDebugReport));
        BukkitLanguageSwitcher languageSwitcher = BukkitLanguageSwitcher.register(plugin, IrisLanguage.selections(),
                new BukkitLanguageSwitcher.Options("iris", "iris.all",
                        DirectorMiniMenu.Theme.irisGreen(), IrisLanguage.directorResolver(), IrisLanguage.editorOptions(),
                        null, IrisLanguage::checkUpstream, IrisLanguage::metaName));
        session.openOperatorTools(debugDump, languageSwitcher, new IrisUpdateNotifier(plugin, settings));
        PaperLibBootstrap.install();
        SimdSupport.install();
    }

    private List<LifecycleService> adoptServices(Supplier<List<LifecycleService>> serviceGraph) {
        BukkitPlatform.hostHud(new HudActionBar(plugin), new HudBossBarLane());
        List<LifecycleService> orderedServices = serviceGraph.get();
        session.adoptServices(orderedServices);
        for (LifecycleService service : orderedServices) {
            Class<? extends LifecycleService> serviceType = service.getClass().asSubclass(LifecycleService.class);
            IrisServices.register(serviceType, service);
        }
        return orderedServices;
    }

    private void applyServerConfiguration() {
        new BukkitServerTimeouts(settings, IrisPlatforms.live()).apply();
        worlds.installDatapacks();
    }

    private void printStartupReports() {
        IrisConsole.getSender().setTag(IrisConsole.logPrefix());
        // A cosmetic banner must never abort the bootstrap.
        Scheduler.attempt(() -> splash.print(session.service(StudioService.class).getWorkspaceFolder()));
        IrisSafeguard.printReports();
        IrisSafeguard.printFooter();
        // Paper's bootstrap runs before any plugin logger exists, so orphan-storage warnings raised there
        // never reach logs/latest.log. Replay them once now that the platform log is up.
        MissingWorldStorageLog.replayToPlatformLog();
    }

    private void sweepStaleTemp() {
        StudioService.gateDownloadsOnStaleTempCleanup(MultiBurst.ioBurst.completeValueAsync(() -> {
            IO.delete(plugin.getDataFolder("cache", "temp"));
            return null;
        }));
    }

    /**
     * One throwing service must not abort the bootstrap: the steps after this loop (listeners, shutdown hook,
     * replacement journals) are the safety-critical ones. Only services that actually enabled get listeners and a
     * later onDisable.
     */
    private void enableServices(List<LifecycleService> orderedServices, EnableTimings timings) {
        for (LifecycleService service : orderedServices) {
            long serviceStartedAt = System.nanoTime();
            try {
                service.onEnable();
                session.markEnabled(service);
                timings.markService(service.getClass().getSimpleName(), serviceStartedAt);
            } catch (Throwable e) {
                // A service failure is NOT a datapack validation failure: the admission gate
                // must never lock every login over a broken cosmetic service. Log loudly,
                // continue degraded, and clean up whatever the partial onEnable started
                // (a failed service is excluded from the teardown loop).
                TaskBoundary.report("Failed to enable " + service.getClass().getSimpleName() + "; continuing with a degraded runtime.", e);
                TaskBoundary.run("Failed to clean up partially enabled " + service.getClass().getSimpleName() + ".", service::onDisable);
            }
        }
        for (LifecycleService service : session.enabledServices()) {
            if (service instanceof Listener listener) {
                TaskBoundary.run("Failed to register listener for " + service.getClass().getSimpleName() + ".",
                        () -> plugin.registerListener(listener));
            }
        }
    }

    private void scheduleServerThreadStartup(SettingsHotloadWatch settingsWatch) {
        if (scheduler.isFolia() && IrisStartupValidation.isReady()) {
            scheduler.runOnServerThreadLater(worlds::reconcile, 1);
        }

        scheduler.runOnServerThread(() -> {
            worlds.verifyPublishedWorlds();
            scheduler.runAsync(this::startMetrics);
            scheduler.repeatAsync(settingsWatch::checkConfigHotload, SETTINGS_HOTLOAD_INTERVAL_TICKS);
            scheduler.runOnServerThread(session.placeholders()::attach);
            if (IrisStartupValidation.isReady()) {
                scheduler.runAsyncLater(worlds::runPostStartupDatapackTasks, POST_STARTUP_DATAPACK_DELAY_TICKS);
                autoStartStudio();
            }
            if (!scheduler.isFolia() && IrisStartupValidation.isReady()) {
                worlds.reconcile();
            }
            IrisToolbelt.retainMantleDataForSlice(String.class.getCanonicalName());
            // The mantle stores block values as NativeBlockState, so a BlockData retention can never
            // match a slice type; the block-state slice is deliberately never retainable (regenerable, huge).
            IrisToolbelt.retainMantleDataForSlice(TreeBlockMaterial.class.getCanonicalName());
        });
    }

    private void startMetrics() {
        if (settings.get().getGeneral().isMetrics()) {
            Bindings.setupBstats(plugin);
        }
    }

    private void autoStartStudio() {
        if (!settings.get().getStudio().isAutoStartDefaultStudio()) {
            return;
        }
        Iris.debug("Starting up auto Studio!");
        try {
            Player r = new KList<>(plugin.getServer().getOnlinePlayers()).getRandom();
            session.service(StudioService.class).open(r != null ? new VolmitSender(r, plugin.getTag()) : IrisConsole.getSender(), 1337, settings.get().getGenerator().getDefaultWorldType(), (w) -> {
                scheduler.runOnServerThread(() -> {
                    final Location spawn = w.getSpawnLocation();
                    for (Player i : plugin.getServer().getOnlinePlayers()) {
                        final Runnable playerTask = () -> {
                            i.setGameMode(GameMode.SPECTATOR);
                            BukkitPlatform.teleportAsync(i, spawn);
                        };
                        if (!scheduler.runEntity(i, playerTask)) {
                            playerTask.run();
                        }
                    }
                });
            });
        } catch (IrisException e) {
            IrisLogging.reportError(e);
        }
    }

    private void refuseUnsupportedServer() {
        Throwable bindFailure = INMS.bindFailure();
        IllegalStateException failure = new IllegalStateException("Iris cannot start: " + (bindFailure == null
                ? "no NMS binding is available for this server version."
                : bindFailure.getMessage()), bindFailure);
        if (FailedEnableLock.engage(failure, FailedEnableLock.irisWorldsPresent(), worlds.startupWorldsCreated())) {
            session.lifecycle().markEnableFailed();
            return;
        }
        Iris.error(failure.getMessage());
        // Deferred one tick: disablePlugin from inside onEnable re-enters onDisable
        // synchronously and the loader then continues registering the half-enabled plugin.
        scheduler.runOnServerThreadLater(() -> Bukkit.getPluginManager().disablePlugin(plugin), 1);
    }

    private static void reportLockedRuntime() {
        String denial = IrisStartupValidation.denialReason().orElse(null);
        if (denial == null) {
            return;
        }
        for (String line : RuntimeLockNotice.compose(denial, FailedEnableLock.irisWorldsPresent())) {
            Iris.error(line);
        }
    }

    private static void restoreAttachSignal() {
        try {
            if (AttachSignal.restoreJvmHandler()) {
                Iris.info("Restored the JVM SIGQUIT handler that the server console replaced");
            }
        } catch (RuntimeException failure) {
            IrisErrorReports.report("Could not restore the JVM SIGQUIT handler; the Iris agent may fail to attach.", failure);
        }
    }

    private static void printDiagnostics() {
        DiagnosticsReport.sections(IrisWorldGeneratorResolver::awaitsExternalContent)
                .forEach(section -> section.report().consoleLines().forEach(IrisLogging::notice));
    }

    private static DebugDumpContributor.Report captureDebugReport() {
        String language = IrisLanguage.debugReport();
        String diagnostics = DiagnosticsReport.plainText(IrisWorldGeneratorResolver::awaitsExternalContent);
        return () -> IrisSafeguard.debugReport() + "\n" + language + "\n" + diagnostics;
    }
}
