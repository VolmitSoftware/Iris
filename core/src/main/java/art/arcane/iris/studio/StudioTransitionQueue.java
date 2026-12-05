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

package art.arcane.iris.studio;

import art.arcane.iris.spi.FutureCompletion;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Runs the transitions of a studio (open, close, teleport, hotload) one after another, so a close and the open that
 * replaces it never interleave. A transition starts once the previous one of the same studio has settled, whether it
 * succeeded or failed; studios with different keys run independently.
 *
 * @param <K> what tells studios apart, such as the owner of a per-player studio
 */
public final class StudioTransitionQueue<K> {
    private static final CompletableFuture<Void> SETTLED = CompletableFuture.completedFuture(null);

    private final Object monitor = new Object();
    private final Map<K, CompletableFuture<Void>> tails = new HashMap<>();

    /**
     * Queues the transition behind the studio's earlier ones. The returned future settles with the transition's own
     * future; completing it from outside does not let the next transition start early.
     */
    public <T> CompletableFuture<T> submit(K studio, Supplier<CompletableFuture<T>> transition) {
        Objects.requireNonNull(studio, "studio");
        Supplier<CompletableFuture<T>> queuedTransition = Objects.requireNonNull(transition, "transition");
        CompletableFuture<T> result = new CompletableFuture<>();
        synchronized (monitor) {
            CompletableFuture<Void> tail = tails.getOrDefault(studio, SETTLED)
                    .thenCompose(ignored -> execute(queuedTransition, result));
            tails.put(studio, tail);
            tail.whenComplete((ignored, failure) -> forgetSettled(studio, tail));
        }
        return result;
    }

    /** Forgets every queued studio, for a server that stops. */
    public void clear() {
        synchronized (monitor) {
            tails.clear();
        }
    }

    private static <T> CompletableFuture<Void> execute(
            Supplier<CompletableFuture<T>> transition,
            CompletableFuture<T> result
    ) {
        CompletableFuture<T> running = FutureCompletion.start(
                () -> Objects.requireNonNull(transition.get(), "Studio transition returned no future."));
        return running.handle((value, failure) -> {
            if (failure == null) {
                result.complete(value);
            } else {
                result.completeExceptionally(failure);
            }
            return null;
        });
    }

    private void forgetSettled(K studio, CompletableFuture<Void> tail) {
        synchronized (monitor) {
            tails.remove(studio, tail);
        }
    }
}
