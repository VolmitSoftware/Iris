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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.concurrent.BurstExecutor;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.context.IrisContext;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** Lets other threads help with answers one is about to ask for one after the other. */
public final class WorkAhead {
    private WorkAhead() {
    }

    /**
     * Finds the answers on the planning pool and on this thread and returns when all are found. Each must keep what it finds, and
     * none may need anything this thread holds. The server thread never waits for the pool, so nothing is found ahead on it.
     */
    public static void find(Engine engine, List<Runnable> answers) {
        IrisComplex complex = engine.getComplex();
        if (answers.size() >= 2 && (complex == null || !complex.isPlatformMainThread())) {
            run(engine, answers, answers.size(), () -> true);
        }
    }

    /** Like {@link #find}, for a thread that does not ask for the answers itself and is not the server's. */
    static void findAll(Engine engine, List<Runnable> answers, boolean pregenerating) {
        findAll(engine, answers, pregenerating, false, () -> true);
    }

    static void findAll(Engine engine, List<Runnable> answers, boolean pregenerating, boolean nearby, BooleanSupplier wanted) {
        if (answers.isEmpty() || !wanted.getAsBoolean()) {
            return;
        }
        // Limit speculative requests in flight. A waiting request can let the pool
        // start a replacement worker, even if it is waiting for a neighbouring site.
        int parallelism = Runtime.getRuntime().availableProcessors();
        int workers = pregenerating ? regionWorkers(parallelism) : Math.min(128, 4 * parallelism);
        if (nearby) {
            // At most two such areas compete with foreground chunk requests.
            workers = Math.max(1, parallelism / 4);
        }
        run(engine, answers, Math.min(answers.size(), workers), wanted);
    }

    // Pregeneration prepares several regions at once on the same pool.
    static int regionWorkers(int processors) {
        return Math.clamp(processors / 4, Math.min(8, processors), 32);
    }

    private static void run(Engine engine, List<Runnable> answers, int tasks, BooleanSupplier wanted) {
        IrisEngine scoped = engine instanceof IrisEngine iris && iris.hasGenerationRuntimeScope() ? iris : null;
        IrisEngine.GenerationRuntimeBinding runtime = scoped == null ? null : scoped.captureGenerationRuntimeBinding();
        IrisContext context = IrisContext.get();
        // The generation pool may be full of threads that wait for this very one.
        BurstExecutor burst = MultiBurst.hydrology.burst(tasks);
        AtomicInteger next = tasks < answers.size() ? new AtomicInteger(tasks) : null;
        for (int task = 0; task < tasks; task++) {
            int first = task;
            burst.queue(GenerationMeter.carried(() -> {
                int index = first;
                do {
                    if (!wanted.getAsBoolean()) {
                        return;
                    }
                    try (IrisEngine.GenerationRuntimeScope runtimeScope = scoped == null ? null : scoped.openGenerationRuntimeScope(runtime);
                         IrisContext.Scope contextScope = context == null ? null : IrisContext.open(context.getEngine(), context.getGenerationSessionId(), null)) {
                        if (wanted.getAsBoolean()) {
                            answers.get(index).run();
                        }
                    } catch (Throwable ignored) {
                        // It fails again where it is asked for.
                    }
                } while (next != null && (index = next.getAndIncrement()) < answers.size());
            }));
        }
        burst.complete();
    }
}
