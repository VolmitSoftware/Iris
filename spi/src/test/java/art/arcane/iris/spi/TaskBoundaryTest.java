package art.arcane.iris.spi;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class TaskBoundaryTest {
    @Test
    public void aCompletedTaskReportsSuccess() {
        AtomicBoolean ran = new AtomicBoolean();

        assertTrue(TaskBoundary.run("completing task", () -> ran.set(true)));
        assertTrue(ran.get());
    }

    @Test
    public void anOrdinaryFailureIsReportedAndStopsAtTheBoundary() {
        assertFalse(TaskBoundary.run("failing task", () -> {
            throw new IllegalStateException("expected by the test");
        }));
    }

    @Test
    public void anOrdinaryErrorIsReportedAndStopsAtTheBoundary() {
        assertFalse(TaskBoundary.run("failing task", () -> {
            throw new AssertionError("expected by the test");
        }));
    }

    @Test
    public void aVirtualMachineErrorLeavesTheBoundaryAfterBeingReported() {
        StackOverflowError overflow = new StackOverflowError("expected by the test");

        StackOverflowError thrown = assertThrows(StackOverflowError.class,
                () -> TaskBoundary.run("overflowing task", () -> {
                    throw overflow;
                }));

        assertSame(overflow, thrown);
    }

    @Test
    public void aGuardedTaskRunsInsideTheBoundary() {
        Runnable guarded = TaskBoundary.guard("guarded task", () -> {
            throw new IllegalStateException("expected by the test");
        });

        guarded.run();
        assertThrows(OutOfMemoryError.class, () -> TaskBoundary.guard("guarded task", () -> {
            throw new OutOfMemoryError("expected by the test");
        }).run());
    }
}
