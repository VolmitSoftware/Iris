package art.arcane.iris.generation.runtime;

import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Supplier;

/** The authoring pack a Studio engine reads from, configured once while the engine runs. */
final class StudioPackSource {
    private final boolean studio;
    private final EngineLifecycle lifecycle;
    private volatile Path source;

    StudioPackSource(boolean studio, EngineLifecycle lifecycle) {
        this.studio = studio;
        this.lifecycle = lifecycle;
    }

    void configure(Path authoringPack) {
        if (!studio) {
            throw new IllegalStateException("An authoring pack source requires a Studio engine.");
        }
        Path required = Objects.requireNonNull(authoringPack, "Studio generation source").toAbsolutePath().normalize();
        synchronized (lifecycle.lock()) {
            lifecycle.requireRunning("configure the Studio authoring pack");
            if (source != null && !source.equals(required)) {
                throw new IllegalStateException("The Studio authoring pack is already configured.");
            }
            source = required;
        }
    }

    Path require() {
        return Objects.requireNonNull(source, "Studio authoring pack is not configured");
    }

    Path orElse(Supplier<Path> packFolder) {
        Path configured = source;
        return configured == null ? packFolder.get() : configured;
    }
}
