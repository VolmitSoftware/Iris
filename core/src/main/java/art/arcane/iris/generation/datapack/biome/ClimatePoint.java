package art.arcane.iris.generation.datapack.biome;

import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.Json;

/** The climate that a biome of a multi-noise source stands for. */
record ClimatePoint(Span temperature, Span humidity, Span continentalness, Span erosion, Span depth, Span weirdness, int offset, String biome) {
    static final int DIMENSIONS = 7;

    static ClimatePoint read(Json entry) {
        Json climate = entry.need("parameters");
        float offset = climate.need("offset").asFloat();
        if (!(offset >= 0F && offset <= 1F)) {
            throw new IllegalArgumentException("offset " + offset + " is outside [0, 1]");
        }
        return new ClimatePoint(Span.read(climate.need("temperature")), Span.read(climate.need("humidity")),
                Span.read(climate.need("continentalness")), Span.read(climate.need("erosion")), Span.read(climate.need("depth")),
                Span.read(climate.need("weirdness")), Span.quantize(offset), DataFiles.fullId(entry.need("biome").asString()));
    }

    Span dimension(int index) {
        return switch (index) {
            case 0 -> temperature;
            case 1 -> humidity;
            case 2 -> continentalness;
            case 3 -> erosion;
            case 4 -> depth;
            case 5 -> weirdness;
            default -> new Span(offset, offset);
        };
    }
}
