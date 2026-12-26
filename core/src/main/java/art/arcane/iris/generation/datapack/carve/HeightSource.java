package art.arcane.iris.generation.datapack.carve;

import art.arcane.iris.generation.datapack.height.Anchor;
import art.arcane.iris.generation.datapack.height.Heights;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.random.LegacyRandom;

/** A random height as files describe it. An empty range gives its lower end. */
interface HeightSource {
    int next(LegacyRandom random);

    static HeightSource read(Json json, Heights heights) {
        if (!json.has("type")) {
            int height = Anchor.read(json).resolve(heights);
            return random -> height;
        }
        String type = DataFiles.fullId(json.get("type").asString());
        switch (type) {
            case "minecraft:constant" -> {
                int height = Anchor.read(json.need("value")).resolve(heights);
                return random -> height;
            }
            case "minecraft:weighted_list" -> {
                Weighted<HeightSource> entries = Weighted.read(json.need("distribution"), entry -> read(entry, heights));
                return random -> entries.next(random).next(random);
            }
            case "minecraft:uniform" -> {
                return uniform(low(json, heights), high(json, heights));
            }
            case "minecraft:trapezoid" -> {
                return trapezoid(low(json, heights), high(json, heights), json.has("plateau") ? json.get("plateau").asInt() : 0);
            }
            case "minecraft:biased_to_bottom" -> {
                return biased(low(json, heights), high(json, heights), inner(json));
            }
            case "minecraft:very_biased_to_bottom" -> {
                return veryBiased(low(json, heights), high(json, heights), inner(json));
            }
            default -> throw new IllegalArgumentException("unknown height provider " + type);
        }
    }

    private static int low(Json json, Heights heights) {
        return Anchor.read(json.need("min_inclusive")).resolve(heights);
    }

    private static int high(Json json, Heights heights) {
        return Anchor.read(json.need("max_inclusive")).resolve(heights);
    }

    private static int inner(Json json) {
        int inner = json.has("inner") ? json.get("inner").asInt() : 1;
        if (inner < 1) {
            throw new IllegalArgumentException("inner " + inner + " is below 1");
        }
        return inner;
    }

    private static HeightSource uniform(int min, int max) {
        return min > max ? random -> min : random -> random.nextInt(max - min + 1) + min;
    }

    private static HeightSource trapezoid(int min, int max, int plateau) {
        int range = max - min;
        if (min > max || plateau >= range) {
            return uniform(min, max);
        }
        IntSource.checkPlateau(min, max, plateau);
        int start = (range - plateau) / 2;
        int end = range - start;
        return random -> min + random.nextInt(end + 1) + random.nextInt(start + 1);
    }

    private static HeightSource biased(int min, int max, int inner) {
        int range = max - min - inner + 1;
        return range <= 0 ? random -> min : random -> random.nextInt(random.nextInt(range) + inner) + min;
    }

    private static HeightSource veryBiased(int min, int max, int inner) {
        if (max - min - inner + 1 <= 0) {
            return random -> min;
        }
        return random -> {
            int upper = drawn(random, min + inner, max);
            int lower = drawn(random, min, upper - 1);
            return drawn(random, min, lower - 1 + inner);
        };
    }

    // A range of one height takes no number from the random here, unlike in the other forms.
    private static int drawn(LegacyRandom random, int min, int max) {
        return min >= max ? min : random.nextInt(max - min + 1) + min;
    }
}
