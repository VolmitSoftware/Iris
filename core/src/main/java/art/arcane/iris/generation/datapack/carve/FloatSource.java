package art.arcane.iris.generation.datapack.carve;

import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.random.LegacyRandom;

/** A random decimal number as files describe it. */
interface FloatSource {
    float next(LegacyRandom random);

    float min();

    float max();

    static FloatSource read(Json json) {
        if (json.isNumber()) {
            return new Constant(json.asFloat());
        }
        String type = DataFiles.fullId(json.need("type").asString());
        return switch (type) {
            case "minecraft:constant" -> new Constant(json.need("value").asFloat());
            case "minecraft:uniform" -> new Uniform(json.need("min_inclusive").asFloat(), json.need("max_exclusive").asFloat());
            case "minecraft:clamped_normal" -> new ClampedNormal(json.need("mean").asFloat(), json.need("deviation").asFloat(),
                    json.need("min").asFloat(), json.need("max").asFloat());
            case "minecraft:trapezoid" -> new Trapezoid(json.need("min").asFloat(), json.need("max").asFloat(), json.need("plateau").asFloat());
            default -> throw new IllegalArgumentException("unknown float provider " + type);
        };
    }

    static FloatSource read(Json json, float lowest, float highest) {
        FloatSource source = read(json);
        if (source.min() < lowest || source.max() > highest) {
            throw new IllegalArgumentException("values from " + source.min() + " to " + source.max() + " are not all within "
                    + lowest + " and " + highest);
        }
        return source;
    }

    private static void check(boolean valid, float min, float max) {
        if (!valid) {
            throw new IllegalArgumentException("not a range of numbers: " + min + " to " + max);
        }
    }

    record Constant(float value) implements FloatSource {
        @Override
        public float next(LegacyRandom random) {
            return value;
        }

        @Override
        public float min() {
            return value;
        }

        @Override
        public float max() {
            return value;
        }
    }

    record Uniform(float min, float max) implements FloatSource {
        public Uniform {
            check(max > min, min, max);
        }

        @Override
        public float next(LegacyRandom random) {
            return random.nextFloat() * (max - min) + min;
        }
    }

    record ClampedNormal(float mean, float deviation, float min, float max) implements FloatSource {
        public ClampedNormal {
            check(max >= min, min, max);
        }

        @Override
        public float next(LegacyRandom random) {
            return Math.min(max, Math.max(mean + (float) random.nextGaussian() * deviation, min));
        }
    }

    record Trapezoid(float min, float max, float plateau) implements FloatSource {
        public Trapezoid {
            check(max >= min && plateau <= max - min, min, max);
        }

        @Override
        public float next(LegacyRandom random) {
            float range = max - min;
            float start = (range - plateau) / 2F;
            float end = range - start;
            return min + random.nextFloat() * end + random.nextFloat() * start;
        }
    }
}
