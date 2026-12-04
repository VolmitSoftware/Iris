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

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationSessionException;
import art.arcane.iris.generation.terrain.IrisDimensionContractException;
import art.arcane.iris.spi.IrisLogging;
import org.jetbrains.annotations.Nullable;

import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** How a generator's failures reach its caller, and which of them an engine teardown explains. */
final class GeneratorFailures {
    private GeneratorFailures() {
    }

    /** Errors are thrown from here, unchecked failures come back as they are, and checked ones are wrapped. */
    static RuntimeException unchecked(Throwable failure, Function<Throwable, RuntimeException> wrapChecked) {
        if (failure instanceof RuntimeException runtimeFailure) {
            return runtimeFailure;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        return wrapChecked.apply(failure);
    }

    static RuntimeException engineSetupFailure(Throwable failure) {
        return unchecked(failure, checked -> new IllegalStateException("Unable to attach Iris generation history.", checked));
    }

    static boolean isEngineTeardown(@Nullable Engine engine, Throwable failure) {
        if (failure instanceof GenerationSessionException generationSessionException && generationSessionException.isExpectedTeardown()) {
            return true;
        }
        return engine != null && engine.isClosing();
    }

    /**
     * The failure a chunk request reports to the server. A rejection explained by an engine transition is not logged;
     * any other failure is logged and recorded against the chunk.
     */
    static RuntimeException chunkGenerationFailure(Throwable failure, int x, int z, BooleanSupplier engineTransitionActive) {
        if (failure instanceof IrisDimensionContractException contractFailure) {
            return contractFailure;
        }
        if (failure instanceof GenerationSessionException sessionFailure) {
            if (engineTransitionActive.getAsBoolean()) {
                return new IllegalStateException("Iris chunk generation was rejected during an engine transition.", sessionFailure);
            }
            IrisLogging.reportError("Iris chunk generation could not acquire its engine runtime at " + x + "," + z + ".", sessionFailure);
            ChunkErrorLog.record(x, z, sessionFailure);
            return new IllegalStateException("Iris chunk generation could not acquire its engine runtime.", sessionFailure);
        }
        IrisLogging.reportError("Iris failed to generate chunk " + x + "," + z + ".", failure);
        ChunkErrorLog.record(x, z, failure);
        return new IllegalStateException("Iris failed to generate chunk " + x + "," + z + ".", failure);
    }
}
