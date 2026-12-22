package art.arcane.iris.platform.generation;

import art.arcane.iris.generation.locator.Locator;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.WrongEngineBroException;
import art.arcane.volmlib.util.math.Position2;

import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;

/** One player request may search both ordinary caves and authored rooms. */
final class LocateRequest {
    record Match(Locator<?> locator, Position2 chunk) {}
    private record Branch(Locator<?> locator, CompletableFuture<Position2> search) {}

    private final List<Branch> branches = new CopyOnWriteArrayList<>();
    private final LinkedBlockingQueue<Branch> finished = new LinkedBlockingQueue<>();
    private final AtomicLong checked = new AtomicLong();
    private volatile boolean cancelled;
    private int remaining;

    long checked() {
        return checked.get();
    }

    void start(Engine engine, Position2 origin, List<? extends Locator<?>> locators, long timeout)
            throws WrongEngineBroException {
        for (var locator : locators) {
            if (cancelled) throw new CancellationException();
            AtomicLong previous = new AtomicLong();
            var search = locator.find(engine, origin, timeout, count ->
                    checked.addAndGet(count - previous.getAndSet(count)));
            var branch = new Branch(locator, search);
            branches.add(branch);
            remaining++;
            search.whenComplete((result, error) -> finished.add(branch));
            if (cancelled) search.cancel(true);
        }
    }

    Match next() throws InterruptedException, ExecutionException {
        while (remaining > 0) {
            Branch branch = finished.take();
            if (cancelled) throw new CancellationException();
            remaining--;
            var position = branch.search().get();
            if (position != null) return new Match(branch.locator(), position);
        }
        return null;
    }

    void cancel() {
        cancelled = true;
        for (var branch : branches) branch.search().cancel(true);
    }
}
