package art.arcane.iris;

import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import java.util.function.Supplier;
import art.arcane.iris.platform.agent.Agent;
import art.arcane.iris.platform.bootstrap.SlimJar;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.ServerShutdownBoundary;
import java.util.concurrent.TimeUnit;
import art.arcane.iris.world.ServerShutdownState;

/**
 * Holds the plugin class loader and the world hooks open until the server has really finished with them: the
 * lifecycle protection in the native binding, the server's post-world-close boundary and the JVM shutdown hook.
 */
final class ShutdownProtection {
    private static final long SERVER_SHUTDOWN_BOUNDARY_TIMEOUT_SECONDS = 300L;

    private final Iris plugin;
    private final Supplier<INMSBinding> nativeBinding;
    private final ServerShutdownState serverShutdown;
    private volatile boolean installed;
    private volatile ServerShutdownBoundary serverShutdownBoundary;
    private Thread jvmShutdownHook;

    ShutdownProtection(Iris plugin, Supplier<INMSBinding> nativeBinding, ServerShutdownState serverShutdown) {
        this.plugin = plugin;
        this.nativeBinding = nativeBinding;
        this.serverShutdown = serverShutdown;
    }

    void forgetInstallation() {
        installed = false;
    }

    void install() {
        if (!nativeBinding.get().supportsIrisWorldGeneration()) {
            return;
        }
        if (!Agent.install()) {
            throw new IllegalStateException("Iris Java agent is unavailable; shutdown protection cannot be installed.");
        }
        nativeBinding.get().initializeLifecycle(plugin.getClass().getClassLoader());
        installed = true;
    }

    boolean serverStopping() {
        return serverShutdown.isStopping();
    }

    boolean deferPluginClassLoaderClose() {
        if (!installed) {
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

    void captureServerShutdownBoundary() {
        serverShutdownBoundary = INMS.isBound() ? nativeBinding.get().createServerShutdownBoundary() : null;
    }

    void addJvmShutdownHook(Runnable onJvmShutdown) {
        removeJvmShutdownHook();
        jvmShutdownHook = new Thread(onJvmShutdown, "Iris-ShutdownHook");
        try {
            Runtime.getRuntime().addShutdownHook(jvmShutdownHook);
        } catch (IllegalStateException ex) {
            Iris.debug("Skipping shutdown hook registration because JVM shutdown is already in progress.");
        }
    }

    /**
     * A plugin reload loads a fresh class loader, so disabling must deregister the hook explicitly or each reload
     * stacks another hook pinning the previous plugin class loader for the JVM's life.
     */
    void removeJvmShutdownHook() {
        Thread hook = jvmShutdownHook;
        jvmShutdownHook = null;
        if (hook == null) {
            return;
        }
        try {
            Runtime.getRuntime().removeShutdownHook(hook);
        } catch (IllegalStateException ignored) {
            Iris.debug("Skipping shutdown hook removal because JVM shutdown is already in progress.");
        }
    }

    boolean awaitServerShutdownBoundary() {
        ServerShutdownBoundary boundary = serverShutdownBoundary;
        if (boundary == null) {
            return false;
        }
        try {
            return boundary.await(SERVER_SHUTDOWN_BOUNDARY_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (Throwable e) {
            RuntimeShutdown.SHUTDOWN_ERRORS.println("[Iris] Failed to await Paper's post-world-close shutdown boundary.");
            e.printStackTrace(RuntimeShutdown.SHUTDOWN_ERRORS);
            return false;
        }
    }

    void releasePluginClassLoader() {
        try {
            if (installed) {
                nativeBinding.get().releasePluginClassLoaderClose();
            } else {
                SlimJar.closeNativeProviders();
            }
        } catch (Throwable failure) {
            RuntimeShutdown.SHUTDOWN_ERRORS.println("[Iris] Failed to release the plugin class loader after runtime cleanup.");
            failure.printStackTrace(RuntimeShutdown.SHUTDOWN_ERRORS);
        }
    }
}
