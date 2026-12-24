package art.arcane.iris.world.pregen;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Which regions to prepare while a pregeneration works on the ones before them. It starts with one and looks one farther
 * each time the pregeneration comes to a region that is not prepared yet.
 */
final class PregenRegionsAhead {
    private final Iterator<long[]> order;
    private final Predicate<long[]> done;
    private final Predicate<long[]> prepared;
    private final int farthest;
    private final ArrayDeque<Pending> buffered = new ArrayDeque<>();
    private Pending current;
    private int depth = 1;

    /**
     * @param done     whether a region has nothing left to generate
     * @param prepared whether a region that was announced is ready for its chunks
     * @param farthest how many regions to look ahead at most
     */
    PregenRegionsAhead(Iterator<long[]> order, Predicate<long[]> done, Predicate<long[]> prepared, int farthest) {
        this.order = Objects.requireNonNull(order, "order");
        this.done = Objects.requireNonNull(done, "done");
        this.prepared = Objects.requireNonNull(prepared, "prepared");
        this.farthest = Math.max(1, farthest);
    }

    long[] next() {
        if (!buffered.isEmpty()) {
            current = buffered.pollFirst();
            return current.region();
        }
        current = order.hasNext() ? new Pending(order.next()) : null;
        return current == null ? null : current.region();
    }

    List<long[]> starting() {
        if (current == null || current.done(done)) {
            return List.of();
        }
        if (current.announced) {
            if (depth < farthest && !prepared.test(current.region())) {
                depth++;
            }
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
