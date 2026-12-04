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
import art.arcane.iris.generation.runtime.EngineTarget;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.IrisWorldManager;
import art.arcane.iris.platform.LiveEngineEnvironment;
import art.arcane.iris.world.history.GenerationActivation;
import art.arcane.iris.world.history.GenerationEpoch;
import art.arcane.iris.spi.CleanupFailures;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.world.history.IrisBoundarySignatureSampler;
import art.arcane.iris.world.history.TransitionGenerationPlan;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

/** Builds a generator's engine, bound to the active generation-history activation when the world has one. */
final class GeneratorEngines {
    private GeneratorEngines() {
    }

    static IrisEngine create(
            EngineTarget engineTarget,
            IrisEngine.InitializationMode mode,
            @Nullable GenerationHistory generationHistory,
            @Nullable File studioGenerationSource
    ) {
        if (generationHistory == null) {
            return new IrisEngine(engineTarget, LiveEngineEnvironment.create(), mode);
        }
        GenerationActivation active = generationHistory.activeActivation();
        GenerationEpoch epoch = generationHistory.activeEpoch();
        TransitionGenerationPlan plan;
        try {
            plan = active.isInitial() ? null : generationHistory.transitionPlan(active.activationId());
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to load the active Iris generation transition.", failure);
        }
        engineTarget.getData().bindGenerationRegistryContract(epoch.registryContract());
        IrisEngine createdEngine = new IrisEngine(
                engineTarget,
                LiveEngineEnvironment.create(),
                mode,
                generationHistory.paths().activationMantleRoot(active.activationId()),
                epoch.kernelVersion(),
                plan);
        if (studioGenerationSource != null) {
            createdEngine.configureStudioGenerationSource(studioGenerationSource.toPath());
        }
        return createdEngine;
    }

    /** Binds a new engine to the prepared history activation, closing the engine when that fails. */
    static void attachHistory(IrisEngine createdEngine, GenerationHistory.StartupPreparation preparation) {
        try {
            GenerationHistoryRuntimeRouter.attachPrepared(createdEngine, preparation, IrisBoundarySignatureSampler.INSTANCE);
        } catch (Throwable failure) {
            CleanupFailures.run(failure, createdEngine::close);
            throw GeneratorFailures.engineSetupFailure(failure);
        }
    }

    /** Block drops an engine still holds for its world, written out before the engine may close. */
    static CompletableFuture<Void> flushPendingBlockDropsAsync(@Nullable Engine engine) {
        if (engine != null && engine.getWorldManager() instanceof IrisWorldManager manager) {
            return manager.flushPendingBlockDropsAsync();
        }
        return CompletableFuture.completedFuture(null);
    }
}
