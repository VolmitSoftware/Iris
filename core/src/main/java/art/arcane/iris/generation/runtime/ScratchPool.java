package art.arcane.iris.generation.runtime;

import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Scratch objects lent to one task at a time. A borrower holds its instance strongly until it releases it; idle
 * instances are held only weakly, so the pool keeps as many instances as are in use at once and the collector
 * reclaims the rest once concurrency drops. Release order is last in, first out, so a task that runs several users
 * in sequence keeps getting the same warm instance back.
 */
public final class ScratchPool<T> {
    private final Supplier<T> factory;
    private final AtomicReference<Idle<T>> idle = new AtomicReference<>();

    public ScratchPool(Supplier<T> factory) {
        this.factory = Objects.requireNonNull(factory, "scratch factory");
    }

    /** An instance no other borrower holds, reused when one is idle and created otherwise. */
    public T borrow() {
        while (true) {
            Idle<T> top = idle.get();
            if (top == null) {
                return factory.get();
            }
            if (idle.compareAndSet(top, top.next)) {
                T value = top.value.get();
                if (value != null) {
                    return value;
                }
            }
        }
    }

    /** Returns an instance taken from {@link #borrow()}; the caller must not touch it afterwards. */
    public void release(T value) {
        if (value == null) {
            return;
        }
        WeakReference<T> reference = new WeakReference<>(value);
        while (true) {
            Idle<T> top = idle.get();
            if (idle.compareAndSet(top, new Idle<>(reference, top))) {
                return;
            }
        }
    }

    private record Idle<T>(WeakReference<T> value, Idle<T> next) {
    }
}
