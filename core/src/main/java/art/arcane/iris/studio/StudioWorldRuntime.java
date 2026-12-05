package art.arcane.iris.studio;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineTarget;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.CompletableFuture;

/**
 * The generator behind a Studio world, as far as opening and closing the world needs it. The platform's chunk
 * generator implements it, so Studio sequences a world's lifecycle without naming the platform.
 */
public interface StudioWorldRuntime {
    @Nullable
    Engine getEngine();

    @NotNull
    EngineTarget getTarget();

    void completeInitialEntry();

    CompletableFuture<Void> quiesceStudioUpdatesAsync();

    CompletableFuture<Void> closeAsync();
}
