package art.arcane.iris.testsupport;

import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;

import java.time.Duration;

public final class HydrologyPlanning {
    private static final Duration STOP_TIMEOUT = Duration.ofSeconds(120L);

    private HydrologyPlanning() {
    }

    public static void closeAndAwaitStopped(HydrologyRuntime runtime) {
        runtime.close();
        awaitStopped(runtime);
    }

    public static void awaitStopped(HydrologyRuntime runtime) {
        try {
            if (!runtime.awaitPlanningStopped(STOP_TIMEOUT)) {
                throw new AssertionError("Hydrology plans were still running " + STOP_TIMEOUT.toSeconds() + " seconds after their runtime closed");
            }
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting for hydrology plans to stop", interruption);
        }
    }
}
