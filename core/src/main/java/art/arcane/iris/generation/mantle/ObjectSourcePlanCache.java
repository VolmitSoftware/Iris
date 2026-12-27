package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.concurrent.GenerationWait;
import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.CaffeineParticipant;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.runtime.GenerationMeter;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Policy;
import art.arcane.volmlib.util.cache.CacheKey;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;

import static art.arcane.iris.generation.cache.Cache.key;

final class ObjectSourcePlanCache {
    static final ObjectSourcePlan BUSY = new ObjectSourcePlan(List.of());
    /** The reach of a source chunk that places nothing. */
    static final int NOWHERE = -1;
    private static final long ENTRY_BYTES = HeapBytes.object(HeapBytes.references(4L) + 2L * Integer.BYTES);

    private final ObjectContinuationBundle.Kind kind;
    private final GenerationMeter.Stage stage;
    private final CacheMeter meter = new CacheMeter();
    private final CaffeineParticipant participant;
    private final LongAdder lookups = new LongAdder();
    private final LongAdder builds = new LongAdder();
    private final LongAdder waits = new LongAdder();
    private final LongAdder replays = new LongAdder();
    private final LongAdder drained = new LongAdder();
    private final LongAdder retired = new LongAdder();
    private volatile State state;

    ObjectSourcePlanCache(String name, ObjectContinuationBundle.Kind kind, MemoryBudget budget) {
        this.kind = kind;
        stage = kind == ObjectContinuationBundle.Kind.FLOATING ? GenerationMeter.Stage.FLOATING_OBJECTS : GenerationMeter.Stage.OBJECTS;
        state = new State(Long.MAX_VALUE);
        participant = new CaffeineParticipant(name, () -> state.plans, meter);
        budget.register(participant);
    }

    /**
     * Writes what the source chunks within the radius place in one chunk, always in the same order. A source that does not
     * reach the chunk is left alone. With collision rules a source sees the objects of the sources before it.
     */
    void write(MantleWriter writer, int chunkX, int chunkZ, int radius, ChunksReached reaches, boolean collisionRules,
               SourceObjects objects) {
        List<Source> sources = new ArrayList<>();
        MantleObjectComponent.replaySourceChunks(chunkX, chunkZ, radius, (sourceX, sourceZ) -> {
            int reach = reaches.by(sourceX, sourceZ);
            if (Math.max(Math.abs(sourceX - chunkX), Math.abs(sourceZ - chunkZ)) <= reach) {
                sources.add(new Source(sourceX, sourceZ, reach, () -> plan(writer, sourceX, sourceZ, radius, collisionRules, objects)));
            }
        });
        ObjectSourcePlan[] plans = new ObjectSourcePlan[sources.size()];
        for (int index = 0; index < plans.length; index++) {
            Source source = sources.get(index);
            plans[index] = tryAcquire(source.chunkX(), source.chunkZ(), chunkX, chunkZ, source.reach(), source.builder());
        }
        ObjectDestinationTransaction transaction = new ObjectDestinationTransaction(writer, chunkX, chunkZ);
        for (int index = 0; index < plans.length; index++) {
            Source source = sources.get(index);
            ObjectSourcePlan plan = plans[index];
            if (plan == BUSY) {
                plan = acquire(source.chunkX(), source.chunkZ(), chunkX, chunkZ, source.reach(), source.builder());
            }
            if (plan != null) {
                transaction.apply(plan);
                plan.persistContinuations(writer, kind, source.chunkX(), source.chunkZ(), chunkX, chunkZ);
            }
        }
        transaction.commit();
    }

    /** The source pays for its objects, whichever chunk needs them first. */
    private ObjectSourcePlan plan(MantleWriter writer, int sourceChunkX, int sourceChunkZ, int radius,
                                         boolean collisionRules, SourceObjects objects) {
        try (GenerationMeter.Section ignored = GenerationMeter.stage(stage, sourceChunkX, sourceChunkZ)) {
            ObjectDestinationTransaction scratch = new ObjectDestinationTransaction(writer, sourceChunkX, sourceChunkZ);
            if (collisionRules) {
                MantleObjectComponent.replaySourcePredecessors(sourceChunkX, sourceChunkZ, radius,
                        (predecessorX, predecessorZ) -> objects.place(scratch, predecessorX, predecessorZ));
            }
            int checkpoint = scratch.mutationCheckpoint();
            objects.place(scratch, sourceChunkX, sourceChunkZ);
            return scratch.sourcePlanSince(checkpoint);
        }
    }

    /**
     * Returns the plan whose mutations the destination still has to replay, or null when the source writes nothing
     * there. Each destination consumes a retained plan once; a plan whose destinations were all consumed keeps only
     * its destination index, so a repeated consumption rebuilds it instead of trusting released state. The entry is
     * dropped once every destination within the reach has asked for it.
     *
     * @param reach how many chunks away the objects of the source may get
     */
    ObjectSourcePlan acquire(int sourceChunkX, int sourceChunkZ, int destinationChunkX, int destinationChunkZ,
                             int reach, Supplier<ObjectSourcePlan> builder) {
        Objects.requireNonNull(builder, "Source plan builder");
        lookups.increment();
        State current = state;
        long source = CacheKey.mix(key(sourceChunkX, sourceChunkZ));
        Entry entry = current.plans.getIfPresent(source);
        if (entry == null) {
            entry = load(current, source, reach, builder);
        } else {
            meter.hit();
        }
        boolean lastVisitor = entry.visitors.visit(destinationChunkX - sourceChunkX, destinationChunkZ - sourceChunkZ);
        ObjectSourcePlan plan = claim(current, source, entry, destinationChunkX, destinationChunkZ, builder);
        if (lastVisitor) {
            retired.increment();
            Visitors visitors = entry.visitors;
            current.plans.asMap().computeIfPresent(source, (Long key, Entry mapped) -> mapped.visitors == visitors ? null : mapped);
        }
        return plan;
    }

    ObjectSourcePlan tryAcquire(int sourceChunkX, int sourceChunkZ, int destinationChunkX, int destinationChunkZ,
                                int reach, Supplier<ObjectSourcePlan> builder) {
        State current = state;
        long source = CacheKey.mix(key(sourceChunkX, sourceChunkZ));
        if (current.plans.getIfPresent(source) == null) {
            Pending pending = current.pending.get(source);
            if (pending != null && pending.owner != Thread.currentThread()) {
                return BUSY;
            }
        }
        return acquire(sourceChunkX, sourceChunkZ, destinationChunkX, destinationChunkZ, reach, builder);
    }

    private ObjectSourcePlan claim(State current, long source, Entry entry, int destinationChunkX, int destinationChunkZ,
                                   Supplier<ObjectSourcePlan> builder) {
        int slot = entry.slot(destinationChunkX, destinationChunkZ);
        if (slot < 0) {
            return null;
        }
        Claim claim = entry.claim(slot);
        if (claim == null) {
            replays.increment();
            return replay(current, source, entry, destinationChunkX, destinationChunkZ, builder);
        }
        if (claim.last()) {
            drained.increment();
            current.plans.asMap().replace(source, entry, entry.released());
        }
        return claim.plan();
    }

    private ObjectSourcePlan replay(State current, long source, Entry consumed, int destinationChunkX, int destinationChunkZ,
                                    Supplier<ObjectSourcePlan> builder) {
        Entry rebuilt = new Entry(build(builder), consumed.visitors);
        int slot = rebuilt.slot(destinationChunkX, destinationChunkZ);
        Claim claim = slot < 0 ? null : rebuilt.claim(slot);
        if (claim == null) {
            return null;
        }
        if (!claim.last() && rebuilt.weight() <= current.limit()) {
            current.plans.asMap().replace(source, consumed, rebuilt);
        }
        return claim.plan();
    }

    private Entry load(State current, long source, int reach, Supplier<ObjectSourcePlan> builder) {
        Pending created = new Pending(Thread.currentThread());
        Pending pending = current.pending.putIfAbsent(source, created);
        if (pending != null) {
            waits.increment();
            return pending.await();
        }
        try {
            Entry entry = current.plans.getIfPresent(source);
            if (entry == null) {
                entry = new Entry(build(builder), new Visitors(reach));
                if (entry.weight() <= current.limit()) {
                    current.plans.put(source, entry);
                }
            }
            created.result.complete(entry);
            return entry;
        } catch (RuntimeException | Error failure) {
            created.failure = failure;
            created.result.completeExceptionally(failure);
            throw failure;
        } finally {
            current.pending.remove(source, created);
        }
    }

    private ObjectSourcePlan build(Supplier<ObjectSourcePlan> builder) {
        builds.increment();
        long started = System.nanoTime();
        ObjectSourcePlan plan = builder.get();
        meter.miss(System.nanoTime() - started);
        return Objects.requireNonNull(plan, "Source plan builder returned no plan");
    }

    void clear() {
        state = new State(state.limit());
    }

    MemoryBudget.Participant participant() {
        return participant;
    }

    long estimatedSize() {
        State current = state;
        current.plans.cleanUp();
        return current.plans.estimatedSize();
    }

    Stats stats() {
        State current = state;
        current.plans.cleanUp();
        return new Stats(lookups.sum(), builds.sum(), waits.sum(), replays.sum(), drained.sum(), retired.sum(),
                current.plans.estimatedSize(), participant.weightBytes(), current.limit());
    }

    @FunctionalInterface
    interface ChunksReached {
        /** How many chunks away the objects of a source chunk may get, {@link #NOWHERE} when it places none. */
        int by(int sourceChunkX, int sourceChunkZ);
    }

    @FunctionalInterface
    interface SourceObjects {
        /** Places the objects of one source chunk. */
        void place(ObjectPassPlacer placer, int sourceChunkX, int sourceChunkZ);
    }

    /** @param reach how many chunks away its objects may get */
    private record Source(int chunkX, int chunkZ, int reach, Supplier<ObjectSourcePlan> builder) {
    }

    record Stats(long lookups, long builds, long waits, long replays, long drained, long retired, long retained,
                 long retainedBytes, long limitBytes) {
    }

    private static final class State {
        private final Cache<Long, Entry> plans;
        private final Policy.Eviction<Long, Entry> eviction;
        private final ConcurrentHashMap<Long, Pending> pending = new ConcurrentHashMap<>();

        private State(long limitBytes) {
            // Every chunk stores plans here, and waking a pool thread for each store costs more than evicting in place.
            plans = Caffeine.newBuilder()
                    .executor(Runnable::run)
                    .maximumWeight(limitBytes)
                    .weigher((Long key, Entry entry) -> entry.weight())
                    .build();
            eviction = plans.policy().eviction().orElseThrow();
        }

        private long limit() {
            return eviction.getMaximum();
        }
    }

    private record Claim(ObjectSourcePlan plan, boolean last) {
    }

    private static final class Entry {
        private final ObjectSourcePlan index;
        private final boolean[] claimed;
        private final Visitors visitors;
        private final int weight;
        private ObjectSourcePlan plan;
        private int remaining;

        private Entry(ObjectSourcePlan plan, Visitors visitors) {
            this.index = plan.isEmpty() ? ObjectSourcePlan.EMPTY : plan;
            this.plan = plan.isEmpty() ? null : plan;
            this.claimed = new boolean[plan.destinationCount()];
            this.visitors = visitors;
            this.remaining = claimed.length;
            this.weight = weigh(index, claimed, visitors);
        }

        private Entry(ObjectSourcePlan index, boolean[] claimed, Visitors visitors) {
            this.index = index;
            this.claimed = claimed;
            this.visitors = visitors;
            this.weight = weigh(index, claimed, visitors);
        }

        private int slot(int destinationChunkX, int destinationChunkZ) {
            return index.destinationSlot(destinationChunkX, destinationChunkZ);
        }

        private synchronized Claim claim(int slot) {
            ObjectSourcePlan retained = plan;
            if (retained == null || claimed[slot]) {
                return null;
            }
            claimed[slot] = true;
            if (--remaining == 0) {
                plan = null;
                return new Claim(retained, true);
            }
            return new Claim(retained, false);
        }

        private Entry released() {
            return new Entry(index.destinationIndex(), claimed, visitors);
        }

        private int weight() {
            return weight;
        }

        private static int weigh(ObjectSourcePlan index, boolean[] claimed, Visitors visitors) {
            return (int) Math.min(Integer.MAX_VALUE,
                    ENTRY_BYTES + HeapBytes.of(claimed) + visitors.retainedBytes() + index.estimatedRetainedBytes());
        }
    }

    private static final class Visitors {
        private final int radius;
        private final int side;
        private final long[] seen;
        private int remaining;

        private Visitors(int radius) {
            if (radius < 0) {
                throw new IllegalArgumentException("The reach of a source must not be negative");
            }
            this.radius = radius;
            this.side = 2 * radius + 1;
            this.seen = new long[(side * side + 63) >>> 6];
            this.remaining = side * side;
        }

        private synchronized boolean visit(int offsetX, int offsetZ) {
            if (Math.abs(offsetX) > radius || Math.abs(offsetZ) > radius) {
                return false;
            }
            int bit = (offsetX + radius) * side + offsetZ + radius;
            long mask = 1L << (bit & 63);
            if ((seen[bit >>> 6] & mask) != 0L) {
                return false;
            }
            seen[bit >>> 6] |= mask;
            return --remaining == 0;
        }

        private long retainedBytes() {
            return HeapBytes.object(3L * Integer.BYTES + HeapBytes.REFERENCE) + HeapBytes.of(seen);
        }
    }

    private static final class Pending {
        private final Thread owner;
        private final CompletableFuture<Entry> result = new CompletableFuture<>();
        private Throwable failure;

        private Pending(Thread owner) {
            this.owner = owner;
        }

        private Entry await() {
            if (owner == Thread.currentThread()) {
                throw new IllegalStateException("Recursive source plan construction");
            }
            try {
                GenerationWait.beforeJoin(result);
                return result.join();
            } catch (CompletionException completion) {
                if (failure instanceof Error error) {
                    throw error;
                }
                if (failure instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw completion;
            }
        }
    }
}
