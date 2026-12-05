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

import art.arcane.iris.structure.nativegen.NativeStructureVolumeMemo;
import art.arcane.volmlib.nativelib.terrain.NativeGenerationScope;
import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;
import art.arcane.volmlib.util.collection.KList;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * Native structure state of one {@link IrisEngine}: the bootstrap that prepares structure placements and the
 * memoised structure volume queries, which stay disabled until the engine allows them.
 */
final class EngineNativeStructures {
    private static final int CHUNK_SHIFT = 4;
    private static final int CHUNK_MAX_OFFSET = 15;

    private final NativeStructureBootstrapBarrier bootstrap;
    private final NativeStructureVolumeMemo volumeMemo = new NativeStructureVolumeMemo();
    private final AtomicBoolean volumeQueriesEnabled;

    EngineNativeStructures(boolean volumeQueriesEnabled) {
        this(new NativeStructureBootstrapBarrier(), volumeQueriesEnabled);
    }

    EngineNativeStructures(NativeStructureBootstrapBarrier bootstrap, boolean volumeQueriesEnabled) {
        this.bootstrap = bootstrap;
        this.volumeQueriesEnabled = new AtomicBoolean(volumeQueriesEnabled);
    }

    CompletableFuture<Void> startBootstrap(Runnable claim, Supplier<CompletableFuture<Void>> starter) {
        return bootstrap.start(claim, starter);
    }

    void awaitBootstrap(String transition) {
        bootstrap.await(transition);
    }

    void requireBootstrapComplete(String transition) {
        if (bootstrap.isActive()) {
            throw new IllegalStateException("Native structure bootstrap started while preparing "
                    + transition + "; retry after structure initialization completes.");
        }
    }

    Throwable awaitBootstrapForClose() {
        return bootstrap.awaitForClose();
    }

    void setVolumeQueriesEnabled(boolean enabled) {
        if (!enabled) {
            volumeQueriesEnabled.set(false);
            volumeMemo.clear();
            return;
        }
        volumeMemo.clear();
        volumeQueriesEnabled.set(true);
    }

    void forgetVolumes() {
        volumeMemo.clear();
    }

    void forgetRuntime(int runtimeId) {
        volumeMemo.evictRuntime(runtimeId);
    }

    KList<NativeStructureVolume> volumes(
            Engine engine,
            EnginePlatformHooks hooks,
            ChunkReadScopes readScopes,
            int minX,
            int minZ,
            int maxX,
            int maxZ
    ) {
        if (!volumeQueriesEnabled.get()) {
            return NativeStructureVolume.NONE;
        }
        VolumeQuery query = new VolumeQuery(Math.min(minX, maxX), Math.min(minZ, maxZ),
                Math.max(minX, maxX), Math.max(minZ, maxZ));
        KList<NativeStructureVolume> matches = null;
        for (int chunkX = query.minX() >> CHUNK_SHIFT; chunkX <= query.maxX() >> CHUNK_SHIFT; chunkX++) {
            for (int chunkZ = query.minZ() >> CHUNK_SHIFT; chunkZ <= query.maxZ() >> CHUNK_SHIFT; chunkZ++) {
                matches = collectChunkVolumes(engine, hooks, readScopes, query, chunkX, chunkZ, matches);
            }
        }
        return matches == null ? NativeStructureVolume.NONE : matches;
    }

    private KList<NativeStructureVolume> collectChunkVolumes(
            Engine engine,
            EnginePlatformHooks hooks,
            ChunkReadScopes readScopes,
            VolumeQuery query,
            int chunkX,
            int chunkZ,
            KList<NativeStructureVolume> matches
    ) {
        int chunkMinimumX = chunkX << CHUNK_SHIFT;
        int chunkMinimumZ = chunkZ << CHUNK_SHIFT;
        try (NativeGenerationScope ignored = readScopes.open(chunkMinimumX, chunkMinimumZ)) {
            KList<NativeStructureVolume> resolved = volumeMemo.volumes(
                    engine.getCacheID(),
                    hooks == null ? null : (minX, minZ, maxX, maxZ) -> hooks.nativeStructureVolumes(engine, minX, minZ, maxX, maxZ),
                    Math.max(query.minX(), chunkMinimumX),
                    Math.max(query.minZ(), chunkMinimumZ),
                    Math.min(query.maxX(), chunkMinimumX + CHUNK_MAX_OFFSET),
                    Math.min(query.maxZ(), chunkMinimumZ + CHUNK_MAX_OFFSET));
            for (NativeStructureVolume volume : resolved) {
                if (!volume.intersectsInfluenceRect(query.minX(), query.minZ(), query.maxX(), query.maxZ())) {
                    continue;
                }
                if (matches == null) {
                    matches = new KList<>();
                }
                if (!matches.contains(volume)) {
                    matches.add(volume);
                }
            }
        }
        return matches;
    }

    @FunctionalInterface
    interface ChunkReadScopes {
        NativeGenerationScope open(int chunkMinimumX, int chunkMinimumZ);
    }

    private record VolumeQuery(int minX, int minZ, int maxX, int maxZ) {
    }
}
