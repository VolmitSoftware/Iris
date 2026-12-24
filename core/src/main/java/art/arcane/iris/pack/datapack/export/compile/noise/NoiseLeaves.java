package art.arcane.iris.pack.datapack.export.compile.noise;

import art.arcane.volmlib.util.noise.NoiseGenerator;
import art.arcane.volmlib.util.noise.NoiseType;
import art.arcane.volmlib.util.noise.OffsetNoiseGenerator;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

final class NoiseLeaves {
    private static final int MAXIMUM_OCTAVES = 16;
    private static final Set<NoiseType> CELLULAR_BASES = EnumSet.of(
            NoiseType.WHITE, NoiseType.CELLULAR, NoiseType.GLOB, NoiseType.CELLULAR_HEIGHT, NoiseType.VASCULAR,
            NoiseType.HEXAGON, NoiseType.HEX_JAMES, NoiseType.HEX_RANDOM_SIZE);
    private static final Set<NoiseType> SINGLE_OCTAVE = EnumSet.of(NoiseType.WHITE, NoiseType.FLAT);

    private NoiseLeaves() {
    }

    static NoiseType typeOf(NoiseGenerator generator) {
        NoiseGenerator base = unwrap(generator);
        NoiseType type = Classes.TYPES.get(base.getClass());
        if (type == null) {
            throw new IllegalArgumentException("Noise generator " + base.getClass().getName() + " has no exportable noise type");
        }
        return type;
    }

    static boolean isCellular(NoiseType type) {
        return CELLULAR_BASES.contains(type);
    }

    static Fold fold(NoiseType type) {
        return switch (type) {
            case FRACTAL_BILLOW_SIMPLEX -> new Fold(FoldKind.BILLOW, NoiseType.SIMPLEX);
            case FRACTAL_RIGID_MULTI_SIMPLEX -> new Fold(FoldKind.RIGID, NoiseType.SIMPLEX);
            default -> new Fold(FoldKind.NONE, type);
        };
    }

    static int effectiveOctaves(NoiseType type, int octaves) {
        return SINGLE_OCTAVE.contains(type) ? 1 : Math.clamp(octaves, 1, MAXIMUM_OCTAVES);
    }

    static NoiseGenerator unwrap(NoiseGenerator generator) {
        NoiseGenerator current = generator;
        while (current instanceof OffsetNoiseGenerator offset) {
            current = offset.getBase();
        }
        return current;
    }

    enum FoldKind {
        NONE,
        BILLOW,
        RIGID
    }

    record Fold(FoldKind kind, NoiseType base) {
    }

    private static final class Classes {
        private static final Map<Class<?>, NoiseType> TYPES = scan();

        private static Map<Class<?>, NoiseType> scan() {
            Map<Class<?>, NoiseType> types = new HashMap<>();
            for (NoiseType type : NoiseType.values()) {
                types.putIfAbsent(unwrap(type.create(0L)).getClass(), type);
            }
            return Map.copyOf(types);
        }
    }
}
