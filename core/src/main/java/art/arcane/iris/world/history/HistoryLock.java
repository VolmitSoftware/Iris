package art.arcane.iris.world.history;

/** Runs an action under a generation history's lock, so collaborators share that lock without holding the history. */
@FunctionalInterface
interface HistoryLock {
    void holding(Runnable action);
}
