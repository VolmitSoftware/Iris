package art.arcane.iris.generation.hydrology.engine;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;

public final class HydrologyPregeneration implements AutoCloseable {
    private final HydrologyRuntime runtime;
    private final Object epoch = new Object();
    private boolean closed;

    HydrologyPregeneration(HydrologyRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
    }

    /** @return for each region when its rivers are known */
    public synchronized List<CompletableFuture<Void>> prepare(List<long[]> regionOrder) {
        return closed ? List.of() : runtime.preparePregeneration(epoch, regionOrder);
    }

    /**
     * Plans the rivers of one region ahead of all others. The chunks of the region need one ring of windows around it, and those
     * next to it a second one. Closing withdraws the plans that have not started.
     */
    public synchronized CompletableFuture<Void> demand(int regionX, int regionZ, int rings) {
        return closed ? CompletableFuture.failedFuture(new CancellationException("Pregeneration is closed."))
                : runtime.demandPregeneration(epoch, regionX, regionZ, rings);
    }

    public synchronized void bound(int minRegionX, int minRegionZ, int maxRegionX, int maxRegionZ) {
        if (!closed) {
            runtime.boundPregeneration(epoch, minRegionX, minRegionZ, maxRegionX, maxRegionZ);
        }
    }

    @Override
    public synchronized void close() {
        if (!closed) {
            closed = true;
            runtime.cancelPregeneration(epoch);
        }
    }
}
