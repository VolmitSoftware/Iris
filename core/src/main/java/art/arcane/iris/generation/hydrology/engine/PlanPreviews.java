package art.arcane.iris.generation.hydrology.engine;

import art.arcane.iris.generation.hydrology.plan.HydrologyPlanCache;
import art.arcane.iris.generation.hydrology.plan.IndexedWindow;
import art.arcane.iris.generation.hydrology.plan.RegionKey;
import art.arcane.iris.generation.hydrology.plan.RegionPlan;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.underground.Grotto;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.Reach;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Map previews of hydrology: whatever plans are ready now, with the missing ones requested at preview priority. At
 * most {@value #MAX_PREVIEW_REQUESTS} requests run at once, and a failed one backs off before it is asked again.
 */
final class PlanPreviews {
    private static final int MAX_PREVIEW_REQUESTS = 64;

    private final HydrologyPlanCache cache;
    private final BooleanSupplier closed;
    private final RasterFailures windowFailures;
    private final RasterFailures regionFailures;
    private final Set<Object> previews = new HashSet<>();

    PlanPreviews(HydrologyPlanCache cache, LongSupplier ticker, BooleanSupplier closed) {
        this.cache = cache;
        this.closed = closed;
        this.windowFailures = new RasterFailures(ticker);
        this.regionFailures = new RasterFailures(ticker);
    }

    HydrologyPlanPreview plan(int minBlockX, int minBlockZ, int maxBlockX, int maxBlockZ) {
        WindowKey min = WindowKey.containing(minBlockX, minBlockZ);
        WindowKey max = WindowKey.containing(maxBlockX, maxBlockZ);
        boolean complete = true;
        List<Reach> reaches = new ArrayList<>();
        List<Pond> ponds = new ArrayList<>();
        List<Grotto> grottos = new ArrayList<>();
        for (int wz = min.wz() - 1; wz <= max.wz() + 1; wz++) {
            for (int wx = min.wx() - 1; wx <= max.wx() + 1; wx++) {
                WindowKey window = new WindowKey(wx, wz);
                Optional<IndexedWindow> plan = cache.windowIfReady(window);
                if (plan.isPresent()) {
                    reaches.addAll(plan.get().plan().reaches());
                    ponds.addAll(plan.get().plan().ponds());
                    grottos.addAll(plan.get().plan().grottos());
                } else {
                    complete = false;
                    request(window, windowFailures, HydrologyRuntime.key(wx, wz), "window " + wx + "," + wz, () -> cache.previewWindow(window));
                }
            }
        }
        Map<Long, Pond> lakes = new LinkedHashMap<>();
        for (RegionKey region : RegionKey.lakeOwners(minBlockX, minBlockZ, maxBlockX, maxBlockZ)) {
            Optional<RegionPlan> plan = cache.regionIfReady(region);
            if (plan.isPresent()) {
                for (Pond lake : plan.get().lakes()) {
                    lakes.putIfAbsent(lake.id(), lake);
                }
            } else {
                complete = false;
                request(region, regionFailures, HydrologyRuntime.key(region.rx(), region.rz()), "region " + region.rx() + "," + region.rz(),
                        () -> cache.previewRegion(region));
            }
        }
        return new HydrologyPlanPreview(reaches, ponds, List.copyOf(lakes.values()), grottos, complete);
    }

    boolean admit(Object key) {
        synchronized (previews) {
            if (previews.size() >= MAX_PREVIEW_REQUESTS || !previews.add(key)) {
                return false;
            }
        }
        return true;
    }

    void release(Object key) {
        synchronized (previews) {
            previews.remove(key);
        }
    }

    private void request(Object key, RasterFailures previewFailures, long failureKey, String what,
                                Supplier<CompletableFuture<?>> request) {
        if (previewFailures.backingOff(failureKey) || !admit(key)) {
            return;
        }
        CompletableFuture<?> planned;
        try {
            planned = request.get();
        } catch (RuntimeException failure) {
            release(key);
            throw failure;
        }
        planned.whenComplete((ignored, failure) -> {
            try {
                Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
                if (cause != null && !closed.getAsBoolean() && !(cause instanceof CancellationException)) {
                    previewFailures.report(failureKey, "Hydrology could not plan " + what + " for a map preview; it stays provisional for 30 s.",
                            cause);
                }
            } finally {
                release(key);
            }
        });
    }
}
