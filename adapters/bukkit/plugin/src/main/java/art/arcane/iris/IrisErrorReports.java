/*
 * Iris is a World Generator for Minecraft Servers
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

package art.arcane.iris;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.util.math.M;

import java.io.File;
import java.io.PrintWriter;
import java.util.Date;

/**
 * Where a caught failure goes: the console, plus a first-occurrence file under debug/ when debug is on. Once a server
 * stop has deferred runtime teardown, failures go straight to the raw stderr stream instead.
 */
final class IrisErrorReports {
    private IrisErrorReports() {
    }

    static void chunk(int x, int z, Throwable e, String extra) {
        if (IrisSettings.get().getGeneral().isDebug()) {
            File f = Iris.instance.getDataFile("debug", "chunk-errors", "chunk." + x + "." + z + ".txt");

            if (!f.exists()) {
                Scheduler.attempt(() -> {
                    PrintWriter pw = new PrintWriter(f);
                    pw.println("Thread: " + Thread.currentThread().getName());
                    pw.println("First: " + new Date(M.ms()));
                    e.printStackTrace(pw);
                    pw.close();
                });
            }

            Iris.debug("Chunk " + x + "," + z + " Exception Logged: " + e.getClass().getSimpleName() + ": " + LegacyChatColor.RESET + "" + LegacyChatColor.LIGHT_PURPLE + e.getMessage());
        }
    }

    static void report(Throwable e) {
        if (e == null) {
            return;
        }
        if (IrisRuntime.isServerStopTeardownDeferred()) {
            e.printStackTrace(RuntimeShutdown.SHUTDOWN_ERRORS);
            return;
        }

        Iris plugin = Iris.instance;
        boolean debug = false;
        if (plugin != null) {
            try {
                IrisSettings currentSettings = IrisSettings.settings != null ? IrisSettings.settings : IrisSettings.get();
                debug = currentSettings != null && currentSettings.getGeneral().isDebug();
            } catch (Throwable unreadable) {
                debug = false;
            }
        }

        if (debug) {
            String n = e.getClass().getName();
            StackTraceElement[] trace = e.getStackTrace();
            if (trace.length > 0) {
                n += "-" + trace[0].getClassName() + "-" + trace[0].getLineNumber();
            }

            if (e.getCause() != null) {
                StackTraceElement[] causeTrace = e.getCause().getStackTrace();
                n += "-" + (causeTrace.length == 0 ? e.getCause().getClass().getName()
                        : causeTrace[0].getClassName() + "-" + causeTrace[0].getLineNumber());
            }

            File f = plugin.getDataFile("debug", "caught-exceptions", n + ".txt");

            if (!f.exists()) {
                Scheduler.attempt(() -> {
                    PrintWriter pw = new PrintWriter(f);
                    pw.println("Thread: " + Thread.currentThread().getName());
                    pw.println("First: " + new Date(M.ms()));
                    e.printStackTrace(pw);
                    pw.close();
                });
            }

            Iris.debug("Exception Logged: " + e.getClass().getSimpleName() + ": " + LegacyChatColor.RESET + "" + LegacyChatColor.LIGHT_PURPLE + e.getMessage());
        }

        e.printStackTrace(System.err);
    }

    static void report(String context, Throwable e) {
        Throwable error = e == null ? new IllegalStateException("Unknown Iris failure") : e;
        String message = context == null || context.isBlank() ? "Unhandled Iris failure." : context;
        if (IrisRuntime.isServerStopTeardownDeferred()) {
            RuntimeShutdown.SHUTDOWN_ERRORS.println("[Iris] " + message);
            error.printStackTrace(RuntimeShutdown.SHUTDOWN_ERRORS);
            return;
        }

        try {
            if (Iris.instance != null) {
                Iris.error(message);
            } else {
                System.err.println("[Iris] " + message);
            }
        } catch (Throwable inner) {
            System.err.println("[Iris] " + message);
            inner.printStackTrace(System.err);
        }

        report(error);
    }
}
