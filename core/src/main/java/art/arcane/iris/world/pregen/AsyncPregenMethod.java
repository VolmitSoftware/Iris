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

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.lifecycle.WorldLifecycleService;
import art.arcane.volmlib.nativelib.terrain.NativeWorkerPool;
import java.util.Map;
import java.util.Objects;
import art.arcane.iris.world.IrisPaperLikeBackendMode;
import art.arcane.iris.world.IrisRuntimeSchedulerMode;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.memory.HeapHeadroomMonitor;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.world.IrisToolbelt;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.platform.bukkit.nms.INMSBinding;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.math.M;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.world.task.J;
import io.papermc.lib.PaperLib;
import org.bukkit.Chunk;
import org.bukkit.World;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

public class AsyncPregenMethod implements PregeneratorMethod {
    // THREAD_COUNT records the pool's original size while boosted; BOOST_HOLDERS counts live
    // jobs holding the boost. Pairing them per instance stops a dying job (whose close can
    // land minutes after its replacement started) from shrinking the pool under the live job.
    private static final AtomicInteger THREAD_COUNT = new AtomicInteger();
    private static final AtomicInteger BOOST_HOLDERS = new AtomicInteger();
    private static final long CLOSE_DRAIN_WARNING_SECONDS = 20L;
    private static final long CLOSE_DRAIN_TIMEOUT_SECONDS = 60L;
    private static final long FLUSH_TIMEOUT_SECONDS = 120L;
    private static final long MANTLE_CLEANUP_DRAIN_SECONDS = 60L;
    private static final long CHUNK_FLUSH_DRAIN_SECONDS = 30L;
    private static final long ADMISSION_WAIT_BOUND_MS = 500L;
    private final World world;
    private final IrisRuntimeSchedulerMode runtimeSchedulerMode;
    private final IrisPaperLikeBackendMode paperLikeBackendMode;
    private final boolean foliaRuntime;
    private final String backendMode;
    private final int workerPoolThreads;
    private final int runtimeCpuThreads;
    private final int pregenWorkerThreads;
    private final Method directChunkAtAsyncUrgentMethod;
    private final Method directChunkAtAsyncMethod;
    private final String chunkAccessMode;
    private final ChunkRequestExecutor executor;
    private final Executor slowRequestExecutor;
    private final PregenChunkFlush chunkIoFlush;
    private final PregenSerialWorker chunkFlush;
    private final PregenSerialWorker mantleCleanup;
    private final PregenAdmissionGate admission;
    private final int slowRequestWarningSeconds;
    private final int slowRequestWarnIntervalMs;
    private final boolean urgent;
    private final ConcurrentHashMap<Long, AtomicInteger> regionPending;
    private final ConcurrentHashMap<Long, Queue<Chunk>> regionChunks;
    private final Queue<CompletableFuture<Void>> pendingEvictions;
    private final PregenConcurrencyController concurrency;
    private final AtomicLong lastSlowRequestLogAt = new AtomicLong(0L);
    private final AtomicLong lastFailedReleaseLogAt = new AtomicLong(0L);
    private final AtomicInteger suppressedSlowRequestLogs = new AtomicInteger();
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicLong submitted = new AtomicLong();
    private final AtomicLong completed = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private final AtomicLong lastProgressAt = new AtomicLong(M.ms());
    private final AtomicBoolean closing = new AtomicBoolean();
    private final PregenHydrology hydrology = new PregenHydrology(this::resolveMetricsEngine);
    private final PregenInFlightRequests inFlightRequests = new PregenInFlightRequests();
    private final AtomicReference<GenerationFailure> generationFailure = new AtomicReference<>();
    private final AtomicBoolean holdsWorkerBoost = new AtomicBoolean();
    private final AtomicInteger retentionCuts = new AtomicInteger();
    private final RetainedChunkBytes retainedChunkBytes = new RetainedChunkBytes();
    private final HeapHeadroomMonitor.Listener retentionLimit = this::limitRetention;
    private volatile Engine metricsEngine;
    private volatile PregenChunkRetention retention;

    public AsyncPregenMethod(World world, int unusedThreads) {
        this(world, false);
    }

    private AsyncPregenMethod(World world, boolean strictSerial) {
        if (!PaperLib.isPaper()) {
            throw new UnsupportedOperationException("Cannot use PaperAsync on non paper!");
        }

        this.world = world;
        IrisSettings.IrisSettingsPregen pregen = IrisSettings.get().getPregen();
        this.runtimeSchedulerMode = IrisRuntimeSchedulerMode.resolve(pregen);
        this.foliaRuntime = runtimeSchedulerMode == IrisRuntimeSchedulerMode.FOLIA;
        ChunkAsyncMethodSelection chunkAsyncMethodSelection = resolveChunkAsyncMethodSelection(world);
        this.directChunkAtAsyncUrgentMethod = chunkAsyncMethodSelection.urgentMethod();
        this.directChunkAtAsyncMethod = chunkAsyncMethodSelection.standardMethod();
        this.chunkAccessMode = chunkAsyncMethodSelection.mode();
        int detectedWorkerPoolThreads = resolveWorkerPoolThreads();
        int detectedCpuThreads = Math.max(1, Runtime.getRuntime().availableProcessors());
        this.pregenWorkerThreads = workerThreadTarget(!foliaRuntime && !strictSerial && detectedWorkerPoolThreads > 0);
        if (foliaRuntime) {
            this.paperLikeBackendMode = IrisPaperLikeBackendMode.AUTO;
            this.backendMode = "folia-region";
            this.executor = new FoliaRegionExecutor();
        } else {
            this.paperLikeBackendMode = resolvePaperLikeBackendMode(pregen);
            if (paperLikeBackendMode == IrisPaperLikeBackendMode.SERVICE) {
                this.executor = new ServiceExecutor();
                this.backendMode = "paper-service";
            } else {
                this.executor = new TicketExecutor();
                this.backendMode = "paper-ticket";
            }
        }
        // No fixed in-flight cap: the controller climbs to the limit the measured completion rate supports.
        int ceiling = strictSerial ? 1 : Integer.MAX_VALUE;
        this.workerPoolThreads = detectedWorkerPoolThreads;
        this.runtimeCpuThreads = detectedCpuThreads;
        this.admission = new PregenAdmissionGate(ceiling, ADMISSION_WAIT_BOUND_MS, M::ms);
        this.slowRequestWarningSeconds = pregen.getChunkLoadTimeoutSeconds();
        this.slowRequestExecutor = CompletableFuture.delayedExecutor(this.slowRequestWarningSeconds, TimeUnit.SECONDS);
        // Never the shared Iris IO pool: the mantle loads tectonic plates on that pool, and a
        // Moonrise flush parks until the level's pending IO settles. Filling the pool with parked
        // flushes left generation waiting on plate loads that could never run.
        this.chunkFlush = new PregenSerialWorker("Iris Pregen Chunk Flush", world.getName());
        this.chunkIoFlush = new PregenChunkFlush(chunkFlush.executor(), () -> INMS.get().flushChunkIO(world));
        this.mantleCleanup = new PregenSerialWorker("Iris Pregen Mantle Cleanup", world.getName());
        this.slowRequestWarnIntervalMs = pregen.getTimeoutWarnIntervalMs();
        this.urgent = false;
        this.regionPending = new ConcurrentHashMap<>();
        this.regionChunks = new ConcurrentHashMap<>();
        this.pendingEvictions = new ConcurrentLinkedQueue<>();
        this.concurrency = PregenConcurrencyController.forHeap(ceiling, admission::wake);
    }

    public static AsyncPregenMethod strictSerial(World world) {
        return new AsyncPregenMethod(world, true);
    }

    private IrisPaperLikeBackendMode resolvePaperLikeBackendMode(IrisSettings.IrisSettingsPregen pregen) {
        IrisPaperLikeBackendMode configuredMode = pregen.getPaperLikeBackendMode();
        if (configuredMode != IrisPaperLikeBackendMode.AUTO) {
            return configuredMode;
        }

        return IrisPaperLikeBackendMode.TICKET;
    }

    private static int resolveWorkerPoolThreads() {
        try {
            return workerPool().threadCount();
        } catch (Throwable e) {
            PregenDiagnostics.probeFailed("native worker pool size", e);
        }

        return -1;
    }

    private static long rkey(int rx, int rz) {
        return (((long) rx) << 32) | (rz & 0xFFFFFFFFL);
    }

    private void onChunkCompleted(int x, int z, Chunk chunk) {
        if (chunk == null) {
            return;
        }

        try {
            long rk = rkey(x >> 5, z >> 5);
            regionChunks.compute(rk, (key, existing) -> {
                Queue<Chunk> chunks = existing == null ? new ConcurrentLinkedQueue<>() : existing;
                chunks.add(chunk);
                return chunks;
            });
            AtomicInteger pending = regionPending.get(rk);
            if (pending != null && pending.decrementAndGet() == 0) {
                onRegionDrained(rk);
            }
        } catch (Throwable e) {
            IrisLogging.reportError(e);
        }
    }

    private void onChunkFailedToLoad(int x, int z) {
        try {
            long rk = rkey(x >> 5, z >> 5);
            AtomicInteger pending = regionPending.get(rk);
            if (pending != null && pending.decrementAndGet() == 0) {
                onRegionDrained(rk);
            }
        } catch (Throwable e) {
            IrisLogging.reportError(e);
        }

        long now = M.ms();
        long last = lastFailedReleaseLogAt.get();
        if (now - last >= slowRequestWarnIntervalMs && lastFailedReleaseLogAt.compareAndSet(last, now)) {
            IrisLogging.warn("Released region slot for failed chunk at " + x + "," + z + ". " + metricsSnapshot());
        }
    }

    @Override
    public void onRegionBounds(int minRegionX, int minRegionZ, int maxRegionX, int maxRegionZ) {
        retention = createRetention(minRegionX, minRegionZ, maxRegionX, maxRegionZ);
        hydrology.bound(minRegionX, minRegionZ, maxRegionX, maxRegionZ);
    }

    private PregenChunkRetention createRetention(int minRegionX, int minRegionZ, int maxRegionX, int maxRegionZ) {
        if (foliaRuntime) {
            return null;
        }
        try {
            INMSBinding binding = INMS.get();
            int radius = binding.fullChunkDependencyRadius();
            if (radius < 0 || radius > 31) {
                return null;
            }
            PregenChunkRetention.Tickets tickets = new PregenChunkRetention.Tickets() {
                @Override
                public void retain(int chunkX, int chunkZ) {
                    binding.retainChunk(world, chunkX, chunkZ);
                }

                @Override
                public void release(int chunkX, int chunkZ) {
                    binding.releaseChunk(world, chunkX, chunkZ);
                }
            };
            return new PregenChunkRetention(tickets, radius, minRegionX, minRegionZ, maxRegionX, maxRegionZ);
        } catch (Throwable e) {
            PregenDiagnostics.probeFailed("pregen chunk retention for world " + world.getName(), e);
            return null;
        }
    }

    /**
     * Bounds retention by bytes: the chunks it holds now plus the headroom between the setpoint and the live set
     * without the marking cycle's garbage, at the heap cost of one retained chunk. That cost is measured only until the
     * first cut, while the retained count still follows the pregen rather than the heap.
     */
    private void limitRetention(HeapHeadroomMonitor.Collection collection) {
        PregenChunkRetention active = retention;
        if (active == null) {
            return;
        }
        try {
            int held = active.size();
            if (retentionCuts.get() == 0) {
                retainedChunkBytes.sample(held, collection.liveBytes() - MemoryBudget.get().retainedBytes());
            }
            double perChunk = retainedChunkBytes.perChunk();
            if (Double.isNaN(perChunk)) {
                return;
            }
            double available = held * perChunk + (double) (collection.setpointBytes() - collection.cycleLiveBytes());
            int capacity = (int) Math.max(0D, Math.min(Integer.MAX_VALUE, available / perChunk));
            active.limit(capacity);
            if (capacity < held) {
                retentionCuts.incrementAndGet();
            }
        } catch (Throwable e) {
            IrisLogging.reportError(e);
        }
    }

    private void retainAround(int x, int z) {
        PregenChunkRetention active = retention;
        if (active == null) {
            return;
        }
        try {
            active.retainAround(x, z);
        } catch (Throwable e) {
            retention = null;
            IrisLogging.reportError("Async pregen chunk retention failed at " + x + "," + z + " in world " + world.getName()
                    + "; neighbouring regions reload their borders from disk from now on.", e);
            try {
                active.releaseAll();
            } catch (Throwable releaseFailure) {
                IrisLogging.reportError(releaseFailure);
            }
        }
    }

    private void releaseRetention() {
        PregenChunkRetention active = retention;
        if (active != null) {
            double perChunk = retainedChunkBytes.perChunk();
            IrisLogging.info("Pregen chunk retention: peak " + active.peak() + " chunks, " + retentionCuts.get()
                    + " cuts to the heap budget, " + (Double.isNaN(perChunk) ? "unmeasured" : (Math.round(perChunk / 1024D) + " KiB"))
                    + " per retained chunk.");
            active.releaseAll();
        }
    }

    @Override
    public void onRegionsAhead(List<long[]> regions) {
        if (!closing.get()) {
            hydrology.prepare(regions);
        }
    }

    @Override
    public void onRegionSubmitted(int regionX, int regionZ) {
        try {
            long rk = rkey(regionX, regionZ);
            AtomicInteger pending = regionPending.get(rk);
            if (pending == null || pending.decrementAndGet() == 0) {
                onRegionDrained(rk);
            }
        } catch (Throwable e) {
            IrisLogging.reportError(e);
        }
    }

    private void onRegionDrained(long rk) {
        regionPending.remove(rk);
        PregenChunkRetention active = retention;
        if (active != null) {
            active.drained((int) (rk >> 32), (int) rk);
        }
        evictRegion(rk);
    }

    private CompletableFuture<Void> evictRegion(long c) {
        if (IrisToolbelt.isServerStopping()) {
            return CompletableFuture.completedFuture(null);
        }
        Queue<Chunk> chunks = regionChunks.remove(c);
        if (chunks == null || chunks.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }

        CompletableFuture<Void> eviction;
        if (foliaRuntime) {
            eviction = evictFoliaRegion(chunks);
        } else {
            eviction = J.sfut(() -> {
                for (Chunk chunk : chunks) {
                    if (chunk != null) {
                        unloadChunkSafely(chunk.getX(), chunk.getZ());
                    }
                }
            }).thenCompose(ignored -> flushChunkIOAsync());
        }
        return trackEviction(eviction);
    }

    private CompletableFuture<Void> evictFoliaRegion(Queue<Chunk> chunks) {
        List<CompletableFuture<Void>> unloads = new ArrayList<>(chunks.size());
        for (Chunk chunk : chunks) {
            if (chunk == null) {
                continue;
            }
            int chunkX = chunk.getX();
            int chunkZ = chunk.getZ();
            unloads.add(J.runRegionFuture(world, chunkX, chunkZ, () -> unloadChunkSafely(chunkX, chunkZ)));
        }

        CompletableFuture<Void> unloaded = CompletableFuture.allOf(unloads.toArray(CompletableFuture[]::new));
        if (unloads.isEmpty()) {
            return unloaded;
        }
        return unloaded.thenCompose(ignored -> flushChunkIOAsync());
    }

    private CompletableFuture<Void> flushChunkIOAsync() {
        return chunkIoFlush.request();
    }

    private CompletableFuture<Void> trackEviction(CompletableFuture<Void> eviction) {
        pendingEvictions.add(eviction);
        eviction.whenComplete((ignored, failure) -> {
            pendingEvictions.remove(eviction);
            if (failure != null) {
                IrisLogging.reportError(failure);
            }
        });
        return eviction;
    }

    private void unloadChunkSafely(int cx, int cz) {
        try {
            world.removePluginChunkTicket(cx, cz, BukkitPlatform.plugin());
        } catch (Throwable e) {
            IrisLogging.reportError("Async pregen could not release the plugin chunk ticket at " + cx + "," + cz
                    + " in world " + world.getName() + "; the chunk stays pinned in memory.", e);
        }

        try {
            if (!INMS.get().saveAndUnloadChunk(world, cx, cz)) {
                world.unloadChunk(cx, cz, true);
            }
        } catch (Throwable e) {
            IrisLogging.reportError(e);
        }
    }

    private void flushAllRemainingChunks() {
        if (IrisToolbelt.isServerStopping()) {
            return;
        }
        List<Long> keys = new ArrayList<>(regionChunks.keySet());
        List<CompletableFuture<Void>> evictions = new ArrayList<>(keys.size() + pendingEvictions.size());
        for (Long regionKey : keys) {
            evictions.add(evictRegion(regionKey));
        }
        evictions.addAll(pendingEvictions);

        CompletableFuture<Void> evictionsComplete = CompletableFuture.allOf(
                evictions.toArray(CompletableFuture[]::new));
        CompletableFuture<Void> settledEvictions = evictionsComplete.handle((ignored, failure) -> null);
        CompletableFuture<Void> flush = foliaRuntime
                ? settledEvictions
                : settledEvictions.thenCompose(ignored -> IrisToolbelt.isServerStopping()
                        ? CompletableFuture.completedFuture(null)
                        : flushChunkIOAsync());

        long started = System.nanoTime();
        long timeoutNanos = TimeUnit.SECONDS.toNanos(FLUSH_TIMEOUT_SECONDS);
        try {
            while (!IrisToolbelt.isServerStopping()) {
                long remaining = timeoutNanos - (System.nanoTime() - started);
                if (remaining <= 0L) {
                    throw new TimeoutException();
                }
                try {
                    flush.get(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(100L)), TimeUnit.NANOSECONDS);
                    return;
                } catch (TimeoutException e) {
                    if (System.nanoTime() - started >= timeoutNanos) {
                        throw e;
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            IrisLogging.warn("Interrupted while flushing pregen chunks for " + world.getName() + ".");
        } catch (TimeoutException e) {
            IrisLogging.warn("Pregen chunk flush for " + world.getName() + " did not finish in " + FLUSH_TIMEOUT_SECONDS
                    + "s, continuing shutdown. " + keys.size() + " region(s) queued.");
        } catch (Throwable e) {
            IrisLogging.reportError(e);
        }
    }

    private Chunk onChunkFutureFailure(int x, int z, Throwable throwable) {
        IrisLogging.reportError("Failed async pregen chunk load at " + x + "," + z + ".", throwable);

        try {
            IrisLogging.warn("Async pregen state at the failed chunk " + x + "," + z + ". " + metricsSnapshot());
        } catch (Throwable e) {
            PregenDiagnostics.probeFailed("pregen metrics snapshot", e);
        }

        return null;
    }

    private void completeChunk(int x, int z, PregenListener listener, Chunk chunk, Throwable throwable) {
        PregenListener owner = inFlightRequests.settle(PregenInFlightRequests.key(x, z));
        if (owner == null) {
            return;
        }
        settleChunk(x, z, owner, chunk, throwable, true);
    }

    private void settleChunk(int x, int z, PregenListener listener, Chunk chunk, Throwable throwable, boolean reportFailure) {
        boolean success = false;
        try {
            if (throwable != null) {
                if (reportFailure) {
                    onChunkFutureFailure(x, z, throwable);
                }
                onChunkFailedToLoad(x, z);
                listener.onChunkFailed(x, z);
            } else if (chunk == null) {
                onChunkFailedToLoad(x, z);
                listener.onChunkFailed(x, z);
            } else {
                listener.onChunkGenerated(x, z);
                // Paper-like chunk futures complete on the server thread; the covered-neighbour scan
                // (and any plate it has to load back) belongs on the cleanup thread, not in the tick.
                if (!mantleCleanup.submit(() -> cleanupMantleChunksCoveredBy(x, z, listener))) {
                    cleanupMantleChunksCoveredBy(x, z, listener);
                }
                onChunkCompleted(x, z, chunk);
                success = true;
            }
        } catch (Throwable e) {
            IrisLogging.reportError(e);
        } finally {
            markFinished(success);
        }
    }

    private void onSlowRequest(int x, int z) {
        if (closing.get()) {
            return;
        }

        long now = M.ms();
        long last = lastSlowRequestLogAt.get();
        if (now - last < slowRequestWarnIntervalMs || !lastSlowRequestLogAt.compareAndSet(last, now)) {
            suppressedSlowRequestLogs.incrementAndGet();
            return;
        }

        int suppressed = suppressedSlowRequestLogs.getAndSet(0);
        String suppressedText = suppressed <= 0 ? "" : " suppressed=" + suppressed;
        IrisLogging.debug("Async pregen chunk load at " + x + "," + z
                + " is still pending after " + slowRequestWarningSeconds + "s."
                + " limit=" + concurrency.limit()
                + suppressedText + " " + metricsSnapshot());
    }

    /** The chunk worker count a pregeneration on this server raises the pool to, known before any run starts. */
    public static int plannedWorkerThreads() {
        boolean foliaRuntime = IrisRuntimeSchedulerMode.resolve(IrisSettings.get().getPregen()) == IrisRuntimeSchedulerMode.FOLIA;
        return workerThreadTarget(!foliaRuntime && resolveWorkerPoolThreads() > 0);
    }

    private static int workerThreadTarget(boolean expanded) {
        return pregenWorkerThreadTarget(Math.max(1, Runtime.getRuntime().availableProcessors()),
                HeapHeadroomMonitor.get().maxBytes(), expanded);
    }

    static int pregenWorkerThreadTarget(int availableProcessors, long maximumHeapBytes, boolean expanded) {
        int baseline = Math.max(2, availableProcessors);
        if (!expanded || maximumHeapBytes < (16L << 30)) {
            return baseline;
        }
        return Math.max(baseline, (int) Math.min(32L, (long) baseline * 2L));
    }

    static <T> CompletableFuture<T> observeSlowRequest(CompletableFuture<T> future, Executor executor, Runnable onSlowRequest) {
        executor.execute(() -> {
            if (!future.isDone()) {
                onSlowRequest.run();
            }
        });
        return future;
    }

    private String metricsSnapshot() {
        long stalledFor = Math.max(0L, M.ms() - lastProgressAt.get());
        return "world=" + world.getName()
                + " limit=" + concurrency.limit()
                + " inFlight=" + inFlight.get()
                + " submitted=" + submitted.get()
                + " completed=" + completed.get()
                + " failed=" + failed.get()
                + " cleanupBacklog=" + mantleCleanup.pending()
                + " stalledForMs=" + stalledFor;
    }

    private void markSubmitted(int x, int z, PregenListener listener) {
        inFlightRequests.add(PregenInFlightRequests.key(x, z), listener);
        submitted.incrementAndGet();
        inFlight.incrementAndGet();
    }

    @Override
    public void onChunkGenerationFailed(int chunkX, int chunkZ, Throwable failure) {
        GenerationFailure recorded = new GenerationFailure(chunkX, chunkZ, failure);
        if (generationFailure.compareAndSet(null, recorded)) {
            IrisLogging.error("Async pregen aborting: Iris failed to generate chunk " + chunkX + "," + chunkZ
                    + " and the server's chunk system will not complete the " + inFlightRequests.size()
                    + " outstanding chunk request(s). " + metricsSnapshot());
        }
        failOutstandingRequests(failure);
    }

    private void failOutstandingRequests(Throwable failure) {
        Map<Long, PregenListener> outstanding = inFlightRequests.drain();
        for (Map.Entry<Long, PregenListener> entry : outstanding.entrySet()) {
            long key = entry.getKey();
            settleChunk(PregenInFlightRequests.chunkX(key), PregenInFlightRequests.chunkZ(key), entry.getValue(),
                    null, failure, false);
        }
        admission.wake();
    }

    private void throwIfGenerationFailed() {
        GenerationFailure failure = generationFailure.get();
        if (failure != null) {
            throw new IllegalStateException("Pregen aborted: Iris failed to generate chunk " + failure.chunkX() + ","
                    + failure.chunkZ() + " in world " + world.getName()
                    + " and the server's chunk system stopped completing requests.", failure.cause());
        }
    }

    private void abandonOutstandingRequests(PregenAdmissionGate.Drain drain) {
        Map<Long, PregenListener> abandoned = inFlightRequests.drain();
        IrisLogging.error("Async pregen abandoned " + abandoned.size() + " chunk request(s) that did not complete within "
                + CLOSE_DRAIN_TIMEOUT_SECONDS + "s of closing (" + drain.outstanding()
                + " permit(s) still held). They are not cached and regenerate on the next run. " + metricsSnapshot());
        IllegalStateException cause = new IllegalStateException(
                "Async chunk request never completed before the pregen closed in world " + world.getName() + ".");
        for (Map.Entry<Long, PregenListener> entry : abandoned.entrySet()) {
            long key = entry.getKey();
            settleChunk(PregenInFlightRequests.chunkX(key), PregenInFlightRequests.chunkZ(key), entry.getValue(),
                    null, cause, false);
        }
    }

    private void markFinished(boolean success) {
        if (success) {
            completed.incrementAndGet();
            concurrency.chunkCompleted();
        } else {
            failed.incrementAndGet();
        }

        lastProgressAt.set(M.ms());
        int after = inFlight.decrementAndGet();
        if (after < 0) {
            inFlight.compareAndSet(after, 0);
        }
        admission.release();
    }

    private void recordAdaptiveWait(long waitedMs) {
        Engine engine = resolveMetricsEngine();
        if (engine != null) {
            engine.getMetrics().getPregenWaitAdaptive().put(waitedMs);
        }
    }

    private void recordPermitWait(long waitedMs) {
        Engine engine = resolveMetricsEngine();
        if (engine != null) {
            engine.getMetrics().getPregenWaitPermit().put(waitedMs);
        }
    }

    private void cleanupMantleChunksCoveredBy(int x, int z, PregenListener listener) {
        Engine engine = resolveMetricsEngine();
        if (engine != null) {
            try {
                engine.getMantle().cleanupChunksCoveredBy(x, z, true, listener::onChunkCleaned);
            } catch (Throwable e) {
                IrisLogging.reportError("Async pregen mantle cleanup failed at chunk " + x + "," + z
                        + " in world " + world.getName() + "; tectonic plates for that chunk stay resident.", e);
            }
        }
    }

    private Engine resolveMetricsEngine() {
        Engine cachedEngine = metricsEngine;
        if (cachedEngine != null) {
            return cachedEngine;
        }

        if (!IrisToolbelt.isIrisWorld(world)) {
            return null;
        }

        try {
            Engine resolvedEngine = IrisToolbelt.access(world).getEngine();
            if (resolvedEngine != null) {
                metricsEngine = resolvedEngine;
            }
            return resolvedEngine;
        } catch (Throwable e) {
            PregenDiagnostics.probeFailed("engine access for world " + world.getName(), e);
            return null;
        }
    }

    @Override
    public void init() {
        IrisLogging.info("Async pregen init: world=" + world.getName()
                + ", mode=" + runtimeSchedulerMode.name().toLowerCase(Locale.ROOT)
                + ", backend=" + backendMode
                + ", chunkAccess=" + chunkAccessMode
                + ", limit=" + concurrency.limit()
                + ", workerPoolThreads=" + workerPoolThreads
                + ", cpuThreads=" + runtimeCpuThreads
                + ", pregenWorkerThreads=" + pregenWorkerThreads
                + ", urgent=" + urgent
                + ", slowWarning=" + slowRequestWarningSeconds + "s");
        synchronized (this) {
            if (!closing.get() && workerPoolThreads > 0 && holdsWorkerBoost.compareAndSet(false, true)) {
                acquireWorkerThreadBoost(pregenWorkerThreads);
            }
        }
        concurrency.start();
        HeapHeadroomMonitor.get().addListener(retentionLimit);
    }

    @Override
    public String getMethod(int x, int z) {
        return "Async";
    }

    @Override
    public boolean isAsyncChunkMode() {
        return true;
    }

    @Override
    public void close() {
        closing.set(true);
        concurrency.stop();
        HeapHeadroomMonitor.get().removeListener(retentionLimit);
        hydrology.close();
        admission.wake();

        // A stop request interrupts the pregen worker; shield the drain and flush so chunks still hit disk.
        boolean interrupted = Thread.interrupted();
        try {
            PregenAdmissionGate.Drain drain = admission.awaitDrain(
                    CLOSE_DRAIN_WARNING_SECONDS,
                    TimeUnit.SECONDS,
                    CLOSE_DRAIN_TIMEOUT_SECONDS,
                    TimeUnit.SECONDS,
                    () -> IrisLogging.warn("Async pregen is still draining outstanding chunks. " + metricsSnapshot())
            );
            interrupted |= drain.interrupted();
            if (!drain.drained()) {
                abandonOutstandingRequests(drain);
            }
            syncGenerationHistory();

            mantleCleanup.close(MANTLE_CLEANUP_DRAIN_SECONDS, TimeUnit.SECONDS);
            releaseRetention();
            flushAllRemainingChunks();
            chunkFlush.close(CHUNK_FLUSH_DRAIN_SECONDS, TimeUnit.SECONDS);
            executor.shutdown();
        } finally {
            try {
                synchronized (this) {
                    if (holdsWorkerBoost.compareAndSet(true, false)) {
                        releaseWorkerThreadBoost();
                    }
                }
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }

    private void syncGenerationHistory() {
        Engine engine = resolveMetricsEngine();
        if (engine == null) {
            return;
        }
        try {
            engine.syncGenerationHistory();
        } catch (Throwable e) {
            IrisLogging.reportError("Async pregen could not force generation history to stable storage for world "
                    + world.getName() + ".", e);
        }
    }

    private boolean isCancelled() {
        return closing.get() || generationFailure.get() != null || Thread.currentThread().isInterrupted();
    }

    @Override
    public void save() {
    }

    @Override
    public boolean supportsRegions(int x, int z, PregenListener listener) {
        return false;
    }

    @Override
    public void generateRegion(int x, int z, PregenListener listener) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void generateChunk(int x, int z, PregenListener listener) {
        throwIfGenerationFailed();
        listener.onChunkGenerating(x, z);
        if (isCancelled()) {
            return;
        }

        PregenAdmissionGate.Wait waited;
        try {
            waited = admission.admit(() -> !concurrency.admits(inFlight.get()), this::isCancelled);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }

        if (waited == null) {
            return;
        }

        if (waited.adaptiveMs() > 0L) {
            recordAdaptiveWait(waited.adaptiveMs());
        }

        if (waited.permitMs() > 0L) {
            recordPermitWait(waited.permitMs());
        }

        throwIfGenerationFailed();
        regionPending.computeIfAbsent(rkey(x >> 5, z >> 5), k -> new AtomicInteger(1)).incrementAndGet();
        retainAround(x, z);
        markSubmitted(x, z, listener);
        executor.generate(x, z, listener);
        GenerationFailure failure = generationFailure.get();
        if (failure != null) {
            failOutstandingRequests(failure.cause());
        }
    }

    private CompletableFuture<Chunk> requestChunkAsync(int x, int z) {
        Throwable failure = null;

        if (directChunkAtAsyncUrgentMethod != null) {
            try {
                return invokeChunkFuture(directChunkAtAsyncUrgentMethod, x, z, true, urgent);
            } catch (Throwable e) {
                failure = e;
            }
        }

        if (directChunkAtAsyncMethod != null) {
            try {
                return invokeChunkFuture(directChunkAtAsyncMethod, x, z, true, urgent);
            } catch (Throwable e) {
                if (failure == null) {
                    failure = e;
                }
            }
        }

        try {
            CompletableFuture<Chunk> future = PaperLib.getChunkAtAsync(world, x, z, true, urgent);
            if (future != null) {
                return future;
            }
        } catch (Throwable e) {
            if (failure == null) {
                failure = e;
            }
        }

        if (failure == null) {
            failure = new IllegalStateException("Chunk async access returned no future.");
        }

        return CompletableFuture.failedFuture(new IllegalStateException("Failed to request async chunk " + x + "," + z + " in world " + world.getName(), failure));
    }

    private CompletableFuture<Chunk> requestMonitoredChunkAsync(int x, int z) {
        return observeSlowRequest(requestChunkAsync(x, z), slowRequestExecutor, () -> onSlowRequest(x, z));
    }

    @SuppressWarnings("unchecked")
    private CompletableFuture<Chunk> invokeChunkFuture(Method method, int x, int z, boolean generate, boolean urgentRequest) throws Throwable {
        Object result;
        try {
            if (method.getParameterCount() == 4) {
                result = method.invoke(world, x, z, generate, urgentRequest);
            } else {
                result = method.invoke(world, x, z, generate);
            }
        } catch (InvocationTargetException e) {
            throw e.getCause() == null ? e : e.getCause();
        }

        if (result instanceof CompletableFuture<?>) {
            return (CompletableFuture<Chunk>) result;
        }

        throw new IllegalStateException("Chunk async method returned a non-future result.");
    }

    private static ChunkAsyncMethodSelection resolveChunkAsyncMethodSelection(World world) {
        if (world == null) {
            return new ChunkAsyncMethodSelection(null, null, "paperlib");
        }

        Class<?> worldClass = world.getClass();
        Method urgentMethod = resolveChunkAsyncMethod(worldClass, int.class, int.class, boolean.class, boolean.class);
        Method standardMethod = resolveChunkAsyncMethod(worldClass, int.class, int.class, boolean.class);
        if (urgentMethod != null) {
            return new ChunkAsyncMethodSelection(urgentMethod, standardMethod, "world#getChunkAtAsync(int,int,boolean,boolean)");
        }
        if (standardMethod != null) {
            return new ChunkAsyncMethodSelection(null, standardMethod, "world#getChunkAtAsync(int,int,boolean)");
        }
        return new ChunkAsyncMethodSelection(null, null, "paperlib");
    }

    private static Method resolveChunkAsyncMethod(Class<?> worldClass, Class<?>... parameterTypes) {
        try {
            return worldClass.getMethod("getChunkAtAsync", parameterTypes);
        } catch (NoSuchMethodException ignored) {
        }

        try {
            return World.class.getMethod("getChunkAtAsync", parameterTypes);
        } catch (NoSuchMethodException ignored) {
        }

        return null;
    }

    @Override
    public int inFlightChunks() {
        return Math.max(0, inFlight.get());
    }

    @Override
    public Mantle getMantle() {
        if (IrisToolbelt.isIrisWorld(world)) {
            return IrisToolbelt.access(world).getEngine().getMantle().getMantle();
        }

        return null;
    }

    public static synchronized void acquireWorkerThreadBoost(int targetThreads) {
        if (targetThreads < 1) {
            throw new IllegalArgumentException("Worker thread target must be positive");
        }
        BOOST_HOLDERS.incrementAndGet();
        increaseWorkerThreads(targetThreads);
    }

    public static synchronized void releaseWorkerThreadBoost() {
        if (BOOST_HOLDERS.get() == 0 || BOOST_HOLDERS.decrementAndGet() > 0) {
            return;
        }
        resetWorkerThreads();
    }

    private static void increaseWorkerThreads(int targetThreads) {
        try {
            NativeWorkerPool pool = workerPool();
            int threads = pool.threadCount();
            if (threads >= targetThreads) {
                return;
            }
            if (THREAD_COUNT.get() == 0) {
                THREAD_COUNT.set(threads);
            }
            pool.adjustThreadCount(targetThreads);
        } catch (Throwable e) {
            IrisLogging.reportError(e);
            IrisLogging.warn("Failed to increase worker threads, if you are on paper or a fork of it please increase it manually to " + targetThreads);
            IrisLogging.warn("For more information see https://docs.papermc.io/paper/reference/global-configuration#chunk_system_worker_threads");
        }
    }

    private static void resetWorkerThreads() {
        int original = THREAD_COUNT.get();
        if (original == 0) {
            return;
        }
        try {
            workerPool().adjustThreadCount(original);
            THREAD_COUNT.set(0);
        } catch (Throwable e) {
            IrisLogging.reportError(e);
            IrisLogging.error("Failed to reset worker threads");
        }
    }

    private static NativeWorkerPool workerPool() {
        return Objects.requireNonNull(WorldLifecycleService.get().capabilities().nativeRuntime(),
                "Native world runtime is unavailable").workers();
    }

    private interface ChunkRequestExecutor {
        void generate(int x, int z, PregenListener listener);
        default void shutdown() {}
    }

    private class FoliaRegionExecutor implements ChunkRequestExecutor {
        @Override
        public void generate(int x, int z, PregenListener listener) {
            try {
                requestMonitoredChunkAsync(x, z)
                        .whenComplete((chunk, throwable) -> completeChunk(x, z, listener, chunk, throwable));
                return;
            } catch (Throwable e) {
                PregenDiagnostics.probeFailed("folia direct chunk request at " + x + "," + z
                        + ", falling back to a region task", e);
            }

            Runnable regionTask = () -> {
                try {
                    requestMonitoredChunkAsync(x, z)
                            .whenComplete((chunk, throwable) -> completeChunk(x, z, listener, chunk, throwable));
                } catch (Throwable e) {
                    completeChunk(x, z, listener, null, e);
                }
            };

            if (!J.runRegion(world, x, z, regionTask)) {
                completeChunk(x, z, listener, null,
                        new IllegalStateException("Failed to schedule Folia region pregen task at " + x + "," + z + ". " + metricsSnapshot()));
            }
        }
    }

    private class ServiceExecutor implements ChunkRequestExecutor {
        private final ExecutorService service = new MultiBurst("Iris Async Pregen");

        public void generate(int x, int z, PregenListener listener) {
            try {
                service.submit(() -> {
                    try {
                        Chunk i = requestMonitoredChunkAsync(x, z).get();
                        completeChunk(x, z, listener, i, null);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        completeChunk(x, z, listener, null, e);
                    } catch (Throwable e) {
                        completeChunk(x, z, listener, null, e);
                    }
                });
            } catch (Throwable e) {
                completeChunk(x, z, listener, null, e);
            }
        }

        @Override
        public void shutdown() {
            service.shutdown();
        }
    }

    private class TicketExecutor implements ChunkRequestExecutor {
        @Override
        public void generate(int x, int z, PregenListener listener) {
            try {
                requestMonitoredChunkAsync(x, z)
                        .whenComplete((chunk, throwable) -> completeChunk(x, z, listener, chunk, throwable));
            } catch (Throwable e) {
                completeChunk(x, z, listener, null, e);
            }
        }
    }

    private record GenerationFailure(int chunkX, int chunkZ, Throwable cause) {
    }

    private record ChunkAsyncMethodSelection(Method urgentMethod, Method standardMethod, String mode) {
    }
}
