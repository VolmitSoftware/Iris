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
 */package art.arcane.iris.modded;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeServerSpawn;

import java.util.concurrent.TimeUnit;

/**
 * Tracks the server the modded runtime serves: which server runs, whether its initial spawn was the default one, and
 * a stop the loader began but has not finished, so the next server start or the JVM exit can finish it.
 */
final class ModdedServerLifecycle {
    private static final long EXIT_FLUSH_SERVER_WAIT_SECONDS = 30L;

    private final Object stopLock = new Object();
    private final Runnable closeStoppedServer;
    private volatile NativeModdedServer currentServer;
    private volatile NativeModdedServer spawnCaptureServer;
    private volatile boolean initialSpawnWasDefault;
    private volatile boolean stoppedPending;
    private volatile Thread stoppingThread;

    ModdedServerLifecycle(Runnable closeStoppedServer) {
        this.closeStoppedServer = closeStoppedServer;
    }

    NativeModdedServer currentServer() {
        return currentServer;
    }

    void serve(NativeModdedServer server) {
        currentServer = server;
    }

    boolean initialSpawnWasDefault() {
        return initialSpawnWasDefault;
    }

    /** Marks the stop as pending until {@link #stopped()} and returns the server that is stopping. */
    NativeModdedServer beginStop() {
        NativeModdedServer stoppingServer = currentServer;
        stoppingThread = Thread.currentThread();
        stoppedPending = true;
        return stoppingServer;
    }

    void stopped() {
        synchronized (stopLock) {
            stoppedPending = false;
            stoppingThread = null;
            closeStoppedServer.run();
        }
    }

    void finishPreviousServer(String trigger) {
        synchronized (stopLock) {
            if (!stoppedPending) {
                return;
            }
            ModdedIrisLog.warn("Iris closing the engines the previous server left open ({})", trigger);
            stopped();
        }
    }

    void flushAtExit() {
        if (!stoppedPending) {
            return;
        }
        Thread serverThread = stoppingThread;
        if (serverThread != null && serverThread != Thread.currentThread()) {
            try {
                serverThread.join(TimeUnit.SECONDS.toMillis(EXIT_FLUSH_SERVER_WAIT_SECONDS));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
            if (serverThread.isAlive()) {
                ModdedIrisLog.warn("Iris skipped its exit flush: the server thread is still stopping");
                return;
            }
        }
        finishPreviousServer("JVM exit");
    }

    void captureInitialSpawn(NativeModdedServer server) {
        if (spawnCaptureServer != null && spawnCaptureServer.sameServer(server)) {
            return;
        }
        NativeServerSpawn.Respawn respawn = new NativeServerSpawn(server).current();
        initialSpawnWasDefault = respawn == null || respawn.initialDefault();
        spawnCaptureServer = server;
    }

    void forgetServer() {
        currentServer = null;
        spawnCaptureServer = null;
        initialSpawnWasDefault = false;
    }
}
