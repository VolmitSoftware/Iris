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

package art.arcane.iris;

import art.arcane.iris.pack.PackValidation;
import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.iris.platform.generation.EngineBukkitOps;
import art.arcane.iris.spi.CleanupFailures;
import art.arcane.iris.spi.FailurePropagation;
import java.util.function.Supplier;
import art.arcane.iris.api.terrain.IrisTerrainService;
import art.arcane.iris.command.CommandService;
import art.arcane.iris.command.CommandStudio;
import art.arcane.iris.command.CommandPregen;
import art.arcane.iris.command.CommandObject;
import art.arcane.iris.command.CommandStructure;
import art.arcane.iris.command.CommandJigsaw;
import art.arcane.iris.command.CommandJigsawAdopt;
import art.arcane.iris.command.CommandWhat;
import art.arcane.iris.command.CommandEdit;
import art.arcane.iris.command.CommandDeveloper;
import art.arcane.iris.command.CommandPack;
import art.arcane.iris.command.CommandFind;
import art.arcane.iris.command.CommandDatapack;
import art.arcane.iris.command.CommandDebug;
import art.arcane.iris.command.CommandIris;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.configuration.SettingsHotloadWatch;
import art.arcane.iris.diagnostics.BuildChannel;
import art.arcane.iris.diagnostics.DiagnosticsReport;
import art.arcane.iris.diagnostics.LogFilterService;
import art.arcane.iris.diagnostics.splash.IrisSplashComposer;
import art.arcane.iris.diagnostics.splash.IrisSplashPackScanner;
import art.arcane.iris.pack.DefaultPackBootstrapProvisioner;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.generation.runtime.BlockEditAccess;
import art.arcane.iris.generation.runtime.EngineComponentCleanup;
import art.arcane.iris.generation.runtime.EngineEffectsProvider;
import art.arcane.iris.generation.runtime.EnginePanic;
import art.arcane.iris.generation.runtime.EnginePlatformHooks;
import art.arcane.iris.generation.runtime.EngineWorldManagerProvider;
import art.arcane.iris.generation.runtime.GlobalCacheService;
import art.arcane.iris.generation.runtime.IrisEngineEffects;
import art.arcane.iris.generation.runtime.IrisEngineService;
import art.arcane.iris.generation.runtime.IrisWorldManager;
import art.arcane.iris.generation.cache.PreservationRegistry;
import art.arcane.iris.generation.runtime.PreservationService;
import art.arcane.iris.generation.simd.SimdSupport;
import art.arcane.iris.integration.ExternalDataService;
import art.arcane.iris.integration.IrisIntegrationService;
import art.arcane.iris.integration.IrisPapiInstaller;
import art.arcane.iris.integration.IrisPapiListener;
import art.arcane.iris.integration.IrisPapiState;
import art.arcane.iris.integration.MultiverseCoreLink;
import art.arcane.iris.integration.MultiverseService;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.localization.ChatReport;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.pack.datapack.BukkitDatapackServices;
import art.arcane.iris.pack.datapack.DatapackIngestService.StartupValidationOutcome;
import art.arcane.iris.pack.datapack.DatapackServices;
import art.arcane.iris.pack.datapack.DatapackStructureScopeService;
import art.arcane.iris.pack.validation.IrisCompat;
import art.arcane.iris.platform.agent.Agent;
import art.arcane.iris.platform.agent.AttachSignal;
import art.arcane.iris.platform.bootstrap.Bindings;
import art.arcane.iris.platform.bootstrap.ServerProperties;
import art.arcane.iris.platform.bootstrap.SlimJar;
import art.arcane.iris.platform.bukkit.BoardService;
import art.arcane.iris.platform.bukkit.BukkitIrisSplash;
import art.arcane.iris.platform.bukkit.BukkitBiomeWriter;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.BukkitRegistries;
import art.arcane.iris.platform.bukkit.BukkitScheduler;
import art.arcane.iris.platform.bukkit.BukkitStructureHooks;
import art.arcane.iris.platform.bukkit.BukkitServerRestart;
import art.arcane.iris.platform.bukkit.BukkitServerTimeouts;
import art.arcane.iris.platform.bukkit.api.IrisApiEventService;
import art.arcane.iris.platform.bukkit.api.BukkitTerrainService;
import art.arcane.iris.platform.bukkit.chunk.ChunkTickets;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.platform.bukkit.nms.NmsBindingSelection;
import art.arcane.iris.platform.bukkit.plugin.IrisService;
import art.arcane.iris.platform.bukkit.plugin.VolmitPlugin;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.world.GeneratedWorlds;
import art.arcane.iris.world.WorldEvacuation;
import art.arcane.iris.world.pregen.HybridPregenMethods;
import art.arcane.iris.world.pregen.PregenCaches;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.platform.protocol.IrisProtocolService;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.studio.StudioProjects;
import art.arcane.iris.studio.StudioService;
import art.arcane.iris.studio.edit.EditService;
import art.arcane.iris.studio.jigsaw.JigsawStudioMenuController;
import art.arcane.iris.studio.jigsaw.JigsawStudioService;
import art.arcane.iris.studio.object.ObjectService;
import art.arcane.iris.studio.object.ObjectStudioSaveService;
import art.arcane.iris.studio.view.BukkitGuiHost;
import art.arcane.iris.studio.view.GuiHost;
import art.arcane.iris.studio.view.PregeneratorJob;
import art.arcane.iris.studio.wand.WandService;
import art.arcane.iris.update.IrisUpdateNotifier;
import art.arcane.iris.world.BukkitWorldReconciler;
import art.arcane.iris.world.IrisStartupAdmissionListener;
import art.arcane.iris.world.IrisStartupValidation;
import art.arcane.iris.world.IrisToolbelt;
import art.arcane.iris.world.IrisWorldGeneratorResolver;
import art.arcane.iris.world.PendingWorldDeleteQueue;
import art.arcane.iris.world.PendingWorldReplacementManager;
import art.arcane.iris.world.entity.EntityRiseService;
import art.arcane.iris.world.lifecycle.IrisRuntimeStatics;
import art.arcane.iris.world.runtime.WorldRuntimeControlAccess;
import art.arcane.iris.world.runtime.WorldRuntimeControlService;
import art.arcane.iris.world.lifecycle.ManagedWorldLoader;
import art.arcane.iris.world.lifecycle.MissingWorldStorageLog;
import art.arcane.iris.world.lifecycle.PaperLibBootstrap;
import art.arcane.iris.world.runtime.BukkitEnginePlatformHooks;
import art.arcane.iris.world.runtime.WorldDeletionQueue;
import art.arcane.iris.world.safeguard.IrisSafeguard;
import art.arcane.iris.world.safeguard.RuntimeLockNotice;
import art.arcane.iris.world.task.LiveScheduler;
import art.arcane.iris.world.task.RegionScheduler;
import art.arcane.iris.RuntimeLifecycle.TeardownStage;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.iris.world.tree.TreeFellerService;
import art.arcane.iris.world.tree.TreeService;
import art.arcane.volmlib.util.diagnostics.DebugDumpContributor;
import art.arcane.volmlib.integration.ReloadAware;
import art.arcane.volmlib.nativelib.terrain.ServerShutdownBoundary;
import art.arcane.volmlib.util.bukkit.papi.PlaceholderRegistration;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.diagnostics.BukkitDebugDump;
import art.arcane.volmlib.util.director.help.DirectorMiniMenu;
import art.arcane.volmlib.util.exceptions.IrisException;
import art.arcane.volmlib.util.function.NastyRunnable;
import art.arcane.volmlib.util.hud.HudActionBar;
import art.arcane.volmlib.util.hud.HudBossBarLane;
import art.arcane.volmlib.util.io.IO;
import art.arcane.volmlib.util.io.InstanceState;
import art.arcane.volmlib.util.localization.BukkitLanguageSwitcher;
import art.arcane.volmlib.util.math.M;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.plugin.ComponentLog;
import art.arcane.iris.spi.TaskBoundary;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.plugin.IllegalPluginAccessException;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import art.arcane.iris.world.ServerShutdownState;
import art.arcane.iris.platform.generation.BukkitChunkGeneratorFactory;

public final class IrisRuntime implements IrisPluginRuntime {
    private static final long SERVER_SHUTDOWN_BOUNDARY_TIMEOUT_SECONDS = 300L;
    static final PrintStream SHUTDOWN_ERRORS = new PrintStream(new FileOutputStream(FileDescriptor.err), true);
    private static final long SERVER_STOP_PREGEN_TIMEOUT_MILLIS = 30000L;

    static {
        System.setProperty("iris.cache.fast", "true");
    }

    private static Thread shutdownHook;
    static {
        try {
            InstanceState.updateInstanceId();
        } catch (Exception ex) {
            IrisLogging.reportError("Failed to update the Iris instance id.", ex);
        }
    }

    private static final Object TEARDOWN_LOCK = new Object();
    private final RuntimeLifecycle lifecycle = new RuntimeLifecycle();
    private volatile PlaceholderRegistration papiRegistration;
    private volatile IrisPapiListener papiListener;
    private volatile IrisPapiState papiState;
    private volatile boolean papiLifecycleActive;
    private KMap<Class<? extends IrisService>, IrisService> services;
    // Copy-on-write: mutated on the main thread during enable() and iterated by the JVM
    // shutdown-hook thread during teardown; a plain list would CME and abort the teardown.
    private final List<IrisService> enabledServices = new CopyOnWriteArrayList<>();
    private final List<PlatformChunkGenerator> deferredShutdownGenerators = new CopyOnWriteArrayList<>();
    private final Iris plugin;
    private final RegionScheduler scheduler;
    private final IrisWorldGeneratorResolver generatorResolver;
    private final BukkitWorldReconciler worldReconciler;
    private final PendingWorldDeleteQueue pendingWorldDeletes;
    private final PendingWorldReplacementManager pendingWorldReplacements;
    private final DatapackServices datapacks;
    private final ServerShutdownState serverShutdown = ServerShutdownState.fromNativeBinding();
    private final Supplier<IrisSettings> settings = IrisSettings::get;
    private BukkitLanguageSwitcher languageSwitcher;
    private IrisUpdateNotifier updateNotifier;
    private BukkitDebugDump debugDump;
    private volatile SettingsHotloadWatch settingsHotloadWatch;
    private volatile ServerShutdownBoundary serverShutdownBoundary;
    private boolean shutdownProtectionInitialized;
    private ChunkTickets tickets;
    private volatile StudioService openedStudio;
    private final GeneratedWorlds worlds = new GeneratedWorlds(() -> openedStudio);
    private final WorldEvacuation evacuation;
    private final Supplier<INMSBinding> nativeBinding = INMS::get;

    IrisRuntime(Iris plugin) {
        this(plugin, LiveScheduler.get());
    }

    IrisRuntime(Iris plugin, RegionScheduler scheduler) {
        this.plugin = plugin;
        this.scheduler = scheduler;
        evacuation = new WorldEvacuation(scheduler, serverShutdown);
        datapacks = BukkitDatapackServices.create(scheduler);
        generatorResolver = new IrisWorldGeneratorResolver(plugin, scheduler, settings, IrisPlatforms.live(),
                PackValidation.LIVE);
        worldReconciler = new BukkitWorldReconciler(generatorResolver, datapacks.restart());
        pendingWorldDeletes = new PendingWorldDeleteQueue(plugin);
        pendingWorldReplacements = new PendingWorldReplacementManager(
                plugin, scheduler, datapacks.installer(), datapacks.restart());
    }

    public static IrisRuntime require() {
        IrisRuntime runtime = current();
        if (runtime == null) {
            throw new IllegalStateException("Iris is disabled; its runtime is unavailable");
        }
        return runtime;
    }

    static boolean isServerStopTeardownDeferred() {
        IrisRuntime runtime = current();
        return runtime != null && runtime.lifecycle.serverStopDeferred();
    }

    private static IrisRuntime current() {
        Iris plugin = Iris.instance;
        return plugin == null ? null : (IrisRuntime) plugin.runtime();
    }

    @Override
    public void initialize() {
        Iris.instance = plugin;
        BukkitPlatform.hostPlugin(plugin);
        BukkitPlatform.hostConsoleSender(IrisConsole::getSender);
        BukkitPlatform.hostBridge(new BukkitPlatform.HostBridge(
                IrisConsole::bridgeLog,
                IrisConsole::msg,
                IrisErrorReports::report,
                IrisErrorReports::report,
                (event) -> callEvent((Event) event),
                plugin::getDataFolder,
                plugin::getDataFile,
                plugin::getJarFile,
                () -> IrisVersions.irisVersion(VolmitPlugin.versionOf(plugin)),
                IrisVersions::minecraftVersion,
                new BukkitChunkGeneratorFactory(plugin, scheduler)));
        SlimJar.load();
        INMS.install(NmsBindingSelection::select);
        restoreAttachSignal();
    }

    private List<IrisService> createOrderedServices() {
        // Explicit, ordered service list: the previous reflective jar scan gave hash-ordered
        // enable/disable and paid a full-jar class sweep at boot. Infrastructure first,
        // engine/world services next, commands last.
        PreservationService preservation = new PreservationService();
        ExternalDataService externalData = new ExternalDataService();
        StudioService studio = new StudioService(settings, datapacks, serverShutdown, externalData, worlds, evacuation, nativeBinding);
        openedStudio = studio;
        IrisEngineService engines = new IrisEngineService(settings, preservation, worlds);
        ObjectService objects = new ObjectService(scheduler, externalData);
        BoardService board = new BoardService(settings, worlds);
        return List.of(
                preservation,
                new GlobalCacheService(settings, worlds),
                new LogFilterService(),
                externalData,
                new EditService(),
                objects,
                new ObjectStudioSaveService(),
                new JigsawStudioService(JigsawStudioMenuController::new, scheduler, plugin),
                studio,
                new DatapackStructureScopeService(datapacks.ingest(), worlds, nativeBinding),
                engines,
                new BukkitTerrainService(settings),
                new TreeService(scheduler, externalData, worlds),
                new TreeFellerService(settings),
                new EntityRiseService(),
                new WandService(),
                board,
                new IrisIntegrationService(plugin, scheduler, engines),
                new MultiverseService(plugin, worlds),
                new IrisProtocolService(plugin, scheduler, preservation, worlds),
                new IrisApiEventService(),
                new CommandService(settings, createCommandTree(objects, studio, board, externalData, engines, worlds), plugin)
        );
    }

    private CommandIris createCommandTree(ObjectService objects, StudioService studio, BoardService board,
                                          ExternalDataService externalData, IrisEngineService engines, GeneratedWorlds worlds) {
        return new CommandIris(new CommandIris.Subcommands(
                new CommandStudio(studio, board, scheduler, settings, new CommandEdit(studio), worlds),
                new CommandPregen(),
                new CommandObject(studio, objects, externalData, scheduler, plugin),
                new CommandStructure(scheduler, objects, externalData, worlds),
                new CommandJigsaw(studio, scheduler, new CommandJigsawAdopt(scheduler)),
                new CommandWhat(scheduler, worlds, nativeBinding),
                new CommandEdit(studio),
                new CommandDeveloper(engines, datapacks.installer(), scheduler, worlds, plugin),
                new CommandPack(PackValidation.LIVE, studio, worlds, plugin),
                new CommandFind(datapacks.ingest(), scheduler, new EngineBukkitOps(scheduler)),
                new CommandDatapack(datapacks.ingest(), scheduler),
                new CommandDebug(settings, plugin)
        ), studio, datapacks, scheduler, settings, worlds, evacuation);
    }

    /** Publishes the services core reaches through its own interfaces rather than the service classes. */
    private void registerServicePorts() {
        BukkitDatapackServices.register(datapacks);
        IrisServices.register(BlockEditAccess.class, services.get(EditService.class));
        IrisServices.register(PreservationRegistry.class, services.get(PreservationService.class));
        IrisServices.register(StudioProjects.class, services.get(StudioService.class));
        IrisServices.register(PregenCaches.class, services.get(GlobalCacheService.class));
        IrisServices.register(IrisToolbelt.PregenMethods.class, new HybridPregenMethods(serverShutdown, nativeBinding));
        IrisServices.register(WorldRuntimeControlAccess.class, (WorldRuntimeControlAccess) WorldRuntimeControlService::get);
    }

    private void applyServerConfiguration() {
        new BukkitServerTimeouts(settings, IrisPlatforms.live()).apply();
        datapacks.installer().installAtStartup();
    }

    private <T extends IrisService> T enabledService(Class<T> type) {
        KMap<Class<? extends IrisService>, IrisService> enabled = services;
        return enabled == null ? null : type.cast(enabled.get(type));
    }

    @SuppressWarnings("unchecked")
    static <T> T service(Class<T> c) {
        IrisRuntime runtime = current();
        if (runtime == null || runtime.services == null) {
            throw new IllegalStateException("Iris is disabled; " + c.getSimpleName() + " is unavailable");
        }
        return (T) runtime.services.get(c);
    }

    static void callEvent(Event e) {
        Runnable dispatcher = () -> {
            try {
                Bukkit.getPluginManager().callEvent(e);
            } catch (Throwable ex) {
                IrisLogging.reportError("Event dispatch failed for \"" + e.getEventName() + "\".", ex);
                throw FailurePropagation.unchecked(ex, IllegalStateException::new);
            }
        };
        if (!e.isAsynchronous()) {
            Scheduler.runOnServerThread(dispatcher);
        } else {
            dispatcher.run();
        }
    }

    static boolean isConcreteImplementation(Class<?> candidate, Class<?> requiredType) {
        int modifiers = candidate.getModifiers();
        return requiredType.isAssignableFrom(candidate)
                && !candidate.isInterface()
                && !Modifier.isAbstract(modifiers);
    }

    static void later(NastyRunnable object) {
        try {
            Scheduler.runAsyncLater(() -> {
                try {
                    object.run();
                } catch (Throwable e) {
                    TaskBoundary.report("Deferred Iris task failed.", e);
                }
            }, RNG.r.i(100, 1200));
        } catch (IllegalPluginAccessException ex) {
            Iris.verbose("Skipping deferred task registration because plugin access is unavailable: "
                    + ex.getClass().getSimpleName()
                    + (ex.getMessage() == null ? "" : " - " + ex.getMessage()));
        }
    }

    static void dump() {
        try {
            File fi = Iris.instance.getDataFile("dump", "td-" + new java.sql.Date(M.ms()) + ".txt");
            FileOutputStream fos = new FileOutputStream(fi);
            Map<Thread, StackTraceElement[]> f = Thread.getAllStackTraces();
            PrintWriter pw = new PrintWriter(fos);
            for (Thread i : f.keySet()) {
                pw.println("========================================");
                pw.println("Thread: '" + i.getName() + "' ID: " + i.threadId() + " STATUS: " + i.getState().name());

                for (StackTraceElement j : f.get(i)) {
                    pw.println("    @ " + j.toString());
                }

                pw.println("========================================");
                pw.println();
                pw.println();
            }
            pw.println("[%%__USER__%%,%%__RESOURCE__%%,%%__PRODUCT__%%,%%__BUILTBYBIT__%%]");

            pw.close();
            Iris.info("DUMPED! See " + fi.getAbsolutePath());
        } catch (Exception e) {
            IrisLogging.reportError("Failed to write the Iris thread dump.", e);
        }
    }

    static void panic() {
        EnginePanic.panic();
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

    private void enable() {
        EnableTimings timings = new EnableTimings();
        lifecycle.beginRuntimeCycle();
        deferredShutdownGenerators.clear();
        MultiBurst.burst.reopen();
        MultiBurst.hydrology.reopen();
        MultiBurst.ioBurst.reopen();
        IrisLanguage.initialize();
        debugDump = BukkitDebugDump.create(plugin, new BukkitDebugDump.Options(
                () -> true,
                IrisRuntime::captureDebugReport));
        languageSwitcher = BukkitLanguageSwitcher.register(plugin, IrisLanguage.selections(),
                new BukkitLanguageSwitcher.Options("iris", "iris.all",
                        DirectorMiniMenu.Theme.irisGreen(), IrisLanguage.directorResolver(), IrisLanguage.editorOptions(),
                        null, IrisLanguage::checkUpstream, IrisLanguage::metaName));
        updateNotifier = new IrisUpdateNotifier(plugin, settings);
        PaperLibBootstrap.install();
        SimdSupport.install();
        timings.mark("bootstrap");
        services = new KMap<>();
        BukkitPlatform.hostHud(new HudActionBar(plugin), new HudBossBarLane());
        List<IrisService> orderedServices = createOrderedServices();
        for (IrisService i : orderedServices) {
            Class<? extends IrisService> serviceType = i.getClass().asSubclass(IrisService.class);
            services.put(serviceType, i);
            IrisServices.register(serviceType, i);
        }
        registerServicePorts();
        IrisCompat compat = IrisCompat.configured(plugin.getDataFile("compat.json"));
        IrisServices.register(IrisCompat.class, compat);
        timings.mark("services");
        applyServerConfiguration();
        timings.mark("serverConfig");
        StartupValidationOutcome datapackValidation = datapacks.ingest().validateOnStartup();
        timings.mark("datapacks");
        IrisSafeguard.execute();
        timings.mark("safeguard");
        IrisConsole.getSender().setTag(IrisConsole.logPrefix());
        // A cosmetic banner must never abort the bootstrap.
        Scheduler.attempt(this::splash);
        IrisSafeguard.printReports();
        IrisSafeguard.printFooter();
        // Paper's bootstrap runs before any plugin logger exists, so orphan-storage warnings raised there
        // never reach logs/latest.log. Replay them once now that the platform log is up.
        MissingWorldStorageLog.replayToPlatformLog();
        timings.mark("splash");
        tickets = new ChunkTickets();
        MultiverseCoreLink multiverseCoreLink = new MultiverseCoreLink();
        IrisServices.register(MultiverseCoreLink.class, multiverseCoreLink);
        IrisServices.register(EngineComponentCleanup.class, (EngineComponentCleanup) BukkitPlatform::unregisterListener);
        IrisServices.register(EngineEffectsProvider.class, (EngineEffectsProvider) IrisEngineEffects::new);
        IrisServices.register(EnginePlatformHooks.class, new BukkitEnginePlatformHooks(scheduler,
                (ExternalDataService) services.get(ExternalDataService.class), datapacks.ingest(), datapacks.installer(), worlds, nativeBinding));
        IrisServices.register(EngineWorldManagerProvider.class,
                (EngineWorldManagerProvider) engine -> new IrisWorldManager(engine, scheduler, worlds));
        IrisServices.register(WorldDeletionQueue.class, pendingWorldDeletes);
        IrisServices.register(ManagedWorldLoader.class, (ManagedWorldLoader) this::loadManagedWorld);
        SettingsHotloadWatch watch = new SettingsHotloadWatch(plugin.getDataFile("iris.json"));
        settingsHotloadWatch = watch;
        StudioService.gateDownloadsOnStaleTempCleanup(MultiBurst.ioBurst.completeValueAsync(() -> {
            IO.delete(getTemp());
            return null;
        }));
        timings.mark("tempSweep");
        // One throwing service must not abort the bootstrap: the steps after this loop
        // (listeners, shutdown hook, replacement journals) are the safety-critical ones.
        // Only services that actually enabled get listeners and a later onDisable.
        enabledServices.clear();
        for (IrisService service : orderedServices) {
            long serviceStartedAt = System.nanoTime();
            try {
                service.onEnable();
                enabledServices.add(service);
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
        for (IrisService service : enabledServices) {
            TaskBoundary.run("Failed to register listener for " + service.getClass().getSimpleName() + ".",
                    () -> plugin.registerListener(service));
        }
        timings.mark("serviceEnable");
        if (datapackValidation == StartupValidationOutcome.READY) {
            enabledService(ExternalDataService.class).setContentChangeListener(generatorResolver::requestExternalContentRefresh);
            generatorResolver.validateAllPacks();
        }
        timings.mark("packValidation");
        addShutdownHook();
        pendingWorldReplacements.processPendingStartupReplacements();
        pendingWorldDeletes.processPendingStartupWorldDeletes();

        if (scheduler.isFolia() && IrisStartupValidation.isReady()) {
            scheduler.runOnServerThreadLater(this::reconcileStartupWorlds, 1);
        }

        scheduler.runOnServerThread(() -> {
            pendingWorldReplacements.captureVanillaLevelContext();
            pendingWorldReplacements.verifyLoadedPublishedWorlds();
            scheduler.runAsync(this::bstats);
            scheduler.repeatAsync(watch::checkConfigHotload, 10);
            scheduler.runOnServerThread(this::setupPapi);
            if (IrisStartupValidation.isReady()) {
                scheduler.runAsyncLater(datapacks.ingest()::runPostStartupTasks, 60);
                autoStartStudio();
            }
            if (!scheduler.isFolia() && IrisStartupValidation.isReady()) {
                reconcileStartupWorlds();
            }
            IrisToolbelt.retainMantleDataForSlice(String.class.getCanonicalName());
            // The mantle stores block values as NativeBlockState, so a BlockData retention can never
            // match a slice type; the block-state slice is deliberately never retainable (regenerable, huge).
            IrisToolbelt.retainMantleDataForSlice(TreeBlockMaterial.class.getCanonicalName());
        });
        timings.mark("startupTasks");
        IrisLanguage.checkUpstream();
        timings.report();
        if (BuildChannel.current().isDevelopment()) {
            Scheduler.attempt(IrisRuntime::printDiagnostics);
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

    private static final class EnableTimings {
        private static final long REPORTED_PHASE_MIN_MS = 100;
        private static final long SLOW_SERVICE_MIN_MS = 1000;

        private final long startedAt = System.nanoTime();
        private final Map<String, Long> phaseMillis = new LinkedHashMap<>();
        private final Map<String, Long> serviceMillis = new LinkedHashMap<>();
        private long lastMark = startedAt;

        private void mark(String phase) {
            long now = System.nanoTime();
            phaseMillis.put(phase, TimeUnit.NANOSECONDS.toMillis(now - lastMark));
            lastMark = now;
        }

        private void markService(String service, long serviceStartedAt) {
            serviceMillis.put(service, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - serviceStartedAt));
        }

        private void report() {
            String total = seconds(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
            ChatReport.Builder report = ChatReport.of(ChatReport.Tone.SUCCESS, "Enabled in " + total).unlimited();
            slowestFirst(phaseMillis, REPORTED_PHASE_MIN_MS)
                    .forEach(phase -> report.entry(titleCase(phase.getKey()), seconds(phase.getValue())));
            String slowServices = slowestFirst(serviceMillis, SLOW_SERVICE_MIN_MS).stream()
                    .map(service -> service.getKey() + " " + seconds(service.getValue()))
                    .collect(Collectors.joining(", "));
            if (!slowServices.isEmpty()) {
                report.entry("Slow Services", slowServices);
            }
            report.build().consoleLines().forEach(IrisLogging::notice);
        }

        private static List<Map.Entry<String, Long>> slowestFirst(Map<String, Long> millisByName, long minimumMillis) {
            return millisByName.entrySet().stream()
                    .filter(entry -> entry.getValue() >= minimumMillis)
                    .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                    .toList();
        }

        private static String titleCase(String camelCaseName) {
            String spaced = camelCaseName.replaceAll("(?<=[a-z])(?=[A-Z])", " ");
            return Arrays.stream(spaced.split(" "))
                    .map(word -> word.isEmpty() ? word : Character.toUpperCase(word.charAt(0)) + word.substring(1))
                    .collect(Collectors.joining(" "));
        }

        private static String seconds(long millis) {
            return String.format(Locale.ROOT, "%.1fs", millis / 1000.0);
        }
    }

    private File getTemp() {
        return plugin.getDataFolder("cache", "temp");
    }

    private void reconcileStartupWorlds() {
        generatorResolver.startupWorldsReady().whenComplete((ignored, failure) -> {
            if (failure != null) {
                IrisLogging.reportError("Could not resume Iris startup world reconciliation.", failure);
                return;
            }
            scheduler.runOnServerThread(() -> worldReconciler.checkForBukkitWorlds(s -> true));
        });
    }

    private void addShutdownHook() {
        removeShutdownHook();
        serverShutdownBoundary = INMS.isBound() ? nativeBinding.get().createServerShutdownBoundary() : null;
        shutdownHook = new Thread(this::runShutdownHook, "Iris-ShutdownHook");
        try {
            Runtime.getRuntime().addShutdownHook(shutdownHook);
        } catch (IllegalStateException ex) {
            Iris.debug("Skipping shutdown hook registration because JVM shutdown is already in progress.");
        }
    }

    /**
     * The static-field guard in addShutdownHook is dead across a plugin reload (fresh
     * classloader, fresh static), so onDisable must deregister the hook explicitly or each
     * reload stacks another hook pinning the previous plugin classloader for the JVM's life.
     */
    private void removeShutdownHook() {
        Thread hook = shutdownHook;
        shutdownHook = null;
        if (hook == null) {
            return;
        }
        try {
            Runtime.getRuntime().removeShutdownHook(hook);
        } catch (IllegalStateException ignored) {
            Iris.debug("Skipping shutdown hook removal because JVM shutdown is already in progress.");
        }
    }

    public BukkitWorldReconciler worldReconciler() {
        return worldReconciler;
    }

    /**
     * The load every integration goes through. {@code /iris load} and the Multiverse guard both land here,
     * so a world loaded from outside Iris still gets the keyed creator, the pack's environment and the
     * bukkit.yml reconciliation that make it an Iris world rather than a vanilla one under the same name.
     */
    private CompletableFuture<ManagedWorldLoader.ManagedWorldLoad> loadManagedWorld(String configuredWorldName) {
        return worldReconciler.loadWorld(ServerProperties.BUKKIT_YML, configuredWorldName)
                .thenApply(this::managedWorldLoadResult);
    }

    private ManagedWorldLoader.ManagedWorldLoad managedWorldLoadResult(BukkitWorldReconciler.LoadResult result) {
        if (!result.succeeded() && result.failure() != null) {
            IrisLogging.reportError("Could not explicitly load Iris world " + result.worldKey() + ": " + result.message(), result.failure());
        }
        return new ManagedWorldLoader.ManagedWorldLoad(result.succeeded(), result.message());
    }

    public PendingWorldReplacementManager pendingWorldReplacements() {
        return pendingWorldReplacements;
    }

    public BukkitDebugDump debugDump() {
        return debugDump;
    }

    public ChunkTickets tickets() {
        return tickets;
    }

    private void autoStartStudio() {
        if (settings.get().getStudio().isAutoStartDefaultStudio()) {
            Iris.debug("Starting up auto Studio!");
            try {
                Player r = new KList<>(plugin.getServer().getOnlinePlayers()).getRandom();
                enabledService(StudioService.class).open(r != null ? new VolmitSender(r, plugin.getTag()) : IrisConsole.getSender(), 1337, settings.get().getGenerator().getDefaultWorldType(), (w) -> {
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
    }

    @Override
    public void onEnable() {
        lifecycle.beginEnable();
        shutdownProtectionInitialized = false;
        IrisStartupValidation.begin();
        Bukkit.getPluginManager().registerEvents(new IrisStartupAdmissionListener(), plugin);
        try {
            generatorResolver.refusals().attach(plugin);
            IrisPlatforms.bind(new BukkitPlatform(new BukkitRegistries(), new BukkitScheduler(), new BukkitStructureHooks(), new BukkitBiomeWriter()));
            Bukkit.getPluginManager().registerEvents(pendingWorldReplacements, plugin);
            pendingWorldReplacements.registerPlatformEntryListener();
            if (!INMS.isBound()) {
                refuseUnsupportedServer();
                return;
            }
            initializeShutdownProtection();
            enable();
        } catch (Throwable failure) {
            lifecycle.markEnableFailed();
            if (!FailedEnableLock.engage(failure, FailedEnableLock.irisWorldsPresent(),
                    generatorResolver.refusals().startupWorldsCreated())) {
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
        papiLifecycleActive = true;
        setupPapi();
        reportLockedRuntime();
    }

    private void initializeShutdownProtection() {
        if (!nativeBinding.get().supportsIrisWorldGeneration()) {
            return;
        }
        if (!Agent.install()) {
            throw new IllegalStateException("Iris Java agent is unavailable; shutdown protection cannot be installed.");
        }
        nativeBinding.get().initializeLifecycle(plugin.getClass().getClassLoader());
        shutdownProtectionInitialized = true;
    }

    private void refuseUnsupportedServer() {
        Throwable bindFailure = INMS.bindFailure();
        IllegalStateException failure = new IllegalStateException("Iris cannot start: " + (bindFailure == null
                ? "no NMS binding is available for this server version."
                : bindFailure.getMessage()), bindFailure);
        if (FailedEnableLock.engage(failure, FailedEnableLock.irisWorldsPresent(),
                generatorResolver.refusals().startupWorldsCreated())) {
            lifecycle.markEnableFailed();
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

    @Override
    public void selectLanguage(CommandSender sender, String[] arguments) {
        BukkitLanguageSwitcher current = languageSwitcher;
        if (current != null) {
            current.command(sender, arguments);
        }
    }

    @Override
    public List<String> completeLanguage(CommandSender sender, String[] arguments) {
        BukkitLanguageSwitcher current = languageSwitcher;
        return current == null ? List.of() : current.complete(sender, arguments);
    }

    @Override
    public void onDisable() {
        pendingWorldReplacements.awaitStagingForShutdown();
        GuiHost.shutdown();
        preservePendingBlockDrops();
        papiLifecycleActive = false;
        if (updateNotifier != null) {
            updateNotifier.close();
            updateNotifier = null;
        }
        if (debugDump != null) {
            debugDump.close();
            debugDump = null;
        }
        if (languageSwitcher != null) {
            languageSwitcher.close();
            languageSwitcher = null;
        }
        IrisLanguage.shutdown();
        teardownPapi();
        boolean deferToServerStop = FailedEnableLock.defersTeardownToServerStop(lifecycle.enableFailed(), serverShutdown.isStopping())
                && tryDeferPluginClassLoaderClose();
        boolean restartingAtStartupBoundary = lifecycle.restartingAtStartupBoundary();
        if (restartingAtStartupBoundary) {
            teardownRuntime("startup-boundary-restart", 30L);
        } else if (deferToServerStop) {
            quiesceRuntimeForServerShutdown("onDisable");
            startPostStopFinisher();
        } else {
            teardownRuntime("onDisable", 30L);
            removeShutdownHook();
        }
        if (BukkitPlatform.hasHud()) {
            BukkitPlatform.hudBar().shutdown();
            BukkitPlatform.hudLanes().shutdown();
        }
        SettingsHotloadWatch activeSettingsHotloadWatch = settingsHotloadWatch;
        settingsHotloadWatch = null;
        if (activeSettingsHotloadWatch != null) {
            activeSettingsHotloadWatch.close();
        }
        // super.onDisable() cancels plugin tasks and unregisters every listener.
        plugin.disablePlugin();
        if (!deferToServerStop || restartingAtStartupBoundary) {
            finishTerminalCleanup();
        }
    }

    @Override
    public CompletionStage<Void> commitReload(ReloadAware.PreUnloadReason reason) {
        preservePendingBlockDrops();
        papiLifecycleActive = false;
        teardownPapi();
        if (serverShutdown.isStopping() && tryDeferPluginClassLoaderClose()) {
            quiesceRuntimeForServerShutdown("pre-unload:" + reason);
            startPostStopFinisher();
            Iris.debug("Pre-unload hook deferred generator teardown until Paper closes its chunk schedulers.");
            return CompletableFuture.completedFuture(null);
        }
        if (lifecycle.hasReached(TeardownStage.GENERATORS_DRAINED)) {
            Iris.debug("Pre-unload hook skipped; Iris already drained.");
            return CompletableFuture.completedFuture(null);
        }
        Iris.debug("BileTools pre-unload hook fired (" + reason + "). Freezing all Iris worlds.");
        drainOnce("pre-unload:" + reason, 45L);
        return CompletableFuture.completedFuture(null);
    }

    private boolean tryDeferPluginClassLoaderClose() {
        if (!shutdownProtectionInitialized) {
            return false;
        }
        try {
            nativeBinding.get().deferPluginClassLoaderClose();
            return true;
        } catch (RuntimeException | LinkageError failure) {
            IrisLogging.reportError("Failed to retain the Iris plugin class loader; draining shutdown inline.", failure);
            return false;
        }
    }

    /**
     * Drains the world generators exactly once. Serialized against the JVM shutdown hook so a
     * second caller cannot rip the pools or services out from under an in-flight drain.
     */
    private void drainOnce(String reason, long timeoutSeconds) {
        synchronized (TEARDOWN_LOCK) {
            if (lifecycle.claim(TeardownStage.GENERATORS_DRAINED)) {
                drainWorldGenerators(reason, timeoutSeconds);
            }
        }
    }

    /**
     * Full teardown: generators, then services, then the shared pools and the service map.
     * Both onDisable and the JVM shutdown hook route through here; whichever runs second is a no-op.
     */
    private void teardownRuntime(String reason, long timeoutSeconds) {
        synchronized (TEARDOWN_LOCK) {
            if (lifecycle.claim(TeardownStage.GENERATORS_DRAINED)) {
                drainWorldGenerators(reason, timeoutSeconds);
            }

            if (lifecycle.teardownBlockedByUnfinishedDrain()) {
                return;
            }

            if (lifecycle.claim(TeardownStage.SERVICES_DISABLED) && services != null) {
                // Only services whose onEnable actually completed; disabling a service that
                // never initialized runs teardown against uninitialized state.
                for (IrisService service : enabledServices) {
                    try {
                        service.onDisable();
                    } catch (Throwable e) {
                        lifecycle.recordTeardownFailure();
                        IrisLogging.reportError("Failed to disable " + service.getClass().getSimpleName() + ".", e);
                    }
                }
            }

            if (!lifecycle.claim(TeardownStage.SHARED_RUNTIME_CLOSED)) {
                return;
            }

            CleanupFailures.report("Failed to close Iris generation workers.", MultiBurst.burst::close);
            CleanupFailures.report("Failed to close Iris hydrology workers.", MultiBurst.hydrology::close);
            CleanupFailures.report("Failed to close Iris I/O workers.", MultiBurst.ioBurst::close);
            IrisRuntimeStatics.reset();
            WorldRuntimeControlService.reset();
            datapacks.runtime().reset();
            releaseStatics();
        }
    }

    private void releaseStatics() {
        tickets = null;
        IrisConsole.releaseSender();
        Iris.instance = null;
    }

    private void quiesceRuntimeForServerShutdown(String reason) {
        lifecycle.deferToServerStop();
        JigsawStudioService jigsawStudioService = enabledService(JigsawStudioService.class);
        if (jigsawStudioService != null) {
            CleanupFailures.report("Failed to quiesce Jigsaw Studio before server shutdown.", jigsawStudioService::quiesceForServerShutdown);
        }
        StudioService studioService = enabledService(StudioService.class);
        if (studioService != null) {
            studioService.quiesceDownloadsForShutdown();
        }

        CleanupFailures.report("Failed to quiesce the Iris pregenerator before server shutdown.", () -> {
            if (scheduler.isFolia()) {
                PregeneratorJob.shutdownAndWait(SERVER_STOP_PREGEN_TIMEOUT_MILLIS);
            } else {
                List<World> worlds = Bukkit.getWorlds();
                PregeneratorJob.shutdownAndWait(SERVER_STOP_PREGEN_TIMEOUT_MILLIS, () -> {
                    for (World world : worlds) {
                        nativeBinding.get().pollChunkTask(world);
                    }
                });
            }
        });

        for (World world : Bukkit.getWorlds()) {
            PlatformChunkGenerator generator = worlds.access(world);
            if (generator == null) {
                continue;
            }
            worlds.beginMaintenance(world, reason, false);
            if (!deferredShutdownGenerators.contains(generator)) {
                deferredShutdownGenerators.add(generator);
            }
            generator.quiesceForServerShutdown();
        }
    }

    private void startPostStopFinisher() {
        if (!lifecycle.claimPostStopFinisher()) {
            return;
        }
        Thread finisher = new Thread(() -> finishRuntimeAfterServerShutdown("post-server-stop"),
                "Iris-PostStop-Finisher");
        finisher.setDaemon(false);
        finisher.start();
    }

    private void runShutdownHook() {
        if (lifecycle.restartingAtStartupBoundary()) {
            finishDeferredRuntimeTeardown("startup-boundary-restart-hook", 30L);
            return;
        }
        finishRuntimeAfterServerShutdown("shutdown-hook");
    }

    private void finishRuntimeAfterServerShutdown(String reason) {
        if (!awaitServerShutdownBoundary()) {
            SHUTDOWN_ERRORS.println("[Iris] The server did not reach its post-world-close boundary; retaining the runtime and plugin class loader until JVM exit.");
            return;
        }
        finishDeferredRuntimeTeardown(reason, 30L);
    }

    private boolean awaitServerShutdownBoundary() {
        ServerShutdownBoundary boundary = serverShutdownBoundary;
        if (boundary == null) {
            return false;
        }
        try {
            return boundary.await(
                    SERVER_SHUTDOWN_BOUNDARY_TIMEOUT_SECONDS,
                    TimeUnit.SECONDS
            );
        } catch (Throwable e) {
            SHUTDOWN_ERRORS.println("[Iris] Failed to await Paper's post-world-close shutdown boundary.");
            e.printStackTrace(SHUTDOWN_ERRORS);
            return false;
        }
    }

    private void finishDeferredRuntimeTeardown(String reason, long timeoutSeconds) {
        teardownRuntime(reason, timeoutSeconds);
        if (lifecycle.teardownBlockedByUnfinishedDrain()) {
            SHUTDOWN_ERRORS.println("[Iris] Runtime cleanup is incomplete; retaining services, pools and the plugin class loader until JVM exit.");
            return;
        }
        finishTerminalCleanup();
    }

    private void finishTerminalCleanup() {
        if (!lifecycle.claim(TeardownStage.TERMINAL_CLEANUP_DONE)) {
            return;
        }
        CleanupFailures.report("Failed to remove Iris world-generation hooks.", () -> {
            if (INMS.isBound()) {
                nativeBinding.get().uninjectBukkit();
            }
        });
        try {
            plugin.runPostShutdown();
        } catch (Throwable e) {
            lifecycle.recordTeardownFailure();
            IrisLogging.reportError("Failed to run Iris post-shutdown cleanup.", e);
        } finally {
            boolean activeResources = lifecycle.serverStopDeferred()
                    && (lifecycle.teardownFailed() || hasActiveShutdownResources());
            IrisPlatforms.unbind();
            BukkitPlatform.releaseHost();
            if (activeResources) {
                SHUTDOWN_ERRORS.println("[Iris] Owned background work has not completed cleanup; retaining the plugin class loader until JVM exit.");
            } else {
                try {
                    if (shutdownProtectionInitialized) {
                        nativeBinding.get().releasePluginClassLoaderClose();
                    } else {
                        SlimJar.closeNativeProviders();
                    }
                } catch (Throwable failure) {
                    SHUTDOWN_ERRORS.println("[Iris] Failed to release the plugin class loader after runtime cleanup.");
                    failure.printStackTrace(SHUTDOWN_ERRORS);
                }
            }
        }
    }

    private boolean hasActiveShutdownResources() {
        if (!MultiBurst.burst.isTerminated() || !MultiBurst.hydrology.isTerminated()
                || !MultiBurst.ioBurst.isTerminated()) {
            return true;
        }
        return services != null
                && services.get(PreservationService.class) instanceof PreservationService preservation
                && preservation.hasActiveResources();
    }

    private void preservePendingBlockDrops() {
        for (World world : Bukkit.getWorlds()) {
            PlatformChunkGenerator generator = worlds.access(world);
            if (generator != null && generator.getEngine() != null
                    && generator.getEngine().getWorldManager() instanceof IrisWorldManager manager) {
                manager.flushPendingBlockDropsAsync().whenComplete((ignored, failure) -> {
                    if (failure != null) {
                        IrisLogging.reportError("Failed to preserve pending block loot before Iris teardown.", failure);
                    }
                });
            }
        }
    }

    private void drainWorldGenerators(String reason, long timeoutSeconds) {
        List<World> irisWorlds = new ArrayList<>();
        List<PlatformChunkGenerator> generators = new ArrayList<>();
        if (lifecycle.serverStopDeferred()) {
            generators.addAll(deferredShutdownGenerators);
        } else {
            for (World world : Bukkit.getWorlds()) {
                PlatformChunkGenerator generator = worlds.access(world);
                if (generator != null) {
                    irisWorlds.add(world);
                    generators.add(generator);
                }
            }
        }
        if (generators.isEmpty()) {
            lifecycle.recordGeneratorDrain(true);
            Iris.debug("No Iris worlds to freeze.");
            return;
        }

        for (World world : irisWorlds) {
            worlds.beginMaintenance(world, reason, true);
        }

        Scheduler.attempt(PregeneratorJob::shutdownInstance);

        List<CompletableFuture<Void>> closes = new ArrayList<>();
        for (PlatformChunkGenerator generator : generators) {
            CleanupFailures.report(() -> closes.add(generator.closeAsync()));
        }

        if (closes.isEmpty()) return;

        try {
            CompletableFuture.allOf(closes.toArray(new CompletableFuture<?>[0]))
                    .get(timeoutSeconds, TimeUnit.SECONDS);
            boolean everyGeneratorClosed = closes.size() == generators.size();
            lifecycle.recordGeneratorDrain(everyGeneratorClosed);
            if (everyGeneratorClosed) {
                Iris.debug("All Iris chunk generators parked. Safe to unload.");
            }
        } catch (TimeoutException e) {
            IrisLogging.reportError("Iris generator drain timed out after " + timeoutSeconds + "s.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            IrisLogging.reportError("Iris generator drain was interrupted.", e);
        } catch (ExecutionException e) {
            IrisLogging.reportError(e.getCause() == null ? e : e.getCause());
        }
    }

    @Override
    public void onPlaceholderApiEnable(PluginEnableEvent event) {
        if ("PlaceholderAPI".equals(event.getPlugin().getName())) {
            setupPapi();
        }
    }

    @Override
    public void onPlaceholderApiDisable(PluginDisableEvent event) {
        if ("PlaceholderAPI".equals(event.getPlugin().getName())) {
            teardownPapi();
        }
    }

    private synchronized void setupPapi() {
        if (!papiLifecycleActive || papiRegistration != null
                || !PlaceholderRegistration.isPlaceholderApiEnabled()) {
            return;
        }

        IrisPapiState state = new IrisPapiState(() -> IrisServices.getOrNull(IrisTerrainService.class));
        PlaceholderRegistration registration = new PlaceholderRegistration(plugin.getLogger());

        if (!IrisPapiInstaller.install(registration, state, plugin.getLogger())) {
            return;
        }

        IrisPapiListener listener = new IrisPapiListener(state);

        try {
            Bukkit.getPluginManager().registerEvents(listener, plugin);
        } catch (RuntimeException | LinkageError failure) {
            registration.unregister();
            Iris.warn("Failed to attach the Iris PlaceholderAPI listener: "
                    + failure.getClass().getName() + ": " + failure.getMessage());
            return;
        }

        papiState = state;
        papiListener = listener;
        papiRegistration = registration;
    }

    private synchronized void teardownPapi() {
        IrisPapiListener listener = papiListener;
        papiListener = null;

        if (listener != null) {
            HandlerList.unregisterAll(listener);
        }

        PlaceholderRegistration registration = papiRegistration;
        papiRegistration = null;

        if (registration != null) {
            registration.unregister();
        }

        IrisPapiState state = papiState;
        papiState = null;

        if (state != null) {
            state.clear();
        }
    }

    private void bstats() {
        if (settings.get().getGeneral().isMetrics()) {
            Bindings.setupBstats(plugin);
        }
    }

    @Override
    public BiomeProvider getDefaultBiomeProvider(String worldName, String id) {
        return generatorResolver.resolveDefaultBiomeProvider(worldName, id, () -> null);
    }

    @Override
    public ChunkGenerator getDefaultWorldGenerator(String worldName, String id) {
        return generatorResolver.resolveDefaultWorldGenerator(worldName, id);
    }

    @Override
    public ChunkGenerator requireWorldGenerator(String worldName, String id) {
        return generatorResolver.requireWorldGenerator(worldName, id);
    }

    private void splash() {
        File packFolder = enabledService(StudioService.class).getWorkspaceFolder();
        List<IrisSplashPackScanner.SplashPackMetadata> packs = IrisSplashPackScanner.collect(packFolder, IrisLogging::reportError);
        List<List<IrisSplashComposer.Detail>> startupFacts = startupFacts(packs);
        if (settings.get().getGeneral().isSplashLogoStartup()) {
            printWithoutLogPrefix(BukkitIrisSplash.compose(IrisSafeguard.mode(), startupFacts));
        } else {
            startupFacts.forEach(row -> Iris.info(IrisSplashComposer.plainRow(row)));
        }
        announcePackUpdates(packs);
    }

    private void printWithoutLogPrefix(String text) {
        if (IrisConsole.shadesConsole()) {
            ComponentLog.logMarkup(plugin, Logger.getLogger("Iris"), "", Level.INFO, LegacyChatColor.mini(LegacyChatColor.escapeTags(text)), null);
            return;
        }
        ComponentLog.logLegacy(plugin, Logger.getLogger("Iris"), "", Level.INFO, text, null);
    }

    private List<List<IrisSplashComposer.Detail>> startupFacts(List<IrisSplashPackScanner.SplashPackMetadata> packs) {
        boolean eagerInjection = settings.get().getGeneral().isEagerRuntimeInjection();
        boolean datapackFromBootstrap = DefaultPackBootstrapProvisioner.wasProvisionedThisStartup();
        return List.of(
                List.of(IrisSplashComposer.Detail.headline("Packs", IrisSplashComposer.packSummary(packs))),
                List.of(new IrisSplashComposer.Detail("Custom biomes", String.valueOf(nativeBinding.get().countCustomBiomes()))),
                List.of(new IrisSplashComposer.Detail("SIMD", SimdSupport.shortStatus()),
                        new IrisSplashComposer.Detail("Datapack", datapackFromBootstrap ? "bootstrap" : "startup install"),
                        new IrisSplashComposer.Detail("Injection", eagerInjection ? "eager" : "deferred")));
    }

    private void announcePackUpdates(List<IrisSplashPackScanner.SplashPackMetadata> packs) {
        IrisSplashComposer.composeUpdateLines(packs).thenAccept(lines -> {
            if (plugin.isEnabled()) {
                lines.forEach(Iris::info);
            }
        });
    }
}
