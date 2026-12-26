package art.arcane.iris.probe;

import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.datapack.terrain.LandGenerator;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ProtoChunk;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/** Compares the interpreter with the game on real datapacks, which it only reads. */
public final class LandPackProbe {
    private static final int[] RANGES = {30, 3000, 1800000};
    private static final int SIDE = 12;
    private static final int WARM_UP = 3;
    private static final com.sun.management.ThreadMXBean THREADS = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    // The game takes System.out for its log.
    private static final PrintStream OUT = new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);

    private LandPackProbe() {
    }

    /** {@code compare|cost <dimension> <preset> <chunks per seed> <seed,seed> [pack.zip ...]}, the lowest pack first. */
    public static void main(String[] arguments) {
        int status;
        try {
            status = run(arguments) ? 0 : 1;
        } catch (IOException | RuntimeException failure) {
            failure.printStackTrace(OUT);
            status = 2;
        }
        System.exit(status);
    }

    private static boolean run(String[] arguments) throws IOException {
        List<Path> packs = new ArrayList<>();
        for (int i = 5; i < arguments.length; i++) {
            packs.add(Path.of(arguments[i]));
        }
        boolean equal = true;
        try (LandGame game = LandGame.open(packs)) {
            for (String seed : arguments[4].split(",")) {
                if (arguments[0].equals("cost")) {
                    measure(game, arguments[1], arguments[2], Long.parseLong(seed));
                } else {
                    equal &= compare(game, arguments[1], arguments[2], Integer.parseInt(arguments[3]), Long.parseLong(seed));
                }
            }
        }
        return equal;
    }

    private static boolean compare(LandGame game, String dimension, String preset, int chunks, long seed) {
        LandComparison comparison = new LandComparison(game, dimension, preset, seed);
        SplittableRandom random = new SplittableRandom(seed + 7L);
        for (int i = 0; i < chunks; i++) {
            int range = RANGES[i % RANGES.length];
            comparison.compare(random.nextInt(-range, range), random.nextInt(-range, range));
        }
        OUT.println(dimension + " of " + preset + ", seed " + seed + ": " + chunks + " chunks, " + comparison);
        OUT.println("  " + comparison.placed().size() + " block states: " + comparison.placed());
        return comparison.isEqual();
    }

    /** CPU time and memory of this thread for a square of chunks, after the same work a few times over. */
    private static void measure(LandGame packs, String dimensionId, String preset, long seed) {
        LandGameTerrain game = new LandGameTerrain(packs.registries(), LandGameTerrain.stem(packs.registries(), dimensionId, preset), seed);
        game.rememberCarverBiomes();
        long loading = THREADS.getCurrentThreadCpuTime();
        LandGenerator generator = LandDimension.load(packs.files(), dimensionId, preset, seed).generator();
        OUT.printf("%s of %s, seed %d: loaded in %.0f ms%n", dimensionId, preset, seed, (THREADS.getCurrentThreadCpuTime() - loading) / 1e6D);
        for (int round = 0; round <= WARM_UP; round++) {
            int origin = 400 * round;
            Usage theirs = new Usage(() -> game(game, origin));
            Usage ours = new Usage(() -> interpreter(generator, origin));
            OUT.printf("  round %d: the game %s, the interpreter %s%n", round, theirs, ours);
        }
    }

    private static void game(LandGameTerrain game, int origin) {
        Map<Long, ProtoChunk> chunks = new HashMap<>();
        for (int x = -1; x <= SIDE; x++) {
            for (int z = -1; z <= SIDE; z++) {
                chunks.put(ChunkPos.pack(origin + x, z), game.noiseBiomes(origin + x, z));
            }
        }
        for (int x = 0; x < SIDE; x++) {
            for (int z = 0; z < SIDE; z++) {
                game.finish(chunks.get(ChunkPos.pack(origin + x, z)), (quartX, quartY, quartZ) -> chunks.get(
                        ChunkPos.pack(quartX >> 2, quartZ >> 2)).getNoiseBiomeChunk().getNoiseBiome(quartX, quartY, quartZ));
            }
        }
    }

    private static void interpreter(LandGenerator generator, int origin) {
        for (int x = 0; x < SIDE; x++) {
            for (int z = 0; z < SIDE; z++) {
                generator.chunk(origin + x, z);
            }
        }
    }

    private record Usage(long nanos, long bytes) {
        private Usage(Runnable work) {
            long bytes = THREADS.getCurrentThreadAllocatedBytes();
            long nanos = THREADS.getCurrentThreadCpuTime();
            work.run();
            this(THREADS.getCurrentThreadCpuTime() - nanos, THREADS.getCurrentThreadAllocatedBytes() - bytes);
        }

        @Override
        public String toString() {
            int chunks = SIDE * SIDE;
            return String.format("%.2f ms and %d KB a chunk", nanos / 1e6D / chunks, bytes / 1024L / chunks);
        }
    }
}
