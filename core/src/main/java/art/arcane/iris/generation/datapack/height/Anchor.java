package art.arcane.iris.generation.datapack.height;

import art.arcane.iris.generation.datapack.pack.Json;

/** A height that is written in relation to the bottom, the top or the sea level of a dimension. */
public record Anchor(From from, int offset) {
    public enum From {ABSOLUTE, ABOVE_BOTTOM, BELOW_TOP, RELATIVE_TO_SEA_LEVEL}

    private static final int LIMIT = 2032;

    public static Anchor read(Json json) {
        if (json != null && json.isObject()) {
            for (From from : From.values()) {
                Json offset = json.get(name(from));
                if (offset != null) {
                    int value = offset.asInt();
                    if (value < -LIMIT || value >= LIMIT) {
                        throw new IllegalArgumentException("height " + value + " is outside of the build limits");
                    }
                    return new Anchor(from, value);
                }
            }
        }
        throw new IllegalArgumentException("not a height: " + json);
    }

    private static String name(From from) {
        return switch (from) {
            case ABSOLUTE -> "absolute";
            case ABOVE_BOTTOM -> "above_bottom";
            case BELOW_TOP -> "below_top";
            case RELATIVE_TO_SEA_LEVEL -> "relative_to_sea_level";
        };
    }

    public int resolve(Heights heights) {
        return switch (from) {
            case ABSOLUTE -> offset;
            case ABOVE_BOTTOM -> heights.minY() + offset;
            case BELOW_TOP -> heights.maxY() - offset;
            case RELATIVE_TO_SEA_LEVEL -> heights.seaLevel() + offset;
        };
    }
}
