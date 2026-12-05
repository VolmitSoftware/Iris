package art.arcane.iris.spi;

import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

public class FailurePropagationTest {
    @Test
    public void anUncheckedFailurePassesThroughUnwrapped() {
        IllegalArgumentException failure = new IllegalArgumentException("expected by the test");

        assertSame(failure, FailurePropagation.unchecked(failure, IllegalStateException::new));
    }

    @Test
    public void anErrorIsThrownUnchanged() {
        StackOverflowError failure = new StackOverflowError("expected by the test");

        assertSame(failure, assertThrows(StackOverflowError.class,
                () -> FailurePropagation.unchecked(failure, IllegalStateException::new)));
    }

    @Test
    public void aCheckedFailureIsWrappedByTheCaller() {
        IOException failure = new IOException("expected by the test");

        RuntimeException wrapped = FailurePropagation.unchecked(failure, checked -> new IllegalStateException("wrapped", checked));

        assertSame(IllegalStateException.class, wrapped.getClass());
        assertSame(failure, wrapped.getCause());
    }
}
