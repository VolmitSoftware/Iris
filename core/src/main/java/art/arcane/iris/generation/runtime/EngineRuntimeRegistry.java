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

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.CleanupFailures;

import java.nio.file.Path;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.IntConsumer;

/**
 * The runtimes one {@link IrisEngine} owns: the published runtime every unscoped caller reads, the detached
 * generation runtimes built beside it, the ones being retired, and the target callers see while no runtime is
 * published. Callers mutate it under the engine lifecycle lock; readers on generation paths only read volatiles.
 */
final class EngineRuntimeRegistry {
    private final Set<GenerationRuntime> detached = Collections.synchronizedSet(
            Collections.newSetFromMap(new IdentityHashMap<>()));
    private final Set<GenerationRuntime> retiring = Collections.synchronizedSet(
            Collections.newSetFromMap(new IdentityHashMap<>()));
    private final Set<IntConsumer> retirementListeners = new CopyOnWriteArraySet<>();
    private volatile EngineRuntime active;
    private volatile EngineTarget publishedTarget;

    EngineRuntimeRegistry(EngineTarget initialTarget) {
        this.publishedTarget = initialTarget;
    }

    EngineRuntime active() {
        return active;
    }

    GenerationRuntime activeGeneration() {
        EngineRuntime current = active;
        return current == null ? null : current.generation();
    }

    EngineTarget publishedTarget() {
        return publishedTarget;
    }

    String worldName() {
        return publishedTarget.getWorld().name();
    }

    EngineRuntime requireActive(String operation) {
        EngineRuntime current = active;
        if (current == null) {
            throw new IllegalStateException("Cannot " + operation + " without an active Iris runtime for "
                    + worldName() + ".");
        }
        return current;
    }

    void publishTarget(EngineTarget target) {
        publishedTarget = target;
    }

    void publish(EngineRuntime next) {
        active = next;
        publishedTarget = next.generation().target();
    }

    void replaceActive(EngineRuntime next) {
        active = next;
    }

    void clearActive() {
        active = null;
    }

    void clearActiveIf(EngineRuntime expected) {
        if (active == expected) {
            active = null;
        }
    }

    boolean isActive(GenerationRuntime runtime) {
        EngineRuntime current = active;
        return current != null && current.generation() == runtime;
    }

    boolean isLive(GenerationRuntime runtime) {
        return isActive(runtime) || detached.contains(runtime);
    }

    boolean isDetached(GenerationRuntime runtime) {
        return detached.contains(runtime);
    }

    boolean isRetiring(GenerationRuntime runtime) {
        return retiring.contains(runtime);
    }

    GenerationRuntime owning(IrisComplex complex) {
        EngineRuntime current = active;
        if (current != null && current.generation().complex() == complex) {
            return current.generation();
        }
        synchronized (detached) {
            for (GenerationRuntime runtime : detached) {
                if (runtime.complex() == complex) {
                    return runtime;
                }
            }
        }
        return null;
    }

    void requireUnclaimedByDetached(IrisData data, Path mantleStorageDirectory) {
        for (GenerationRuntime runtime : detached) {
            if (runtime.data() == data) {
                throw new IllegalArgumentException("Detached Iris data loader already belongs to a generation runtime.");
            }
            if (runtime.mantleStorageDirectory().equals(mantleStorageDirectory)) {
                throw new IllegalArgumentException("Mantle storage directory already belongs to a detached generation runtime.");
            }
        }
    }

    void addDetached(GenerationRuntime runtime) {
        detached.add(runtime);
    }

    GenerationRuntime[] detachedSnapshot() {
        return detached.toArray(new GenerationRuntime[0]);
    }

    /** Swaps a live detached runtime in as the published one and keeps the previous one alive as detached. */
    GenerationRuntime promoteDetached(GenerationRuntime promoted) {
        EngineRuntime current = active;
        GenerationRuntime previous = current.generation();
        detached.add(previous);
        detached.remove(promoted);
        active = current.withGeneration(promoted);
        publishedTarget = promoted.target();
        return previous;
    }

    void beginRetirement(GenerationRuntime runtime) {
        retiring.add(runtime);
    }

    void finishRetirement(GenerationRuntime runtime, boolean released) {
        if (released) {
            detached.remove(runtime);
        }
        retiring.remove(runtime);
    }

    void addRetirementListener(IntConsumer listener) {
        retirementListeners.add(Objects.requireNonNull(listener, "generation runtime retirement listener"));
    }

    void removeRetirementListener(IntConsumer listener) {
        retirementListeners.remove(listener);
    }

    Throwable notifyRetired(int runtimeId, Throwable failure) {
        for (IntConsumer listener : retirementListeners) {
            failure = CleanupFailures.run(failure, () -> listener.accept(runtimeId));
        }
        return failure;
    }
}
