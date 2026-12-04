package art.arcane.iris.spi;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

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
}
