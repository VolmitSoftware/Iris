package art.arcane.iris.testsupport;

import art.arcane.iris.generation.memory.MemoryBudget;

/**
 * Memory budgets that keep a test's caches independent of the shared heap budget of the test JVM.
 */
public final class TestBudgets {
    private TestBudgets() {
    }

    public static MemoryBudget unbounded() {
        return new MemoryBudget(() -> Long.MAX_VALUE >> 1);
    }
}
