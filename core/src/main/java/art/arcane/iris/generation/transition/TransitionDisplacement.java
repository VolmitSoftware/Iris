package art.arcane.iris.generation.transition;

import java.util.Objects;

/**
 * Bends new terrain and fluid heights toward the historical terrain they meet along a transition band.
 */
public interface TransitionDisplacement {
    int SEAM_BLEND_WIDTH = 16;

    double height(int x, int z, double nativeHeight);

    double fluidHeight(int x, int z, double nativeHead);

    String fluidStateKey(int x, int z);

    double seamWeight(int x, int z);

    void clear();

    record Sources(HeightSource heights, int height) {
        public Sources {
            Objects.requireNonNull(heights);
            if (height < 1) {
                throw new IllegalArgumentException("Transition world height must be positive");
            }
        }
    }

    @FunctionalInterface
    interface HeightSource {
        double height(int x, int z);
    }
}
