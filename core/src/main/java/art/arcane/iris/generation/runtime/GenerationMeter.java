package art.arcane.iris.generation.runtime;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The CPU time of generation by stage, and by the chunk whose work it was no matter which chunk asked for it. It only
 * counts in a process that starts with {@code -Diris.generation.meter=true}. Everywhere else the compiler drops the calls.
 */
public final class GenerationMeter {
    public static final boolean ENABLED = Boolean.getBoolean("iris.generation.meter");
    private static final GenerationMeter PROCESS = ENABLED
            ? new GenerationMeter(ManagementFactory.getThreadMXBean()::getCurrentThreadCpuTime) : null;
    private static final Stage[] STAGES = Stage.values();

    private final LongSupplier clock;
    private final List<Track> tracks = new CopyOnWriteArrayList<>();
    private final ThreadLocal<Track> track = ThreadLocal.withInitial(this::track);

    GenerationMeter(LongSupplier clock) {
        this.clock = clock;
    }

    /** Starts work on a chunk. The time of a stage inside another one only counts for the inner one. */
    public static Section stage(Stage stage, int chunkX, int chunkZ) {
        return ENABLED ? PROCESS.open(stage, chunkX, chunkZ) : null;
    }

    /** Starts work on one object or structure of the chunk that this thread works on. */
    public static Section part(Stage stage, String name) {
        return ENABLED ? PROCESS.openPart(stage, name) : null;
    }

    /** Starts work that every chunk close enough to the given one shares. */
    public static Section plan(Stage stage, int chunkX, int chunkZ, int reachChunks) {
        return ENABLED ? PROCESS.openPlan(stage, chunkX, chunkZ, reachChunks) : null;
    }

    /** Starts work that belongs to no chunk of its own. */
    public static Section shared(Stage stage, String name) {
        return ENABLED ? PROCESS.openShared(stage, name) : null;
    }

    /** Reads or bakes something of the pack, which an engine does once. */
    public static <T> T loading(Supplier<T> work) {
        try (Section ignored = shared(Stage.LOADING, "")) {
            return work.get();
        }
    }

    /** The work, counted for what this thread is at even when another thread does it. */
    public static Runnable carried(Runnable work) {
        return ENABLED ? PROCESS.carry(work) : work;
    }

    /** All that was counted since the last reading. */
    public static Reading read() {
        return ENABLED ? PROCESS.take() : new Reading(Map.of(), Map.of(), Map.of());
    }

    Section open(Stage stage, int chunkX, int chunkZ) {
        Track own = track.get();
        own.push(stage, new Chunk(chunkX, chunkZ), null, 1);
        return own;
    }

    Section openPlan(Stage stage, int chunkX, int chunkZ, int reachChunks) {
        Track own = track.get();
        own.plan(new Plan(stage, new Chunk(chunkX, chunkZ)), reachChunks);
        return own;
    }

    Section openShared(Stage stage, String name) {
        Track own = track.get();
        own.push(stage, null, new Part(stage, name), 1);
        return own;
    }

    Runnable carry(Runnable work) {
        Track from = track.get();
        if (from.depth == 0) {
            return work;
        }
        int top = from.depth - 1;
        Stage stage = from.stages[top];
        Chunk chunk = from.places[top];
        Part part = from.names[top];
        return () -> {
            Track own = track.get();
            own.push(stage, chunk, part, 0);
            try (Section ignored = own) {
                work.run();
            }
        };
    }

    Section openPart(Stage stage, String name) {
        Track own = track.get();
        Chunk chunk = own.chunk();
        if (chunk == null) {
            return null;
        }
        own.push(stage, chunk, new Part(stage, name), 1);
        return own;
    }

    Reading take() {
        Map<Chunk, long[]> chunks = new HashMap<>();
        Map<Part, Cost> parts = new HashMap<>();
        Map<Plan, Integer> plans = new HashMap<>();
        for (Track each : tracks) {
            each.drain(chunks, parts, plans);
        }
        return new Reading(chunks, parts, plans);
    }

    private Track track() {
        Track created = new Track(clock);
        tracks.add(created);
        return created;
    }

    /** The kinds of work. Those with the same title are one stage to a person. */
    public enum Stage {
        BIOMES("Biomes"),
        HEIGHT("Height"),
        LAYERS("Layers"),
        CAVES("Caves"),
        CAVE_WALLS("Caves"),
        CAVE_ROCKS("Caves"),
        WATER("Water"),
        WATER_LEVELS("Water"),
        WATER_PLANS("Water"),
        DEPOSITS("Deposits"),
        OBJECTS("Objects"),
        OBJECT_BLOCKS("Objects"),
        FLOATING_OBJECTS("Objects"),
        STRUCTURES("Structures"),
        STRUCTURE_PLANS("Structures"),
        STRUCTURE_PIECES("Structures"),
        DECORATORS("Decorators"),
        PLACEMENT("Placement"),
        LOADING("Loading"),
        OTHER("Other");

        private final String title;

        Stage(String title) {
            this.title = title;
        }

        public String title() {
            return title;
        }
    }

    public interface Section extends AutoCloseable {
        @Override
        void close();
    }

    public record Chunk(int x, int z) {
    }

    /** Work for the chunk that many around it share. */
    public record Plan(Stage stage, Chunk chunk) {
    }

    /** An object or structure of a pack. */
    public record Part(Stage stage, String name) {
    }

    public record Cost(long nanos, long count) {
        private Cost plus(Cost other) {
            return new Cost(nanos + other.nanos, count + other.count);
        }
    }

    /**
     * @param chunks the nanoseconds of every chunk, in the order of the stages, and -1 for a stage that did not run
     * @param plans  how many chunks around each planned one shared it
     */
    public record Reading(Map<Chunk, long[]> chunks, Map<Part, Cost> parts, Map<Plan, Integer> plans) {
        public boolean ran(int chunkX, int chunkZ, Stage stage) {
            long[] stages = chunks.get(new Chunk(chunkX, chunkZ));
            return stages != null && stages[stage.ordinal()] >= 0L;
        }

        public long nanos(int chunkX, int chunkZ, Stage stage) {
            long[] stages = chunks.get(new Chunk(chunkX, chunkZ));
            return stages == null ? 0L : Math.max(0L, stages[stage.ordinal()]);
        }

        /** Every kind of work with its share of all the time in percent, the largest first; empty when nothing was counted. */
        public String shares() {
            Map<String, Long> spent = new HashMap<>();
            for (long[] stages : chunks.values()) {
                for (Stage stage : STAGES) {
                    spent.merge(stage.title(), Math.max(0L, stages[stage.ordinal()]), Long::sum);
                }
            }
            // The time of every other part is in its chunk already.
            parts.forEach((part, cost) -> {
                if (part.stage() == Stage.LOADING || part.stage() == Stage.WATER_PLANS) {
                    spent.merge(part.stage().title(), cost.nanos(), Long::sum);
                }
            });
            double total = Math.max(1L, spent.values().stream().mapToLong(Long::longValue).sum());
            return spent.entrySet().stream()
                    .filter(entry -> entry.getValue() > 0L)
                    .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                    .map(entry -> entry.getKey() + " " + Math.round(entry.getValue() * 100D / total) + "%")
                    .collect(Collectors.joining(", "));
        }
    }

    /** The open sections of one thread. Only a reading comes from another one. */
    private static final class Track implements Section {
        private final LongSupplier clock;
        private Map<Chunk, long[]> chunks = new HashMap<>();
        private Map<Part, Cost> parts = new HashMap<>();
        private Map<Plan, Integer> plans = new HashMap<>();
        private Stage[] stages = new Stage[16];
        private Chunk[] places = new Chunk[16];
        private Part[] names = new Part[16];
        private long[] partNanos = new long[16];
        private int[] partCounts = new int[16];
        private int depth;
        private long since;

        private Track(LongSupplier clock) {
            this.clock = clock;
        }

        private Chunk chunk() {
            return depth == 0 ? null : places[depth - 1];
        }

        private synchronized void plan(Plan plan, int reachChunks) {
            plans.merge(plan, reachChunks, Math::max);
            push(plan.stage(), plan.chunk(), null, 1);
        }

        private synchronized void push(Stage stage, Chunk chunk, Part part, int count) {
            credit();
            if (depth == stages.length) {
                stages = Arrays.copyOf(stages, depth * 2);
                places = Arrays.copyOf(places, depth * 2);
                names = Arrays.copyOf(names, depth * 2);
                partNanos = Arrays.copyOf(partNanos, depth * 2);
                partCounts = Arrays.copyOf(partCounts, depth * 2);
            }
            stages[depth] = stage;
            places[depth] = chunk;
            names[depth] = part;
            partCounts[depth] = count;
            partNanos[depth++] = 0L;
            if (chunk != null) {
                add(chunk, stage, 0L);
            }
        }

        @Override
        public synchronized void close() {
            credit();
            Part part = names[--depth];
            if (part != null) {
                parts.merge(part, new Cost(partNanos[depth], partCounts[depth]), Cost::plus);
            }
        }

        /** Gives the time since the last change to the innermost section. */
        private void credit() {
            long now = clock.getAsLong();
            if (depth > 0) {
                int top = depth - 1;
                long spent = now - since;
                if (places[top] != null) {
                    add(places[top], stages[top], spent);
                }
                partNanos[top] += spent;
            }
            since = now;
        }

        private void add(Chunk chunk, Stage stage, long nanos) {
            long[] spent = chunks.computeIfAbsent(chunk, ignored -> {
                long[] none = new long[STAGES.length];
                Arrays.fill(none, -1L);
                return none;
            });
            spent[stage.ordinal()] = Math.max(0L, spent[stage.ordinal()]) + nanos;
        }

        private synchronized void drain(Map<Chunk, long[]> allChunks, Map<Part, Cost> allParts, Map<Plan, Integer> allPlans) {
            chunks.forEach((chunk, nanos) -> allChunks.merge(chunk, nanos, Track::sum));
            parts.forEach((part, cost) -> allParts.merge(part, cost, Cost::plus));
            plans.forEach((plan, reach) -> allPlans.merge(plan, reach, Math::max));
            chunks = new HashMap<>();
            parts = new HashMap<>();
            plans = new HashMap<>();
        }

        private static long[] sum(long[] left, long[] right) {
            for (int i = 0; i < left.length; i++) {
                left[i] = left[i] < 0L ? right[i] : left[i] + Math.max(0L, right[i]);
            }
            return left;
        }
    }
}
