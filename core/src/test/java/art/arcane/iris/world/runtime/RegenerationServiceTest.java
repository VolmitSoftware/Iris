package art.arcane.iris.world.runtime;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;

import static art.arcane.iris.world.runtime.RegenerationService.*;
import static org.junit.Assert.*;

public class RegenerationServiceTest {
    private final BlockingQueue<Progress> finished = new LinkedBlockingQueue<>();

    private void report(Progress p) {
        if (p.state() != State.RUNNING && p.state() != State.RESTARTING) finished.add(p);
    }

    private Progress result(State state) throws Exception {
        Progress p = finished.poll(5, TimeUnit.SECONDS);
        assertNotNull(p);
        assertEquals(state, p.state());
        return p;
    }

    private abstract static class TestPass implements Pass {
        public boolean current() { return true; }
        public int unplacedStructures() { return 0; }
        public void close() {}
    }

    @Test
    public void stopDrainsActiveWriteAndKeepsOtherWorldIndependent() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Factory factory = area -> new TestPass() {
            public Result regenerate(int x, int z, BooleanSupplier stopped) throws Exception {
                entered.countDown();
                assertTrue(release.await(5, TimeUnit.SECONDS));
                return Result.APPLIED;
            }
        };
        assertTrue(start("first", 0, 0, 2, factory, this::report));
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertTrue(stop("first"));
            assertFalse(start("first", 0, 0, 1, factory, this::report));
            assertTrue(start("second", 0, 0, 1, area -> new TestPass() {
                public Result regenerate(int x, int z, BooleanSupplier stopped) { return Result.SKIPPED; }
            }, this::report));
            assertEquals(9, result(State.COMPLETE).skipped());
        } finally {
            release.countDown();
        }
        assertEquals(1, result(State.STOPPED).applied());
        assertFalse(stop("first"));
        assertTrue(start("first", 0, 0, 0, factory, this::report));
        assertEquals(1, result(State.COMPLETE).applied());
    }

    @Test
    public void cutoverRevisitsWholeOriginalSelectionAndCoalescesEdits() throws Exception {
        List<Integer> passes = new ArrayList<>();
        List<String> writes = new ArrayList<>();
        AtomicInteger revision = new AtomicInteger(1);
        assertTrue(start("edit", -3, 6, 1, area -> new TestPass() {
            final int pinned = revision.get();
            { passes.add(pinned); }
            public boolean current() { return pinned == revision.get(); }
            public Result regenerate(int x, int z, BooleanSupplier stopped) {
                writes.add(pinned + "/" + x + "/" + z);
                if (pinned == 1) revision.incrementAndGet();
                return Result.APPLIED;
            }
        }, p -> {
            if (p.state() == State.RESTARTING) revision.incrementAndGet();
            report(p);
        }));
        assertEquals(9, result(State.COMPLETE).applied());
        assertEquals(List.of(1, 3), passes);
        assertEquals("1/-3/6", writes.getFirst());
        assertEquals("3/-3/6", writes.get(1));
        assertEquals(10, writes.stream().distinct().count());
    }

    @Test
    public void aPassKnowsItsWholeAreaInTheOrderOfTheTurns() throws Exception {
        List<String> area = new ArrayList<>();
        List<String> turns = new ArrayList<>();
        assertTrue(start("area", 4, -2, 2, chunks -> {
            chunks.forEach(chunk -> area.add(chunk[0] + "," + chunk[1]));
            return new TestPass() {
                public Result regenerate(int x, int z, BooleanSupplier stopped) {
                    turns.add(x + "," + z);
                    return Result.APPLIED;
                }
            };
        }, this::report));
        assertEquals(25, result(State.COMPLETE).applied());
        assertEquals(area, turns);
    }

    @Test
    public void unplacedStructuresOfTheLastPassAreReported() throws Exception {
        AtomicInteger passes = new AtomicInteger();
        assertTrue(start("structures", 0, 0, 1, area -> new TestPass() {
            private final int pass = passes.incrementAndGet();
            private int chunks;
            public Result regenerate(int x, int z, BooleanSupplier stopped) {
                return pass == 1 && ++chunks == 4 ? Result.STALE : Result.APPLIED;
            }
            public int unplacedStructures() { return pass == 1 ? 7 : 2; }
        }, this::report));
        Progress complete = result(State.COMPLETE);
        assertEquals(9, complete.applied());
        assertEquals(2, complete.structures());
    }

    @Test
    public void errorAndStopDuringRestartReleaseTheSlot() throws Exception {
        assertTrue(start("failure", 0, 0, 0, area -> { throw new IOException(); }, this::report));
        assertTrue(result(State.FAILED).failure() instanceof IOException);
        AtomicInteger opened = new AtomicInteger();
        assertTrue(start("failure", 0, 0, 1, area -> {
            opened.incrementAndGet();
            return new TestPass() {
                public Result regenerate(int x, int z, BooleanSupplier stopped) { return Result.STALE; }
            };
        }, p -> {
            if (p.state() == State.RESTARTING) stop("failure");
            report(p);
        }));
        assertEquals(0, result(State.STOPPED).processed());
        assertEquals(1, opened.get());
    }

    @Test
    public void rejectedCallbackCannotWriteLaterOrRunTwice() throws Exception {
        AtomicReference<Runnable> delayed = new AtomicReference<>();
        AtomicInteger writes = new AtomicInteger();
        assertThrows(RejectedExecutionException.class, () -> onOwner(task -> {
            delayed.set(task);
            throw new RejectedExecutionException();
        }, writes::incrementAndGet));
        delayed.get().run();
        assertEquals(0, writes.get());
        onOwner(task -> { task.run(); task.run(); }, writes::incrementAndGet);
        assertEquals(1, writes.get());
    }
}
