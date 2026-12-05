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

package art.arcane.iris.modded.service;

import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.nativelib.terrain.NativeBlockPoint;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeWorldMaintenance;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeWorldGenerators;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeBlockProperties;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.studio.view.PregeneratorJob;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.generation.mantle.CustomBlockOwnership;
import art.arcane.iris.generation.mantle.DeferredPlacementRecords;
import art.arcane.iris.generation.cache.Cache;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.modded.IrisModdedChunkGenerator;
import art.arcane.iris.modded.ModdedBlockResolution;
import art.arcane.iris.modded.ModdedLootApplier;
import art.arcane.iris.modded.ModdedTileData;
import art.arcane.iris.modded.api.ModdedBlockData;
import art.arcane.iris.modded.api.ModdedCustomContentRegistry;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeBlockPlacement;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.history.SavedBiomeUnavailableException;
import art.arcane.iris.world.storage.matter.TileWrapper;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterUpdate;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeModdedServer;
import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

public final class ModdedChunkUpdateService implements ModdedTickableService {
    private static final long PASS_PERIOD_MILLIS = 3_000L;
    private static final int PLAYER_CHUNK_RADIUS = 1;

    private final ChestLoot chestLoot;
    private final Set<Long> warmupQueue = ConcurrentHashMap.newKeySet();
    private volatile ExecutorService warmupExecutor;
    private long lastPassAt;

    public ModdedChunkUpdateService() {
        this(ModdedLootApplier::apply);
    }

    ModdedChunkUpdateService(ChestLoot chestLoot) {
        this.chestLoot = chestLoot;
    }

    @Override
    public void onEnable() {
        if (warmupExecutor != null) {
            return;
        }
        warmupExecutor = Executors.newSingleThreadExecutor((Runnable runnable) -> {
            Thread thread = new Thread(runnable, "Iris Mantle Warmup");
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            return thread;
        });
        lastPassAt = 0L;
    }

    @Override
    public void onDisable() {
        ExecutorService active = warmupExecutor;
        warmupExecutor = null;
        if (active != null) {
            // NEVER interrupt first: an interrupt inside a FileChannel plate read closes the
            // channel (ClosedByInterruptException) and the read-failure fallback installs an
            // EMPTY plate that the very next shutdown stage flushes over real data. Queued
            // warm-ups self-cancel (warmupExecutor is already null), so shutdown() + await
            // only waits on the single in-flight load; escalate only on timeout.
            active.shutdown();
            try {
                if (!active.awaitTermination(5L, TimeUnit.SECONDS)) {
                    IrisLogging.warn("Iris mantle warm-up did not stop before engine close; forcing interrupt");
                    active.shutdownNow();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        warmupQueue.clear();
    }

    @Override
    public void onServerTick(NativeModdedServer server) {
        long now = System.currentTimeMillis();
        if (now - lastPassAt < PASS_PERIOD_MILLIS) {
            return;
        }
        lastPassAt = now;

        if (!IrisSettings.get().getWorld().isPostLoadBlockUpdates()) {
            return;
        }

        for (NativeWorld level : server.worlds()) {
            IrisModdedChunkGenerator generator = NativeWorldGenerators.find(level, IrisModdedChunkGenerator.class);
            if (generator == null) {
                continue;
            }
            Engine engine = generator.engineIfBound();
            if (engine == null || engine.isClosed() || engine.getMantle().getMantle().isClosed()) {
                continue;
            }
            NativeWorldMaintenance nativeWorld = new NativeWorldMaintenance(level);
            if (!hasUpdateTargets(nativeWorld.hasPlayers(), nativeWorld.hasForcedChunks()) || isPregenActive(engine)) {
                continue;
            }
            try {
                updateNearPlayers(engine, level);
                updateForcedChunks(engine, level);
            } catch (Exception e) {
                IrisLogging.reportError(e);
            }
        }
    }

    static boolean hasUpdateTargets(boolean hasPlayers, boolean hasForcedChunks) {
        return hasPlayers || hasForcedChunks;
    }

    private boolean isPregenActive(Engine engine) {
        PregeneratorJob job = PregeneratorJob.getInstance();
        return job != null && job.targetsWorldIdentity(engine.getWorld().identity());
    }

    private void updateNearPlayers(Engine engine, NativeWorld level) {
        new NativeWorldMaintenance(level).forEachPlayerPosition(player -> {
            int centerX = player.x() >> 4;
            int centerZ = player.z() >> 4;
            for (int dx = -PLAYER_CHUNK_RADIUS; dx <= PLAYER_CHUNK_RADIUS; dx++) {
                for (int dz = -PLAYER_CHUNK_RADIUS; dz <= PLAYER_CHUNK_RADIUS; dz++) {
                    updatePassChunk(engine, level, centerX + dx, centerZ + dz);
                }
            }
        });
    }

    private void updateForcedChunks(Engine engine, NativeWorld level) {
        new NativeWorldMaintenance(level).forEachForcedChunk(chunkKey ->
                updatePassChunk(engine, level, (int) chunkKey, (int) (chunkKey >> 32)));
    }

    public void updateRegeneratedChunk(Engine engine, NativeWorld level, Mantle<Matter> mantle, int chunkX, int chunkZ) {
        updateChunk(engine, level, mantle, chunkX, chunkZ, false);
    }

    /**
     * One chunk of a level pass. A failed chunk keeps its flags and retries on a later pass without stopping the
     * chunks after it; only a closed engine ends the level's pass.
     */
    private void updatePassChunk(Engine engine, NativeWorld level, int chunkX, int chunkZ) {
        try {
            updateChunk(engine, level, engine.getMantle().getMantle(), chunkX, chunkZ, true);
        } catch (Exception failure) {
            if (engine.isClosed() || engine.getMantle().getMantle().isClosed()) {
                throw failure;
            }
            if (IrisLogging.errorOnce("chunk-update:" + level.name() + ":" + chunkX + "," + chunkZ + ":" + failure,
                    "Iris chunk update failed at " + chunkX + "," + chunkZ + " in " + level.name() + ", retrying each pass: " + failure)) {
                IrisLogging.reportError(failure);
            }
        }
    }

    private void updateChunk(Engine engine, NativeWorld level, Mantle<Matter> mantle,
                             int chunkX, int chunkZ, boolean requireNeighbors) {
        if (requireNeighbors) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    if (!level.isChunkLoaded(chunkX + x, chunkZ + z)) {
                        return;
                    }
                }
            }
        }

        if (!mantle.isChunkLoaded(chunkX, chunkZ)) {
            warmupMantleChunk(mantle, chunkX, chunkZ);
            return;
        }
        DeferredPlacementRecords.removeInvalidated(engine, mantle, chunkX, chunkZ);
        if (mantle.hasFlag(chunkX, chunkZ, MantleFlag.ETCHED)) {
            return;
        }

        MantleChunk<Matter> chunk = mantle.useChunk(chunkX, chunkZ);
        try {
            chunk.raiseFlagUnchecked(MantleFlag.ETCHED, () -> {
                chunk.raiseFlagUnchecked(MantleFlag.TILE, () -> runTilePass(engine, level, chunkX, chunkZ, chunk));
                chunk.raiseFlagUnchecked(MantleFlag.CUSTOM, () -> runCustomPass(engine, level, chunkX, chunkZ, chunk));
                chunk.raiseFlagUnchecked(MantleFlag.UPDATE, () -> runUpdatePass(engine, level, chunkX, chunkZ, chunk));
            });
        } catch (SavedBiomeUnavailableException unavailable) {
            if (!unavailable.isLoading() || unavailable.getSuppressed().length != 0) {
                throw unavailable;
            }
            IrisLogging.debug("Iris chunk update deferred at " + chunkX + "," + chunkZ + ": saved biomes loading");
        } finally {
            chunk.release();
        }
    }

    private void runTilePass(Engine engine, NativeWorld level, int chunkX, int chunkZ, MantleChunk<Matter> chunk) {
        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        int minHeight = engine.getWorld().minHeight();
        materializeDeferredSlice(chunk, TileWrapper.class, () -> {
            for (DeferredPlacementRecords.Pending<TileWrapper> record : DeferredPlacementRecords.snapshot(chunk, TileWrapper.class)) {
                if (!DeferredPlacementRecords.isPending(chunk, TileWrapper.class, record)) {
                    continue;
                }
                NativeBlockPoint position = record.position();
                int y = position.y() + minHeight;
                if (y < level.minHeight() || y >= level.maxHeight() - 1) {
                    continue;
                }
                applyTile(level, baseX + (position.x() & 15), y, baseZ + (position.z() & 15), record.value().getData());
            }
        });
    }

    private void runCustomPass(Engine engine, NativeWorld level, int chunkX, int chunkZ, MantleChunk<Matter> chunk) {
        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        int minHeight = engine.getWorld().minHeight();
        StaleCarriers stale = new StaleCarriers();
        materializeDeferredSlice(chunk, Identifier.class, () -> {
            for (DeferredPlacementRecords.Pending<Identifier> record : DeferredPlacementRecords.snapshot(chunk, Identifier.class)) {
                if (!DeferredPlacementRecords.isPending(chunk, Identifier.class, record)) {
                    continue;
                }
                NativeBlockPoint local = record.position();
                int y = local.y() + minHeight;
                if (y < level.minHeight() || y >= level.maxHeight() - 1) {
                    continue;
                }
                int blockX = baseX + (local.x() & 15);
                int blockZ = baseZ + (local.z() & 15);
                String key = record.value().toString();
                if (stale.carrierReplaced(key, level.getBlock(blockX, y, blockZ))) {
                    continue;
                }
                NativeBlockPoint position = new NativeBlockPoint(blockX, y, blockZ);
                CustomBlockOwnership.Entry ownership = ModdedCustomContentRegistry.processBlockPlacement(engine, key,
                        () -> NativeWorldMaintenance.placement(level, position));
                if (ownership != null) {
                    DeferredPlacementRecords.remember(engine, chunk, local, ownership);
                }
            }
        });
        stale.report(level.name(), chunkX, chunkZ);
    }

    static void materializeDeferredSlice(MantleChunk<Matter> chunk, Class<?> sliceType, Runnable materializer) {
        materializer.run();
        chunk.deleteSlices(sliceType);
    }

    private void applyTile(NativeWorld level, int x, int y, int z, TileData tile) {
        if (!(tile instanceof ModdedTileData moddedTile)) {
            return;
        }
        NativeBlockPoint position = new NativeBlockPoint(x, y, z);
        try {
            NativeWorldMaintenance.TileResult result = NativeWorldMaintenance.applyTile(level, position, moddedTile.nativeData());
            if (result == NativeWorldMaintenance.TileResult.MISSING_ENTITY) {
                IrisLogging.warn("Iris could not create block entity at " + position + " for " + level.getBlock(x, y, z));
            } else if (result == NativeWorldMaintenance.TileResult.EMPTY_PAYLOAD) {
                IrisLogging.warn("Iris tile payload was empty at " + position + " for " + level.getBlock(x, y, z));
            }
        } catch (Exception e) {
            IrisLogging.reportError(e);
        }
    }

    private void warmupMantleChunk(Mantle<Matter> mantle, int chunkX, int chunkZ) {
        ExecutorService active = warmupExecutor;
        if (active == null) {
            return;
        }
        long key = Cache.key(chunkX, chunkZ);
        if (!warmupQueue.add(key)) {
            return;
        }
        try {
            active.execute(() -> {
                // Self-cancel on shutdown: warmupExecutor is nulled first in onDisable, so
                // queued prefetches no-op instantly and only an in-flight load is awaited.
                if (warmupExecutor == null || mantle.isClosed()) {
                    warmupQueue.remove(key);
                    return;
                }
                try {
                    mantle.getChunk(chunkX, chunkZ);
                } catch (Exception e) {
                    IrisLogging.reportError(e);
                } finally {
                    warmupQueue.remove(key);
                }
            });
        } catch (RejectedExecutionException rejected) {
            warmupQueue.remove(key);
        }
    }

    void runUpdatePass(Engine engine, NativeWorld level, int chunkX, int chunkZ, MantleChunk<Matter> chunk) {
        PrecisionStopwatch stopwatch = PrecisionStopwatch.start();
        int minHeight = engine.getWorld().minHeight();
        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        int[][] grid = new int[16][16];
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                grid[x][z] = Integer.MIN_VALUE;
            }
        }

        chunk.iterate(MatterCavern.class, (Integer x, Integer yf, Integer z, MatterCavern v) -> {
            int y = yf + minHeight;
            if (y < level.minHeight() || y >= level.maxHeight() - 1) {
                return;
            }
            int lx = x & 15;
            int lz = z & 15;
            if (NativeWorldMaintenance.exposedFluid(level, baseX + lx, y, baseZ + lz)) {
                grid[lx][lz] = Math.max(grid[lx][lz], y);
            }
        });

        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                if (grid[x][z] == Integer.MIN_VALUE) {
                    continue;
                }
                update(engine, level, x, grid[x][z], z, baseX, baseZ, chunk);
            }
        }

        IntArrayList completed = new IntArrayList();
        try {
            chunk.iterate(MatterUpdate.class, (Integer x, Integer yf, Integer z, MatterUpdate v) -> {
                if (v != null && v.isUpdate()) {
                    update(engine, level, x, yf + minHeight, z, baseX, baseZ, chunk);
                    completed.add((yf << 8) | ((x & 15) << 4) | (z & 15));
                }
            });
        } catch (RuntimeException | Error failure) {
            forgetCompletedUpdates(chunk, completed, failure);
            throw failure;
        }
        chunk.deleteSlices(MatterUpdate.class);
        engine.getMetrics().getUpdates().put(stopwatch.getMilliseconds());
    }

    private static void forgetCompletedUpdates(MantleChunk<Matter> chunk, IntArrayList completed, Throwable failure) {
        try {
            for (int index = 0; index < completed.size(); index++) {
                int position = completed.getInt(index);
                int y = position >>> 8;
                Matter section = chunk.get(y >> 4);
                if (section != null && section.hasSlice(MatterUpdate.class)) {
                    section.<MatterUpdate>getSlice(MatterUpdate.class)
                            .set((position >> 4) & 15, y & 15, position & 15, null);
                }
            }
        } catch (RuntimeException | Error cleanupFailure) {
            if (cleanupFailure != failure) {
                failure.addSuppressed(cleanupFailure);
            }
        }
    }

    private void update(Engine engine, NativeWorld level, int x, int y, int z, int baseX, int baseZ, MantleChunk<Matter> chunk) {
        if (y < level.minHeight() || y >= level.maxHeight() - 1) {
            return;
        }
        NativeBlockPoint pos = new NativeBlockPoint(baseX + (x & 15), y, baseZ + (z & 15));
        NativeBlockState state = level.getBlock(pos.x(), pos.y(), pos.z());
        engine.blockUpdatedMetric();
        if (state.isStorage()) {
            if (!state.isStorageChest()) {
                return;
            }
            chestLoot.apply(engine, level, pos, state, chunk);
        } else {
            NativeWorldMaintenance.refresh(level, pos);
        }
    }

    private static final class StaleCarriers {
        private static final String UNCHECKED = "";

        private final Map<String, String> carriers = new HashMap<>();
        private int skipped;

        private boolean carrierReplaced(String key, NativeBlockState live) {
            String carrier = carriers.get(key);
            if (carrier == null) {
                carrier = carrierKey(key);
                carriers.put(key, carrier);
            }
            if (carrier.equals(UNCHECKED) || carrier.equals(IrisProceduralBlocks.materialKey(live))
                    || ((carrier.equals("minecraft:fire") || carrier.equals("minecraft:soul_fire")) && live.isAir())) {
                return false;
            }
            skipped++;
            return true;
        }

        private void report(String levelName, int chunkX, int chunkZ) {
            if (skipped == 0) {
                return;
            }
            IrisLogging.debug("Skipped %d stale custom block records at chunk %d,%d in %s",
                    skipped, chunkX, chunkZ, levelName);
        }

        private static String carrierKey(String key) {
            ModdedBlockData resolved = ModdedCustomContentRegistry.resolveBlock(key);
            if (resolved == null || resolved.state().isAir()) {
                return UNCHECKED;
            }
            return IrisProceduralBlocks.materialKey(resolved.state());
        }
    }

    @FunctionalInterface
    interface ChestLoot {
        void apply(Engine engine, NativeWorld level, NativeBlockPoint pos, NativeBlockState state, MantleChunk<Matter> chunk);
    }
}
