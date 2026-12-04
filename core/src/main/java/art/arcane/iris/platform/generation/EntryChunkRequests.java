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

package art.arcane.iris.platform.generation;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** Joins the chunk requests that must all finish before a first entry may proceed. */
final class EntryChunkRequests {
    private static final int PLAYER_ENTRY_MOVE_PADDING = 3;

    private EntryChunkRequests() {
    }

    /** Adds the chunks a joining player can step into from the spawn block to the canonical spawn chunk request. */
    static <T> CompletableFuture<T> withMoveReach(
            CompletableFuture<T> canonical,
            int spawnBlockX,
            int spawnBlockZ,
            String worldName,
            ChunkRequester<T> requester
    ) {
        int chunkX = spawnBlockX >> 4;
        int chunkZ = spawnBlockZ >> 4;
        List<CompletableFuture<T>> requests = new ArrayList<>(4);
        requests.add(canonical);
        int minimumX = (spawnBlockX - PLAYER_ENTRY_MOVE_PADDING) >> 4;
        int maximumX = (spawnBlockX + PLAYER_ENTRY_MOVE_PADDING) >> 4;
        int minimumZ = (spawnBlockZ - PLAYER_ENTRY_MOVE_PADDING) >> 4;
        int maximumZ = (spawnBlockZ + PLAYER_ENTRY_MOVE_PADDING) >> 4;
        for (int x = minimumX; x <= maximumX; x++) {
            for (int z = minimumZ; z <= maximumZ; z++) {
                if (x != chunkX || z != chunkZ) {
                    requests.add(requestNeighbour(requester, worldName, x, z));
                }
            }
        }
        return joinAll(canonical, requests);
    }

    private static <T> CompletableFuture<T> requestNeighbour(ChunkRequester<T> requester, String worldName, int x, int z) {
        try {
            CompletableFuture<T> request = requester.request(x, z);
            if (request == null) {
                throw new IllegalStateException("Initial player entry chunk request returned no completion future for world \""
                        + worldName + "\" at " + x + "," + z + ".");
            }
            return request.thenApply(chunk -> Objects.requireNonNull(chunk,
                    "Initial player entry chunk request completed without a chunk."));
        } catch (RuntimeException | Error failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    private static <T> CompletableFuture<T> joinAll(CompletableFuture<T> canonical, List<CompletableFuture<T>> requests) {
        CompletableFuture<T> prepared = new CompletableFuture<>();
        CompletableFuture.allOf(requests.toArray(CompletableFuture<?>[]::new)).whenComplete((ignored, failure) -> {
            if (failure == null) {
                prepared.complete(canonical.getNow(null));
                return;
            }
            prepared.completeExceptionally(firstDistinctFailure(canonical, requests));
        });
        return prepared;
    }

    private static <T> Throwable firstDistinctFailure(CompletableFuture<T> canonical, List<CompletableFuture<T>> requests) {
        Throwable firstFailure = null;
        IdentityHashMap<Throwable, Boolean> failures = new IdentityHashMap<>();
        for (CompletableFuture<T> request : requests) {
            Throwable requestFailure = request.handle((chunk, cause) -> cause).getNow(null);
            if (requestFailure == null) {
                continue;
            }
            Throwable distinctCause = unwrapCompletion(requestFailure);
            if (failures.put(distinctCause, Boolean.TRUE) != null) {
                continue;
            }
            if (firstFailure == null) {
                firstFailure = request == canonical ? requestFailure : distinctCause;
            } else {
                firstFailure.addSuppressed(distinctCause);
            }
        }
        return firstFailure;
    }

    private static Throwable unwrapCompletion(Throwable failure) {
        Throwable cause = failure;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    @FunctionalInterface
    interface ChunkRequester<T> {
        CompletableFuture<T> request(int chunkX, int chunkZ);
    }
}
