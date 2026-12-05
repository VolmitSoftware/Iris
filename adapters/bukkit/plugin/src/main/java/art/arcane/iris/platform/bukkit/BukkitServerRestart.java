/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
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

package art.arcane.iris.platform.bukkit;

import art.arcane.iris.pack.datapack.LoadedDatapackRuntime;
import art.arcane.iris.pack.datapack.ServerRestart;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;
import art.arcane.iris.world.task.TaskScheduler;
import org.bukkit.Bukkit;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Objects;

/**
 * Restarts a Bukkit server through its restart command, stopping it when the command does not take, and restarts
 * it before default worlds load when startup validation asks for that.
 */
public final class BukkitServerRestart implements ServerRestart {
    private static final int SHUTDOWN_FALLBACK_DELAY_TICKS = 100;

    private final LoadedDatapackRuntime runtime;
    private final TaskScheduler scheduler;

    public BukkitServerRestart(LoadedDatapackRuntime runtime, TaskScheduler scheduler) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
    }

    @Override
    public void restart(String reason) {
        runtime.requireRestart();
        LifecycleOperationCoordinator.get().quiesceForRestart(() -> scheduler.runOnServerThread(() -> {
            IrisLogging.warn(reason + " Restarting server to restore a safe lifecycle boundary.");
            scheduler.runOnServerThreadLater(() -> {
                IrisLogging.warn("Looks like the restart command didn't work. Stopping the server instead!");
                Bukkit.shutdown();
            }, SHUTDOWN_FALLBACK_DELAY_TICKS);
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "restart");
        }));
    }

    public static void restartAtStartupBoundary(String reason) {
        String restartReason = reason == null || reason.isBlank()
                ? "Iris startup validation requires a restart."
                : reason.trim();
        IrisLogging.warn(restartReason + " Restarting server before default worlds are loaded.");
        boolean restartInvoked = false;
        try {
            restartInvoked = invokeImmediateRestartIfSupported(Bukkit.class);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            Throwable cause = failure instanceof InvocationTargetException invocationFailure
                    && invocationFailure.getCause() != null
                    ? invocationFailure.getCause()
                    : failure;
            IrisLogging.reportError("Unable to restart the server at the Iris startup boundary.", cause);
        }
        if (restartInvoked) {
            IrisLogging.error("The immediate Iris startup restart returned unexpectedly; stopping the server instead.");
        } else {
            IrisLogging.warn("This server has no immediate restart API; stopping at the Iris startup boundary instead.");
        }
        try {
            Bukkit.shutdown();
        } catch (Throwable failure) {
            IrisLogging.reportError("Unable to stop the server after the Iris startup restart returned.", failure);
        }
    }

    static boolean invokeImmediateRestartIfSupported(Class<?> bukkitApi) throws ReflectiveOperationException {
        Method restartMethod;
        try {
            restartMethod = Objects.requireNonNull(bukkitApi, "Bukkit API class").getMethod("restart");
        } catch (NoSuchMethodException ignored) {
            return false;
        }
        restartMethod.invoke(null);
        return true;
    }
}
