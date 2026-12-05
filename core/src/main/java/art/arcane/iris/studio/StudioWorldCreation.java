package art.arcane.iris.studio;

import art.arcane.iris.localization.ProgressFeedback;
import art.arcane.iris.world.DatapackPreparation;

import java.util.function.BiConsumer;

public record StudioWorldCreation(
        String worldName,
        String dimensionKey,
        long seed,
        ProgressFeedback requester,
        DatapackPreparation datapackPreparation,
        BiConsumer<Double, String> stageProgress,
        BiConsumer<String, Long> phaseTimings
) {
}
