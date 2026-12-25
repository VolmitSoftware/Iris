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

package art.arcane.iris.world.pregen;

import art.arcane.iris.localization.DesktopUiMessages;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.spi.protocol.IrisMessage;
import art.arcane.iris.platform.protocol.IrisProtocolServer;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.world.IrisWorld;

import java.io.File;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public class PregeneratorJob implements PregenListener {
    // Must exceed the worker's own worst-case teardown budget (AsyncPregenMethod close:
    // 60s permit drain + 120s flush + plate reclaim), or a routine drain trips the deadline
    // and aborts the engine shutdown sequence mid-teardown.
    private static final long WORLD_SHUTDOWN_TIMEOUT_MILLIS = 200_000L;
    // Lets the caller add its listeners before the first chunk.
    private static final long START_DELAY_MILLIS = 1_000L;
    private static final AtomicReference<PregeneratorJob> instance = new AtomicReference<>();
    private final String id = UUID.randomUUID().toString();
    private final AtomicBoolean stopRequested = new AtomicBoolean(false);
    private final CountDownLatch stopSignal = new CountDownLatch(1);
    private final List<Consumer<Double>> onProgress = new CopyOnWriteArrayList<>();
    private final List<Runnable> whenDone = new CopyOnWriteArrayList<>();
    private final IrisPregenerator pregenerator;
    private final Engine engine;
    private final Thread worker;
    private final PregenPhaseTracker apiPhases = new PregenPhaseTracker();
    private volatile boolean finished;
    private volatile boolean failed;
    private volatile double lastChunksPerSecond = 0D;
    private volatile double lastOverallChunksPerSecond = 0D;
    private volatile double lastThirtySecondChunksPerSecond = 0D;
    private volatile double lastSixtySecondChunksPerSecond = 0D;
    private volatile long lastChunksRemaining = 0L;
    private volatile long lastGenerated = 0L;
    private volatile long lastTotalChunks = 0L;
    private volatile long lastEta = 0L;
    private volatile long lastElapsed = 0L;
    private volatile String lastMethod = IrisLanguage.plain(DesktopUiMessages.PREGEN_METHOD_PENDING);

    public PregeneratorJob(Configuration configuration) {
        PregenTask task = configuration.task();
        engine = configuration.engine();
        pregenerator = new IrisPregenerator(task, configuration.method(), this, savedChunks(engine));
        lastTotalChunks = task.chunkCount();
        lastChunksRemaining = lastTotalChunks;

        worker = new Thread(() -> runWorker(configuration.preparation()), "Iris Pregenerator");
        worker.setPriority(Thread.MIN_PRIORITY);
        worker.setDaemon(true);
        worker.setUncaughtExceptionHandler((thread, ex) -> IrisLogging.reportError(ex));

        // Publish into the static only after every field is assigned (the volatile swap is
        // what makes them visible to metrics/shutdown readers), and start the worker after
        // publication so it also sees a complete object.
        // CAS-or-throw: updateAndGet must be side-effect free (it can re-apply on
        // contention), and silently killing the previous job overlapped its 60s+120s
        // teardown with the new job's generation. Replacement goes through
        // shutdownAndWait first, matching the modded adapter's rejection contract.
        if (!instance.compareAndSet(null, this)) {
            throw new IllegalStateException("An Iris pregeneration job is already running; stop it first.");
        }
        try {
            worker.start();
        } catch (Throwable startFailure) {
            // Un-publish: a worker that never started can never run onClose(), so nothing
            // else would ever clear this instance via the normal path.
            instance.compareAndSet(this, null);
            throw startFailure;
        }
    }

    private void runWorker(Runnable preparation) {
        try {
            if (stoppedBeforeStart()) {
                onClose();
                return;
            }
            preparation.run();
            if (stopRequested.get()) {
                onClose();
                return;
            }
            pregenerator.start();
        } catch (Throwable failure) {
            failed = true;
            IrisLogging.reportError("Pregen startup failed.", failure);
            onClose();
        }
    }

    private boolean stoppedBeforeStart() {
        try {
            return stopSignal.await(START_DELAY_MILLIS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException stopping) {
            return stopRequested.get();
        }
    }

    public static boolean shutdownInstance() {
        PregeneratorJob inst = instance.get();
        return inst != null && inst.cancel();
    }

    private boolean cancel() {
        if (!worker.isAlive() && worker.getState() != Thread.State.NEW) {
            // The worker died without running onClose (early abort); clear the phantom job so
            // it stops suppressing entity spawns and blocking future pregens. A NEW worker is
            // a job mid-construction, not a dead one.
            instance.compareAndSet(this, null);
            return false;
        }

        requestStop();
        return true;
    }

    public enum Control { PAUSE, RESUME, CANCEL }

    /** Applies {@code action} only while the job with this id is the active one. */
    public static boolean control(String id, Control action) {
        PregeneratorJob inst = instance.get();
        if (inst == null || id == null || !id.equals(inst.id)) {
            return false;
        }
        return switch (action) {
            case PAUSE -> inst.setPaused(true);
            case RESUME -> inst.setPaused(false);
            case CANCEL -> inst.cancel();
        };
    }

    public String id() {
        return id;
    }

    public boolean stopping() {
        return stopRequested.get();
    }

    public static boolean shutdownInstanceForWorld(String worldIdentity) {
        PregeneratorJob inst = instance.get();
        if (inst == null || !inst.targetsWorldIdentity(worldIdentity)) {
            return false;
        }

        return shutdownAndWait(inst, WORLD_SHUTDOWN_TIMEOUT_MILLIS);
    }

    public static boolean shutdownAndWait(long timeoutMs) {
        PregeneratorJob inst = instance.get();
        if (inst == null) {
            return false;
        }

        return shutdownAndWait(inst, timeoutMs);
    }

    public static boolean shutdownAndWait(long timeoutMs, Runnable processPendingTasks) {
        Objects.requireNonNull(processPendingTasks, "processPendingTasks");
        PregeneratorJob inst = instance.get();
        if (inst == null) {
            return false;
        }

        inst.requestStop();
        long started = System.nanoTime();
        long timeoutNanos = TimeUnit.MILLISECONDS.toNanos(Math.max(1L, timeoutMs));
        try {
            while (inst.worker.isAlive() && System.nanoTime() - started < timeoutNanos) {
                processPendingTasks.run();
                inst.worker.join(1L);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while stopping the Iris pregenerator.", e);
        }
        return finishShutdown(inst, timeoutMs);
    }

    private static boolean shutdownAndWait(PregeneratorJob inst, long timeoutMs) {
        inst.requestStop();
        try {
            inst.worker.join(Math.max(1L, timeoutMs));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while stopping the Iris pregenerator.", e);
        }
        return finishShutdown(inst, timeoutMs);
    }

    private static boolean finishShutdown(PregeneratorJob inst, long timeoutMs) {
        if (inst.worker.isAlive()) {
            throw new IllegalStateException("Timed out while stopping the Iris pregenerator after "
                    + Math.max(1L, timeoutMs) + "ms.");
        }
        instance.compareAndSet(inst, null);
        return true;
    }

    public static PregeneratorJob getInstance() {
        return instance.get();
    }

    public static void reportChunkGenerationFailure(String worldIdentity, int chunkX, int chunkZ, Throwable failure) {
        PregeneratorJob inst = instance.get();
        if (inst == null || worldIdentity == null || !worldIdentity.equals(inst.worldIdentity())) {
            return;
        }
        inst.pregenerator.onChunkGenerationFailed(chunkX, chunkZ, failure);
    }

    public static boolean pauseResume() {
        PregeneratorJob inst = instance.get();
        return inst != null && inst.togglePause();
    }

    private synchronized boolean togglePause() {
        return setPaused(!paused());
    }

    private synchronized boolean setPaused(boolean pause) {
        if (finished || stopRequested.get() || failed) {
            return false;
        }

        if (pause != paused()) {
            if (pause) {
                pregenerator.pause();
            } else {
                pregenerator.resume();
            }
        }
        return true;
    }

    public static boolean isPaused() {
        PregeneratorJob inst = instance.get();
        if (inst == null) {
            return true;
        }

        return inst.paused();
    }

    public record PregenProgress(double percent, long generated, long totalChunks, double chunksPerSecond,
                                 double overallChunksPerSecond, double thirtySecondChunksPerSecond,
                                 double sixtySecondChunksPerSecond, long chunksRemaining, long chunksInFlight,
                                 long eta, long elapsed,
                                 String method, boolean paused, long failed, String worldName, String worldIdentity) {
    }

    public static PregenProgress progressSnapshot() {
        PregeneratorJob inst = instance.get();
        return inst == null ? null : inst.snapshot();
    }

    public synchronized PregenProgress snapshot() {
        double percent = lastTotalChunks <= 0 ? 0D : ((double) lastGenerated / (double) lastTotalChunks) * 100D;
        return new PregenProgress(
                percent,
                lastGenerated,
                lastTotalChunks,
                Math.max(0D, lastChunksPerSecond),
                Math.max(0D, lastOverallChunksPerSecond),
                Math.max(0D, lastThirtySecondChunksPerSecond),
                Math.max(0D, lastSixtySecondChunksPerSecond),
                Math.max(0L, lastChunksRemaining),
                pregenerator.getInFlightChunks(),
                lastEta,
                lastElapsed,
                lastMethod,
                paused(),
                pregenerator.getFailedChunks(),
                worldName(),
                worldIdentity());
    }

    public String worldName() {
        if (engine == null || engine.getWorld() == null) {
            return null;
        }

        return engine.getWorld().name();
    }

    public String worldIdentity() {
        if (engine == null || engine.getWorld() == null) {
            return null;
        }
        return engine.getWorld().identity();
    }

    public boolean targetsWorldIdentity(String worldIdentity) {
        if (worldIdentity == null || engine == null || engine.getWorld() == null) {
            return false;
        }

        return worldIdentity.equals(engine.getWorld().identity());
    }

    public PregeneratorJob onProgress(Consumer<Double> c) {
        onProgress.add(c);
        return this;
    }

    public PregeneratorJob whenDone(Runnable r) {
        whenDone.add(r);
        return this;
    }

    private void requestStop() {
        if (!stopRequested.compareAndSet(false, true)) {
            return;
        }
        pregenerator.close();
        stopSignal.countDown();
        worker.interrupt();
    }

    @Override
    public void onTick(double chunksPerSecond, double chunksPerMinute, double regionsPerMinute, double percent, long generated, long totalChunks, long chunksRemaining, long eta, long elapsed, String method, boolean cached) {
        PregenRates rateSnapshot = pregenerator.getRates();
        synchronized (this) {
            lastChunksPerSecond = chunksPerSecond;
            lastOverallChunksPerSecond = rateSnapshot.overall();
            lastThirtySecondChunksPerSecond = rateSnapshot.thirtySecond();
            lastSixtySecondChunksPerSecond = rateSnapshot.sixtySecond();
            lastChunksRemaining = chunksRemaining;
            lastGenerated = generated;
            lastTotalChunks = totalChunks;
            lastEta = eta;
            lastElapsed = elapsed;
            lastMethod = method;
        }

        for (Consumer<Double> i : onProgress) {
            i.accept(percent);
        }

        dispatchApiPhases(apiPhases.onTick(paused()));
    }

    private void dispatchApiPhases(List<PregenApiPhase> phases) {
        if (phases.isEmpty()) {
            return;
        }

        PregenApiSink sink = IrisServices.getOrNull(PregenApiSink.class);
        if (sink == null) {
            return;
        }

        PregenProgress progress = snapshot();
        for (PregenApiPhase phase : phases) {
            try {
                sink.pregen(phase, progress);
            } catch (Throwable error) {
                IrisLogging.reportError("Iris pregeneration API dispatch failed for phase " + phase + ".", error);
            }
        }
    }

    private boolean reachedTotal() {
        return lastTotalChunks > 0L && lastGenerated >= lastTotalChunks;
    }

    @Override
    public void onChunkGenerating(int x, int z) {
    }

    @Override
    public void onChunkGenerated(int x, int z, boolean cached) {
    }

    @Override
    public void onRegionGenerated(int x, int z) {
        broadcastRegionDelta(x, z, IrisMessage.PregenRegionDelta.STATE_DONE);
    }

    private void broadcastRegionDelta(int regionX, int regionZ, int state) {
        IrisProtocolServer protocolServer = IrisServices.getOrNull(IrisProtocolServer.class);
        if (protocolServer == null) {
            return;
        }
        protocolServer.broadcastPregenRegionDelta(pregenerator.getJobId(), regionX, regionZ, state);
    }

    @Override
    public void onRegionGenerating(int x, int z) {
        broadcastRegionDelta(x, z, IrisMessage.PregenRegionDelta.STATE_GENERATING);
    }

    @Override
    public void onChunkCleaned(int x, int z) {
    }

    @Override
    public void onRegionSkipped(int x, int z) {
    }

    @Override
    public void onNetworkStarted(int x, int z) {
    }

    @Override
    public void onNetworkFailed(int x, int z) {
    }

    @Override
    public void onNetworkReclaim(int revert) {
    }

    @Override
    public void onNetworkGeneratedChunk(int x, int z) {
    }

    @Override
    public void onNetworkDownloaded(int x, int z) {
    }

    @Override
    public void onClose() {
        finished = true;
        dispatchApiPhases(apiPhases.onClose(reachedTotal()));
        instance.compareAndSet(this, null);
        whenDone.forEach(Runnable::run);
    }

    @Override
    public void onSaving() {
        dispatchApiPhases(apiPhases.onSaving());
    }

    @Override
    public void onChunkExistsInRegionGen(int x, int z) {
    }

    public boolean paused() {
        return pregenerator.paused();
    }

    private static PregenSavedChunkStatus savedChunks(Engine engine) {
        IrisWorld world = engine == null ? null : engine.getWorld();
        File folder = world == null ? null : world.worldFolder();
        return folder == null ? null : PregenSavedChunkStatus.fromWorld(folder.toPath());
    }

    public record Configuration(
            PregenTask task,
            PregeneratorMethod method,
            Engine engine,
            Runnable preparation
    ) {
        public Configuration {
            Objects.requireNonNull(task, "Pregen task");
            Objects.requireNonNull(method, "Pregen method");
            Objects.requireNonNull(preparation, "Pregen preparation");
        }
    }
}
