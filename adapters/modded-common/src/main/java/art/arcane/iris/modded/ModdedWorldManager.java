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

package art.arcane.iris.modded;

import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeSpawnQueries;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeWorldMaintenance;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeEntityRuntime;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeSpawnedEntity;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeBlockProperties;
import art.arcane.iris.modded.look.EntityLook;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.world.pregen.PregeneratorJob;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.BiomeEnvironment;
import art.arcane.iris.world.history.SavedBiomeUnavailableException;
import art.arcane.iris.generation.runtime.EngineLifecycleTasks;
import art.arcane.iris.generation.runtime.EngineWorldManager;
import art.arcane.iris.generation.runtime.InhabitedChunks;
import art.arcane.iris.generation.runtime.MarkerSpot;
import art.arcane.iris.world.loot.LootDraw;
import art.arcane.volmlib.util.math.Rarity;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.world.entity.IrisEntity;
import art.arcane.iris.world.entity.IrisEntitySpawn;
import art.arcane.iris.world.entity.IrisMarker;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.iris.world.entity.IrisSpawnGroup;
import art.arcane.iris.world.entity.IrisSpawner;
import art.arcane.iris.world.entity.EntitySpawnSeed;
import art.arcane.iris.world.entity.IrisEntitySpawn.SpawnContext;
import art.arcane.iris.generation.decoration.IrisSurface;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.math.Position2;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterMarker;
import art.arcane.volmlib.util.matter.slices.MarkerMatter;

import java.util.Map;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.ArrayList;
import java.util.Optional;
import java.util.Set;
import java.util.Comparator;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class ModdedWorldManager implements EngineWorldManager {
    static final MantleFlag INITIAL_SPAWN_COMPLETION_FLAG = MantleFlag.INITIAL_SPAWNED_MARKER;
    private static final int MAX_INITIAL_QUEUE = 8192;
    private static final int MAX_INITIAL_DRAIN_PER_TICK = 8;
    private static final int MAX_INITIAL_RECOVERY_PER_PASS = 128;
    private static final int MANTLE_WARMUP_QUEUE_CAPACITY = 256;
    private static final int AMBIENT_CHUNK_SAMPLE = 64;
    private static final long INITIAL_RECOVERY_INTERVAL_MS = 1_000L;

    private volatile NativeEntityRuntime entityRuntime;
    private final Engine engine;
    private final InitialSpawnQueue initialSpawnQueue;
    private final InhabitedChunks inhabited = new InhabitedChunks();
    private final Set<Long> mantleWarmups;
    private final ThreadPoolExecutor mantleWarmupExecutor;
    private final long[] ambientChunkSample = new long[AMBIENT_CHUNK_SAMPLE];
    private int ambientChunkSampleSeen;
    private long lastAmbientAt;
    private long lastInitialRecoveryAt;
    private boolean initialSpawnQueueClosed;
    private boolean mantleWarmupExecutorStopped;
    private boolean mantleWarmupsCleared;
    private boolean spawnStateMissingLogged;
    private volatile boolean closed;
    private volatile boolean entityCountAvailable;
    private volatile int cachedEntityCount;
    private volatile int cachedConsideredChunks;
    private volatile double cachedSaturation;

    public ModdedWorldManager(Engine engine) {
        this.engine = engine;
        this.initialSpawnQueue = new InitialSpawnQueue(MAX_INITIAL_QUEUE);
        this.mantleWarmups = ConcurrentHashMap.newKeySet();
        BlockingQueue<Runnable> warmupQueue = new ArrayBlockingQueue<>(MANTLE_WARMUP_QUEUE_CAPACITY);
        this.mantleWarmupExecutor = new ThreadPoolExecutor(
                1,
                1,
                30L,
                TimeUnit.SECONDS,
                warmupQueue,
                runnable -> {
                    Thread thread = new Thread(runnable, "Iris Initial Spawn Mantle Warmup");
                    thread.setDaemon(true);
                    thread.setPriority(Thread.MIN_PRIORITY);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
        this.mantleWarmupExecutor.allowCoreThreadTimeOut(true);
    }

    public void serverTick(NativeWorld level) {
        EngineLifecycleTasks.run(engine, "modded_world_manager_tick", () -> runServerTick(level));
    }

    private void runServerTick(NativeWorld level) {
        if (closed || engine.isClosed() || engine.getMantle().getMantle().isClosed()) {
            return;
        }
        if (!isEntitySpawningEnabledForCurrentWorld()) {
            return;
        }
        if (isPregenActive()) {
            return;
        }
        recoverLoadedInitialSpawns(level);
        drainInitialSpawns(level);
        ambientTick(level);
    }

    void recoverLoadedInitialSpawns(NativeWorld level) {
        if (!markerSystemEnabled() && !ambientSystemEnabled()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastInitialRecoveryAt < INITIAL_RECOVERY_INTERVAL_MS) {
            return;
        }
        lastInitialRecoveryAt = now;

        List<Position2> loaded = new ArrayList<>();
        NativeSpawnQueries.forEachReadyChunk(level, chunk -> loaded.add(new Position2(unpackX(chunk), unpackZ(chunk))));
        inhabited.keepLoaded(loaded);
        List<Position2> waiting = inhabited.waiting(loaded);
        if (waiting.isEmpty()) {
            return;
        }
        // A place has its inhabitants before a player reaches it, as if they had come with its blocks.
        new NativeWorldMaintenance(level).forEachPlayerPosition(player ->
                offer(InhabitedChunks.nearest(waiting, player.x() >> 4, player.z() >> 4, MAX_INITIAL_RECOVERY_PER_PASS)));
        Set<Long> forced = new HashSet<>();
        new NativeWorldMaintenance(level).addForcedChunks(forced);
        offer(waiting.stream().filter(chunk -> forced.contains(pack(chunk.getX(), chunk.getZ())))
                .limit(MAX_INITIAL_RECOVERY_PER_PASS).toList());
    }

    private void offer(List<Position2> chunks) {
        for (Position2 chunk : chunks) {
            initialSpawnQueue.offer(pack(chunk.getX(), chunk.getZ()));
        }
    }

    void drainInitialSpawns(NativeWorld level) {
        if (initialSpawnQueue.isEmpty()) {
            return;
        }
        if (!markerSystemEnabled() && !ambientSystemEnabled()) {
            initialSpawnQueue.clear();
            return;
        }

        int budget = initialSpawnQueue.batchSize(MAX_INITIAL_DRAIN_PER_TICK);
        while (budget-- > 0) {
            Long key = initialSpawnQueue.poll();
            if (key == null) {
                return;
            }
            int chunkX = unpackX(key);
            int chunkZ = unpackZ(key);
            boolean retry = false;
            try {
                if (!level.isChunkLoaded(chunkX, chunkZ)) {
                    continue;
                }
                if (!initialSpawnChunk(level, chunkX, chunkZ)) {
                    retry = true;
                    warmupMantleChunkAsync(key, chunkX, chunkZ);
                } else {
                    inhabited.add(chunkX, chunkZ);
                }
            } catch (SavedBiomeUnavailableException unavailable) {
                retry = unavailable.isLoading();
            } catch (Throwable e) {
                IrisLogging.reportError(e);
                retry = true;
            } finally {
                if (retry) {
                    initialSpawnQueue.retry(key);
                } else {
                    initialSpawnQueue.complete(key);
                }
            }
        }
    }

    boolean initialSpawnChunk(NativeWorld level, int chunkX, int chunkZ) {
        if (!isEntitySpawningEnabledForCurrentWorld()
                || !NativeSpawnQueries.ambientAllowed(level, chunkX, chunkZ, true)) {
            return false;
        }
        if (!ModdedEntitySpawner.chunksSafe(entityRuntime(level), chunkX, chunkZ)) {
            return false;
        }
        Mantle<Matter> mantle = engine.getMantle().getMantle();
        if (!mantle.isChunkLoaded(chunkX, chunkZ)) {
            return false;
        }
        if (mantle.hasFlag(chunkX, chunkZ, INITIAL_SPAWN_COMPLETION_FLAG)) {
            return true;
        }

        MantleChunk<Matter> chunk = mantle.useChunk(chunkX, chunkZ);
        try {
            List<PreparedMarkerSpawn> markers = markerSystemEnabled()
                    ? prepareMarkerSpawns(level, chunkX, chunkZ, chunk, true) : List.of();
            Optional<BiomeEnvironment> environment = ambientSystemEnabled()
                    ? resolveSurfaceEnvironment(chunkX, chunkZ) : Optional.empty();
            if (ambientSystemEnabled() && engine.getComplex() == null) {
                return false;
            }
            spawnPreparedMarkers(level, markers, true);
            if (environment.isPresent()) {
                try (BiomeEnvironment.Scope ignored = engine.openBiomeEnvironmentScope(environment.get())) {
                    spawnAmbient(level, chunkX, chunkZ, true, environment.get());
                }
            }
            chunk.raiseFlagUnchecked(INITIAL_SPAWN_COMPLETION_FLAG, () -> {});
        } finally {
            chunk.release();
        }
        return true;
    }

    private void warmupMantleChunkAsync(long key, int chunkX, int chunkZ) {
        if (closed || !mantleWarmups.add(key)) {
            return;
        }
        try {
            mantleWarmupExecutor.execute(() -> {
                if (!EngineLifecycleTasks.run(
                        engine,
                        "modded_world_manager_mantle_warmup",
                        () -> warmupMantleChunk(key, chunkX, chunkZ))) {
                    mantleWarmups.remove(key);
                }
            });
        } catch (RejectedExecutionException e) {
            mantleWarmups.remove(key);
        }
    }

    private void warmupMantleChunk(long key, int chunkX, int chunkZ) {
        try {
            Mantle<Matter> mantle = engine.getMantle().getMantle();
            if (!closed && !engine.isClosed() && !mantle.isClosed() && !mantle.isChunkLoaded(chunkX, chunkZ)) {
                mantle.getChunk(chunkX, chunkZ);
            }
        } catch (Throwable e) {
            if (!closed && !engine.isClosed()) {
                IrisLogging.reportError(e);
            }
        } finally {
            mantleWarmups.remove(key);
        }
    }

    private void ambientTick(NativeWorld level) {
        long now = System.currentTimeMillis();
        long interval = IrisSettings.get().getWorld().getAsyncTickIntervalMS();
        if (now - lastAmbientAt < interval) {
            return;
        }
        lastAmbientAt = now;

        if (!markerSystemEnabled() && !ambientSystemEnabled()) {
            return;
        }
        if (!new NativeWorldMaintenance(level).hasPlayers()) {
            return;
        }

        int loadedChunks = sampleLoadedChunks(level);
        refreshEntityCount(level, loadedChunks);
        if (!entityCountAvailable) {
            return;
        }
        if (cachedSaturation > IrisSettings.get().getWorld().getTargetSpawnEntitiesPerChunk()) {
            return;
        }

        int sampled = Math.min(loadedChunks, ambientChunkSample.length);
        if (sampled == 0) {
            return;
        }

        int spawnBuffer = RNG.r.i(2, 12);
        while (spawnBuffer-- > 0) {
            long key = ambientChunkSample[RNG.r.nextInt(sampled)];
            try {
                ambientSpawnChunk(level, unpackX(key), unpackZ(key));
            } catch (SavedBiomeUnavailableException unavailable) {
                continue;
            } catch (Throwable e) {
                IrisLogging.reportError(e);
            }
        }
    }

    private void ambientSpawnChunk(NativeWorld level, int chunkX, int chunkZ) {
        if (!ModdedEntitySpawner.chunksSafe(entityRuntime(level), chunkX, chunkZ)) {
            return;
        }
        Mantle<Matter> mantle = engine.getMantle().getMantle();
        if (!mantle.isChunkLoaded(chunkX, chunkZ)) {
            return;
        }
        if (!mantle.hasFlag(chunkX, chunkZ, INITIAL_SPAWN_COMPLETION_FLAG)) {
            return;
        }

        MantleChunk<Matter> chunk = mantle.useChunk(chunkX, chunkZ);
        try {
            if (markerSystemEnabled()) {
                spawnPreparedMarkers(level, prepareMarkerSpawns(level, chunkX, chunkZ, chunk, false), false);
            }
            if (ambientSystemEnabled()) {
                spawnAmbient(level, chunkX, chunkZ, false);
            }
        } finally {
            chunk.release();
        }
    }

    private List<PreparedMarkerSpawn> prepareMarkerSpawns(NativeWorld level, int chunkX, int chunkZ, MantleChunk<Matter> chunk, boolean initial) {
        int minHeight = engine.getWorld().minHeight();
        KList<IrisPosition> obstructed = new KList<>();
        List<PreparedMarkerSpawn> prepared = new ArrayList<>();
        chunk.iterate(MatterMarker.class, (Integer x, Integer yf, Integer z, MatterMarker marker) -> {
            String tag = marker.getTag();
            if (tag.equals("cave_floor") || tag.equals("cave_ceiling")) {
                return;
            }
            int worldX = (chunkX << 4) + (x & 15);
            int worldZ = (chunkZ << 4) + (z & 15);
            int worldY = yf + minHeight;
            BiomeEnvironment environment;
            try {
                environment = engine.getBiomeEnvironment(worldX, yf, worldZ);
            } catch (SavedBiomeUnavailableException unavailable) {
                if (unavailable.isLoading()) {
                    throw unavailable;
                }
                return;
            }
            IrisMarker resolved = environment.data().getMarkerLoader().load(tag);
            if (resolved == null) {
                return;
            }

            IrisPosition marked = new IrisPosition(worldX, worldY, worldZ);
            IrisPosition spot = resolved.isEmptyAbove() ? MarkerSpot.find(marked, level.maxHeight() - 1, at -> room(level, at)) : marked;
            if (spot == null) {
                obstructed.add(new IrisPosition(worldX, yf, worldZ));
                return;
            }

            KList<IrisSpawner> spawners = resolveMarkerSpawners(resolved, environment);
            if (spawners.isEmpty()) {
                return;
            }
            if (initial) {
                spawners.sort(Comparator.comparing(IrisSpawner::getLoadKey, Comparator.nullsFirst(Comparator.naturalOrder())));
            }
            RNG markerRng = initial ? EntitySpawnSeed.marker(engine.getSeedManager().getEntity(), worldX, worldY, worldZ)
                    : new RNG(RNG.r.nextLong());
            IrisSpawner chosen = spawners.getRandom(markerRng);
            if (chosen == null) {
                return;
            }
            prepared.add(new PreparedMarkerSpawn(marked, spot, chosen, resolved, markerRng, environment));
        });
        Mantle<Matter> mantle = engine.getMantle().getMantle();
        for (IrisPosition position : obstructed) {
            mantle.remove(position.getX(), position.getY(), position.getZ(), MatterMarker.class);
        }
        if (initial) {
            prepared.sort(Comparator.comparingInt((PreparedMarkerSpawn marker) -> marker.position().getX())
                    .thenComparingInt(marker -> marker.position().getY())
                    .thenComparingInt(marker -> marker.position().getZ()));
        }
        return List.copyOf(prepared);
    }

    private KList<IrisSpawner> resolveMarkerSpawners(IrisMarker marker, BiomeEnvironment environment) {
        KList<IrisSpawner> spawners = new KList<>();
        Set<IrisSpawner> seen = new HashSet<>();
        for (String key : marker.getSpawners()) {
            IrisSpawner spawner = environment.data().getSpawnerLoader().load(key);
            if (spawner == null) {
                IrisLogging.error("Cannot load spawner: " + key + " for marker on " + engine.getName());
                continue;
            }
            if (!spawner.isCompatExcluded() && seen.add(spawner)) {
                spawners.add(spawner);
            }
        }
        return spawners;
    }

    private void spawnPreparedMarkers(NativeWorld level, List<PreparedMarkerSpawn> markers, boolean initial) {
        for (PreparedMarkerSpawn marker : markers) {
            try (BiomeEnvironment.Scope ignored = engine.openBiomeEnvironmentScope(marker.environment())) {
                spawnFromSpawner(level, marker.position(), marker.spot(), marker.rng(), new SpawnContext(marker.spawner(), marker.marker(), initial));
            }
        }
    }

    private void spawnFromSpawner(NativeWorld level, IrisPosition position, IrisPosition spot, RNG rng, SpawnContext context) {
        IrisSpawner spawner = context.spawner();
        KList<IrisEntitySpawn> spawns = context.initial() ? spawner.getInitialSpawns() : spawner.getSpawns();
        if (spawns.isEmpty()) {
            return;
        }
        IrisEntitySpawn chosen = rarityPick(spawns, rng);
        if (chosen == null) {
            return;
        }

        int chunkX = position.getX() >> 4;
        int chunkZ = position.getZ() >> 4;
        if (!canSpawn(spawner, chunkX, chunkZ, context.initial())) {
            return;
        }
        int capacity = context.initial() ? Integer.MAX_VALUE
                : remainingCapacity(chosen, spawner, NativeSpawnQueries.livingEntityCategories(level, chunkX, chunkZ));
        int spawned = spawnEntryAt(level, chosen, position, spot, capacity, rng, context);
        if (spawned > 0 && !context.initial()) {
            spawner.spawn(engine, chunkX, chunkZ);
        }
    }

    private Optional<BiomeEnvironment> resolveSurfaceEnvironment(int chunkX, int chunkZ) {
        try {
            return Optional.of(engine.getSurfaceBiomeEnvironment((chunkX << 4) + 8, (chunkZ << 4) + 8));
        } catch (SavedBiomeUnavailableException unavailable) {
            if (unavailable.isLoading()) {
                throw unavailable;
            }
            return Optional.empty();
        }
    }

    private void spawnAmbient(NativeWorld level, int chunkX, int chunkZ, boolean initial) {
        Optional<BiomeEnvironment> resolved = resolveSurfaceEnvironment(chunkX, chunkZ);
        if (resolved.isEmpty()) {
            return;
        }
        BiomeEnvironment environment = resolved.get();
        try (BiomeEnvironment.Scope ignored = engine.openBiomeEnvironmentScope(environment)) {
            spawnAmbient(level, chunkX, chunkZ, initial, environment);
        }
    }

    private void spawnAmbient(NativeWorld level, int chunkX, int chunkZ, boolean initial, BiomeEnvironment environment) {
        if (!NativeSpawnQueries.ambientAllowed(level, chunkX, chunkZ, initial)) {
            return;
        }
        IrisComplex complex = engine.getComplex();
        if (complex == null) {
            return;
        }

        IrisBiome biome = environment.biome();
        Map<String, Integer> chunkMobs = new HashMap<>(initial ? Map.of()
                : NativeSpawnQueries.livingEntityCategories(level, chunkX, chunkZ));
        RNG rng = initial ? EntitySpawnSeed.chunk(engine.getSeedManager().getEntity(), chunkX, chunkZ)
                : new RNG(RNG.r.nextLong());

        KList<SpawnCandidate> pool = new KList<>();
        collectSpawns(pool, environment.data().getSpawnerLoader().loadAll(environment.dimension().getEntitySpawners()), biome, chunkX, chunkZ, chunkMobs, initial, false);
        collectSpawns(pool, environment.data().getSpawnerLoader().loadAll(environment.region().getEntitySpawners()), null, chunkX, chunkZ, chunkMobs, initial, false);
        collectSpawns(pool, environment.data().getSpawnerLoader().loadAll(biome.getEntitySpawners()), null, chunkX, chunkZ, chunkMobs, initial, false);
        if (environment.dimension().hasUndergroundSpawners(engine)) {
            spawnUnderground(level, chunkX, chunkZ, initial, chunkMobs, rng.nextParallelRNG(0x5A17D3B48269C0EFL));
        }
        if (pool.isEmpty()) {
            return;
        }

        SpawnCandidate chosen = rarityPick(pool, rng);
        if (chosen == null) {
            return;
        }
        IrisSpawner spawner = chosen.spawner();
        if (!canSpawn(spawner, chunkX, chunkZ, initial)) {
            return;
        }
        int spawned = spawnEntry(level, chosen.entry(), chunkX, chunkZ,
                remainingCapacity(chosen.entry(), spawner, chunkMobs), rng, new SpawnContext(spawner, null, initial));
        recordSpawned(chosen.entry(), chunkMobs, spawned);
        if (spawned > 0 && !initial) {
            spawner.spawn(engine, chunkX, chunkZ);
        }
    }

    private void spawnUnderground(NativeWorld level, int chunkX, int chunkZ, boolean initial,
                                  Map<String, Integer> chunkMobs, RNG random) {
        for (IrisSurface surface : List.of(IrisSurface.LAND, IrisSurface.WATER, IrisSurface.LAVA)) {
            IrisPosition candidate = findUndergroundCandidate(level, chunkX, chunkZ,
                    random.nextParallelRNG(surface.ordinal()), surface);
            if (candidate == null) {
                continue;
            }
            BiomeEnvironment environment;
            try {
                environment = engine.getBiomeOrMantleEnvironment(candidate.getX(),
                        candidate.getY() - engine.getWorld().minHeight(), candidate.getZ());
            } catch (SavedBiomeUnavailableException unavailable) {
                continue;
            }
            try (BiomeEnvironment.Scope ignored = engine.openBiomeEnvironmentScope(environment)) {
                KList<SpawnCandidate> pool = new KList<>();
                collectSpawns(pool, environment.data().getSpawnerLoader().loadAll(environment.dimension().getEntitySpawners()),
                        environment.biome(), chunkX, chunkZ, chunkMobs, initial, true);
                collectSpawns(pool, environment.data().getSpawnerLoader().loadAll(environment.region().getEntitySpawners()),
                        null, chunkX, chunkZ, chunkMobs, initial, true);
                collectSpawns(pool, environment.data().getSpawnerLoader().loadAll(environment.biome().getEntitySpawners()),
                        null, chunkX, chunkZ, chunkMobs, initial, true);
                pool.removeIf(selection -> !matchesUndergroundSurface(selection.entry(), surface));
                SpawnCandidate selected = rarityPick(pool, random);
                if (selected == null) {
                    continue;
                }
                int capacity = remainingCapacity(selected.entry(), selected.spawner(), chunkMobs);
                int spawned = spawnUndergroundEntry(level, candidate, selected, capacity, random, initial);
                recordSpawned(selected.entry(), chunkMobs, spawned);
                if (spawned > 0 && !initial) {
                    selected.spawner().spawn(engine, chunkX, chunkZ);
                }
                return;
            }
        }
    }

    private boolean matchesUndergroundSurface(IrisEntitySpawn entry, IrisSurface surface) {
        IrisEntity entity = entry.getRealEntity(engine);
        return entity != null && entity.getSurface().isFluid() == surface.isFluid()
                && (!surface.isFluid() || entity.getSurface() == surface);
    }

    static IrisPosition findUndergroundCandidate(NativeWorld level, int chunkX, int chunkZ, RNG random, IrisSurface surface) {
        int minimumY = level.minHeight() + 1;
        for (int attempt = 0; attempt < 8; attempt++) {
            int x = (chunkX << 4) + random.i(1, 15);
            int z = (chunkZ << 4) + random.i(1, 15);
            int maximumY = Math.min(level.maxHeight() - 3, NativeSpawnQueries.surfaceHeight(level, x, z, true) - 1);
            if (maximumY < minimumY) {
                continue;
            }
            int span = maximumY - minimumY + 1;
            int startY = LootDraw.inclusive(random, minimumY, maximumY);
            for (int sample = 0; sample < Math.min(span, 128); sample++) {
                int y = minimumY + Math.floorMod(startY - minimumY - sample, span);
                NativeBlockState state = level.getBlock(x, y, z);
                boolean acceptable = surface.isFluid() ? matchesSurface(surface, state)
                        : state != null && state.isAir() && NativeSpawnQueries.solid(level.getBlock(x, y - 1, z))
                        && level.getBlock(x, y + 1, z).isAir();
                if (acceptable) {
                    return new IrisPosition(x, y, z);
                }
            }
        }
        return null;
    }

    private int spawnUndergroundEntry(NativeWorld level, IrisPosition candidate, SpawnCandidate selection,
                                      int capacity, RNG random, boolean initial) {
        IrisEntity entity = selection.entry().getRealEntity(engine);
        if (entity == null) {
            return 0;
        }
        int x = candidate.getX();
        int y = candidate.getY();
        int z = candidate.getZ();
        int count = Math.min(Math.max(0, capacity), LootDraw.inclusive(random,
                selection.entry().getMinSpawns(), selection.entry().getMaxSpawns()));
        int spawned = 0;
        for (int ordinal = 0; ordinal < count; ordinal++) {
            if (!initial && !lightAllowed(selection.spawner(), level, x, y, z)
                    || !surfaceMatches(entity.getSurface(), level, x, y, z)
                    || !ModdedEntitySpawner.isAreaClearForSpawn(entityRuntime(level), entity, x, y, z)) {
                continue;
            }
            if (ModdedEntitySpawner.spawn(engine, entity, entityRuntime(level), x, y, z,
                    EntitySpawnSeed.entity(random.getSeed(), ordinal)) != null) {
                spawned++;
            }
        }
        return spawned;
    }

    private void collectSpawns(KList<SpawnCandidate> pool, KList<IrisSpawner> spawners, IrisBiome biomeFilter, int chunkX, int chunkZ, Map<String, Integer> chunkMobs, boolean initial, boolean underground) {
        for (IrisSpawner spawner : spawners) {
            if (spawner == null || (spawner.getGroup() == IrisSpawnGroup.CAVE) != underground) {
                continue;
            }
            if (biomeFilter != null && !spawner.isValid(biomeFilter)) {
                continue;
            }
            if (!canSpawn(spawner, chunkX, chunkZ, initial)) {
                continue;
            }
            KList<IrisEntitySpawn> spawns = initial ? spawner.getInitialSpawns() : spawner.getSpawns();
            for (IrisEntitySpawn entry : spawns) {
                if (remainingCapacity(entry, spawner, chunkMobs) > 0) {
                    pool.add(new SpawnCandidate(entry, spawner));
                }
            }
        }
    }

    private void recordSpawned(IrisEntitySpawn entry, Map<String, Integer> counts, int spawned) {
        IrisEntity entity = entry.getRealEntity(engine);
        if (spawned > 0 && entity != null) {
            counts.merge(entity.spawnCategory(), spawned, Integer::sum);
        }
    }

    private int remainingCapacity(IrisEntitySpawn entry, IrisSpawner spawner, Map<String, Integer> counts) {
        IrisEntity entity = entry.getRealEntity(engine);
        return spawner.remainingCapacity(entity, counts);
    }

    private int spawnEntry(NativeWorld level, IrisEntitySpawn entry, int chunkX, int chunkZ,
                           int remainingCapacity, RNG rng, SpawnContext context) {
        IrisEntity irisEntity = entry.getRealEntity(engine);
        if (irisEntity == null) {
            return 0;
        }

        int min = entry.getMinSpawns();
        int max = entry.getMaxSpawns();
        int count = Math.min(Math.max(0, remainingCapacity), LootDraw.inclusive(rng, min, max));
        if (count <= 0) {
            return 0;
        }

        IrisSpawner spawner = context.spawner();
        IrisSpawnGroup group = spawner.getGroup();
        KList<IrisPosition> caveFloors = group == IrisSpawnGroup.CAVE
                ? engine.getMantle().findMarkers(chunkX, chunkZ, MarkerMatter.CAVE_FLOOR)
                : new KList<>();
        if (context.initial()) {
            caveFloors.sort(Comparator.comparingInt(IrisPosition::getX)
                    .thenComparingInt(IrisPosition::getY).thenComparingInt(IrisPosition::getZ));
        }
        int spawned = 0;
        for (int i = 0; i < count; i++) {
            RNG entityRng = EntitySpawnSeed.entity(rng.getSeed(), i);
            RNG positionRng = entityRng.nextParallelRNG(0x632BE59BD9B4E019L);
            int worldX;
            int worldY;
            int worldZ;
            if (group == IrisSpawnGroup.CAVE) {
                if (caveFloors.isEmpty()) {
                    continue;
                }
                IrisPosition caveFloor = caveFloors.getRandom(positionRng);
                worldX = caveFloor.getX();
                worldY = caveFloor.getY();
                worldZ = caveFloor.getZ();
            } else {
                worldX = (chunkX << 4) + positionRng.i(16);
                worldZ = (chunkZ << 4) + positionRng.i(16);
                int surfaceY = NativeSpawnQueries.surfaceHeight(level, worldX, worldZ, false);
                int solidY = NativeSpawnQueries.surfaceHeight(level, worldX, worldZ, true);
                Integer selectedY = IrisEntitySpawn.selectSurfaceSpawnY(group, irisEntity.getSurface(), solidY, surfaceY, positionRng);
                if (selectedY == null) {
                    continue;
                }
                worldY = selectedY;
            }
            if (worldY <= level.minHeight() || worldY >= level.maxHeight() - 1) {
                continue;
            }
            // Rarity is applied exactly once, as pool weighting in rarityPick - never re-rolled per position (Bukkit parity).
            if (!context.initial() && !lightAllowed(spawner, level, worldX, worldY, worldZ)) {
                continue;
            }
            if (!surfaceMatches(irisEntity.getSurface(), level, worldX, worldY, worldZ)) {
                continue;
            }
            if (!ModdedEntitySpawner.isAreaClearForSpawn(entityRuntime(level), irisEntity, worldX, worldY, worldZ)) {
                continue;
            }
            if (ModdedEntitySpawner.spawn(engine, irisEntity, entityRuntime(level), worldX, worldY, worldZ, entityRng) != null) {
                spawned++;
            }
        }
        return spawned;
    }

    private int spawnEntryAt(NativeWorld level, IrisEntitySpawn entry, IrisPosition position, IrisPosition spot, int remainingCapacity,
                             RNG rng, SpawnContext context) {
        IrisEntity irisEntity = entry.getRealEntity(engine);
        if (irisEntity == null) {
            return 0;
        }

        int min = entry.getMinSpawns();
        int max = entry.getMaxSpawns();
        int count = Math.min(remainingCapacity, LootDraw.inclusive(rng, min, max));
        if (count <= 0) {
            return 0;
        }

        exhaustMarker(context.marker(), position, EntitySpawnSeed.entity(rng.getSeed(), -1));

        int worldX = spot.getX();
        int worldY = spot.getY() + 1;
        int worldZ = spot.getZ();
        int spawned = 0;
        for (int i = 0; i < count; i++) {
            RNG entityRng = EntitySpawnSeed.entity(rng.getSeed(), i);
            // Rarity is applied exactly once, as pool weighting in rarityPick - never re-rolled per position (Bukkit parity).
            if (!context.initial() && !lightAllowed(context.spawner(), level, worldX, worldY, worldZ)) {
                continue;
            }
            if (irisEntity.getSurface().isFluid()
                    && (!surfaceMatches(irisEntity.getSurface(), level, worldX, worldY, worldZ)
                    || !ModdedEntitySpawner.isAreaClearForSpawn(entityRuntime(level), irisEntity, worldX, worldY, worldZ))) {
                continue;
            }
            NativeSpawnedEntity entity = ModdedEntitySpawner.spawn(engine, irisEntity, entityRuntime(level), worldX, worldY, worldZ, entityRng);
            if (entity != null) {
                if (!entity.living()) {
                    EntityLook.layOn(entity, spot.getY());
                }
                spawned++;
            }
        }
        return spawned;
    }

    private void exhaustMarker(IrisMarker marker, IrisPosition position, RNG rng) {
        if (marker == null || !marker.shouldExhaust(rng)) {
            return;
        }
        engine.getMantle().getMantle().remove(position.getX(), position.getY() - engine.getWorld().minHeight(), position.getZ(), MatterMarker.class);
    }

    private boolean canSpawn(IrisSpawner spawner, int chunkX, int chunkZ, boolean initial) {
        return !spawner.isCompatExcluded() && (initial || spawner.canSpawn(engine, chunkX, chunkZ));
    }

    private boolean lightAllowed(IrisSpawner spawner, NativeWorld level, int worldX, int worldY, int worldZ) {
        IrisRange range = spawner.getAllowedLightLevels();
        if (range.getMin() > 0 || range.getMax() < 15) {
            return range.contains(NativeSpawnQueries.light(level, worldX, worldY, worldZ));
        }
        return true;
    }

    private boolean surfaceMatches(IrisSurface surface, NativeWorld level, int worldX, int worldY, int worldZ) {
        NativeBlockState below = level.getBlock(worldX, worldY - (surface.isFluid() ? 0 : 1), worldZ);
        return matchesSurface(surface, below);
    }

    static boolean matchesSurface(IrisSurface surface, NativeBlockState below) {
        if (NativeSpawnQueries.solid(below)) {
            return surface == IrisSurface.LAND || surface == IrisSurface.OVERWORLD
                    || (surface == IrisSurface.ANIMAL && NativeSpawnQueries.animalGround(below));
        }
        if (NativeSpawnQueries.lava(below)) {
            return surface == IrisSurface.LAVA;
        }
        if (NativeSpawnQueries.water(below)) {
            return surface == IrisSurface.WATER || surface == IrisSurface.OVERWORLD;
        }
        return false;
    }

    private static MarkerSpot.Room room(NativeWorld level, IrisPosition at) {
        NativeBlockState state = level.getBlock(at.getX(), at.getY(), at.getZ());
        if (state.isFluid()) {
            return MarkerSpot.Room.FLUID;
        }
        // Banners and signs count as solid, but mobs walk through them.
        return NativeSpawnQueries.solid(state) && !NativeSpawnQueries.passable(level, at.getX(), at.getY(), at.getZ())
                ? MarkerSpot.Room.BLOCKED : MarkerSpot.Room.DRY;
    }

    /**
     * ServerChunkCache.tickChunks rebuilds NaturalSpawner.SpawnState every tick from every entity in the
     * level, so read that instead of walking all entities again on an Iris timer. The count is the natural
     * spawn cap population (non persistent mobs in loaded chunks, MISC excluded), which is exactly the
     * population the ambient spawn gate throttles against. No state means the level has not ticked chunks
     * yet, so hold spawning rather than guess.
     */
    private void refreshEntityCount(NativeWorld level, int loadedChunks) {
        cachedConsideredChunks = loadedChunks;
        NativeSpawnQueries.Population spawnState = NativeSpawnQueries.population(level);
        if (spawnState == null) {
            entityCountAvailable = false;
            if (!spawnStateMissingLogged) {
                spawnStateMissingLogged = true;
                IrisLogging.warn("No spawn state for " + engine.getName() + " yet; ambient spawning held");
            }
            return;
        }

        int mobs = spawnState.mobs();

        entityCountAvailable = true;
        cachedEntityCount = mobs;
        // Metric = natural-spawn-cap population over natural-spawn chunk count: numerator and denominator both
        // come from MC's own spawn state, so the ratio is not diluted by chunks the spawner never counts.
        cachedSaturation = mobs / (spawnState.spawnableChunks() + 1.0) * 1.28;
    }

    /**
     * Reservoir sample (algorithm R) of the ready to send chunks into a fixed buffer. ambientTick only picks
     * up to 12 random chunks per pass, so materializing every loaded chunk position once per interval was
     * pure garbage. Returns how many chunks the walk saw, which is the same considered-chunk count the old
     * snapshot length reported. Server thread only, so the reservoir and its counter are plain fields.
     */
    private int sampleLoadedChunks(NativeWorld level) {
        ambientChunkSampleSeen = 0;
        NativeSpawnQueries.forEachReadyChunk(level, chunk -> {
            int index = ambientChunkSampleSeen++;
            int capacity = ambientChunkSample.length;
            int slot = reservoirSlot(index, capacity, index < capacity ? 0 : RNG.r.nextInt(index + 1));
            if (slot >= 0) {
                ambientChunkSample[slot] = chunk;
            }
        });
        return ambientChunkSampleSeen;
    }

    /**
     * Algorithm R slot for the item at {@code index}: fill the reservoir first, then keep the item only when
     * {@code roll} (uniform over 0..index) lands inside the reservoir. Negative means drop the item.
     */
    static int reservoirSlot(int index, int capacity, int roll) {
        if (index < capacity) {
            return index;
        }
        return roll < capacity ? roll : -1;
    }

    private boolean isPregenActive() {
        PregeneratorJob job = PregeneratorJob.getInstance();
        return job != null && job.targetsWorldIdentity(engine.getWorld().identity());
    }

    private static boolean markerSystemEnabled() {
        return IrisSettings.get().getWorld().isMarkerEntitySpawningSystem();
    }

    private static boolean ambientSystemEnabled() {
        return IrisSettings.get().getWorld().isAmbientEntitySpawningSystem();
    }

    private boolean isEntitySpawningEnabledForCurrentWorld() {
        return entitySpawningEnabled(engine.isStudio(), IrisSettings.get().getStudio().isEntitySpawning());
    }

    static boolean entitySpawningEnabled(boolean studio, boolean studioSetting) {
        return !studio || studioSetting;
    }

    private static <T extends Rarity> T rarityPick(KList<T> entries, RNG rng) {
        KList<T> weighted = Rarity.expandWeighted(entries);
        return weighted.isEmpty() ? entries.getRandom(rng) : weighted.getRandom(rng);
    }

    private static long pack(int x, int z) {
        return (((long) x) & 0xFFFFFFFFL) | ((((long) z) & 0xFFFFFFFFL) << 32);
    }

    private static int unpackX(long key) {
        return (int) (key & 0xFFFFFFFFL);
    }

    private static int unpackZ(long key) {
        return (int) ((key >> 32) & 0xFFFFFFFFL);
    }

    @Override
    public synchronized void close() {
        closed = true;
        entityRuntime = null;
        Throwable failure = null;
        if (!initialSpawnQueueClosed) {
            try {
                initialSpawnQueue.close();
                initialSpawnQueueClosed = true;
            } catch (Throwable e) {
                failure = e;
            }
        }
        if (!mantleWarmupExecutorStopped) {
            try {
                // Drain, don't interrupt: an interrupt inside a FileChannel plate read closes
                // the channel and the read-failure fallback installs an empty plate that a
                // later flush persists over real data. Queued tasks no-op on the closed flag,
                // so the await only covers a single in-flight load; escalate on timeout only.
                mantleWarmupExecutor.shutdown();
                if (!mantleWarmupExecutor.awaitTermination(5L, java.util.concurrent.TimeUnit.SECONDS)) {
                    IrisLogging.warn("Iris mantle warm-up did not stop before world manager close; forcing interrupt");
                    mantleWarmupExecutor.shutdownNow();
                }
                mantleWarmupExecutorStopped = true;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                mantleWarmupExecutor.shutdownNow();
                mantleWarmupExecutorStopped = true;
            } catch (Throwable e) {
                failure = appendCloseFailure(failure, e);
            }
        }
        if (!mantleWarmupsCleared) {
            try {
                mantleWarmups.clear();
                mantleWarmupsCleared = true;
            } catch (Throwable e) {
                failure = appendCloseFailure(failure, e);
            }
        }
        if (failure != null) {
            throw new IllegalStateException("Failed to completely stop the modded Iris world manager.", failure);
        }
    }

    @Override
    public int getEntityCount() {
        return cachedEntityCount;
    }

    @Override
    public int getChunkCount() {
        return cachedConsideredChunks;
    }

    @Override
    public double getEntitySaturation() {
        return cachedSaturation;
    }

    @Override
    public void onRegenerated(int chunkX, int chunkZ) {
        inhabited.remove(chunkX, chunkZ);
    }

    @Override
    public void onTick() {
    }

    @Override
    public void onSave() {
        engine.getMantle().save();
    }

    private static Throwable appendCloseFailure(Throwable failure, Throwable next) {
        if (failure == null) {
            return next;
        }
        if (failure != next) {
            failure.addSuppressed(next);
        }
        return failure;
    }

    private record PreparedMarkerSpawn(IrisPosition position, IrisPosition spot, IrisSpawner spawner, IrisMarker marker, RNG rng, BiomeEnvironment environment) {
    }

    private record SpawnCandidate(IrisEntitySpawn entry, IrisSpawner spawner) implements Rarity {
        @Override
        public int getRarity() {
            return entry.getRarity();
        }
    }

    private NativeEntityRuntime entityRuntime(NativeWorld level) {
        NativeEntityRuntime current = entityRuntime;
        if (current == null || !current.world().equals(level)) {
            current = NativeEntityRuntime.forWorld(level);
            entityRuntime = current;
        }
        return current;
    }

}
