package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.datapack.terrain.LandGenerator;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.MemoryBudget;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.function.Function;

/** Lends the generators of a dimension, one per thread at work, and keeps them for the next under the memory budget. */
final class LandGenerators implements MemoryBudget.Participant, AutoCloseable {
    private final LandDimension source;
    private final MemoryBudget budget;
    private final CacheMeter meter = new CacheMeter();
    // The one used last comes first, so those that nobody needs gather at the end.
    private final Deque<Lent> waiting = new ArrayDeque<>();
    private long weight;
    private boolean closed;
    private int unused;
    private int unusedLastWindow;

    LandGenerators(LandDimension source, MemoryBudget budget) {
        this.source = source;
        this.budget = budget;
        budget.register(this);
    }

    /** A generator that failed is not used again, because it can hold half of a chunk. */
    <T> T use(Function<LandGenerator, T> work) {
        Lent lent = take();
        boolean finished = false;
        try {
            T made = work.apply(lent.generator);
            finished = true;
            return made;
        } finally {
            give(lent, finished);
        }
    }

    private Lent take() {
        synchronized (this) {
            Lent lent = waiting.pollFirst();
            unused = Math.min(unused, waiting.size());
            if (lent != null) {
                meter.hit();
                return lent;
            }
        }
        long start = System.nanoTime();
        Lent lent = new Lent(source.generator());
        meter.miss(System.nanoTime() - start);
        return lent;
    }

    private synchronized void give(Lent lent, boolean finished) {
        weight -= lent.bytes;
        if (finished && !closed) {
            lent.bytes = lent.generator.bytes();
            weight += lent.bytes;
            waiting.addFirst(lent);
        }
    }

    @Override
    public String name() {
        return "Land generators";
    }

    @Override
    public CacheMeter meter() {
        return meter;
    }

    /** Counts the generators at work too, or the limit would fall to what happens to wait. */
    @Override
    public synchronized long weightBytes() {
        return weight;
    }

    @Override
    public synchronized long idleBytes() {
        long bytes = 0L;
        Iterator<Lent> longest = waiting.descendingIterator();
        for (int idle = Math.min(unused, unusedLastWindow); idle > 0; idle--) {
            bytes += longest.next().bytes;
        }
        return bytes;
    }

    @Override
    public synchronized void startWindow() {
        unusedLastWindow = unused;
        unused = waiting.size();
    }

    /**
     * Drops only what waits right now. A share of the budget can be smaller than one generator, and holding it later too
     * would make a new one for every column. There are never more of them than threads.
     */
    @Override
    public synchronized void limit(long bytes) {
        while (weight > bytes && !waiting.isEmpty()) {
            weight -= waiting.removeLast().bytes;
        }
        unused = Math.min(unused, waiting.size());
        unusedLastWindow = Math.min(unusedLastWindow, waiting.size());
    }

    @Override
    public void close() {
        budget.unregister(this);
        synchronized (this) {
            closed = true;
            limit(0L);
        }
    }

    private static final class Lent {
        private final LandGenerator generator;
        private long bytes;

        private Lent(LandGenerator generator) {
            this.generator = generator;
        }
    }
}
