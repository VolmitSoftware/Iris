package art.arcane.iris.generation.hydrology.engine;

import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.plan.HydrologyPlanCache;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.RegionKey;
import art.arcane.iris.generation.hydrology.plan.RegionPlan;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.plan.WindowPlan;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureRef;
import art.arcane.iris.generation.hydrology.underground.Grotto;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.PondKind;
import art.arcane.iris.generation.hydrology.water.PondMask;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import org.junit.After;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import static org.junit.Assert.fail;

public abstract class HydrologyRuntimeSupport {
    static final long TIMEOUT_SECONDS = 120L;
    static final int NATURAL = 64;
    static final long POND = 0x504f4e44L;
    static final long FAR_POND = 0x464152L;
    static final long LAKE = 0x4c414b45L;
    static final long RIVER = 0x52495645L;
    static final long INLET = 0x494e4c4554L;
    static final Predicate<HydrologyFeatureRef> ANY = feature -> true;
    static final BooleanSupplier RUNNING = () -> true;

    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    final List<ExecutorService> pools = new ArrayList<>();
    final List<HydrologyRuntime> runtimes = new ArrayList<>();

    @After
    public void shutDown() {
        for (HydrologyRuntime runtime : runtimes) {
            runtime.close();
        }
        for (ExecutorService pool : pools) {
            pool.shutdownNow();
        }
    }

    static CountDownLatch block(ExecutorService pool) {
        CountDownLatch blocker = new CountDownLatch(1);
        pool.execute(() -> {
            try {
                blocker.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException interruption) {
                Thread.currentThread().interrupt();
            }
        });
        return blocker;
    }

    HydrologyRuntime runtime(FakePlanners planners, BooleanSupplier mainThread) {
        return runtime(planners, pool(planners, 4), mainThread);
    }

    ExecutorService pool(FakePlanners planners, int threads) {
        ExecutorService pool = Executors.newFixedThreadPool(threads, runnable -> {
            Thread thread = new Thread(runnable, "fake-hydrology-" + planners.threads.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        pools.add(pool);
        return pool;
    }

    HydrologyRuntime runtime(FakePlanners planners, ExecutorService pool, BooleanSupplier mainThread) {
        HydrologyPlanCache cache = new HydrologyPlanCache(planners.settings, planners::region, planners::window, pool, mainThread);
        HydrologyRuntime runtime = new HydrologyRuntime(planners.settings, cache, planners::natural, mainThread, planners.ticker::get);
        runtimes.add(runtime);
        return runtime;
    }

    static HydrologySettings settings() {
        return settings(1, false);
    }

    static HydrologySettings settings(int prefetchRings, boolean persist) {
        return HydrologySettings.compile(new IrisHydrology().setEnabled(true).setPersist(persist).setPrefetchRings(prefetchRings),
                EngineFixture.SEED, 40, 0, 384);
    }

    static String chain(Throwable failure) {
        StringBuilder messages = new StringBuilder();
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            messages.append(cause.getMessage()).append(" | ");
        }
        return messages.toString();
    }

    static void await(BooleanSupplier condition, String description) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                fail("Timed out waiting for: " + description);
            }
            Thread.sleep(10L);
        }
    }

    static Pond pond(long id, PondKind kind, int level, int originX, int originZ, int nodes) {
        long[] bits = new long[(nodes * nodes + 63) >>> 6];
        for (int index = 0; index < nodes * nodes; index++) {
            bits[index >>> 6] |= 1L << index;
        }
        PondMask mask = new PondMask(originX, originZ, 4, nodes, nodes, bits);
        int centre = (nodes - 1) * 2;
        return new Pond(id, kind, level, level - 6, originX + nodes * 4, originZ, level + 1f, mask, 0L, 0, "water",
                originX + centre, originZ + centre);
    }

    static final class FakePlanners {
        final HydrologySettings settings;
        final AtomicInteger naturalSamples = new AtomicInteger();
        final AtomicInteger threads = new AtomicInteger();
        final AtomicBoolean failing = new AtomicBoolean();
        final Map<WindowKey, AtomicInteger> windowCalls = new ConcurrentHashMap<>();
        final Map<String, Boolean> plannerThreads = new ConcurrentHashMap<>();
        final List<WindowKey> windowOrder = Collections.synchronizedList(new ArrayList<>());
        final Map<String, AtomicInteger> naturalByThread = new ConcurrentHashMap<>();
        final AtomicInteger originSamples = new AtomicInteger();
        final AtomicInteger regionArrivals = new AtomicInteger();
        final AtomicLong ticker = new AtomicLong();
        volatile CountDownLatch gate;
        volatile CountDownLatch naturalGate;
        volatile CountDownLatch regionGate;
        volatile RegionKey failingRegion;
        final AtomicInteger regionFailures = new AtomicInteger();

        FakePlanners(HydrologySettings settings) {
            this.settings = settings;
        }

        int natural(int x, int z) {
            naturalSamples.incrementAndGet();
            naturalByThread.computeIfAbsent(Thread.currentThread().getName(), ignored -> new AtomicInteger()).incrementAndGet();
            if (x == 0 && z == 0) {
                originSamples.incrementAndGet();
            }
            hold(naturalGate);
            return NATURAL;
        }

        int naturalSamplesOn(Thread thread) {
            AtomicInteger samples = naturalByThread.get(thread.getName());
            return samples == null ? 0 : samples.get();
        }

        RegionPlan region(RegionKey key) {
            plannerThreads.put(Thread.currentThread().getName(), Boolean.TRUE);
            regionArrivals.incrementAndGet();
            hold(regionGate);
            if (key.equals(failingRegion)) {
                regionFailures.incrementAndGet();
                throw new IllegalStateException("region planner exploded");
            }
            List<Pond> lakes = key.equals(new RegionKey(0, 0)) ? List.of(pond(LAKE, PondKind.LAKE, 90, 2500, 2500, 6)) : List.of();
            return new RegionPlan(key, List.of(), lakes);
        }

        WindowPlan window(WindowKey key, List<RegionPlan> plans) {
            plannerThreads.put(Thread.currentThread().getName(), Boolean.TRUE);
            windowCalls.computeIfAbsent(key, ignored -> new AtomicInteger()).incrementAndGet();
            windowOrder.add(key);
            pass();
            if (key.equals(new WindowKey(0, 0))) {
                if (failing.get()) {
                    throw new IllegalStateException("window planner exploded");
                }
                return new WindowPlan(key, List.of(river()), List.of(pond(POND, PondKind.NATURAL, 70, 2, 2, 8),
                        pond(POND + 1, PondKind.SEEDED, 70, 296, 296, 3)));
            }
            if (key.equals(new WindowKey(1, 0))) {
                return new WindowPlan(key, List.of(tidal()), List.of(), List.of(grotto()));
            }
            if (key.equals(new WindowKey(3, 0))) {
                return new WindowPlan(key, List.of(), List.of(pond(FAR_POND, PondKind.NATURAL, 75, 1700, 100, 3)));
            }
            return new WindowPlan(key, List.of(), List.of());
        }

        void pass() {
            hold(gate);
        }

        static void hold(CountDownLatch latch) {
            if (latch == null) {
                return;
            }
            try {
                if (!latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Planning gate never opened.");
                }
            } catch (InterruptedException interruption) {
                Thread.currentThread().interrupt();
                throw new CancellationException("Planning interrupted.");
            }
        }

        static Grotto grotto() {
            return new Grotto(0x47524FL, 40, 0.5f, 1, new float[]{1090f, 1080f, 1070f, 1060f}, new float[]{420f, 420f, 424f, 430f}, new float[]{6f, 6f, 5f, 5f},
                    new float[]{6f, 6f, 6f, 6f}, new float[]{3f, 3f, 3f, 3f}, new float[]{0f, 0f, 0f, 0f}, new float[0], new float[0], new float[0], new int[0], new long[0]);
        }

        Reach tidal() {
            int points = 13;
            float[] xs = new float[points];
            float[] zs = new float[points];
            int[] grade = new int[points];
            float[] halfWidth = new float[points];
            float[] depth = new float[points];
            ReachStyle[] style = new ReachStyle[points];
            for (int point = 0; point < points; point++) {
                xs[point] = 992f + point * 8f;
                zs[point] = 400f;
                grade[point] = 40;
                halfWidth[point] = 3f;
                depth[point] = 3f;
                style[point] = ReachStyle.TIDAL;
            }
            return new Reach(INLET, settings.tidalTier(), 0L, xs, zs, grade, halfWidth, depth, style, 0f);
        }

        Reach river() {
            int points = 11;
            float[] xs = new float[points];
            float[] zs = new float[points];
            int[] grade = new int[points];
            float[] halfWidth = new float[points];
            float[] depth = new float[points];
            ReachStyle[] style = new ReachStyle[points];
            for (int index = 0; index < points; index++) {
                xs[index] = 1000f + index * 10f;
                zs[index] = 200.5f;
                grade[index] = index <= 5 ? 80 - index : 70;
                halfWidth[index] = 3f;
                depth[index] = 2f;
                style[index] = index == 5 ? ReachStyle.WATERFALL : ReachStyle.RUN;
            }
            return new Reach(RIVER, settings.tiers().get(1), 0L, xs, zs, grade, halfWidth, depth, style, 30000f);
        }

        int windowCalls(WindowKey key) {
            AtomicInteger calls = windowCalls.get(key);
            return calls == null ? 0 : calls.get();
        }

        List<WindowKey> windowOrder() {
            synchronized (windowOrder) {
                return new ArrayList<>(windowOrder);
            }
        }

        List<String> plannerThreads() {
            return new ArrayList<>(plannerThreads.keySet());
        }
    }
}
