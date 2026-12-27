package art.arcane.iris.probe;

import art.arcane.iris.generation.runtime.GenerationMeter.Chunk;
import art.arcane.iris.generation.runtime.GenerationMeter.Cost;
import art.arcane.iris.generation.runtime.GenerationMeter.Part;
import art.arcane.iris.generation.runtime.GenerationMeter.Stage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * The result of a speed test as Iris Studio reads it. All times are milliseconds of CPU time, one for each round.
 *
 * @param chunks  how many chunks each round counted
 * @param total   what a chunk costs
 * @param loading what reading and baking the pack took in all
 */
record SpeedReport(String dimension, int chunks, List<Double> total, List<Double> loading, List<Line> stages,
                   List<Line> biomes, List<Line> regions, List<Thing> objects, List<Thing> structures) {
    private static final double NANOS = 1_000_000.0;
    /** Fewer chunks say more about their neighbours than about the biome or region. */
    private static final double FEWEST_CHUNKS = 8.0;

    static SpeedReport of(String dimension, List<SpeedRound> rounds,
                          Function<Chunk, Map<String, Double>> biomes, Function<Chunk, Map<String, Double>> regions) {
        return new SpeedReport(dimension, rounds.getFirst().sampled().size(),
                rounds.stream().map(round -> round.nanos() / NANOS).toList(),
                rounds.stream().map(round -> round.loadingNanos() / NANOS).toList(),
                stages(rounds), places(rounds, biomes), places(rounds, regions),
                parts(rounds, Stage.OBJECTS, Stage.FLOATING_OBJECTS), parts(rounds, Stage.STRUCTURES, Stage.STRUCTURE_PLANS, Stage.STRUCTURE_PIECES));
    }

    private static List<Line> stages(List<SpeedRound> rounds) {
        Map<String, double[]> titles = new LinkedHashMap<>();
        for (Stage stage : Stage.values()) {
            if (stage != Stage.LOADING) {
                double[] millis = titles.computeIfAbsent(stage.title(), ignored -> new double[rounds.size()]);
                for (int round = 0; round < millis.length; round++) {
                    millis[round] += rounds.get(round).nanos(stage) / NANOS;
                }
            }
        }
        return lines(titles, title -> 1.0);
    }

    private static List<Line> places(List<SpeedRound> rounds, Function<Chunk, Map<String, Double>> shares) {
        Map<String, double[]> millis = new TreeMap<>();
        Map<String, Double> chunks = new TreeMap<>();
        for (int round = 0; round < rounds.size(); round++) {
            for (Map.Entry<String, SpeedRound.Place> place : rounds.get(round).places(shares).entrySet()) {
                if (place.getValue().chunks() >= FEWEST_CHUNKS) {
                    millis.computeIfAbsent(place.getKey(), ignored -> new double[rounds.size()])[round] = place.getValue().nanos() / NANOS;
                    chunks.put(place.getKey(), place.getValue().chunks());
                }
            }
        }
        return lines(millis, chunks::get);
    }

    private static List<Thing> parts(List<SpeedRound> rounds, Stage... stages) {
        Map<String, double[]> millis = new TreeMap<>();
        Map<String, double[]> each = new HashMap<>();
        Map<String, Long> counts = new HashMap<>();
        for (int round = 0; round < rounds.size(); round++) {
            SpeedRound measured = rounds.get(round);
            for (Stage stage : stages) {
                Map<Part, Double> perChunk = measured.parts(stage);
                for (Map.Entry<Part, Double> part : perChunk.entrySet()) {
                    String name = part.getKey().name();
                    Cost cost = measured.parts().get(part.getKey());
                    millis.computeIfAbsent(name, ignored -> new double[rounds.size()])[round] += part.getValue() / NANOS;
                    each.computeIfAbsent(name, ignored -> new double[rounds.size()])[round] += cost.nanos() / NANOS / cost.count();
                    // A structure counts once here, not for each chunk it lies in.
                    counts.merge(name, stage == Stage.STRUCTURES ? 0L : cost.count(), Math::max);
                }
            }
        }
        List<Thing> things = new ArrayList<>(millis.size());
        millis.forEach((name, spent) -> things.add(new Thing(name, counts.get(name), list(spent), list(each.get(name)))));
        return things;
    }

    private static List<Line> lines(Map<String, double[]> millis, Function<String, Double> counts) {
        List<Line> lines = new ArrayList<>(millis.size());
        millis.forEach((name, rounds) -> lines.add(new Line(name, counts.apply(name), list(rounds))));
        return lines;
    }

    private static List<Double> list(double[] rounds) {
        return Arrays.stream(rounds).boxed().toList();
    }

    /**
     * @param count  the chunks of a biome or region that a round counted
     * @param millis what one of them costs
     */
    record Line(String name, double count, List<Double> millis) {
    }

    /**
     * An object or structure.
     *
     * @param count  how often a round placed it
     * @param millis what it adds to every chunk of the world
     * @param each   what placing it once costs, for a structure its plan and what it has in one chunk
     */
    record Thing(String name, long count, List<Double> millis, List<Double> each) {
    }
}
