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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.GenerationTransitionGate;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter.SavedChunkMantle;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * What generation recorded in a world. Every version of the pack records on its own, so a chunk is read where it was
 * generated. A pack update in the Studio waits until this is closed, so load no chunk before.
 */
public final class RecordedMantles implements AutoCloseable {
    private final Engine engine;
    private final @Nullable GenerationHistoryRuntimeRouter history;
    /** Without it an update that waits for the first chunk would hold up the second. */
    private final @Nullable GenerationTransitionGate.Participation participation;
    private final Map<Long, Mantle<Matter>> chunks = new ConcurrentHashMap<>();
    private final Map<Mantle<Matter>, SavedChunkMantle> open = new ConcurrentHashMap<>();

    /** Waits for a pack update that is under way, so never call it on a server thread. */
    public RecordedMantles(Engine engine) {
        this.engine = engine;
        if (engine instanceof IrisEngine iris && iris.getGenerationHistoryRuntimeRouter().isPresent()) {
            history = iris.getGenerationHistoryRuntimeRouter().get();
            participation = iris.getGenerationSessions().transitionGate().enter();
            participation.detachThread();
        } else {
            history = null;
            participation = null;
        }
    }

    /** May load the chunk's records from disk. */
    void inChunk(int chunkX, int chunkZ, Consumer<MantleChunk<Matter>> task) {
        MantleChunk<Matter> chunk = mantle(chunkX, chunkZ).useChunk(chunkX, chunkZ);
        try {
            synchronized (chunk) {
                task.accept(chunk);
            }
        } finally {
            chunk.release();
        }
    }

    /** Whether another version of the pack made the chunk, and the land of the current one says nothing about it. */
    boolean isOlder(int chunkX, int chunkZ) {
        return mantle(chunkX, chunkZ) != engine.getMantle().getMantle();
    }

    private Mantle<Matter> mantle(int chunkX, int chunkZ) {
        return history == null ? engine.getMantle().getMantle()
                : chunks.computeIfAbsent(RecordedChunks.chunkKey(chunkX, chunkZ), ignored -> openMantle(chunkX, chunkZ));
    }

    private Mantle<Matter> openMantle(int chunkX, int chunkZ) {
        SavedChunkMantle saved;
        try (GenerationTransitionGate.Participation ignored = participation.attach()) {
            saved = history.openSavedChunkMantle(chunkX, chunkZ);
            saved.detachThread();
        } catch (IOException failure) {
            throw new UncheckedIOException("Could not open what was recorded in chunk " + chunkX + ", " + chunkZ, failure);
        }
        Mantle<Matter> mantle = saved.mantle();
        if (open.putIfAbsent(mantle, saved) != null) {
            saved.close();
        }
        return mantle;
    }

    @Override
    public void close() {
        RuntimeException failed = null;
        for (SavedChunkMantle saved : open.values()) {
            try {
                saved.close();
            } catch (RuntimeException failure) {
                if (failed == null) {
                    failed = failure;
                } else {
                    failed.addSuppressed(failure);
                }
            }
        }
        open.clear();
        if (participation != null) {
            participation.close();
        }
        if (failed != null) {
            throw failed;
        }
    }
}
