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

package art.arcane.iris.studio.map;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Low-priority daemon pools for the explorers' background sampling. */
final class ExplorerWorkers {
    private static final long IDLE_KEEP_ALIVE_SECONDS = 30L;

    private ExplorerWorkers() {
    }

    /** One thread that only ever runs the most recent task: a new task replaces any that is still queued. */
    static ThreadPoolExecutor latestOnly(String name) {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                1,
                1,
                IDLE_KEEP_ALIVE_SECONDS,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(1),
                threadFactory(name),
                new ThreadPoolExecutor.DiscardOldestPolicy()
        );
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    static ThreadPoolExecutor workers(String name, int count) {
        ThreadPoolExecutor workers = new ThreadPoolExecutor(count, count, IDLE_KEEP_ALIVE_SECONDS, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), threadFactory(name));
        workers.allowCoreThreadTimeOut(true);
        return workers;
    }

    static void submitLatest(ThreadPoolExecutor executor, Runnable task) {
        if (executor.isShutdown()) {
            return;
        }
        executor.getQueue().clear();
        executor.execute(task);
    }

    private static ThreadFactory threadFactory(String name) {
        AtomicInteger threadId = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, name + " " + threadId.incrementAndGet());
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            return thread;
        };
    }
}
