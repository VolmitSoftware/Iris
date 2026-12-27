package art.arcane.iris.world.runtime;

import art.arcane.volmlib.util.math.ChunkSpiral;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** One worker and at most one outstanding owner-thread write per world. */
public final class RegenerationService {
    private static final ConcurrentHashMap<String, Job> JOBS = new ConcurrentHashMap<>();

    private RegenerationService() {}

    public enum State { RUNNING, RESTARTING, STOPPED, COMPLETE, FAILED }
    public enum Result { APPLIED, SKIPPED, STALE }
    public record Progress(State state, int applied, int skipped, int structures, int total, Throwable failure) {
        public int processed() {
            return applied + skipped;
        }
    }

    public interface Pass extends AutoCloseable {
        boolean current();
        Result regenerate(int x, int z, BooleanSupplier stopped) throws Exception;
        /** Structures of the regenerated chunks that failed to be placed again. */
        int unplacedStructures();
        @Override void close() throws Exception;
    }

    public interface Factory {
        /** @param area the chunks of the pass as x and z, in the order of their turns */
        Pass open(List<int[]> area) throws Exception;
    }

    public static boolean start(String world, int x, int z, int radius, Factory factory, Consumer<Progress> report) {
        if (radius < 0 || radius > 64) {
            throw new IllegalArgumentException("Regeneration radius must be between 0 and 64 chunks.");
        }
        Job job = new Job();
        if (JOBS.putIfAbsent(world, job) != null) {
            return false;
        }
        try {
            List<int[]> area = ChunkSpiral.centerOut(x, z, radius);
            Thread worker = new Thread(() -> {
                Progress result;
                try {
                    result = job.run(area, factory, report);
                } catch (Throwable failure) {
                    result = job.progress(State.FAILED, failure);
                } finally {
                    JOBS.remove(world, job);
                }
                report.accept(result);
            }, "Iris Regenerate " + world);
            worker.setDaemon(true);
            worker.start();
            return true;
        } catch (Throwable failure) {
            JOBS.remove(world, job);
            throw failure;
        }
    }

    public static boolean stop(String world) {
        Job job = JOBS.get(world);
        if (job == null) {
            return false;
        }
        job.stopped = true;
        return true;
    }

    private static final class Job {
        private volatile boolean stopped;
        private int applied;
        private int skipped;
        private int structures;
        private int total;

        private Progress progress(State state, Throwable failure) {
            return new Progress(state, applied, skipped, structures, total, failure);
        }

        private Progress run(List<int[]> area, Factory factory, Consumer<Progress> report) throws Exception {
            total = area.size();
            while (!stopped) {
                applied = skipped = structures = 0;
                report.accept(progress(State.RUNNING, null));
                boolean stale = false;
                Pass pass = factory.open(area);
                try (pass) {
                    for (int[] target : area) {
                        if (stopped || !pass.current()) {
                            stale = true;
                            break;
                        }
                        Result result = pass.regenerate(target[0], target[1], () -> stopped);
                        if (result == Result.STALE) {
                            stale = true;
                            break;
                        }
                        structures = pass.unplacedStructures();
                        if (result == Result.APPLIED) {
                            applied++;
                        } else {
                            skipped++;
                        }
                        report.accept(progress(State.RUNNING, null));
                    }
                }
                // A hotload can finish during the final save checkpoint.
                stale |= !stopped && !pass.current();
                if (!stopped && !stale) {
                    return progress(State.COMPLETE, null);
                }
                if (!stopped) {
                    report.accept(progress(State.RESTARTING, null));
                    // Let successive saves settle before pinning the next accepted activation.
                    Thread.sleep(300);
                }
            }
            return progress(State.STOPPED, null);
        }
    }

    /** An expired callback can never start writing. Once the owner has claimed it we always drain it. */
    public static <T> T onOwner(Consumer<Runnable> schedule, Callable<T> work) throws Exception {
        AtomicBoolean claimed = new AtomicBoolean();
        CompletableFuture<T> result = new CompletableFuture<>();
        try {
            schedule.accept(() -> {
                if (claimed.compareAndSet(false, true)) {
                    try {
                        result.complete(work.call());
                    } catch (Throwable failure) {
                        result.completeExceptionally(failure);
                    }
                }
            });
            return result.get(60, TimeUnit.SECONDS);
        } catch (TimeoutException | InterruptedException | RuntimeException failure) {
            if (claimed.compareAndSet(false, true)) {
                throw failure;
            }
            return result.join();
        }
    }
}
