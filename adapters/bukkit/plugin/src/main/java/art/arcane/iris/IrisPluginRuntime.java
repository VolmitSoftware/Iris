package art.arcane.iris;

import art.arcane.iris.generation.runtime.EnginePanic;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.iris.spi.FailurePropagation;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.TaskBoundary;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.integration.ReloadAware;
import art.arcane.volmlib.util.function.NastyRunnable;
import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import org.bukkit.command.CommandSender;
import org.bukkit.event.Event;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;

import java.util.List;
import java.util.concurrent.CompletionStage;
import org.bukkit.Bukkit;
import art.arcane.volmlib.util.math.M;
import art.arcane.volmlib.util.math.RNG;
import org.bukkit.plugin.IllegalPluginAccessException;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.util.Map;

interface IrisPluginRuntime {
    static IrisPluginRuntime create(Iris plugin) {
        return new IrisRuntime(plugin);
    }

    static void bootstrap(BootstrapContext context) {
        IrisBootstrapSequence.bootstrap(context);
    }

    static VolmitSender getSender() {
        return IrisConsole.getSender();
    }

    static <T> T service(Class<T> type) {
        return IrisRuntime.service(type);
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

    static void msg(String message) {
        IrisConsole.msg(message);
    }

    static void warn(String format, Object... args) {
        IrisConsole.warn(format, args);
    }

    static void error(String format, Object... args) {
        IrisConsole.error(format, args);
    }

    static void debug(String message) {
        IrisConsole.debug(message);
    }

    static void debug(String category, int line, String message) {
        IrisConsole.debug(category, line, message);
    }

    static void verbose(String message) {
        IrisConsole.verbose(message);
    }

    static void success(String message) {
        IrisConsole.success(message);
    }

    static void info(String format, Object... args) {
        IrisConsole.info(format, args);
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

    static void reportErrorChunk(int x, int z, Throwable failure, String extra) {
        IrisErrorReports.chunk(x, z, failure, extra);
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

    static String tag(String subTag) {
        return IrisConsole.tag(subTag);
    }

    void initialize();

    void onEnable();

    void onDisable();

    CompletionStage<Void> commitReload(ReloadAware.PreUnloadReason reason);

    void selectLanguage(CommandSender sender, String[] arguments);

    List<String> completeLanguage(CommandSender sender, String[] arguments);

    void onPlaceholderApiEnable(PluginEnableEvent event);

    void onPlaceholderApiDisable(PluginDisableEvent event);

    BiomeProvider getDefaultBiomeProvider(String worldName, String id);

    ChunkGenerator getDefaultWorldGenerator(String worldName, String id);

    ChunkGenerator requireWorldGenerator(String worldName, String id);
}
