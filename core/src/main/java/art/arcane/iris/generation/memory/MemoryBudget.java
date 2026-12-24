package art.arcane.iris.generation.memory;

import art.arcane.iris.spi.IrisLogging;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/**
 * One byte budget shared by every Iris cache. The budget is the room left under the heap setpoint after the last
 * collection plus what the caches already hold. Under budget the free room is split evenly, so the limits never sum
 * past the budget. Over budget, the caches whose retained bytes saved the least rebuild work since the previous
 * collection give their bytes back first.
 */
public final class MemoryBudget {
    /**
     * A cache under the budget. Registration holds it weakly, so the owner keeps it reachable and unregisters it when
     * it closes.
     */
    public interface Participant {
        String name();

        long weightBytes();

        CacheMeter meter();

        /**
         * Keep retained weight at or under {@code bytes}, evicting now if it is over.
         */
        void limit(long bytes);
    }

    record Sample(Participant participant, long weightBytes, double savedNanos) {
        double savedNanosPerByte() {
            return weightBytes <= 0L ? Double.POSITIVE_INFINITY : savedNanos / (double) weightBytes;
        }
    }

    private static final class Registration {
        private final WeakReference<Participant> participant;
        private long lastHits;

        private Registration(Participant participant) {
            this.participant = new WeakReference<>(participant);
            this.lastHits = participant.meter().hits();
        }
    }

    private final LongSupplier headroom;
    private final List<Registration> registrations = new ArrayList<>();
    private volatile long retainedBytes;
    private volatile long budgetBytes;

    public MemoryBudget(LongSupplier headroom) {
        this.headroom = Objects.requireNonNull(headroom, "Headroom supplier");
    }

    public static MemoryBudget get() {
        return Installed.BUDGET;
    }

    public synchronized void register(Participant participant) {
        Objects.requireNonNull(participant, "Budget participant");
        for (Registration registration : registrations) {
            if (registration.participant.get() == participant) {
                return;
            }
        }
        registrations.add(new Registration(participant));
        participant.limit(saturatedAdd(Math.max(0L, participant.weightBytes()), Math.max(0L, headroom.getAsLong()) / registrations.size()));
    }

    public synchronized void unregister(Participant participant) {
        registrations.removeIf((Registration registration) -> {
            Participant registered = registration.participant.get();
            return registered == null || registered == participant;
        });
    }

    public long retainedBytes() {
        return retainedBytes;
    }

    public long budgetBytes() {
        return budgetBytes;
    }

    public synchronized List<Participant> participants() {
        List<Participant> live = new ArrayList<>(registrations.size());
        for (Registration registration : registrations) {
            Participant participant = registration.participant.get();
            if (participant != null) {
                live.add(participant);
            }
        }
        return live;
    }

    public synchronized void rebalance() {
        List<Sample> samples = new ArrayList<>(registrations.size());
        long total = 0L;
        Iterator<Registration> iterator = registrations.iterator();
        while (iterator.hasNext()) {
            Registration registration = iterator.next();
            Participant participant = registration.participant.get();
            if (participant == null) {
                iterator.remove();
                continue;
            }
            CacheMeter meter = participant.meter();
            long hits = meter.hits();
            long windowHits = Math.max(0L, hits - registration.lastHits);
            registration.lastHits = hits;
            long weight = Math.max(0L, participant.weightBytes());
            total += weight;
            samples.add(new Sample(participant, weight, windowHits * meter.rebuildNanosPerMiss()));
        }
        long budget = Math.max(0L, total + headroom.getAsLong());
        long[] limits = plan(samples, budget);
        long retained = 0L;
        for (int index = 0; index < samples.size(); index++) {
            Sample sample = samples.get(index);
            sample.participant().limit(limits[index]);
            // Weighing walks every entry, so only a cache that was cut is weighed again.
            retained += limits[index] < sample.weightBytes() ? Math.max(0L, sample.participant().weightBytes()) : sample.weightBytes();
        }
        retainedBytes = retained;
        budgetBytes = budget;
    }

    static long[] plan(List<Sample> samples, long budgetBytes) {
        int count = samples.size();
        long[] limits = new long[count];
        long total = 0L;
        for (Sample sample : samples) {
            total += sample.weightBytes();
        }
        if (total <= budgetBytes) {
            long share = count == 0 ? 0L : (budgetBytes - total) / count;
            for (int index = 0; index < count; index++) {
                limits[index] = saturatedAdd(samples.get(index).weightBytes(), share);
            }
            return limits;
        }
        List<Integer> order = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            order.add(index);
            limits[index] = samples.get(index).weightBytes();
        }
        order.sort(Comparator.comparingDouble((Integer index) -> samples.get(index).savedNanosPerByte())
                .thenComparing(Comparator.comparingLong((Integer index) -> samples.get(index).weightBytes()).reversed()));
        long excess = total - budgetBytes;
        for (int index : order) {
            if (excess <= 0L) {
                break;
            }
            long cut = Math.min(limits[index], excess);
            limits[index] -= cut;
            excess -= cut;
        }
        return limits;
    }

    private static long saturatedAdd(long left, long right) {
        long sum = left + right;
        return ((left ^ sum) & (right ^ sum)) < 0L ? Long.MAX_VALUE : sum;
    }

    private static final class Installed {
        private static final MemoryBudget BUDGET = install();

        private static MemoryBudget install() {
            HeapHeadroomMonitor monitor = HeapHeadroomMonitor.get();
            MemoryBudget budget = new MemoryBudget(monitor::headroomBytes);
            ExecutorService executor = Executors.newSingleThreadExecutor((Runnable runnable) -> {
                Thread thread = new Thread(runnable, "Iris Memory Budget");
                thread.setDaemon(true);
                return thread;
            });
            AtomicBoolean scheduled = new AtomicBoolean();
            monitor.addListener((HeapHeadroomMonitor.Collection collection) -> {
                if (!scheduled.compareAndSet(false, true)) {
                    return;
                }
                executor.execute(() -> {
                    scheduled.set(false);
                    try {
                        budget.rebalance();
                    } catch (Throwable failure) {
                        IrisLogging.reportError("Iris could not rebalance its cache memory budget.", failure);
                    }
                });
            });
            return budget;
        }
    }
}
