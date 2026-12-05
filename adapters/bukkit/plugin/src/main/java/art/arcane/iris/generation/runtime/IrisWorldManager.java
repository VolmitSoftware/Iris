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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.platform.bukkit.BukkitWorldBinding;
import art.arcane.iris.platform.bukkit.nms.INMS;
import art.arcane.iris.generation.cache.Cache;
import art.arcane.iris.platform.generation.EngineBukkitOps;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.GeneratedWorlds;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.collection.KSet;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.math.Position2;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.scheduling.ChronoLatch;
import art.arcane.iris.world.task.RegionScheduler;
import art.arcane.volmlib.util.scheduling.Looper;
import art.arcane.iris.spi.CleanupFailures;
import lombok.AccessLevel;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import org.bukkit.Chunk;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.EntitiesLoadEvent;

import java.util.concurrent.Future;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@EqualsAndHashCode(callSuper = true)
@Data
public final class IrisWorldManager extends EngineAssignedWorldManager {
    private static final long CLOSE_AWAIT_MS = 3_000;

    private final RegionScheduler scheduler;
    private final Looper looper;
    private final KList<Runnable> updateQueue = new KList<>();
    final ChronoLatch cl;
    private final ChronoLatch clw;
    private final ChronoLatch cln;
    private final ChronoLatch chunkUpdater;
    private final ChronoLatch chunkDiscovery;
    private final KMap<Long, Future<?>> cleanup = new KMap<>();
    private final ScheduledThreadPoolExecutor cleanupService;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final WorldEntitySpawner entitySpawner;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final WorldChunkMaintenance chunkMaintenance;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final MarkerSpawnScanner markerScanner;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final WorldBlockDropRouter blockDropRouter;
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    final WorldTeleportWarmup teleportWarmup = new WorldTeleportWarmup();
    private boolean looperStopped;
    private volatile boolean cleanupServiceStopped;
    volatile int entityCount = 0;
    volatile boolean entityCountValid = false;
    volatile boolean playersPresent = false;
    private KSet<Position2> injectBiomes = new KSet<>();
    volatile int loadedChunkCount = 0;

    public IrisWorldManager(Engine engine, RegionScheduler scheduler, GeneratedWorlds worlds) {
        super(engine);
        this.scheduler = scheduler;
        entitySpawner = new WorldEntitySpawner(this, scheduler, worlds);
        chunkMaintenance = new WorldChunkMaintenance(this, scheduler, new EngineBukkitOps(scheduler));
        markerScanner = new MarkerSpawnScanner(this, scheduler);
        blockDropRouter = new WorldBlockDropRouter(this, scheduler);
        chunkUpdater = new ChronoLatch(3000);
        chunkDiscovery = new ChronoLatch(5000);
        cln = new ChronoLatch(60000);
        cl = new ChronoLatch(3000);
        clw = new ChronoLatch(1000, true);
        cleanupService = createCleanupExecutor(getTarget().getWorld().name());
        looper = new Looper() {
            @Override
            protected long loop() {
                if (!isManagerStarted()) {
                    return -1L;
                }
                return callManagerTask(
                        "bukkit_world_manager_loop",
                        IrisWorldManager.this::runLoop,
                        250L);
            }
        };
        looper.setPriority(Thread.MIN_PRIORITY);
        looper.setName("Iris World Manager " + getTarget().getWorld().name());
    }

    @Override
    protected int scheduleManagerTick(Runnable tick) {
        return scheduler.repeatOnServerThread(tick, 1);
    }

    @Override
    protected void cancelManagerTick(int scheduledTaskId) {
        scheduler.cancelRepeating(scheduledTaskId);
    }

    private IrisSettings currentSettings() {
        return getEngine().getEnvironment().currentSettings();
    }

    static ScheduledThreadPoolExecutor createCleanupExecutor(String worldName) {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, runnable -> {
            Thread thread = new Thread(runnable, "Iris Mantle Cleanup " + worldName);
            thread.setPriority(Thread.MIN_PRIORITY);
            return thread;
        });
        executor.setRemoveOnCancelPolicy(true);
        executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        return executor;
    }

    private long runLoop() {
        if (getEngine().isClosed()) {
            looper.interrupt();
            return -1L;
        }

        if (!getEngine().getWorld().hasPlatformWorld() && clw.flip()) {
            scheduler.runGlobal(() -> runManagerTask(
                    "bukkit_world_manager_bind",
                    () -> BukkitWorldBinding.tryBind(getEngine().getWorld())));
        }

        if (getEngine().getWorld().hasPlatformWorld()) {
            if (chunkUpdater.flip()) {
                chunkMaintenance.updateChunks();
            }

            if (!playersPresent) {
                return 5000L;
            }

            if (chunkDiscovery.flip()) {
                chunkMaintenance.discoverChunks();
            }

            if (cln.flip()) {
                getEngine().getEngineData().cleanup(getEngine());
            }

            if (!currentSettings().getWorld().isMarkerEntitySpawningSystem()
                    && !currentSettings().getWorld().isAmbientEntitySpawningSystem()) {
                return 3000L;
            }

            entitySpawner.onAsyncTick();
        }

        return currentSettings().getWorld().getAsyncTickIntervalMS();
    }

    @Override
    public void start() {
        getData().prepareBlockDropRules();
        super.start();
        if (!looper.isAlive()) {
            looper.start();
        }
    }

    Runnable managedTask(String operation, Runnable task) {
        return () -> runManagerTask(operation, task);
    }

    Runnable managedTask(String operation, Runnable task, Runnable unavailable) {
        return () -> {
            if (!runManagerTask(operation, task)) {
                unavailable.run();
            }
        };
    }

    @Override
    public void onTick() {

    }

    @Override
    public void onSave() {
        getEngine().getMantle().save();
    }

    public void requestBiomeInject(Position2 p) {
        injectBiomes.add(p);
    }

    @Override
    public void onChunkLoad(Chunk e, boolean generated) {
        if (getEngine().isClosed()) {
            return;
        }

        if (generated) {
            chunkMaintenance.invalidateMaterialization(e.getX(), e.getZ());
        }
        INMS.get().reconcileNativeStructurePois(e);

        if (cleanupServiceStopped || cleanupService == null || cleanupService.isShutdown()) {
            return;
        }

        int cX = e.getX(), cZ = e.getZ();
        Long key = Cache.key(cX, cZ);
        long delay = Math.max(currentSettings().getPerformance().mantleCleanupDelay * 50L, 0);
        final Future<?>[] self = new Future<?>[1];
        Runnable forget = () -> cleanup.remove(key, self[0]);
        Runnable task = managedTask("bukkit_world_manager_chunk_cleanup", () -> {
            forget.run();
            cleanupMantleChunk(cX, cZ);
        }, forget);

        try {
            // compute() keys the bin so the task cannot drop a newer mapping than its own.
            cleanup.compute(key, (k, displaced) -> {
                if (displaced != null) {
                    displaced.cancel(false);
                }

                return self[0] = cleanupService.schedule(task, delay, TimeUnit.MILLISECONDS);
            });
        } catch (RejectedExecutionException ex) {
            IrisLogging.debug("Skipped mantle cleanup schedule for " + cX + ", " + cZ + "; cleanup executor is stopped.");
        }
    }

    private void cleanupMantleChunk(int chunkX, int chunkZ) {
        Engine engine = getEngine();
        if (engine.getPlatformHooks().shouldSkipMantleCleanup(engine)) {
            return;
        }
        if (engine.getEnvironment().currentSettings().getPerformance().isTrimMantleInStudio() || !engine.isStudio()) {
            engine.getMantle().cleanupChunksCoveredBy(chunkX, chunkZ, false, EngineMantle.ChunkCleanupCallback.NONE);
        }
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        runManagerTask("bukkit_world_manager_entities_load", () -> {
            if (!event.getEntities().isEmpty()
                    && event.getWorld().equals(BukkitWorldBinding.world(getEngine().getWorld()))) {
                chunkMaintenance.onEntitiesLoaded(event.getChunk());
            }
        });
    }

    @Override
    public void onChunkUnload(Chunk e) {
        final var future = cleanup.remove(Cache.key(e.getX(), e.getZ()));
        if (future != null) {
            future.cancel(false);
        }
    }

    public Mantle<Matter> getMantle() {
        return getEngine().getMantle().getMantle();
    }

    @Override
    public void teleportAsync(PlayerTeleportEvent e) {
        teleportWarmup.teleportAsync(e);
    }

    @Override
    public void onBlockBreak(BlockBreakEvent e) {
        blockDropRouter.onBlockBreak(e);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockDropItems(BlockDropItemEvent event) {
        runManagerTask("bukkit_world_manager_block_drops", () -> blockDropRouter.onBlockDropItems(event));
    }

    @Override
    public void onBlockPlace(BlockPlaceEvent e) {
        blockDropRouter.onBlockPlace(e);
    }

    @Override
    public CompletableFuture<Void> flushPendingBlockDropsAsync() {
        return blockDropRouter.flushAsync();
    }

    @Override
    public synchronized void close() {
        Throwable failure = CleanupFailures.run(null, chunkMaintenance::close);
        failure = CleanupFailures.run(failure, super::close);
        failure = CleanupFailures.run(failure, blockDropRouter::close);
        if (!looperStopped) {
            failure = CleanupFailures.run(failure, this::stopLooper);
        }
        if (!cleanupServiceStopped) {
            failure = CleanupFailures.run(failure, this::stopCleanupService);
        }
        if (failure != null) {
            throw new IllegalStateException("Failed to completely stop the Bukkit Iris world manager.", failure);
        }
    }

    private void awaitLooper(Thread thread) {
        if (thread == Thread.currentThread()) {
            throw new IllegalStateException("Cannot finish world manager shutdown from its own loop thread.");
        }

        try {
            thread.join(CLOSE_AWAIT_MS);
            if (thread.isAlive()) {
                throw new IllegalStateException("Thread " + thread.getName() + " did not stop within " + CLOSE_AWAIT_MS + "ms.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the world manager loop to stop.", e);
        }
    }

    private void awaitCleanupService(ScheduledExecutorService service) {
        try {
            if (!service.awaitTermination(CLOSE_AWAIT_MS, TimeUnit.MILLISECONDS)) {
                throw new IllegalStateException("Mantle cleanup executor did not stop within " + CLOSE_AWAIT_MS + "ms.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for mantle cleanup to stop.", e);
        }
    }

    @Override
    public int getChunkCount() {
        return loadedChunkCount;
    }

    @Override
    public double getEntitySaturation() {
        if (!getEngine().getWorld().hasPlatformWorld()) {
            return 1;
        }

        return (double) entityCount / (loadedChunkCount + 1) * 1.28;
    }

    private void stopLooper() {
        if (looper != null) {
            looper.interrupt();
            awaitLooper(looper);
        }
        looperStopped = true;
    }

    private void stopCleanupService() {
        if (cleanupService != null) {
            for (Future<?> future : cleanup.values()) {
                future.cancel(false);
            }
            cleanup.clear();
            cleanupService.shutdownNow();
            awaitCleanupService(cleanupService);
        }
        cleanupServiceStopped = true;
    }
}
