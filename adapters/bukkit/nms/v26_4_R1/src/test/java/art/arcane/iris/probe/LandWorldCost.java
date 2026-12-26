package art.arcane.iris.probe;

import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.datapack.terrain.LandGenerator;
import art.arcane.iris.generation.land.Land;
import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.probe.LandWorld.Area;
import com.sun.management.OperatingSystemMXBean;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ProtoChunk;

import javax.management.ObjectName;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** What chunks of the sample pack cost in time and memory. */
final class LandWorldCost {
    private static final int SIDE = 9;
    private static final int WIDE = 12;
    private static final int FAR = 400;
    private static final int[] THREADS = {1, 4, 8, 16};

    private final LandGame game;
    private final long seed;

    LandWorldCost(LandGame game, long seed) {
        this.game = game;
        this.seed = seed;
    }

    /** What one generator of the overworld keeps after some chunks. */
    void generator() throws Exception {
        LandDimension source = LandDimension.load(game.files(), "minecraft:overworld", LandDimension.NORMAL, seed);
        LandGenerator columns = source.generator();
        for (int column = 0; column < 1024; column++) {
            columns.column(column & 31, column >> 5);
        }
        System.out.printf("a generator after 1,024 columns: %d KB, %s%n", columns.bytes() >> 10, buffers(columns));
        LandGenerator chunks = source.generator();
        for (int chunk = 0; chunk < 100; chunk++) {
            chunks.chunk(chunk % 10 * 3, chunk / 10 * 3);
            if (chunk == 0 || chunk == 9 || chunk == 99) {
                System.out.printf("a generator after %d chunks: %d KB, %s%n", chunk + 1, chunks.bytes() >> 10, buffers(chunks));
            }
        }
    }

    /** How many arrays of each size wait in a generator. */
    private static String buffers(LandGenerator generator) throws ReflectiveOperationException {
        Object buffers = field(field(generator, "evaluator"), "buffers");
        float[][][] free = (float[][][]) field(buffers, "free");
        int[] count = (int[]) field(buffers, "count");
        StringBuilder sizes = new StringBuilder();
        for (int level = 0; level < free.length; level++) {
            if (count[level] > 0) {
                sizes.append("%d of %d, ".formatted(count[level], 1 << level));
            }
        }
        return sizes.toString();
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    /** What stays alive while some threads make 25 chunks at the border, and after more chunks of the land. */
    void memory() throws Exception {
        for (int threads : THREADS) {
            try (LandWorld world = new LandWorld(game, LandWorld.MEETING, seed)) {
                List<ChunkPos> chunks = chunks(world, new LandWorldPlaces(world).dry(SIDE), LandPlan.Reach.MIXED).subList(0, 25);
                Alive before = Alive.now();
                Alive most = watched(() -> each(chunks, threads, chunk -> world.generate(chunk.x(), chunk.z())));
                System.out.printf("%d threads: %d MB before, at most %d MB while 25 chunks are made%n", threads, before.bytes >> 20, most.bytes >> 20);
                most.printMoreThan(before);
                if (threads != THREADS[THREADS.length - 1]) {
                    continue;
                }
                Alive kept = Alive.now();
                List<ChunkPos> land = chunks(world, all(world, LandPlan.Reach.LAND), LandPlan.Reach.LAND);
                each(land, threads, chunk -> world.generate(chunk.x(), chunk.z()));
                Alive after = Alive.now();
                System.out.printf("%d chunks of the land later: %d MB more, %d KB a chunk%n", land.size(), after.bytes - kept.bytes >> 20,
                        (after.bytes - kept.bytes) / land.size() >> 10);
                after.printMoreThan(kept);
            }
        }
    }

    /** CPU time per chunk. Half of each area is made before the clock starts, because rivers and borders are planned for many chunks at once. */
    void time() throws Exception {
        try (LandWorld alone = new LandWorld(game, LandWorld.ALONE, seed)) {
            each("Iris, cold", alone, new Area(0, 0, WIDE));
            each("Iris without a land", alone, new Area(WIDE, 0, WIDE));
            first(alone);
        }
        try (LandWorld world = new LandWorld(game, LandWorld.MEETING, seed)) {
            each("land, cold", world, all(world, LandPlan.Reach.LAND));
            first(world);
            each("Iris in the world with land", world, all(world, LandPlan.Reach.IRIS));
            each("the border", world, new LandWorldPlaces(world).dry(WIDE));
            Area known = all(world, LandPlan.Reach.LAND);
            Area area = new Area(known.chunkX(), known.chunkZ() + WIDE, WIDE);
            each("land", world, area);
            Land land = world.land().lands().getFirst();
            LandGameTerrain terrain = new LandGameTerrain(game.registries(), LandGameTerrain.stem(game.registries(), "minecraft:overworld", "minecraft:normal"), seed);
            game(terrain, known);
            game(terrain, area);
            Area next = new Area(area.chunkX() + 64, area.chunkZ(), WIDE);
            each("the same terrain by Iris", chunks(world, next, null), chunk -> world.land().chunk(land, chunk.x(), chunk.z()));
        }
    }

    private static void each(String what, LandWorld world, Area area) {
        List<ChunkPos> chunks = chunks(world, area, null);
        chunks.subList(0, chunks.size() / 2).forEach(chunk -> world.generate(chunk.x(), chunk.z()));
        each(what, chunks.subList(chunks.size() / 2, chunks.size()), chunk -> world.generate(chunk.x(), chunk.z()));
    }

    /** Biomes, blocks, surface and caves without structures and features. */
    private static void game(LandGameTerrain terrain, Area area) {
        Map<Long, ProtoChunk> made = new HashMap<>();
        long start = cpu();
        for (int x = area.chunkX() - 1; x <= area.chunkX() + area.side(); x++) {
            for (int z = area.chunkZ() - 1; z <= area.chunkZ() + area.side(); z++) {
                made.put(ChunkPos.pack(x, z), terrain.noiseBiomes(x, z));
            }
        }
        double biomes = (cpu() - start) / 1e6 / made.size();
        start = cpu();
        for (int chunk = 0; chunk < area.side() * area.side(); chunk++) {
            terrain.finish(made.get(ChunkPos.pack(area.chunkX() + chunk / area.side(), area.chunkZ() + chunk % area.side())), (quartX, quartY, quartZ) ->
                    made.get(ChunkPos.pack(quartX >> 2, quartZ >> 2)).getNoiseBiomeChunk().getNoiseBiome(quartX, quartY, quartZ));
        }
        System.out.printf("the game's own terrain: %d chunks, %.1f ms CPU a chunk%n", area.side() * area.side(), biomes + (cpu() - start) / 1e6 / (area.side() * area.side()));
    }

    /** The first chunk of places that are far from each other. */
    private static void first(LandWorld world) {
        for (int place = 0; place < 8; place++) {
            int chunkX = place * FAR;
            while (world.land() != null && world.land().plan().reach(chunkX, -FAR) != LandPlan.Reach.MIXED) {
                chunkX++;
            }
            long cpu = cpu();
            long start = System.nanoTime();
            if (world.land() != null) {
                world.land().columns(chunkX, -FAR);
            }
            long planned = cpu();
            long plannedAt = System.nanoTime();
            world.generate(chunkX, -FAR);
            long made = cpu();
            long madeAt = System.nanoTime();
            world.generate(chunkX + 1, -FAR);
            System.out.printf("first chunk at %d %d: plan %.0f ms CPU in %.0f ms, chunk %.0f ms CPU in %.0f ms, the next one %.0f ms CPU%n", chunkX, -FAR,
                    (planned - cpu) / 1e6, (plannedAt - start) / 1e6, (made - planned) / 1e6, (madeAt - plannedAt) / 1e6, (cpu() - made) / 1e6);
        }
    }

    private static void each(String what, List<ChunkPos> chunks, Consumer<ChunkPos> work) {
        long start = cpu();
        chunks.forEach(work);
        System.out.printf("%s: %d chunks, %.1f ms CPU a chunk%n", what, chunks.size(), (cpu() - start) / 1e6 / Math.max(1, chunks.size()));
    }

    private static void each(List<ChunkPos> chunks, int threads, Consumer<ChunkPos> work) {
        try (ForkJoinPool pool = new ForkJoinPool(threads)) {
            pool.submit(() -> chunks.parallelStream().forEach(work)).join();
        }
    }

    /** @param first the chunks that come first, or null for all alike */
    private static List<ChunkPos> chunks(LandWorld world, Area area, LandPlan.Reach first) {
        List<ChunkPos> chunks = new ArrayList<>();
        for (int chunk = 0; chunk < area.side() * area.side(); chunk++) {
            chunks.add(new ChunkPos(area.chunkX() + chunk / area.side(), area.chunkZ() + chunk % area.side()));
        }
        if (first != null) {
            chunks.sort(Comparator.comparing(chunk -> world.land().plan().reach(chunk.x(), chunk.z()) != first));
        }
        return chunks;
    }

    /** An area with nothing but one of both. */
    private static Area all(LandWorld world, LandPlan.Reach reach) {
        for (int chunkX = 0; chunkX < 4 * FAR; chunkX += WIDE) {
            for (int chunkZ = 0; chunkZ < FAR; chunkZ += WIDE) {
                Area area = new Area(chunkX, chunkZ, WIDE);
                if (chunks(world, area, null).stream().allMatch(chunk -> world.land().plan().reach(chunk.x(), chunk.z()) == reach)) {
                    return area;
                }
            }
        }
        throw new AssertionError("No area of " + WIDE + " chunks with " + reach);
    }

    private static long cpu() {
        return ((OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime();
    }

    /** The largest of the counts that were taken while something ran. */
    private static Alive watched(Runnable work) throws Exception {
        AtomicBoolean isDone = new AtomicBoolean();
        Alive[] most = {null};
        Thread watcher = Thread.startVirtualThread(() -> {
            while (!isDone.get()) {
                Alive now = Alive.now();
                most[0] = most[0] == null || now.bytes > most[0].bytes ? now : most[0];
            }
        });
        work.run();
        isDone.set(true);
        watcher.join();
        return most[0];
    }

    /** The objects that are in use, by class, and what the caches say that they hold. */
    private record Alive(long bytes, Map<String, Long> classes, Map<String, Long> caches) {
        private static Alive now() {
            try {
                String[] lines = ((String) ManagementFactory.getPlatformMBeanServer().invoke(new ObjectName("com.sun.management:type=DiagnosticCommand"),
                        "gcClassHistogram", new Object[]{new String[0]}, new String[]{String[].class.getName()})).split("\n");
                Map<String, Long> classes = new HashMap<>();
                for (String line : lines) {
                    String[] parts = line.strip().split("\\s+");
                    if (parts.length >= 4 && parts[0].endsWith(":")) {
                        classes.merge(parts[3], Long.parseLong(parts[2]), Long::sum);
                    }
                }
                Map<String, Long> caches = new HashMap<>();
                MemoryBudget.get().participants().forEach(cache -> caches.merge(cache.name(), cache.weightBytes(), Long::sum));
                return new Alive(sum(classes.values()), classes, caches);
            } catch (Exception failure) {
                throw new IllegalStateException("No histogram", failure);
            }
        }

        private static long sum(Collection<Long> bytes) {
            return bytes.stream().mapToLong(Long::longValue).sum();
        }

        private void printMoreThan(Alive before) {
            System.out.println("  more by class: " + more(classes, before.classes));
            System.out.println("  more by cache: " + more(caches, before.caches));
        }

        private static String more(Map<String, Long> now, Map<String, Long> before) {
            List<String> names = new ArrayList<>(now.keySet());
            names.sort(Comparator.comparingLong(name -> before.getOrDefault(name, 0L) - now.get(name)));
            StringBuilder more = new StringBuilder();
            for (String name : names.subList(0, Math.min(12, names.size()))) {
                more.append("%s %.1f MB, ".formatted(name, (now.get(name) - before.getOrDefault(name, 0L)) / 1048576D));
            }
            return more.toString();
        }
    }
}
