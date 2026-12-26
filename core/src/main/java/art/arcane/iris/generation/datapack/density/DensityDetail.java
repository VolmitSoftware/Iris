package art.arcane.iris.generation.datapack.density;

import art.arcane.iris.generation.datapack.height.Anchor;
import art.arcane.iris.generation.datapack.noise.BlendedNoise;

import java.util.List;

/** What a node has besides its inputs. */
public sealed interface DensityDetail {
    enum Axis {
        X, Y, Z;

        int bit() {
            return 1 << ordinal();
        }
    }

    enum Tiling {CLAMP_TO_EDGE, REPEAT, MIRRORED_REPEAT}

    enum Metric {EUCLIDEAN, EUCLIDEAN_SQUARED, MANHATTAN, CHEBYSHEV}

    record None() implements DensityDetail {
    }

    record Value(float value) implements DensityDetail {
    }

    record File(String id) implements DensityDetail {
    }

    record Cell(int number) implements DensityDetail {
    }

    record Noise(String id, double scaleXz, double scaleY) implements DensityDetail {
    }

    record Distance(int x, int y, int z, Metric metric) implements DensityDetail {
    }

    record Gradient(Axis axis, Tiling tiling, Anchor from, Anchor to, float fromValue, float toValue) implements DensityDetail {
    }

    record Blended(BlendedNoise.Shape shape) implements DensityDetail {
    }

    /** The limits of a clamp, or the start and the end of a range choice. */
    record Bounds(float min, float max) implements DensityDetail {
    }

    record Thresholds(List<Float> values) implements DensityDetail {
    }

    record Upscale(UpscaleMode modeX, int sizeX, UpscaleMode modeY, int sizeY, UpscaleMode modeZ, int sizeZ) implements DensityDetail {
        boolean isNearest() {
            return modeX == UpscaleMode.NEAREST_NEIGHBOR && modeY == UpscaleMode.NEAREST_NEIGHBOR && modeZ == UpscaleMode.NEAREST_NEIGHBOR;
        }
    }

    record Slice(Axis axis, int coordinate) implements DensityDetail {
    }

    record Search(int lowerBound, int cellHeight) implements DensityDetail {
    }

    /** The points of a spline. Its coordinates are the inputs of the node, by index. */
    record Curve(Spline spline) implements DensityDetail {
    }
}
