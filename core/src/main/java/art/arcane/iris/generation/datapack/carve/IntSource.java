package art.arcane.iris.generation.datapack.carve;

import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.random.LegacyRandom;

/** A random whole number as files describe it. */
interface IntSource {
    int next(LegacyRandom random);

    int min();

    int max();

    static IntSource read(Json json) {
        if (json.isNumber()) {
            return new Constant(json.asInt());
        }
        String type = DataFiles.fullId(json.need("type").asString());
        return switch (type) {
            case "minecraft:constant" -> new Constant(json.need("value").asInt());
            case "minecraft:uniform" -> new Range(Range.Kind.UNIFORM, low(json), high(json));
            case "minecraft:biased_to_bottom" -> new Range(Range.Kind.BIASED, low(json), high(json));
            case "minecraft:very_biased_to_bottom" -> new Range(Range.Kind.VERY_BIASED, low(json), high(json));
            case "minecraft:clamped" -> new Clamped(read(json.need("source")), low(json), high(json));
            case "minecraft:clamped_normal" -> new ClampedNormal(json.need("mean").asFloat(), json.need("deviation").asFloat(), low(json), high(json));
            case "minecraft:trapezoid" -> new Trapezoid(json.need("min").asInt(), json.need("max").asInt(), json.need("plateau").asInt());
            case "minecraft:weighted_list" -> new Listed(Weighted.read(json.need("distribution"), IntSource::read));
            default -> throw new IllegalArgumentException("unknown int provider " + type);
        };
    }

    private static int low(Json json) {
        return json.need("min_inclusive").asInt();
    }

    private static int high(Json json) {
        return json.need("max_inclusive").asInt();
    }

    /** Whether the size of a range is a number that a random can draw from. */
    private static boolean isDrawable(int min, int max) {
        return (long) max - min < Integer.MAX_VALUE;
    }

    /** A plateau far below 0 would make the slopes longer than the whole range. */
    static void checkPlateau(int min, int max, int plateau) {
        int range = max - min;
        if (plateau > range || ((long) range - plateau) / 2L > range) {
            throw new IllegalArgumentException("a plateau of " + plateau + " does not fit into " + min + " to " + max);
        }
    }

    private static void check(boolean valid, int min, int max) {
        if (!valid) {
            throw new IllegalArgumentException("not a range of numbers: " + min + " to " + max);
        }
    }

    record Constant(int value) implements IntSource {
        @Override
        public int next(LegacyRandom random) {
            return value;
        }

        @Override
        public int min() {
            return value;
        }

        @Override
        public int max() {
            return value;
        }
    }

    record Range(Kind kind, int min, int max) implements IntSource {
        enum Kind {UNIFORM, BIASED, VERY_BIASED}

        public Range {
            check(max >= min && isDrawable(min, max), min, max);
        }

        @Override
        public int next(LegacyRandom random) {
            int offset = random.nextInt(max - min + 1);
            for (int i = 0; i < kind.ordinal(); i++) {
                offset = random.nextInt(offset + 1);
            }
            return min + offset;
        }
    }

    record Clamped(IntSource source, int low, int high) implements IntSource {
        public Clamped {
            check(high >= low, low, high);
        }

        @Override
        public int next(LegacyRandom random) {
            return Math.min(high, Math.max(source.next(random), low));
        }

        @Override
        public int min() {
            return Math.max(low, source.min());
        }

        @Override
        public int max() {
            return Math.min(high, source.max());
        }
    }

    record ClampedNormal(float mean, float deviation, int min, int max) implements IntSource {
        public ClampedNormal {
            check(max >= min, min, max);
        }

        @Override
        public int next(LegacyRandom random) {
            return (int) Math.min((float) max, Math.max(mean + (float) random.nextGaussian() * deviation, (float) min));
        }
    }

    record Trapezoid(int min, int max, int plateau) implements IntSource {
        public Trapezoid {
            check(max >= min && isDrawable(min, max), min, max);
            checkPlateau(min, max, plateau);
        }

        @Override
        public int next(LegacyRandom random) {
            if (plateau == 0 && max == -min) {
                return random.nextInt(max + 1) - random.nextInt(max + 1);
            }
            int range = max - min;
            if (plateau == range) {
                return random.nextInt(range + 1) + min;
            }
            int start = (range - plateau) / 2;
            int end = range - start;
            return min + random.nextInt(end + 1) + random.nextInt(start + 1);
        }
    }

    record Listed(Weighted<IntSource> entries) implements IntSource {
        @Override
        public int next(LegacyRandom random) {
            return entries.next(random).next(random);
        }

        @Override
        public int min() {
            return entries.values().stream().mapToInt(IntSource::min).min().orElseThrow();
        }

        @Override
        public int max() {
            return entries.values().stream().mapToInt(IntSource::max).max().orElseThrow();
        }
    }
}
