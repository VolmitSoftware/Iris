package art.arcane.iris.generation.transition;

import java.util.Optional;

/**
 * One column of a transition band, sampled once and then read at any height.
 */
public interface TransitionColumn {
    double newEpochWeight();

    Optional<String> historicalPhysicalBiomeKeyAt(int blockY);
}
