package art.arcane.iris.generation.runtime;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.math.M;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Warms the generation caches once per engine. A restored world warms before it is handed out; a new world or
 * a Studio session warms in the background, and generation waits for that warm to finish.
 */
final class GenerationCacheWarm {
    private static final String WARM_PHASE = "generation_cache_warm";

    private final CompletableFuture<Void> ready = new CompletableFuture<>();
    private final EngineBackgroundTasks backgroundTasks;
    private final EngineDiagnostics diagnostics;
    private final Runnable warmer;

    GenerationCacheWarm(EngineBackgroundTasks backgroundTasks, EngineDiagnostics diagnostics, Runnable warmer) {
        this.backgroundTasks = backgroundTasks;
        this.diagnostics = diagnostics;
        this.warmer = warmer;
    }

    void await() {
        if (ready.isDone() && !ready.isCompletedExceptionally()) {
            return;
        }
        try {
            ready.join();
        } catch (CompletionException failure) {
            throw new IllegalStateException("Iris generation caches did not become ready.", failure.getCause());
        }
    }

    boolean isPending() {
        return !ready.isDone();
    }

    void prepare(IrisEngine.InitializationMode mode, long phaseStartedAt) {
        if (!mode.warmGenerationCaches()) {
            ready.complete(null);
            diagnostics.logStudioInitializationPhase(WARM_PHASE, phaseStartedAt, true);
            return;
        }
        if (mode == IrisEngine.InitializationMode.RUNTIME) {
            warmGenerationCaches(phaseStartedAt);
        } else {
            startInBackground(phaseStartedAt);
        }
    }

    private void startInBackground(long phaseStartedAtNanos) {
        if (!backgroundTasks.scheduleTrackedTask(() -> warmGenerationCaches(phaseStartedAtNanos))) {
            throw new IllegalStateException("Iris background task admission closed before generation cache warming.");
        }
    }

    private void warmGenerationCaches(long phaseStartedAtNanos) {
        long startedAtMillis = M.ms();
        try {
            warmer.run();
            ready.complete(null);
        } catch (Throwable failure) {
            ready.completeExceptionally(failure);
            if (failure instanceof Error error) {
                throw error;
            }
            if (failure instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IllegalStateException("Generation cache warming failed.", failure);
        } finally {
            IrisLogging.debug("[IrisEngine timing] cache warm total=" + (M.ms() - startedAtMillis) + "ms");
            diagnostics.logStudioInitializationPhase(WARM_PHASE, phaseStartedAtNanos, false);
        }
    }
}
