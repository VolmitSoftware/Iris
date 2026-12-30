package art.arcane.iris.world.pregen;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Which region a pregeneration works on next, and which ones to prepare meanwhile. It starts with a bounded window and looks one farther
 * each time the next region in line is not prepared yet.
 */
final class PregenRegionsAhead {
    private final Iterator<long[]> order;
    private final Predicate<long[]> done;
    private final Predicate<long[]> prepared;
    private final int farthest;
    private final ArrayDeque<Pending> buffered = new ArrayDeque<>();
    private Pending current;
    private int depth;

    /** One region per four processors and four GiB of heap, up to six. */
    static int initialDepth(int processors, long heapBytes) {
        long byHeap = heapBytes / (4L << 30);
        return (int) Math.clamp(Math.min(processors / 4, byHeap), 1L, 6L);
    }

    /**
     * @param done     whether a region has nothing left to generate
     * @param prepared whether a region that was announced is ready for its chunks
     * @param farthest how many regions to look ahead at most
     */
    PregenRegionsAhead(Iterator<long[]> order, Predicate<long[]> done, Predicate<long[]> prepared, int farthest) {
        this(order, done, prepared, farthest, 1);
    }

    PregenRegionsAhead(Iterator<long[]> order, Predicate<long[]> done, Predicate<long[]> prepared, int farthest, int initial) {
        this.order = Objects.requireNonNull(order, "order");
        this.done = Objects.requireNonNull(done, "done");
        this.prepared = Objects.requireNonNull(prepared, "prepared");
        this.farthest = Math.max(1, farthest);
        this.depth = Math.clamp(initial, 1, this.farthest);
    }

    /**
     * The next region that is prepared, so that one slow plan holds up its own region alone, or simply the next one when
     * none is. Null after the last.
     */
    long[] next() {
        if (buffered.isEmpty()) {
            current = order.hasNext() ? new Pending(order.next()) : null;
        } else {
            current = nextPrepared();
            buffered.remove(current);
        }
        return current == null ? null : current.region();
    }

    private Pending nextPrepared() {
        Pending nearest = buffered.getFirst();
        if (nearest.done(done) || prepared.test(nearest.region())) {
            return nearest;
        }
        if (depth < farthest) {
            depth++;
        }
        for (Pending pending : buffered) {
            if (pending.announced && prepared.test(pending.region())) {
                return pending;
            }
        }
        return nearest;
    }

    List<long[]> starting() {
        if (current == null || current.announced || current.done(done)) {
            return List.of();
        }
        current.announced = true;
        return List.of(current.region());
    }

    /** The next regions that still have to be prepared, the nearest first. */
    List<long[]> following() {
        List<long[]> regions = new ArrayList<>();
        int found = 0;
        for (Pending pending : buffered) {
            if (found == depth) {
                return regions;
            }
            found += announce(pending, regions);
        }
        while (found < depth && order.hasNext()) {
            Pending pending = new Pending(order.next());
            buffered.addLast(pending);
            found += announce(pending, regions);
        }
        return regions;
    }

    private int announce(Pending pending, List<long[]> regions) {
        if (pending.done(done)) {
            return 0;
        }
        if (!pending.announced || !prepared.test(pending.region())) {
            pending.announced = true;
            regions.add(pending.region());
        }
        return 1;
    }

    private static final class Pending {
        private final long[] region;
        private Boolean done;
        private boolean announced;

        private Pending(long[] region) {
            this.region = region;
        }

        private long[] region() {
            return region;
        }

        private boolean done(Predicate<long[]> test) {
            if (done == null) {
                done = test.test(region);
            }
            return done;
        }
    }
}
