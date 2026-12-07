package art.arcane.iris;

import art.arcane.iris.configuration.SettingsHotloadWatch;
import art.arcane.iris.platform.bukkit.chunk.ChunkTickets;
import art.arcane.iris.spi.LifecycleService;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.iris.update.IrisUpdateNotifier;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.diagnostics.BukkitDebugDump;
import art.arcane.volmlib.util.localization.BukkitLanguageSwitcher;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import art.arcane.iris.integration.PlaceholderApiHookup;

/**
 * What one enable cycle started and its teardown has to stop: the services in their enable order, the operator
 * tools, the settings watch, the chunk tickets and the generators deferred to the server stop.
 */
final class RuntimeSession {
    private final RuntimeLifecycle lifecycle = new RuntimeLifecycle();
    private final PlaceholderApiHookup placeholders;
    // Copy-on-write: filled on the main thread during enable and iterated by the JVM shutdown-hook thread during
    // teardown; a plain list would throw a ConcurrentModificationException and abort the teardown.
    private final List<LifecycleService> enabledServices = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<PlatformChunkGenerator> deferredShutdownGenerators = new CopyOnWriteArrayList<>();
    private volatile KMap<Class<? extends LifecycleService>, LifecycleService> services;
    private BukkitDebugDump debugDump;
    private BukkitLanguageSwitcher languageSwitcher;
    private IrisUpdateNotifier updateNotifier;
    private volatile SettingsHotloadWatch settingsHotloadWatch;
    private ChunkTickets tickets;

    RuntimeSession(PlaceholderApiHookup placeholders) {
        this.placeholders = placeholders;
    }

    RuntimeLifecycle lifecycle() {
        return lifecycle;
    }

    PlaceholderApiHookup placeholders() {
        return placeholders;
    }

    void beginRuntimeCycle() {
        lifecycle.beginRuntimeCycle();
        deferredShutdownGenerators.clear();
    }

    void adoptServices(List<LifecycleService> orderedServices) {
        KMap<Class<? extends LifecycleService>, LifecycleService> adopted = new KMap<>();
        for (LifecycleService service : orderedServices) {
            adopted.put(service.getClass().asSubclass(LifecycleService.class), service);
        }
        enabledServices.clear();
        services = adopted;
    }

    boolean hasServices() {
        return services != null;
    }

    <T> T service(Class<T> type) {
        KMap<Class<? extends LifecycleService>, LifecycleService> adopted = services;
        return adopted == null ? null : type.cast(adopted.get(type));
    }

    <T> T requireService(Class<T> type) {
        if (services == null) {
            throw new IllegalStateException("Iris is disabled; " + type.getSimpleName() + " is unavailable");
        }
        return service(type);
    }

    void markEnabled(LifecycleService service) {
        enabledServices.add(service);
    }

    List<LifecycleService> enabledServices() {
        return enabledServices;
    }

    void deferToServerStop(PlatformChunkGenerator generator) {
        deferredShutdownGenerators.addIfAbsent(generator);
    }

    List<PlatformChunkGenerator> deferredShutdownGenerators() {
        return List.copyOf(deferredShutdownGenerators);
    }

    void openOperatorTools(BukkitDebugDump dump, BukkitLanguageSwitcher switcher, IrisUpdateNotifier notifier) {
        debugDump = dump;
        languageSwitcher = switcher;
        updateNotifier = notifier;
    }

    void closeOperatorTools() {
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
    }

    BukkitDebugDump debugDump() {
        return debugDump;
    }

    BukkitLanguageSwitcher languageSwitcher() {
        return languageSwitcher;
    }

    void watchSettings(SettingsHotloadWatch watch) {
        settingsHotloadWatch = watch;
    }

    void stopWatchingSettings() {
        SettingsHotloadWatch watch = settingsHotloadWatch;
        settingsHotloadWatch = null;
        if (watch != null) {
            watch.close();
        }
    }

    void issueTickets(ChunkTickets issued) {
        tickets = issued;
    }

    ChunkTickets tickets() {
        return tickets;
    }

    void releaseTickets() {
        tickets = null;
    }
}
