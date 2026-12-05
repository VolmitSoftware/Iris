package art.arcane.iris;

import art.arcane.iris.spi.CleanupFailures;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.runtime.PreservationService;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.bukkit.plugin.IrisService;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.studio.StudioService;
import art.arcane.iris.studio.jigsaw.JigsawStudioService;
import art.arcane.iris.studio.view.GuiHost;
import art.arcane.iris.world.PendingWorldReplacementManager;
import art.arcane.iris.world.lifecycle.IrisRuntimeStatics;
import art.arcane.iris.world.runtime.WorldRuntimeControlService;
import art.arcane.iris.RuntimeLifecycle.TeardownStage;
import art.arcane.volmlib.integration.ReloadAware;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import art.arcane.iris.pack.datapack.LoadedDatapackRuntime;

/**
 * The teardown of the Iris runtime, from a plugin disable, a pre-unload hook or the JVM shutdown hook. It drains
 * the generators, disables the services, closes the shared pools and releases the class loader exactly once,
 * whichever of those callers gets there first; during a server stop it waits for the server to close its worlds.
 */
final class RuntimeShutdown {
    static final PrintStream SHUTDOWN_ERRORS = new PrintStream(new FileOutputStream(FileDescriptor.err), true);
    private static final long TEARDOWN_TIMEOUT_SECONDS = 30L;
    private static final long PRE_UNLOAD_DRAIN_TIMEOUT_SECONDS = 45L;

    private final Object teardownLock = new Object();
    private final Iris plugin;
    private final RuntimeSession session;
    private final ShutdownProtection protection;
    private final GeneratorShutdown generators;
    private final PendingWorldReplacementManager pendingWorldReplacements;
    private final LoadedDatapackRuntime datapackRuntime;

    RuntimeShutdown(Iris plugin, RuntimeSession session, ShutdownProtection protection, GeneratorShutdown generators,
                    PendingWorldReplacementManager pendingWorldReplacements, LoadedDatapackRuntime datapackRuntime) {
        this.plugin = plugin;
        this.session = session;
        this.protection = protection;
        this.generators = generators;
        this.pendingWorldReplacements = pendingWorldReplacements;
        this.datapackRuntime = datapackRuntime;
    }

    void disable() {
        RuntimeLifecycle lifecycle = session.lifecycle();
        pendingWorldReplacements.awaitStagingForShutdown();
        GuiHost.shutdown();
        generators.preservePendingBlockDrops();
        session.placeholders().deactivate();
        session.closeOperatorTools();
        IrisLanguage.shutdown();
        boolean deferToServerStop = FailedEnableLock.defersTeardownToServerStop(lifecycle.enableFailed(), protection.serverStopping())
                && protection.deferPluginClassLoaderClose();
        boolean restartingAtStartupBoundary = lifecycle.restartingAtStartupBoundary();
        if (restartingAtStartupBoundary) {
            teardownRuntime("startup-boundary-restart", TEARDOWN_TIMEOUT_SECONDS);
        } else if (deferToServerStop) {
            quiesceForServerShutdown("onDisable");
            startPostStopFinisher();
        } else {
            teardownRuntime("onDisable", TEARDOWN_TIMEOUT_SECONDS);
            protection.removeJvmShutdownHook();
        }
        if (BukkitPlatform.hasHud()) {
            BukkitPlatform.hudBar().shutdown();
            BukkitPlatform.hudLanes().shutdown();
        }
        session.stopWatchingSettings();
        // super.onDisable() cancels plugin tasks and unregisters every listener.
        plugin.disablePlugin();
        if (!deferToServerStop || restartingAtStartupBoundary) {
            finishTerminalCleanup();
        }
    }

    CompletionStage<Void> commitReload(ReloadAware.PreUnloadReason reason) {
        generators.preservePendingBlockDrops();
        session.placeholders().deactivate();
        if (protection.serverStopping() && protection.deferPluginClassLoaderClose()) {
            quiesceForServerShutdown("pre-unload:" + reason);
            startPostStopFinisher();
            Iris.debug("Pre-unload hook deferred generator teardown until Paper closes its chunk schedulers.");
            return CompletableFuture.completedFuture(null);
        }
        if (session.lifecycle().hasReached(TeardownStage.GENERATORS_DRAINED)) {
            Iris.debug("Pre-unload hook skipped; Iris already drained.");
            return CompletableFuture.completedFuture(null);
        }
        Iris.debug("BileTools pre-unload hook fired (" + reason + "). Freezing all Iris worlds.");
        drainOnce("pre-unload:" + reason, PRE_UNLOAD_DRAIN_TIMEOUT_SECONDS);
        return CompletableFuture.completedFuture(null);
    }

    void onJvmShutdown() {
        if (session.lifecycle().restartingAtStartupBoundary()) {
            finishDeferredTeardown("startup-boundary-restart-hook", TEARDOWN_TIMEOUT_SECONDS);
            return;
        }
        finishAfterServerShutdown("shutdown-hook");
    }

    void quiesceForServerShutdown(String reason) {
        session.lifecycle().deferToServerStop();
        JigsawStudioService jigsawStudioService = session.service(JigsawStudioService.class);
        if (jigsawStudioService != null) {
            CleanupFailures.report("Failed to quiesce Jigsaw Studio before server shutdown.", jigsawStudioService::quiesceForServerShutdown);
        }
        StudioService studioService = session.service(StudioService.class);
        if (studioService != null) {
            studioService.quiesceDownloadsForShutdown();
        }
        generators.quiesceForServerStop(reason);
    }

    void startPostStopFinisher() {
        if (!session.lifecycle().claimPostStopFinisher()) {
            return;
        }
        Thread finisher = new Thread(() -> finishAfterServerShutdown("post-server-stop"), "Iris-PostStop-Finisher");
        finisher.setDaemon(false);
        finisher.start();
    }

    void finishDeferredTeardown(String reason, long timeoutSeconds) {
        teardownRuntime(reason, timeoutSeconds);
        if (session.lifecycle().teardownBlockedByUnfinishedDrain()) {
            SHUTDOWN_ERRORS.println("[Iris] Runtime cleanup is incomplete; retaining services, pools and the plugin class loader until JVM exit.");
            return;
        }
        finishTerminalCleanup();
    }

    private void finishAfterServerShutdown(String reason) {
        if (!protection.awaitServerShutdownBoundary()) {
            SHUTDOWN_ERRORS.println("[Iris] The server did not reach its post-world-close boundary; retaining the runtime and plugin class loader until JVM exit.");
            return;
        }
        finishDeferredTeardown(reason, TEARDOWN_TIMEOUT_SECONDS);
    }

    /**
     * Drains the world generators exactly once. Serialized against the JVM shutdown hook so a
     * second caller cannot rip the pools or services out from under an in-flight drain.
     */
    private void drainOnce(String reason, long timeoutSeconds) {
        synchronized (teardownLock) {
            if (session.lifecycle().claim(TeardownStage.GENERATORS_DRAINED)) {
                generators.drain(reason, timeoutSeconds);
            }
        }
    }

    /**
     * Full teardown: generators, then services, then the shared pools and the service map.
     * Every caller routes through here; whichever runs second is a no-op.
     */
    private void teardownRuntime(String reason, long timeoutSeconds) {
        RuntimeLifecycle lifecycle = session.lifecycle();
        synchronized (teardownLock) {
            if (lifecycle.claim(TeardownStage.GENERATORS_DRAINED)) {
                generators.drain(reason, timeoutSeconds);
            }

            if (lifecycle.teardownBlockedByUnfinishedDrain()) {
                return;
            }

            if (lifecycle.claim(TeardownStage.SERVICES_DISABLED) && session.hasServices()) {
                disableEnabledServices();
            }

            if (!lifecycle.claim(TeardownStage.SHARED_RUNTIME_CLOSED)) {
                return;
            }

            CleanupFailures.report("Failed to close Iris generation workers.", MultiBurst.burst::close);
            CleanupFailures.report("Failed to close Iris hydrology workers.", MultiBurst.hydrology::close);
            CleanupFailures.report("Failed to close Iris I/O workers.", MultiBurst.ioBurst::close);
            IrisRuntimeStatics.reset();
            WorldRuntimeControlService.reset();
            datapackRuntime.reset();
            releaseProcessWideState();
        }
    }

    /**
     * Only services whose onEnable actually completed; disabling a service that never initialized runs teardown
     * against uninitialized state.
     */
    private void disableEnabledServices() {
        for (IrisService service : session.enabledServices()) {
            try {
                service.onDisable();
            } catch (Throwable e) {
                session.lifecycle().recordTeardownFailure();
                IrisLogging.reportError("Failed to disable " + service.getClass().getSimpleName() + ".", e);
            }
        }
    }

    private void releaseProcessWideState() {
        session.releaseTickets();
        IrisConsole.releaseSender();
        Iris.instance = null;
    }

    private void finishTerminalCleanup() {
        RuntimeLifecycle lifecycle = session.lifecycle();
        if (!lifecycle.claim(TeardownStage.TERMINAL_CLEANUP_DONE)) {
            return;
        }
        generators.removeWorldGenerationHooks();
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
                protection.releasePluginClassLoader();
            }
        }
    }

    private boolean hasActiveShutdownResources() {
        if (!MultiBurst.burst.isTerminated() || !MultiBurst.hydrology.isTerminated()
                || !MultiBurst.ioBurst.isTerminated()) {
            return true;
        }
        return session.service(PreservationService.class) instanceof PreservationService preservation
                && preservation.hasActiveResources();
    }
}
