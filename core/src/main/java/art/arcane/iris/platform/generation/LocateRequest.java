package art.arcane.iris.platform.generation;

import art.arcane.iris.generation.locator.Locator;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.WrongEngineBroException;
import art.arcane.volmlib.util.math.Position2;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;

/** One player request may search both ordinary caves and authored rooms. */
final class LocateRequest {
    record Match(Locator<?> locator, Position2 chunk) {}
    private record Branch(Locator<?> locator, CompletableFuture<Position2> search) {}

    private final List<Branch> branches = new CopyOnWriteArrayList<>();
    private final AtomicLong checked = new AtomicLong();
    private Position2 origin;
    private ArrayDeque<Match> matches;
    private volatile boolean cancelled;

    long checked() {
        return checked.get();
    }

    void start(Engine engine, Position2 origin, List<? extends Locator<?>> locators, long timeout)
            throws WrongEngineBroException {
        this.origin = origin;
        for (var locator : locators) {
            if (cancelled) throw new CancellationException();
            AtomicLong previous = new AtomicLong();
            var search = locator.find(engine, origin, timeout, count ->
                    checked.addAndGet(count - previous.getAndSet(count)));
            branches.add(new Branch(locator, search));
            if (cancelled) search.cancel(true);
        }
    }

    /** The next match, nearest first. The first call waits until every search has ended. */
    Match next() throws InterruptedException, ExecutionException {
        if (matches == null) {
            List<Match> found = new ArrayList<>();
            for (Branch branch : branches) {
                Position2 chunk = branch.search().get();
                if (chunk != null) found.add(new Match(branch.locator(), chunk));
            }
            found.sort(Comparator.comparingLong(match -> distanceSquared(match.chunk())));
            matches = new ArrayDeque<>(found);
        }
        if (cancelled) throw new CancellationException();
        return matches.poll();
    }

    private long distanceSquared(Position2 chunk) {
        long x = (long) chunk.getX() - origin.getX();
        long z = (long) chunk.getZ() - origin.getZ();
        return x * x + z * z;
    }

    void cancel() {
        cancelled = true;
        for (var branch : branches) branch.search().cancel(true);
    }
}
