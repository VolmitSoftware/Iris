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

import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.context.IrisContext;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;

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
            findAll(engine, answers);
        }
    }

    /** Like {@link #find}, for a thread that does not ask for the answers itself and is not the server's. */
    static void findAll(Engine engine, List<Runnable> answers) {
        IrisEngine scoped = engine instanceof IrisEngine iris && iris.hasGenerationRuntimeScope() ? iris : null;
        IrisEngine.GenerationRuntimeBinding runtime = scoped == null ? null : scoped.captureGenerationRuntimeBinding();
        IrisContext context = IrisContext.get();
        List<MultiBurst.Claim> claims = new ArrayList<>(answers.size());
        for (Runnable answer : answers) {
            // The generation pool may be full of threads that wait for this very one.
            claims.add(MultiBurst.hydrology.claim(GenerationMeter.carried(() -> {
                try (IrisEngine.GenerationRuntimeScope runtimeScope = scoped == null ? null : scoped.openGenerationRuntimeScope(runtime);
                     IrisContext.Scope contextScope = context == null ? null : IrisContext.open(context.getEngine(), context.getGenerationSessionId(), null)) {
                    answer.run();
                }
            })));
        }
        // The pool starts at the front, so this thread begins at the end.
        for (MultiBurst.Claim claim : claims.reversed()) {
            try {
                claim.join();
            } catch (CompletionException | CancellationException ignored) {
                // It fails again where it is asked for.
            }
        }
    }
}
