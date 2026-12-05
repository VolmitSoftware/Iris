package art.arcane.iris.world.pregen;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.configuration.IrisRuntimeSchedulerMode;
import art.arcane.iris.world.RuntimeSchedulerModeResolver;

/** How many chunk requests and worker threads a pregeneration may use, derived from the machine and the heap. */
public final class PregenConcurrency {
    private static final int REQUESTS_PER_WORKER = 8;
    private static final int PAPER_MINIMUM_CAP = 16;
    private static final int PAPER_MAXIMUM_CAP = 256;
    private static final int FOLIA_MINIMUM_CAP = 64;
    private static final int FOLIA_MAXIMUM_CAP = 192;
    private static final long HEAP_BYTES_PER_REQUEST = 256L * 1024L * 1024L;
    private static final long RETAINED_CHUNK_BYTES = 1024L * 1024L;
    private static final int MINIMUM_WORKER_THREADS = 2;
    private static final long EXPANDED_WORKER_HEAP_BYTES = 16L << 30;
    private static final long MAXIMUM_EXPANDED_WORKER_THREADS = 32L;
    private static final long EXPANDED_WORKER_FACTOR = 2L;

    private PregenConcurrency() {
    }

    /** The chunk worker count a pregeneration on this server raises the pool to, known before any run starts. */
    public static int plannedWorkerThreads() {
        boolean foliaRuntime = RuntimeSchedulerModeResolver.resolve(IrisSettings.get().getPregen()) == IrisRuntimeSchedulerMode.FOLIA;
        return workerThreadTarget(!foliaRuntime);
    }

    static int workerThreadTarget(boolean expanded) {
        return pregenWorkerThreadTarget(Math.max(1, Runtime.getRuntime().availableProcessors()),
                MantleHeapPressure.memoryBudgetBytes(), expanded);
    }

    static int computePaperLikeRecommendedCap(int workerThreads) {
        int normalizedWorkers = Math.max(1, workerThreads);
        int recommendedCap = normalizedWorkers * REQUESTS_PER_WORKER;
        if (recommendedCap < PAPER_MINIMUM_CAP) {
            return PAPER_MINIMUM_CAP;
        }

        // A request spends most of its life queued behind Paper's status pipeline, so a large
        // worker pool needs well over a hundred requests in flight before its workers stay busy.
        if (recommendedCap > PAPER_MAXIMUM_CAP) {
            return PAPER_MAXIMUM_CAP;
        }

        return recommendedCap;
    }

    static int computeFoliaRecommendedCap(int workerThreads) {
        int normalizedWorkers = Math.max(1, workerThreads);
        int recommendedCap = normalizedWorkers * REQUESTS_PER_WORKER;
        if (recommendedCap < FOLIA_MINIMUM_CAP) {
            return FOLIA_MINIMUM_CAP;
        }

        if (recommendedCap > FOLIA_MAXIMUM_CAP) {
            return FOLIA_MAXIMUM_CAP;
        }

        return recommendedCap;
    }

    static int selectConcurrencyCap(int recommendedCap, boolean strictSerial) {
        return strictSerial ? 1 : Math.max(1, recommendedCap);
    }

    static int heapLimitedConcurrency(int recommendedCap, long maximumHeapBytes) {
        long heapCap = Math.max(1L, maximumHeapBytes / HEAP_BYTES_PER_REQUEST);
        return (int) Math.min(Math.max(1, recommendedCap), heapCap);
    }

    static int computeInitialInFlightLimit(int concurrencyCap, int workerThreads) {
        long initial = Math.max(1L, workerThreads) * (long) REQUESTS_PER_WORKER;
        return (int) Math.min(Math.max(1, concurrencyCap), initial);
    }

    static int nextAdaptiveInFlightLimit(int current, int concurrencyCap) {
        return Math.min(Math.max(1, concurrencyCap), Math.max(1, current) + 1);
    }

    static int retentionCapacity(long maximumHeapBytes) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, maximumHeapBytes) / RETAINED_CHUNK_BYTES);
    }

    static int pregenWorkerThreadTarget(int availableProcessors, long maximumHeapBytes, boolean expanded) {
        int baseline = Math.max(MINIMUM_WORKER_THREADS, availableProcessors);
        if (!expanded || maximumHeapBytes < EXPANDED_WORKER_HEAP_BYTES) {
            return baseline;
        }
        return Math.max(baseline, (int) Math.min(MAXIMUM_EXPANDED_WORKER_THREADS, (long) baseline * EXPANDED_WORKER_FACTOR));
    }

    static int resolvePaperLikeConcurrencyWorkerThreads(
            int detectedWorkerPoolThreads,
            int detectedCpuThreads,
            int configuredWorldGenThreads
    ) {
        int provisionedWorkerThreads = Math.max(1, configuredWorldGenThreads);
        if (detectedWorkerPoolThreads > 0) {
            return Math.max(detectedWorkerPoolThreads, provisionedWorkerThreads);
        }

        return Math.max(provisionedWorkerThreads, detectedCpuThreads);
    }

    static int resolveFoliaConcurrencyWorkerThreads(
            int detectedWorkerPoolThreads,
            int detectedCpuThreads,
            int configuredWorldGenThreads
    ) {
        return Math.max(detectedCpuThreads, Math.max(configuredWorldGenThreads, Math.max(1, detectedWorkerPoolThreads)));
    }
}
