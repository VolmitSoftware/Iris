package art.arcane.iris.spi;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class CleanupFailuresTest {
    @Test
    public void everyStepRunsAndTheFirstFailureCarriesTheLaterOnes() {
        List<String> ran = new ArrayList<>();
        IOException first = new IOException("first");
        StackOverflowError second = new StackOverflowError("second");

        Throwable failure = CleanupFailures.run(null, () -> {
            ran.add("one");
            throw first;
        });
        failure = CleanupFailures.run(failure, () -> {
            ran.add("two");
            throw second;
        });
        failure = CleanupFailures.run(failure, () -> ran.add("three"));

        assertEquals(List.of("one", "two", "three"), ran);
        assertSame(first, failure);
        assertArrayEquals(new Throwable[]{second}, first.getSuppressed());
    }

    @Test
    public void aCleanStepLeavesTheFailureAsItWas() {
        assertNull(CleanupFailures.run(null, () -> {
        }));
    }

    @Test
    public void aRepeatedOrMissingFailureIsNotAttached() {
        IllegalStateException failure = new IllegalStateException("only");

        assertSame(failure, CleanupFailures.append(failure, failure));
        assertSame(failure, CleanupFailures.append(failure, null));
        assertEquals(0, failure.getSuppressed().length);
    }

    @Test
    public void undoOnFailureReturnsTheResultAndLeavesTheWorkInPlace() throws IOException {
        List<String> undone = new ArrayList<>();

        String result = CleanupFailures.undoOnFailure(() -> "done", () -> undone.add("undo"));

        assertEquals("done", result);
        assertEquals(List.of(), undone);
    }

    @Test
    public void undoOnFailureUndoesAndRethrowsTheOriginalCheckedFailure() {
        List<String> undone = new ArrayList<>();
        IOException failure = new IOException("expected by the test");

        IOException thrown = assertThrows(IOException.class, () -> CleanupFailures.undoOnFailure(() -> {
            throw failure;
        }, () -> undone.add("undo")));

        assertSame(failure, thrown);
        assertEquals(List.of("undo"), undone);
    }

    @Test
    public void undoOnFailureKeepsTheOriginalErrorAndAttachesTheUndoFailure() {
        StackOverflowError overflow = new StackOverflowError("expected by the test");
        IllegalStateException undoFailure = new IllegalStateException("undo");

        StackOverflowError thrown = assertThrows(StackOverflowError.class, () -> CleanupFailures.undoOnFailure(() -> {
            throw overflow;
        }, () -> {
            throw undoFailure;
        }));

        assertSame(overflow, thrown);
        assertArrayEquals(new Throwable[]{undoFailure}, overflow.getSuppressed());
    }

    @Test
    public void aStepReportedWithoutContextIsContainedEvenWhenItIsAnError() {
        assertTrue(CleanupFailures.report(() -> {
        }));
        assertFalse(CleanupFailures.report(() -> {
            throw new StackOverflowError("expected by the test");
        }));
    }

    @Test
    public void aReportedStepFailureIsContainedEvenWhenItIsAnError() {
        assertTrue(CleanupFailures.report("clean step", () -> {
        }));
        assertFalse(CleanupFailures.report("failing step", () -> {
            throw new OutOfMemoryError("expected by the test");
        }));
    }
}
