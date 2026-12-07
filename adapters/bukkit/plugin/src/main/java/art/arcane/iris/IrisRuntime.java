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
import art.arcane.iris.platform.generation.BukkitChunkGeneratorFactory;
import art.arcane.iris.platform.generation.EngineBukkitOps;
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
import art.arcane.iris.diagnostics.LogFilterService;
import art.arcane.iris.generation.runtime.BlockEditAccess;
import art.arcane.iris.generation.runtime.EngineComponent;
import art.arcane.iris.generation.runtime.EngineComponentCleanup;
import art.arcane.iris.generation.runtime.EngineEffectsProvider;
import art.arcane.iris.generation.runtime.EnginePlatformHooks;
import art.arcane.iris.generation.runtime.EngineWorldManagerProvider;
import art.arcane.iris.generation.runtime.GlobalCacheService;
import art.arcane.iris.generation.runtime.IrisEngineEffects;
import art.arcane.iris.generation.runtime.IrisEngineService;
import art.arcane.iris.generation.runtime.IrisWorldManager;
import art.arcane.iris.generation.cache.PreservationRegistry;
import art.arcane.iris.generation.runtime.PreservationService;
import art.arcane.iris.integration.ExternalDataService;
import art.arcane.iris.integration.IrisIntegrationService;
import art.arcane.iris.integration.MultiverseCoreLink;
import art.arcane.iris.integration.MultiverseService;
import art.arcane.iris.pack.datapack.BukkitDatapackServices;
import art.arcane.iris.pack.datapack.DatapackServices;
import art.arcane.iris.pack.datapack.DatapackStructureScopeService;
import art.arcane.iris.pack.validation.IrisCompat;
import art.arcane.iris.platform.bukkit.BoardService;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.api.IrisApiEventService;
import art.arcane.iris.platform.bukkit.api.BukkitTerrainService;
import art.arcane.iris.platform.bukkit.chunk.ChunkTickets;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.platform.bukkit.plugin.VolmitPlugin;
import art.arcane.iris.spi.LifecycleService;
import art.arcane.iris.studio.BukkitStudioWorlds;
import art.arcane.iris.studio.StudioWorldShutdown;
import art.arcane.iris.world.GeneratedWorlds;
import art.arcane.iris.world.WorldCreationServices;
import art.arcane.iris.world.WorldEvacuation;
import art.arcane.iris.world.pregen.HybridPregenMethods;
import art.arcane.iris.world.pregen.PregenCaches;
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
import art.arcane.iris.studio.wand.WandService;
import art.arcane.iris.world.BukkitWorldReconciler;
import art.arcane.iris.world.IrisToolbelt;
import art.arcane.iris.world.IrisWorldGeneratorResolver;
import art.arcane.iris.world.PendingWorldDeleteQueue;
import art.arcane.iris.world.PendingWorldReplacementManager;
import art.arcane.iris.world.entity.EntityRiseService;
import art.arcane.iris.world.runtime.WorldRuntimeControlAccess;
import art.arcane.iris.world.runtime.WorldRuntimeControlService;
import art.arcane.iris.world.lifecycle.ManagedWorldLoader;
import art.arcane.iris.world.runtime.BukkitEnginePlatformHooks;
import art.arcane.iris.world.runtime.WorldDeletionQueue;
import art.arcane.iris.world.task.LiveScheduler;
import art.arcane.iris.world.task.RegionScheduler;
import art.arcane.iris.world.tree.TreeFellerService;
import art.arcane.iris.world.tree.TreeService;
import art.arcane.volmlib.integration.ReloadAware;
import art.arcane.volmlib.util.diagnostics.BukkitDebugDump;
import art.arcane.volmlib.util.io.InstanceState;
import art.arcane.volmlib.util.localization.BukkitLanguageSwitcher;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.concurrent.CompletionStage;
import art.arcane.iris.world.ServerShutdownState;
import art.arcane.iris.integration.PlaceholderApiHookup;

/**
 * The composition root of the Bukkit runtime: builds the long-lived object graph once and the service graph on
 * every enable, and hands the plugin's lifecycle calls to the startup and shutdown sequences.
 */
public final class IrisRuntime implements IrisPluginRuntime {
    static {
        System.setProperty("iris.cache.fast", "true");
    }

    static {
        try {
            InstanceState.updateInstanceId();
        } catch (Exception ex) {
            IrisLogging.reportError("Failed to update the Iris instance id.", ex);
        }
    }

    private final Iris plugin;
    private final RegionScheduler scheduler;
    private final Supplier<IrisSettings> settings = IrisSettings::get;
    private final Supplier<INMSBinding> nativeBinding = INMS::get;
    private final ServerShutdownState serverShutdown = ServerShutdownState.fromNativeBinding();
    private final DatapackServices datapacks;
    private final BukkitWorldReconciler worldReconciler;
    private final PendingWorldDeleteQueue pendingWorldDeletes;
    private final PendingWorldReplacementManager pendingWorldReplacements;
    private volatile StudioService openedStudio;
    private final GeneratedWorlds worlds = new GeneratedWorlds(() -> openedStudio);
    private final MultiverseCoreLink multiverse = new MultiverseCoreLink();
    private final WorldCreationServices worldCreation;
    private final WorldEvacuation evacuation;
    private final IrisWorldGeneratorResolver generatorResolver;
    private final RuntimeSession session;
    private final RuntimeStartup startup;
    private final RuntimeShutdown shutdown;

    IrisRuntime(Iris plugin) {
        this(plugin, LiveScheduler.get());
    }

    IrisRuntime(Iris plugin, RegionScheduler scheduler) {
        this.plugin = plugin;
        this.scheduler = scheduler;
        session = new RuntimeSession(new PlaceholderApiHookup(plugin, () -> IrisServices.getOrNull(IrisTerrainService.class)));
        evacuation = new WorldEvacuation(scheduler, serverShutdown);
        datapacks = BukkitDatapackServices.create(scheduler);
        generatorResolver = new IrisWorldGeneratorResolver(plugin, scheduler, settings, IrisPlatforms.live(),
                PackValidation.LIVE, () -> session.service(ExternalDataService.class));
        worldReconciler = new BukkitWorldReconciler(generatorResolver, datapacks.restart());
        pendingWorldDeletes = new PendingWorldDeleteQueue(plugin);
        pendingWorldReplacements = new PendingWorldReplacementManager(
                plugin, scheduler, datapacks.installer(), datapacks.restart());
        worldCreation = new WorldCreationServices(datapacks, multiverse, WorldRuntimeControlService::get, pendingWorldDeletes,
                new BukkitChunkGeneratorFactory(plugin, scheduler));
        ShutdownProtection protection = new ShutdownProtection(plugin, nativeBinding, serverShutdown);
        StartupWorlds startupWorlds = new StartupWorlds(scheduler, datapacks, generatorResolver, worldReconciler,
                pendingWorldReplacements, pendingWorldDeletes);
        startup = new RuntimeStartup(plugin, scheduler, settings, session, protection, startupWorlds,
                new StartupSplash(plugin, settings, nativeBinding));
        shutdown = new RuntimeShutdown(plugin, session, protection,
                new GeneratorShutdown(scheduler, session, worlds, nativeBinding), pendingWorldReplacements, datapacks.runtime());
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
        return runtime != null && runtime.session.lifecycle().serverStopDeferred();
    }

    private static IrisRuntime current() {
        Iris plugin = Iris.instance;
        return plugin == null ? null : (IrisRuntime) plugin.runtime();
    }

    static <T> T service(Class<T> c) {
        IrisRuntime runtime = current();
        if (runtime == null) {
            throw new IllegalStateException("Iris is disabled; " + c.getSimpleName() + " is unavailable");
        }
        return runtime.session.requireService(c);
    }

    private static void unregisterComponentListener(EngineComponent component) {
        if (component instanceof Listener listener) {
            VolmitPlugin.hosted().unregisterListener(listener);
        }
    }

    static boolean isConcreteImplementation(Class<?> candidate, Class<?> requiredType) {
        int modifiers = candidate.getModifiers();
        return requiredType.isAssignableFrom(candidate)
                && !candidate.isInterface()
                && !Modifier.isAbstract(modifiers);
    }

    @Override
    public void initialize() {
        startup.hostPlugin();
    }

    @Override
    public void onEnable() {
        startup.enable(this::buildServices, shutdown::onJvmShutdown);
    }

    @Override
    public void onDisable() {
        shutdown.disable();
    }

    @Override
    public CompletionStage<Void> commitReload(ReloadAware.PreUnloadReason reason) {
        return shutdown.commitReload(reason);
    }

    /**
     * Explicit, ordered service list: infrastructure first, engine and world services next, commands last. The
     * services core reaches through its own interfaces are published as ports here too.
     */
    private List<LifecycleService> buildServices() {
        PreservationService preservation = new PreservationService(plugin::postShutdown);
        ExternalDataService externalData = new ExternalDataService();
        StudioService studio = new StudioService(settings, datapacks, serverShutdown, externalData,
                new BukkitStudioWorlds(nativeBinding, worlds, evacuation, worldCreation),
                new StudioWorldShutdown(worlds, evacuation, pendingWorldDeletes), pendingWorldDeletes);
        openedStudio = studio;
        IrisEngineService engines = new IrisEngineService(settings, preservation, worlds);
        ObjectService objects = new ObjectService(scheduler, externalData);
        BoardService board = new BoardService(settings, worlds);
        GlobalCacheService caches = new GlobalCacheService(settings, worlds);
        EditService edits = new EditService();
        publishPorts(preservation, studio, caches, edits, externalData);
        return List.of(
                preservation,
                caches,
                new LogFilterService(),
                externalData,
                edits,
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
                new MultiverseService(plugin, worlds, multiverse, worldReconciler::loadManagedWorld),
                new IrisProtocolService(plugin, scheduler, preservation, worlds),
                new IrisApiEventService(),
                new CommandService(settings, buildCommandTree(objects, studio, board, externalData, engines), plugin)
        );
    }

    private CommandIris buildCommandTree(ObjectService objects, StudioService studio, BoardService board,
                                         ExternalDataService externalData, IrisEngineService engines) {
        return new CommandIris(new CommandIris.Subcommands(
                new CommandStudio(studio, board, scheduler, settings, new CommandEdit(studio), worlds, this::serverStructureKeys),
                new CommandPregen(),
                new CommandObject(studio, objects, externalData, scheduler, plugin),
                new CommandStructure(scheduler, objects, externalData, worlds, this::serverStructureKeys),
                new CommandJigsaw(studio, scheduler, new CommandJigsawAdopt(scheduler)),
                new CommandWhat(scheduler, worlds, nativeBinding),
                new CommandEdit(studio),
                new CommandDeveloper(engines, worldCreation, scheduler, worlds, plugin),
                new CommandPack(PackValidation.LIVE, studio, worlds, plugin),
                new CommandFind(datapacks.ingest(), scheduler, new EngineBukkitOps(scheduler)),
                new CommandDatapack(datapacks.ingest(), scheduler),
                new CommandDebug(settings, plugin)
        ), studio, worldCreation, scheduler, settings, worlds, evacuation);
    }

    private List<String> serverStructureKeys() {
        return nativeBinding.get().getStructureKeys();
    }

    /** Publishes the services core reaches through its own interfaces rather than the service classes. */
    private void publishPorts(PreservationService preservation, StudioService studio, GlobalCacheService caches,
                              EditService edits, ExternalDataService externalData) {
        BukkitDatapackServices.register(datapacks);
        IrisServices.register(BlockEditAccess.class, edits);
        IrisServices.register(PreservationRegistry.class, preservation);
        IrisServices.register(StudioProjects.class, studio);
        IrisServices.register(PregenCaches.class, caches);
        IrisServices.register(IrisToolbelt.PregenMethods.class, new HybridPregenMethods(serverShutdown, nativeBinding));
        IrisServices.register(WorldRuntimeControlAccess.class, worldCreation.runtimeControl());
        IrisServices.register(IrisCompat.class, IrisCompat.configured(plugin.getDataFile("compat.json")));
        IrisServices.register(MultiverseCoreLink.class, multiverse);
        IrisServices.register(EngineComponentCleanup.class, (EngineComponentCleanup) IrisRuntime::unregisterComponentListener);
        IrisServices.register(EngineEffectsProvider.class, (EngineEffectsProvider) IrisEngineEffects::new);
        IrisServices.register(EnginePlatformHooks.class, new BukkitEnginePlatformHooks(scheduler,
                externalData, datapacks.ingest(), datapacks.installer(), worlds, nativeBinding));
        IrisServices.register(EngineWorldManagerProvider.class,
                (EngineWorldManagerProvider) engine -> new IrisWorldManager(engine, scheduler, worlds));
        IrisServices.register(WorldDeletionQueue.class, pendingWorldDeletes);
        IrisServices.register(ManagedWorldLoader.class, (ManagedWorldLoader) worldReconciler::loadManagedWorld);
    }

    public WorldCreationServices worldCreation() {
        return worldCreation;
    }

    public BukkitWorldReconciler worldReconciler() {
        return worldReconciler;
    }

    public PendingWorldReplacementManager pendingWorldReplacements() {
        return pendingWorldReplacements;
    }

    public BukkitDebugDump debugDump() {
        return session.debugDump();
    }

    public ChunkTickets tickets() {
        return session.tickets();
    }

    @Override
    public void selectLanguage(CommandSender sender, String[] arguments) {
        BukkitLanguageSwitcher current = session.languageSwitcher();
        if (current != null) {
            current.command(sender, arguments);
        }
    }

    @Override
    public List<String> completeLanguage(CommandSender sender, String[] arguments) {
        BukkitLanguageSwitcher current = session.languageSwitcher();
        return current == null ? List.of() : current.complete(sender, arguments);
    }

    @Override
    public void onPlaceholderApiEnable(PluginEnableEvent event) {
        session.placeholders().onPluginEnabled(event.getPlugin());
    }

    @Override
    public void onPlaceholderApiDisable(PluginDisableEvent event) {
        session.placeholders().onPluginDisabled(event.getPlugin());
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
}
