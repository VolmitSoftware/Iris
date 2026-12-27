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

package art.arcane.iris.structure.placement;

import art.arcane.iris.generation.concurrent.GenerationWait;
import art.arcane.iris.generation.memory.CacheMeter;
import com.github.benmanes.caffeine.cache.Cache;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Answers that take long to find, each found by one thread while the others that want it wait. Finding one must not ask for
 * another, and must not need anything that a waiting thread may hold.
 */
public final class SharedAnswers<K, V> {
    private final Cache<K, V> known;
    private final Predicate<V> isFinal;
    private final CacheMeter meter = new CacheMeter();
    private final ConcurrentHashMap<K, CompletableFuture<V>> running = new ConcurrentHashMap<>();

    /** @param isFinal whether an answer may be kept and shared */
    public SharedAnswers(Cache<K, V> known, Predicate<V> isFinal) {
        this.known = known;
        this.isFinal = isFinal;
    }

    /** @param mayWait false to find the answer here even when another thread is at it */
    public V get(K key, boolean mayWait, Supplier<V> find) {
        V answer = known.getIfPresent(key);
        if (answer != null) {
            meter.hit();
            return answer;
        }
        if (!mayWait) {
            return found(key, find);
        }
        CompletableFuture<V> claim = new CompletableFuture<>();
        CompletableFuture<V> other = running.putIfAbsent(key, claim);
        if (other != null) {
            GenerationWait.beforeJoin(other);
            V shared = other.join();
            return shared == null ? found(key, find) : shared;
        }
        V shared = null;
        try {
            answer = known.getIfPresent(key);
            if (answer == null) {
                answer = found(key, find);
            }
            shared = isFinal.test(answer) ? answer : null;
            return answer;
        } finally {
            running.remove(key, claim);
            claim.complete(shared);
        }
    }

    public CacheMeter meter() {
        return meter;
    }

    private V found(K key, Supplier<V> find) {
        long start = System.nanoTime();
        V answer = find.get();
        meter.miss(System.nanoTime() - start);
        if (isFinal.test(answer)) {
            known.put(key, answer);
        }
        return answer;
    }
}
