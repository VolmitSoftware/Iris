package art.arcane.iris.probe;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.pack.PackValidator;
import com.google.gson.Gson;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Measures for Iris Studio how fast the pack in {@code input} generates. Its argument is the dimension.
 * It prints how far it is, writes a {@link SpeedReport} to {@code preview.bin} and ends early when its input closes.
 */
public final class SpeedTest {
    private static final String LOG = "[speed]";
    private static final int SITES = 8;
    private static final int SITE_CHUNKS = 8;
    private static final int APART_CHUNKS = 96;
    private static final int ROUNDS = 3;
    private static final int WORKERS = 4;
    /** Always the same, so that two results are about the same land. */
    private static final long SEED = 1337L;

    private final Path runtime;
    private final RealPackProbeSupport.Workspace workspace;
    private final String dimension;
    private final List<SpeedSite> sites = SpeedSite.spread(SITES, SITE_CHUNKS, APART_CHUNKS);
    private final AtomicInteger generated = new AtomicInteger();
    private String step = "";

    private SpeedTest(Path root, String dimension) throws IOException {
        Path pack = root.resolve("input");
        StudioBlocks.load(pack);
        RealPackProbeSupport.requireLoadable(PackValidator.validateForDatapackBootstrap(pack.toFile()), LOG);
        this.runtime = Files.createDirectory(root.resolve("runtime"));
        this.workspace = RealPackProbeSupport.adoptWorkspace(runtime.toFile(), pack.toFile(), dimension, LOG);
        this.dimension = dimension;
    }

    public static void main(String[] args) {
        if (!GenerationMeter.ENABLED) {
            throw new IllegalStateException("Start with -Diris.generation.meter=true");
        }
        Thread.ofPlatform().name("Iris Studio input").daemon().start(SpeedTest::endWithStudio);
        try {
            Path root = Path.of(".").toAbsolutePath().normalize();
            SpeedReport report = new SpeedTest(root, args[0]).run();
            Files.writeString(root.resolve("preview.bin"), new Gson().toJson(report));
            Runtime.getRuntime().halt(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            Runtime.getRuntime().halt(1);
        }
    }

    private static void endWithStudio() {
        try {
            while (System.in.read() >= 0) {
                // Studio sends nothing.
            }
        } catch (IOException ignored) {
            // Then it is gone too.
        }
        Runtime.getRuntime().halt(1);
    }

    /** The first round plans the water and lets Java compile. It does not count. */
    private SpeedReport run() throws Exception {
        SpeedRunner runner = new SpeedRunner(WORKERS, this::progress);
        SpeedRound planned = null;
        List<SpeedRound> rounds = new ArrayList<>(ROUNDS);
        for (int round = 0; ; round++) {
            step = round == 0 ? "Warm-up" : "Round " + round + " of " + ROUNDS;
            print();
            if (round > 0) {
                keepWaterPlans(round);
            }
            RealPackProbeSupport.EngineSession session = workspace.openEngine(SEED, false, step);
            Engine engine = session.engine();
            GenerationMeter.read();
            SpeedRound measured = runner.round(engine, sites, planned);
            if (round == 0) {
                planned = measured;
            } else {
                rounds.add(measured);
            }
            if (round == ROUNDS) {
                return SpeedReport.of(dimension, rounds,
                        chunk -> SpeedRunner.biomes(engine, chunk), chunk -> SpeedRunner.regions(engine, chunk));
            }
            close(session);
        }
    }

    /** What Iris reported while it generated is in the log. It says nothing about the time. */
    private static void close(RealPackProbeSupport.EngineSession session) throws Exception {
        try {
            session.close();
        } catch (IllegalStateException reported) {
            reported.printStackTrace();
        }
    }

    private void keepWaterPlans(int round) throws IOException {
        Path plans = waterPlans(round - 1);
        if (Files.isDirectory(plans)) {
            Files.createDirectories(waterPlans(round).getParent());
            Files.move(plans, waterPlans(round));
        }
    }

    private Path waterPlans(int round) {
        return runtime.resolve("world-" + round).resolve("iris").resolve("hydrology");
    }

    private synchronized void progress() {
        int chunks = generated.incrementAndGet();
        if (chunks % SITE_CHUNKS == 0) {
            print();
        }
    }

    private void print() {
        double done = (double) generated.get() / ((ROUNDS + 1) * SITES * SITE_CHUNKS * SITE_CHUNKS);
        System.out.println("STUDIO_PROGRESS " + Math.round(done * 1000.0) / 1000.0 + " " + step);
    }
}
