package art.arcane.iris.generation.datapack.density;

import art.arcane.iris.generation.datapack.height.Heights;
import art.arcane.iris.generation.datapack.noise.Volume;

import java.util.Arrays;

/** A gradient along one axis. */
record Ramp(DensityDetail.Axis axis, DensityDetail.Tiling tiling, int from, int length, float value, float slope) {
    static Ramp of(DensityDetail.Gradient gradient, Heights heights) {
        int from = gradient.from().resolve(heights);
        int to = gradient.to().resolve(heights);
        int length = to == from ? 1 : to - from;
        return new Ramp(gradient.axis(), gradient.tiling(), from, length, gradient.fromValue(),
                (gradient.toValue() - gradient.fromValue()) / length);
    }

    float at(int coordinate) {
        return switch (tiling) {
            case CLAMP_TO_EDGE -> value + (Math.clamp(coordinate, Math.min(from, from + length), Math.max(from, from + length)) - from) * slope;
            case REPEAT -> value + Math.floorMod(coordinate - from, length) * slope;
            case MIRRORED_REPEAT -> {
                int tile = Math.floorDiv(coordinate - from, length);
                int local = coordinate - from - tile * length;
                yield value + ((tile & 1) == 0 ? local : length - local) * slope;
            }
        };
    }

    float at(int x, int y, int z) {
        return at(switch (axis) {
            case X -> x;
            case Y -> y;
            case Z -> z;
        });
    }

    void fill(float[] out, Volume volume) {
        int height = volume.sizeY();
        int layer = height * volume.sizeZ();
        switch (axis) {
            case X -> {
                for (int x = 0; x < volume.sizeX(); x++) {
                    Arrays.fill(out, x * layer, (x + 1) * layer, at(volume.blockX(x)));
                }
            }
            case Y -> {
                for (int y = 0; y < height; y++) {
                    out[y] = at(volume.blockY(y));
                }
                repeat(out, height, volume.size());
            }
            case Z -> {
                for (int z = 0; z < volume.sizeZ(); z++) {
                    Arrays.fill(out, z * height, (z + 1) * height, at(volume.blockZ(z)));
                }
                repeat(out, layer, volume.size());
            }
        }
    }

    /** Copies the first part of an array behind itself until {@code size}. */
    static void repeat(float[] values, int part, int size) {
        for (int i = part; i < size; i += part) {
            System.arraycopy(values, 0, values, i, part);
        }
    }
}
