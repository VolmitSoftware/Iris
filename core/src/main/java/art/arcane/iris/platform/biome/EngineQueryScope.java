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

package art.arcane.iris.platform.biome;

import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationSessionException;
import art.arcane.iris.generation.runtime.GenerationSessionLease;

import java.util.function.Supplier;

/** Runs a biome source query inside a generation lease and an Iris context scope on the engine. */
public final class EngineQueryScope {
    private EngineQueryScope() {
    }

    public static boolean isReady(Engine engine) {
        return engine != null && !engine.isClosed() && engine.getComplex() != null;
    }

    /** Null when the engine is closed or tearing down; any other lease failure is an error. */
    public static GenerationSessionLease tryAcquireLease(Engine engine, String operation) {
        if (engine == null || engine.isClosed()) {
            return null;
        }
        try {
            return engine.acquireGenerationLease(operation);
        } catch (GenerationSessionException e) {
            if (engine.isClosing() || e.isExpectedTeardown()) {
                return null;
            }
            throw new IllegalStateException("Iris biome source could not acquire generation session for "
                    + operation + ".", e);
        }
    }

    /** Runs the query, or fails naming the subject when the engine is in transition or has no runtime. */
    public static <T> T require(Engine engine, String operation, String subject, Supplier<T> query) {
        GenerationSessionLease lease = tryAcquireLease(engine, operation);
        if (lease == null) {
            throw new IllegalStateException("Iris " + subject + " was rejected during an engine transition");
        }
        try (lease; IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
            if (!isReady(engine)) {
                throw new IllegalStateException("Iris " + subject + " has no active engine runtime");
            }
            return query.get();
        }
    }

    /** Runs the query, or answers null when the engine is in transition or has no runtime. */
    public static <T> T attempt(Engine engine, String operation, Supplier<T> query) {
        GenerationSessionLease lease = tryAcquireLease(engine, operation);
        if (lease == null) {
            return null;
        }
        try (lease; IrisContext.Scope ignored = IrisContext.open(engine, lease.sessionId(), null)) {
            return isReady(engine) ? query.get() : null;
        }
    }
}
