package art.arcane.iris.studio.workspace;

import art.arcane.iris.localization.ProgressFeedback;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Shows a studio open to the player or console that asked for it until {@code complete} is set. */
@FunctionalInterface
public interface StudioOpenProgressDisplay {
    void follow(
            ProgressFeedback viewer,
            AtomicReference<String> stage,
            AtomicReference<Double> progress,
            AtomicBoolean complete,
            AtomicBoolean failed
    );
}
