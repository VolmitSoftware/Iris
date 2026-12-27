package art.arcane.iris.world.history;

import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.testsupport.WorldHistories;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Claims the saved biomes and semantics of a real world again, chunk by chunk in pregeneration order.
 * Arguments: world with iris/generation, empty work directory, threads, pause per chunk in microseconds, bytes the index may cache, chunks,
 * megabytes per second that something else, such as the chunk storage of the server, writes to the same disk.
 */
public final class HistoryStoreBenchmark {
    private static final String[] OPERATIONS = {"terrain: recorded?", "saved biomes", "semantic claim", "features: recorded?"};
    private static final int CHUNKS_IN_FLIGHT = 128;
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    private HistoryStoreBenchmark() {
    }

    public static void main(String[] arguments) throws Exception {
        Path source = Path.of(arguments[0]);
        Path work = Path.of(arguments[1]);
        int threads = Integer.parseInt(arguments[2]);
        long pauseNanos = Long.parseLong(arguments[3]) * 1_000L;
        long cacheBytes = Long.parseLong(arguments[4]);
        List<Record> records = records(source, Integer.parseInt(arguments[5]));
        startDiskLoad(work.resolve("load"), Integer.parseInt(arguments[6]));
        run(work.resolve("warm-up"), records.subList(0, Math.min(2_048, records.size())), threads, 0L, cacheBytes, false);
        run(work.resolve("measured"), records, threads, pauseNanos, cacheBytes, true);
        System.exit(0);
    }

    private static void startDiskLoad(Path file, int megabytesPerSecond) {
        if (megabytesPerSecond <= 0) {
            return;
        }
        Thread.ofPlatform().daemon().start(() -> {
            byte[] noise = new byte[1 << 20];
            new Random(1L).nextBytes(noise);
            try (FileChannel direct = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.DSYNC);
                 FileChannel bulk = FileChannel.open(file.resolveSibling("bulk"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
                for (long written = 0L; ; written++) {
                    long started = System.nanoTime();
                    FileChannel output = (written & 1L) == 0L ? direct : bulk;
                    output.write(ByteBuffer.wrap(noise), (written >> 1 & 63L) << 20);
                    if (written % 40L == 39L) {
                        bulk.force(true);
                    }
                    Thread.sleep(Duration.ofNanos(Math.max(0L, 1_000_000_000L / megabytesPerSecond - System.nanoTime() + started)));
                }
            } catch (IOException | InterruptedException failure) {
                throw new IllegalStateException("Disk load stopped", failure);
            }
        });
    }

    private static List<Record> records(Path source, int limit) throws IOException {
        SavedBiomeStore biomes = SavedBiomeStore.open(source);
        GenerationSemanticIndex semantics = GenerationSemanticIndex.loadRequired(source);
        List<Record> records = new ArrayList<>();
        List<int[]> regions = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(biomes.storageDirectory(), "*.ibio")) {
            for (Path file : files) {
                String[] name = file.getFileName().toString().split("\\.");
                regions.add(new int[]{Integer.parseInt(name[1]), Integer.parseInt(name[2])});
            }
        }
        regions.sort(Comparator.comparingInt((int[] region) -> Math.max(Math.abs(region[0]), Math.abs(region[1])))
                .thenComparingInt((int[] region) -> region[0]).thenComparingInt((int[] region) -> region[1]));
        for (int[] region : regions) {
            for (int slot = 0; slot < 1024 && records.size() < limit; slot++) {
                int chunkX = (region[0] << 5) + (slot & 31);
                int chunkZ = (region[1] << 5) + (slot >> 5);
                SavedBiomeChunk biome = biomes.get(chunkX, chunkZ).orElse(null);
                ChunkGenerationSemantics semantic = semantics.get(chunkX, chunkZ).orElse(null);
                if (biome != null && semantic != null && semantic.sealed()) {
                    records.add(new Record(biome, semantic));
                }
            }
        }
        return records;
    }

    private static void run(Path root, List<Record> records, int threads, long pauseNanos, long cacheBytes, boolean report) throws Exception {
        Path pack = root.resolveSibling(root.getFileName() + "-pack");
        Files.createDirectories(pack.resolve("dimensions"));
        Files.writeString(pack.resolve("dimensions/main.json"), "{}");
        GenerationHistory history = WorldHistories.publishUnread(root, pack, "main");
        long[][][] nanos = new long[threads][OPERATIONS.length][2];
        long[][] waits = new long[threads][];
        AtomicInteger next = new AtomicInteger();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        GenerationAdmission.RuntimeLease runtime = history.retainRuntime();
        List<Thread> workers = new ArrayList<>(threads);
        long started = System.nanoTime();
        for (int index = 0; index < threads; index++) {
            int worker = index;
            workers.add(Thread.ofPlatform().start(() -> {
                try {
                    waits[worker] = work(history, records, next, nanos[worker], pauseNanos, cacheBytes);
                } catch (Throwable thrown) {
                    failure.compareAndSet(null, thrown);
                }
            }));
        }
        for (Thread worker : workers) {
            worker.join();
        }
        long elapsed = System.nanoTime() - started;
        if (failure.get() != null) {
            throw new IOException("Benchmark worker failed", failure.get());
        }
        long syncStarted = System.nanoTime();
        history.sync();
        long sync = System.nanoTime() - syncStarted;
        runtime.close();
        verify(root, records);
        if (report) {
            report(records.size(), nanos, waits, elapsed, sync);
        }
    }

    private static long[] work(GenerationHistory history, List<Record> records, AtomicInteger next, long[][] nanos,
                               long pauseNanos, long cacheBytes) throws IOException, InterruptedException {
        long[] waits = new long[records.size()];
        int claimed = 0;
        for (int index = next.getAndIncrement(); index < records.size(); index = next.getAndIncrement()) {
            Record record = records.get(index);
            int chunkX = record.semantics.chunkX();
            int chunkZ = record.semantics.chunkZ();
            if ((index & 63) == 0) {
                limitCache(cacheBytes);
            }
            long wall = System.nanoTime();
            try (GenerationHistory.GenerationStage stage = history.openStage(chunkX, chunkZ)) {
                long cpu = THREADS.getCurrentThreadCpuTime();
                long started = System.nanoTime();
                boolean recorded = history.hasSealedSemantics(chunkX, chunkZ);
                cpu = add(nanos[0], started, cpu);
                started = System.nanoTime();
                boolean biomes = history.savedBiomes().claimAndPersist(record.biomes);
                cpu = add(nanos[1], started, cpu);
                started = System.nanoTime();
                boolean semantics = history.claimGeneratedSemantics(stage, record.semantics);
                add(nanos[2], started, cpu);
                if (recorded || !biomes || !semantics) {
                    throw new IllegalStateException("Chunk " + chunkX + ", " + chunkZ + " was claimed before");
                }
            }
            if (index >= CHUNKS_IN_FLIGHT) {
                ChunkGenerationSemantics earlier = records.get(index - CHUNKS_IN_FLIGHT).semantics;
                long cpu = THREADS.getCurrentThreadCpuTime();
                long started = System.nanoTime();
                history.hasSealedSemantics(earlier.chunkX(), earlier.chunkZ());
                add(nanos[3], started, cpu);
            }
            waits[claimed++] = System.nanoTime() - wall;
            if (pauseNanos > 0L) {
                Thread.sleep(Duration.ofNanos(pauseNanos));
            }
        }
        return Arrays.copyOf(waits, claimed);
    }

    private static long add(long[] total, long started, long cpuStarted) {
        long cpu = THREADS.getCurrentThreadCpuTime();
        total[0] += System.nanoTime() - started;
        total[1] += cpu - cpuStarted;
        return cpu;
    }

    private static void limitCache(long bytes) {
        for (MemoryBudget.Participant participant : MemoryBudget.get().participants()) {
            if (participant.name().equals("Generation semantic regions")) {
                participant.limit(bytes);
            }
        }
    }

    private static void verify(Path root, List<Record> records) throws IOException {
        SavedBiomeStore biomes = SavedBiomeStore.open(root);
        GenerationSemanticIndex semantics = GenerationSemanticIndex.loadRequired(root);
        for (Record record : records) {
            int chunkX = record.semantics.chunkX();
            int chunkZ = record.semantics.chunkZ();
            if (!record.biomes.equals(biomes.get(chunkX, chunkZ).orElse(null))
                    || !record.semantics.equals(semantics.get(chunkX, chunkZ).orElse(null))) {
                throw new IOException("Chunk " + chunkX + ", " + chunkZ + " came back different");
            }
        }
    }

    private static void report(int chunks, long[][][] nanos, long[][] waits, long elapsed, long sync) {
        System.out.printf("%d chunks in %.1f s, last sync %.1f ms%n", chunks, elapsed / 1e9D, sync / 1e6D);
        double totalWall = 0D;
        double totalCpu = 0D;
        for (int operation = 0; operation < OPERATIONS.length; operation++) {
            double wall = 0D;
            double cpu = 0D;
            for (long[][] worker : nanos) {
                wall += worker[operation][0] / 1e3D / chunks;
                cpu += worker[operation][1] / 1e3D / chunks;
            }
            totalWall += wall;
            totalCpu += cpu;
            System.out.printf("%-20s %8.1f us CPU %8.1f us thread time per chunk%n", OPERATIONS[operation], cpu, wall);
        }
        System.out.printf("%-20s %8.1f us CPU %8.1f us thread time per chunk%n", "together", totalCpu, totalWall);
        long[] sorted = Arrays.stream(waits).flatMapToLong(Arrays::stream).sorted().toArray();
        System.out.printf("one chunk: median %.0f us, 99%% %.0f us, longest %.1f ms%n", sorted[sorted.length / 2] / 1e3D,
                sorted[(int) (sorted.length * 0.99D)] / 1e3D, sorted[sorted.length - 1] / 1e6D);
    }

    private record Record(SavedBiomeChunk biomes, ChunkGenerationSemantics semantics) {
    }
}
