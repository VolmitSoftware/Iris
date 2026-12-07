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

import art.arcane.iris.spi.CleanupFailures;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.format.Form;
import art.arcane.iris.spi.LifecycleService;
import art.arcane.volmlib.util.scheduling.Looper;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;
import art.arcane.iris.generation.cache.MeteredCache;
import art.arcane.iris.generation.cache.PreservationRegistry;

public class PreservationService implements LifecycleService, PreservationRegistry {
    private static final long SHUTDOWN_TIMEOUT_MILLIS = 10_000L;
    private final Consumer<Runnable> afterServerShutdown;
    private final List<Thread> threads = new CopyOnWriteArrayList<>();
    private final List<ExecutorService> services = new CopyOnWriteArrayList<>();
    private final List<WeakReference<MeteredCache>> caches = new CopyOnWriteArrayList<>();
    private Looper dereferencer;

    /** {@code afterServerShutdown} runs the resource teardown once the host has finished shutting down. */
    public PreservationService(Consumer<Runnable> afterServerShutdown) {
        this.afterServerShutdown = afterServerShutdown;
    }

    public void register(Thread t) {
        threads.add(t);
    }

    public void register(ExecutorService service) {
        services.add(service);
    }

    public void printCaches() {
        List<MeteredCache> c = getCaches();
        long s = 0;
        long m = 0;
        double p = 0;
        double mf = Math.max(c.size(), 1);

        for (MeteredCache i : c) {
            s += i.getSize();
            m += i.getMaxSize();
            p += i.getUsage();
        }

        IrisLogging.debug("Cached " + Form.f(s) + " / " + Form.f(m) + " (" + Form.pc(p / mf) + ") from " + caches.size() + " Caches");
    }

    public void dereference() {
        IrisData.dereference();
        threads.removeIf((i) -> !i.isAlive());
        services.removeIf(ExecutorService::isTerminated);
        updateCaches();
    }

    public boolean hasActiveResources() {
        if (dereferencer != null && dereferencer.isAlive()) {
            return true;
        }
        for (Thread thread : threads) {
            if (thread.isAlive()) {
                return true;
            }
        }
        for (ExecutorService executor : services) {
            if (!executor.isTerminated()) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void onEnable() {
        /*
         * Dereferences copies of Engine instances that are closed to prevent memory from
         * hanging around and keeping copies of complex, caches and other dead objects.
         */
        dereferencer = new Looper() {
            @Override
            protected long loop() {
                dereference();
                return 60000;
            }
        };
        dereferencer.setName("Iris Preservation");
        dereferencer.setDaemon(true);
        dereferencer.setPriority(Thread.MIN_PRIORITY);
        dereferencer.start();
    }

    @Override
    public void onDisable() {
        if (dereferencer != null) {
            dereferencer.interrupt();
        }
        dereference();

        afterServerShutdown.accept(() -> shutdownResources(SHUTDOWN_TIMEOUT_MILLIS));
    }

    void shutdownResources(long timeoutMillis) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        List<Thread> ownedThreads = new ArrayList<>(threads);
        if (dereferencer != null && !ownedThreads.contains(dereferencer)) {
            ownedThreads.add(dereferencer);
        }
        List<ExecutorService> ownedServices = List.copyOf(services);
        for (Thread thread : ownedThreads) {
            if (thread.isAlive() && thread != Thread.currentThread()) {
                CleanupFailures.report("Failed to interrupt owned thread " + thread.getName(),
                        thread::interrupt);
            }
        }
        for (ExecutorService executor : ownedServices) {
            CleanupFailures.report("Failed to stop owned executor " + executor,
                    executor::shutdownNow);
        }
        try {
            for (Thread thread : ownedThreads) {
                long remaining = deadline - System.nanoTime();
                if (thread != Thread.currentThread() && thread.isAlive() && remaining > 0L) {
                    TimeUnit.NANOSECONDS.timedJoin(thread, remaining);
                }
            }
            for (ExecutorService executor : ownedServices) {
                long remaining = deadline - System.nanoTime();
                if (!executor.isTerminated() && remaining > 0L) {
                    executor.awaitTermination(remaining, TimeUnit.NANOSECONDS);
                }
            }
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while draining Iris background resources", failure);
        }
        List<String> activeResources = new ArrayList<>();
        for (Thread thread : ownedThreads) {
            if (thread.isAlive() && thread != Thread.currentThread()) {
                activeResources.add("thread " + thread.getName() + " (" + thread.getState() + ")");
            }
        }
        for (ExecutorService executor : ownedServices) {
            if (!executor.isTerminated()) {
                activeResources.add("executor " + executor);
            }
        }
        if (!activeResources.isEmpty()) {
            throw new IllegalStateException("Iris background resources did not terminate within "
                    + timeoutMillis + " ms: " + String.join(", ", activeResources));
        }
    }

    public void updateCaches() {
        caches.removeIf(ref -> {
            MeteredCache c = ref.get();
            return c == null || c.isClosed();
        });
    }

    public void registerCache(MeteredCache cache) {
        caches.add(new WeakReference<>(cache));
    }

    @Unmodifiable
    public List<MeteredCache> getCaches() {
        return cacheStream().toList();
    }

    private Stream<MeteredCache> cacheStream() {
        return caches.stream()
                .map(WeakReference::get)
                .filter(Objects::nonNull)
                .filter(cache -> !cache.isClosed());
    }
}
