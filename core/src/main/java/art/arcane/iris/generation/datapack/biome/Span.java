package art.arcane.iris.generation.datapack.biome;

import art.arcane.iris.generation.datapack.pack.Json;

import java.util.List;

/** A range of one climate value, in the ten-thousandths that the game compares. */
record Span(int min, int max) {
    static final Span FULL = of(-1F, 1F);

    static int quantize(float value) {
        return (int) (long) (value * 10000F);
    }

    static Span of(float min, float max) {
        return new Span(quantize(min), quantize(max));
    }

    static Span at(float value) {
        return of(value, value);
    }

    /** From the start of one range to the end of another. */
    static Span of(Span first, Span last) {
        return new Span(first.min, last.max);
    }

    /** A number, two numbers, or an object with min and max. */
    static Span read(Json json) {
        float min;
        float max;
        if (json.isNumber()) {
            min = json.asFloat();
            max = min;
        } else if (json.isArray()) {
            List<Json> ends = json.elements();
            if (ends.size() != 2) {
                throw new IllegalArgumentException("a range has two ends: " + json.brief());
            }
            min = ends.get(0).asFloat();
            max = ends.get(1).asFloat();
        } else {
            min = json.need("min").asFloat();
            max = json.need("max").asFloat();
        }
        if (!(min >= -2F && max <= 2F && min <= max)) {
            throw new IllegalArgumentException("not a range within -2 and 2: " + json.brief());
        }
        return of(min, max);
    }
}
