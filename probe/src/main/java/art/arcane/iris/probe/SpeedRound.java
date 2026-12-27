package art.arcane.iris.probe;

import art.arcane.iris.generation.hydrology.plan.HydrologyPlanCache;
import art.arcane.iris.generation.hydrology.plan.RegionKey;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.generation.runtime.GenerationMeter.Chunk;
import art.arcane.iris.generation.runtime.GenerationMeter.Cost;
import art.arcane.iris.generation.runtime.GenerationMeter.Part;
import art.arcane.iris.generation.runtime.GenerationMeter.Plan;
import art.arcane.iris.generation.runtime.GenerationMeter.Stage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * What a chunk costs on average, worked out from the few chunks that one round generates. A chunk makes its neighbours
 * carve and place too. They count here as long as they did all of a stage, so that a round covers more land.
 */
final class SpeedRound {
    private static final double CHUNKS_PER_REGION = square(RegionKey.SIZE >> 4);
    private static final double CHUNKS_PER_WINDOW = square(WindowKey.SIZE >> 4);

    private final GenerationMeter.Reading reading;
    private final List<SpeedSite> sites;
    private final Map<Stage, List<Chunk>> samples = new EnumMap<>(Stage.class);

    private final double waterPlanNanos;

    /** @param planned the round that planned the water, null for this one */
    SpeedRound(GenerationMeter.Reading reading, List<SpeedSite> sites, SpeedRound planned) {
        this.reading = reading;
        this.sites = sites;
        this.waterPlanNanos = planned == null
                ? each(HydrologyPlanCache.REGION) / CHUNKS_PER_REGION + each(HydrologyPlanCache.WINDOW) / CHUNKS_PER_WINDOW
                : planned.waterPlanNanos;
        for (Stage stage : Stage.values()) {
            samples.put(stage, isLayer(stage) ? layerSample(stage) : stage == Stage.OTHER ? inner() : own());
        }
    }

    /** The nanoseconds that a chunk of a large world costs in the stage. */
    double nanos(Stage stage) {
        return switch (stage) {
            case STRUCTURE_PLANS, STRUCTURE_PIECES -> plans(stage);
            case WATER_PLANS -> waterPlanNanos;
            case LOADING -> 0.0;
            default -> samples.get(stage).stream().mapToLong(chunk -> nanos(chunk, stage)).average().orElse(0.0);
        };
    }

    double nanos() {
        double sum = 0.0;
        for (Stage stage : Stage.values()) {
            sum += nanos(stage);
        }
        return sum;
    }

    /** What reading and baking the pack took in all. */
    double loadingNanos() {
        return reading.parts().getOrDefault(new Part(Stage.LOADING, ""), new Cost(0L, 0L)).nanos();
    }

    /** The objects and structures it placed. */
    Map<Part, Cost> parts() {
        return reading.parts();
    }

    /** What placing each object or structure in the stage adds to every chunk of a large world. */
    Map<Part, Double> parts(Stage stage) {
        double chunks = chunks(stage);
        Map<Part, Double> each = new HashMap<>();
        reading.parts().forEach((part, cost) -> {
            if (part.stage() == stage && part.name() != null && cost.count() > 0L) {
                each.put(part, chunks == 0.0 ? 0.0 : cost.nanos() / chunks);
            }
        });
        return each;
    }

    /** The chunks of a large world that share what this round did in the stage. */
    private double chunks(Stage stage) {
        long all = 0L;
        int ran = 0;
        for (long[] stages : reading.chunks().values()) {
            long nanos = stages[stage.ordinal()];
            all += Math.max(0L, nanos);
            ran += nanos < 0L ? 0 : 1;
        }
        double perChunk = nanos(stage);
        return stage == Stage.OBJECTS || perChunk == 0.0 ? ran : all / perChunk;
    }

    /** Every chunk that counts for a stage. */
    Collection<Chunk> sampled() {
        return samples.values().stream().max((left, right) -> Integer.compare(left.size(), right.size())).orElseThrow();
    }

    /**
     * What a chunk of each place costs, without the structures and the plans that many chunks share.
     *
     * @param shares how much of a chunk each place covers
     */
    Map<String, Place> places(Function<Chunk, Map<String, Double>> shares) {
        Map<String, Place> places = new HashMap<>();
        for (Stage stage : Stage.values()) {
            if (stage == Stage.STRUCTURES || stage == Stage.STRUCTURE_PLANS || stage == Stage.STRUCTURE_PIECES
                    || stage == Stage.WATER_PLANS || stage == Stage.LOADING) {
                continue;
            }
            Map<String, double[]> spent = new HashMap<>();
            for (Chunk chunk : samples.get(stage)) {
                long nanos = nanos(chunk, stage);
                shares.apply(chunk).forEach((place, share) -> {
                    double[] sum = spent.computeIfAbsent(place, ignored -> new double[2]);
                    sum[0] += share * nanos;
                    sum[1] += share;
                });
            }
            spent.forEach((place, sum) -> places.merge(place, new Place(sum[1], sum[0] / sum[1]), Place::plus));
        }
        return places;
    }

    private double each(String plan) {
        Cost cost = reading.parts().get(new Part(Stage.WATER_PLANS, plan));
        return cost == null || cost.count() == 0L ? 0.0 : (double) cost.nanos() / cost.count();
    }

    /** Every site in reach of a start works on it, so one that reaches farther is met more often. */
    private double plans(Stage stage) {
        double sum = 0.0;
        for (Map.Entry<Plan, Integer> plan : reading.plans().entrySet()) {
            Chunk start = plan.getKey().chunk();
            int reach = plan.getValue();
            for (SpeedSite site : sites) {
                if (plan.getKey().stage() == stage && site.touches(start.x() - reach, start.z() - reach, start.x() + reach, start.z() + reach)) {
                    // The cost for each place that a site could stand and meet the start.
                    sum += nanos(start, stage) / square(2.0 * reach + site.side());
                }
            }
        }
        return sum / sites.size();
    }

    private long nanos(Chunk chunk, Stage stage) {
        return reading.nanos(chunk.x(), chunk.z(), stage);
    }

    private static boolean isLayer(Stage stage) {
        return switch (stage) {
            case CAVES, CAVE_ROCKS, WATER, WATER_LEVELS, OBJECTS, OBJECT_BLOCKS, FLOATING_OBJECTS -> true;
            default -> false;
        };
    }

    private List<Chunk> own() {
        List<Chunk> chunks = new ArrayList<>();
        for (SpeedSite site : sites) {
            chunks.addAll(site.chunks(0));
        }
        return chunks;
    }

    /** The first row and column of a site look at all the land around it. */
    private List<Chunk> inner() {
        List<Chunk> chunks = new ArrayList<>();
        for (SpeedSite site : sites) {
            for (Chunk chunk : site.chunks(0)) {
                if (site.side() == 1 || chunk.x() > site.chunkX() && chunk.z() > site.chunkZ()) {
                    chunks.add(chunk);
                }
            }
        }
        return chunks;
    }

    /** The rings that did the stage in every chunk, around all sites. */
    private List<Chunk> layerSample(Stage stage) {
        List<Chunk> sample = new ArrayList<>(own());
        for (int distance = 1; ; distance++) {
            List<Chunk> ring = new ArrayList<>();
            for (SpeedSite site : sites) {
                ring.addAll(site.chunks(distance));
            }
            if (!ring.stream().allMatch(chunk -> reading.ran(chunk.x(), chunk.z(), stage))) {
                return sample;
            }
            sample.addAll(ring);
        }
    }

    private static double square(double value) {
        return value * value;
    }

    /** @param chunks how many chunks of it the round counted */
    record Place(double chunks, double nanos) {
        private Place plus(Place other) {
            return new Place(Math.max(chunks, other.chunks), nanos + other.nanos);
        }
    }
}
