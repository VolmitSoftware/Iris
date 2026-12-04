package art.arcane.iris.generation.runtime;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.scheduling.ChronoLatch;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/** Cleans the object loader in the background, at most once per cleanup interval and never twice at once. */
final class ObjectLoaderCleanup {
    private static final long OBJECT_CLEANUP_INTERVAL_MILLIS = 10000L;

    private final AtomicBoolean cleaning = new AtomicBoolean(false);
    private final ChronoLatch cleanLatch = new ChronoLatch(OBJECT_CLEANUP_INTERVAL_MILLIS);
    private final EngineLifecycle lifecycle;
    private final EngineBackgroundTasks backgroundTasks;
    private final Supplier<IrisData> data;

    ObjectLoaderCleanup(EngineLifecycle lifecycle, EngineBackgroundTasks backgroundTasks, Supplier<IrisData> data) {
        this.lifecycle = lifecycle;
        this.backgroundTasks = backgroundTasks;
        this.data = data;
    }

    void recycle() {
        if (lifecycle.isStopped()) {
            return;
        }
        if (!cleanLatch.flip()) {
            return;
        }

        if (cleaning.get()) {
            cleanLatch.flipDown();
            return;
        }

        cleaning.set(true);

        if (!backgroundTasks.scheduleTrackedTask(() -> {
            try {
                data.get().getObjectLoader().clean();
            } catch (Exception e) {
                IrisLogging.reportError(e);
                IrisLogging.error("Cleanup failed! Enable debug to see stacktrace.");
            }

            cleaning.lazySet(false);
        })) {
            cleaning.set(false);
        }
    }
}
