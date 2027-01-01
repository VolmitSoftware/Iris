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
 * One byte budget shared by every Iris cache. The room for caches is what a collection left free under the heap setpoint
 * plus what the caches already hold. Entries that were just dropped stay in the old generation until the next marking
 * cycle and look like less room, so the budget is the most room seen over the last two windows, not the latest. Under
 * budget the free room is split evenly, so the limits never sum past the budget. Over budget, bytes nothing used over
 * those windows go first, then the caches whose retained bytes saved the least rebuild work. A cache in use keeps what the
 * chunks in flight read from it even when that is more than its part of the budget.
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
         * The part of the last {@link #weightBytes} that nothing used over the last two windows.
         */
        default long idleBytes() {
            return 0L;
        }

        default double savedNanos(long hits) {
            return hits * meter().rebuildNanosPerMiss();
        }

        default void startWindow() {
        }

        /**
         * Whether giving bytes back means writing them to disk. The other participants do not wait for that.
         */
        default boolean writesWhatItDrops() {
            return false;
        }

        /**
         * What the chunks being generated right now read from this cache. While the cache is in use no limit goes below it,
         * not even on a full heap.
         */
        default long neededBytes() {
            return 0L;
        }

        /**
         * Keep retained weight at or under {@code bytes}, evicting now if it is over.
         */
        void limit(long bytes);
    }

    record Sample(Participant participant, long weightBytes, long idleBytes, double savedNanos) {
        double savedNanosPerByte() {
            return weightBytes <= 0L ? Double.POSITIVE_INFINITY : savedNanos / (double) weightBytes;
        }
    }

    private static final class Registration {
        private final WeakReference<Participant> participant;
        private long hitsBeforeLastWindow;
        private long hitsBeforeWindow;
        private long missesBeforeLastWindow;
        private long missesBeforeWindow;

        private Registration(Participant participant) {
            this.participant = new WeakReference<>(participant);
            this.hitsBeforeWindow = participant.meter().hits();
            this.hitsBeforeLastWindow = hitsBeforeWindow;
            this.missesBeforeWindow = participant.meter().misses();
            this.missesBeforeLastWindow = missesBeforeWindow;
        }
    }

    private final LongSupplier headroom;
    private final List<Registration> registrations = new ArrayList<>();
    private long roomLastWindow = Long.MIN_VALUE;
    private long roomThisWindow = Long.MIN_VALUE;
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
        long share = saturatedAdd(Math.max(0L, participant.weightBytes()), Math.max(0L, headroom.getAsLong()) / registrations.size());
        participant.limit(Math.max(share, participant.neededBytes()));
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

    /**
     * Ends the current window. Collections can follow each other within milliseconds, too close to tell an idle cache
     * from a busy one, so a window spans a whole marking cycle and the one before it still counts.
     */
    public synchronized void startWindow() {
        roomLastWindow = roomThisWindow;
        roomThisWindow = Long.MIN_VALUE;
        for (Registration registration : registrations) {
            Participant participant = registration.participant.get();
            if (participant != null) {
                registration.hitsBeforeLastWindow = registration.hitsBeforeWindow;
                registration.hitsBeforeWindow = participant.meter().hits();
                registration.missesBeforeLastWindow = registration.missesBeforeWindow;
                registration.missesBeforeWindow = participant.meter().misses();
                participant.startWindow();
            }
        }
    }

    /**
     * Forgets the room of earlier collections. A full collection leaves no garbage, so its own measurement is exact.
     */
    public synchronized void forgetRoom() {
        roomLastWindow = Long.MIN_VALUE;
        roomThisWindow = Long.MIN_VALUE;
    }

    public synchronized void rebalance() {
        List<Sample> samples = new ArrayList<>(registrations.size());
        List<Long> needed = new ArrayList<>(registrations.size());
        long total = 0L;
        Iterator<Registration> iterator = registrations.iterator();
        while (iterator.hasNext()) {
            Registration registration = iterator.next();
            Participant participant = registration.participant.get();
            if (participant == null) {
                iterator.remove();
                continue;
            }
            long windowHits = Math.max(0L, participant.meter().hits() - registration.hitsBeforeLastWindow);
            long weight = Math.max(0L, participant.weightBytes());
            total += weight;
            boolean used = windowHits > 0L || participant.meter().misses() > registration.missesBeforeLastWindow;
            needed.add(used ? participant.neededBytes() : 0L);
            samples.add(new Sample(participant, weight, Math.clamp(participant.idleBytes(), 0L, weight), participant.savedNanos(windowHits)));
        }
        roomThisWindow = Math.max(roomThisWindow, total + headroom.getAsLong());
        long budget = Math.max(0L, Math.max(roomLastWindow, roomThisWindow));
        long[] limits = plan(samples, budget);
        for (int index = 0; index < limits.length; index++) {
            limits[index] = Math.max(limits[index], needed.get(index));
        }
        retainedBytes = apply(samples, limits, false) + apply(samples, limits, true);
        budgetBytes = budget;
    }

    private static long apply(List<Sample> samples, long[] limits, boolean writing) {
        long retained = 0L;
        for (int index = 0; index < samples.size(); index++) {
            Sample sample = samples.get(index);
            if (sample.participant().writesWhatItDrops() != writing) {
                continue;
            }
            sample.participant().limit(limits[index]);
            // Weighing walks every entry, so only a cache that was cut is weighed again.
            retained += limits[index] < sample.weightBytes() ? Math.max(0L, sample.participant().weightBytes()) : sample.weightBytes();
        }
        return retained;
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
            long cut = Math.min(samples.get(index).idleBytes(), excess);
            limits[index] -= cut;
            excess -= cut;
        }
        for (int index : order) {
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
                thread.setContextClassLoader(MemoryBudget.class.getClassLoader());
                return thread;
            });
            AtomicBoolean scheduled = new AtomicBoolean();
            AtomicBoolean cycleEnded = new AtomicBoolean();
            AtomicBoolean full = new AtomicBoolean();
            monitor.addListener((HeapHeadroomMonitor.Collection collection) -> {
                if (collection.full()) {
                    full.set(true);
                }
                if (collection.cycleEnded()) {
                    cycleEnded.set(true);
                }
                if (!scheduled.compareAndSet(false, true)) {
                    return;
                }
                executor.execute(() -> {
                    scheduled.set(false);
                    try {
                        if (full.getAndSet(false)) {
                            budget.forgetRoom();
                        }
                        budget.rebalance();
                        if (cycleEnded.getAndSet(false)) {
                            budget.startWindow();
                        }
                    } catch (Throwable failure) {
                        IrisLogging.reportError("Iris could not rebalance its cache memory budget.", failure);
                    }
                });
            });
            return budget;
        }
    }
}
