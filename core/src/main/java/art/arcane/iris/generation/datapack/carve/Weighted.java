package art.arcane.iris.generation.datapack.carve;

import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.random.LegacyRandom;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Values of which one is drawn by its weight. */
record Weighted<T>(List<T> values, List<Integer> weights, int total) {
    static <T> Weighted<T> read(Json entries, Function<Json, T> reader) {
        List<T> values = new ArrayList<>();
        List<Integer> weights = new ArrayList<>();
        long total = 0L;
        for (Json entry : entries.elements()) {
            int weight = entry.need("weight").asInt();
            if (weight < 0) {
                throw new IllegalArgumentException("weight " + weight + " is below 0");
            }
            values.add(reader.apply(entry.need("data")));
            weights.add(weight);
            total += weight;
        }
        if (total <= 0L || total > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("the weights of a distribution add up to " + total);
        }
        return new Weighted<>(values, weights, (int) total);
    }

    T next(LegacyRandom random) {
        int left = random.nextInt(total);
        int index = 0;
        while (left >= weights.get(index)) {
            left -= weights.get(index);
            index++;
        }
        return values.get(index);
    }
}
