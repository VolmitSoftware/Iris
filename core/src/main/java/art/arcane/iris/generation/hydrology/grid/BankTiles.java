package art.arcane.iris.generation.hydrology.grid;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;

/**
 * A block at (x, z) has the same local coordinates in every chunk. Project all queued
 * chunks at those 256 positions together, with disjoint segment ranges for each chunk.
 * The caller samples terrain while the device is computing its bank candidates.
 */
public final class BankTiles implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(BankTiles.class.getName());
    private static final boolean COUNTERS = Boolean.getBoolean("iris.generation.counters");
    private static final int COLUMNS = 16 * 16;
    private static final int BATCH = 8;
    private static final int MAX_RUNS = GridCompute.SURVEY_WORDS / COLUMNS / BATCH;
    private final ArrayBlockingQueue<Request> queue = new ArrayBlockingQueue<>(BATCH * 4);
    private final Projector projector;
    private final Thread thread;
    private volatile boolean closed;
    private final LongAdder complete = new LongAdder();
    private final LongAdder ready = new LongAdder();
    private long chunks;
    private long batches;

    interface Projector {
        int[] project(int runs, float[] data);
    }

    BankTiles(Projector projector) {
        this.projector = projector;
        thread = Thread.ofPlatform().daemon().name("Iris Metal river tiles").start(this::run);
    }

    public final class Request {
        private final int[] ends;
        private final float[] geometry;
        private final CompletableFuture<int[]> result = new CompletableFuture<>();

        private Request(int[] ends, float[] geometry) {
            this.ends = ends;
            this.geometry = geometry;
        }

        public boolean ready() {
            return result.isDone();
        }

        public int[] finish() {
            boolean early = ready();
            try {
                int[] masks = result.get(1, TimeUnit.MILLISECONDS);
                if (COUNTERS && masks != null) {
                    complete.increment();
                    if (early) ready.increment();
                }
                return masks;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ignored) {
                // The raster still owns the original segments for a scalar search.
            }
            result.complete(null);
            return null;
        }
    }

    /** The submitting chunk transfers its packed, origin-relative geometry to the queue. */
    public Request submit(int[] ends, int runs, float[] geometry) {
        if (closed || runs <= 0 || runs > MAX_RUNS || runs > ends.length || queue.remainingCapacity() == 0) return null;
        int first = 0;
        for (int i = 0; i < runs; i++) {
            if (ends[i] <= first || ends[i] > first + 16) return null;
            first = ends[i];
        }
        if (geometry.length != 9 * first) return null;
        Request request = new Request(Arrays.copyOf(ends, runs), geometry);
        if (!queue.offer(request)) return null;
        if (closed) request.result.complete(null);
        return request;
    }

    private void run() {
        List<Request> jobs = new ArrayList<>(BATCH);
        try {
            while (!closed) {
                jobs.add(queue.take());
                queue.drainTo(jobs, BATCH - 1);
                jobs.removeIf(job -> job.result.isDone());
                if (!jobs.isEmpty()) dispatch(jobs);
                jobs.clear();
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException | LinkageError failure) {
            LOG.log(System.Logger.Level.WARNING, "Iris stopped Metal river tiles", failure);
        } finally {
            closed = true;
            jobs.forEach(job -> job.result.complete(null));
            for (Request job; (job = queue.poll()) != null;) job.result.complete(null);
        }
    }

    private void dispatch(List<Request> jobs) {
        int runs = 0, length = 0;
        for (Request job : jobs) {
            runs += job.ends.length;
            length += job.geometry.length;
        }
        float[] data = new float[2 * (COLUMNS + runs) + length];
        for (int i = 0; i < COLUMNS; i++) {
            data[2 * i] = i & 15;
            data[2 * i + 1] = i >> 4;
        }
        int header = 2 * COLUMNS, start = header + 2 * runs, offset = 0;
        for (Request job : jobs) {
            int first = 0;
            for (int end : job.ends) {
                data[header++] = offset / 9 + first;
                data[header++] = offset / 9 + end;
                first = end;
            }
            System.arraycopy(job.geometry, 0, data, start + offset, job.geometry.length);
            offset += job.geometry.length;
        }
        int[] masks = projector.project(runs, data);
        int column = 0;
        for (Request job : jobs) {
            int width = job.ends.length;
            if (masks == null || jobs.size() == 1) {
                job.result.complete(masks);
            } else if (!job.result.isDone()) {
                int[] part = new int[width * COLUMNS];
                for (int i = 0; i < COLUMNS; i++) {
                    System.arraycopy(masks, i * runs + column, part, i * width, width);
                }
                job.result.complete(part);
            }
            column += width;
        }
        if (COUNTERS && masks != null) {
            chunks += jobs.size();
            if (++batches % 4096 == 0) {
                LOG.log(System.Logger.Level.INFO, "Iris Metal bank batches " + batches + ", chunks " + chunks
                        + ", consumed " + complete.sum() + ", ready before terrain " + ready.sum());
            }
        }
    }

    @Override
    public void close() {
        closed = true;
        thread.interrupt();
    }
}
