package art.arcane.iris.probe;

import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.mantle.CaveShapeCells;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.probe.cave.CaveCensusReport;
import art.arcane.iris.probe.cave.CaveGenerator;
import art.arcane.iris.probe.cave.CaveMap;
import art.arcane.iris.probe.cave.CaveMeasure;
import art.arcane.iris.probe.cave.CavePack;
import art.arcane.iris.probe.cave.CaveReferences;
import art.arcane.iris.probe.cave.CaveSite;
import art.arcane.iris.probe.cave.CaveSites;
import art.arcane.iris.probe.cave.CaveTally;
import art.arcane.iris.probe.cave.CaveVolume;
import art.arcane.iris.probe.cave.CaveWorkers;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

/** Counts which cave biomes and shapes a pack really generates, and measures the caves of each. */
public final class CaveCensusProbe {
    private static final String LOG_PREFIX = "[cave-census]";
    private static final int EXIT_MISSING = 1;
    private static final int EXIT_FAILED = 2;
    private static final int PROGRESS_STEP = 20;

    private CaveCensusProbe() {
    }

    record Configuration(File pack, String dimension, List<Long> seeds, int workers, Path output, CaveMap.Options map, int areas, int areaChunks,
                         List<String> areaBiomes) {
        static Configuration parse(String[] arguments) {
            if (arguments.length != 11 && arguments.length != 12) {
                throw new IllegalArgumentException("Expected: <pack> <dimension> <seeds> <workers> <output> <mapBlocks> <mapPoints> <mapLines> "
                        + "<mapStep> <areas> <areaChunks> [first letters of the biomes to generate, comma separated]");
            }
            Configuration configuration = new Configuration(new File(arguments[0]), arguments[1],
                    Arrays.stream(arguments[2].split(",")).map(String::trim).map(Long::parseLong).toList(), Integer.parseInt(arguments[3]),
                    Path.of(arguments[4]), new CaveMap.Options(Integer.parseInt(arguments[5]), Integer.parseInt(arguments[6]),
                    Integer.parseInt(arguments[7]), Integer.parseInt(arguments[8])), Integer.parseInt(arguments[9]), Integer.parseInt(arguments[10]),
                    arguments.length == 12 ? Arrays.stream(arguments[11].split(",")).map(String::trim).toList() : List.of(""));
            if (configuration.areaChunks() % 2 == 0) {
                throw new IllegalArgumentException("censusAreaChunks must be odd so that an area has a middle chunk");
            }
            return configuration;
        }

        int radius() {
            return areaChunks / 2;
        }

        boolean generates(String biome) {
            return areaBiomes.stream().anyMatch(biome::startsWith);
        }
    }

    public static void main(String[] arguments) {
        int exitCode = EXIT_FAILED;
        try {
            exitCode = run(Configuration.parse(arguments)).missing().isEmpty() ? 0 : EXIT_MISSING;
        } catch (Throwable failure) {
            System.out.println(LOG_PREFIX + " FAIL");
            failure.printStackTrace(System.out);
        }
        System.exit(exitCode);
    }

    private static CaveCensusReport run(Configuration configuration) throws Exception {
        StubPlatform.vanillaSolidity(true);
        Files.createDirectories(configuration.output());
        CaveReferences references = null;
        List<String> shapes = null;
        List<CaveCensusReport.Seed> seeds = new ArrayList<>();
        CaveCensusReport.Generated generated = null;
        long opened = System.nanoTime();
        try (RealPackProbeSupport.Workspace workspace = RealPackProbeSupport.openWorkspace(configuration.pack(), configuration.dimension(), LOG_PREFIX);
             CaveWorkers workers = new CaveWorkers(configuration.workers())) {
            phase("open pack", opened);
            for (long seed : configuration.seeds()) {
                long starting = System.nanoTime();
                try (RealPackProbeSupport.EngineSession session = workspace.openEngine(seed, false, "seed " + seed)) {
                    phase("start engine for seed " + seed, starting);
                    Engine engine = session.engine();
                    CavePack pack = new CavePack(engine);
                    if (references == null) {
                        references = pack.references();
                        shapes = pack.shapes();
                    }
                    CaveCensusReport.Seed mapped = map(engine, pack, seed, configuration, workers);
                    seeds.add(mapped);
                    // Saved after each map as well, so that a run stopped halfway keeps what it has.
                    save(new CaveCensusReport(references, shapes, seeds, generated), configuration.output());
                    if (generated == null && configuration.areas() > 0) {
                        generated = generate(engine, pack, references, mapped, configuration, workers);
                    }
                    requireNoReports(seed);
                }
            }
        }
        CaveCensusReport report = new CaveCensusReport(references, shapes, seeds, generated);
        System.out.print(report.text());
        save(report, configuration.output());
        System.out.println(LOG_PREFIX + " wrote census.json, census.tsv and census.txt in " + configuration.output());
        phase("whole census", opened);
        return report;
    }

    private static void save(CaveCensusReport report, Path output) throws IOException {
        Files.writeString(output.resolve("census.txt"), report.text());
        Files.writeString(output.resolve("census.json"), report.json());
        Files.writeString(output.resolve("census.tsv"), report.tsv());
    }

    private static CaveCensusReport.Seed map(Engine engine, CavePack pack, long seed, Configuration configuration, CaveWorkers workers)
            throws Exception {
        long started = System.nanoTime();
        CaveMap map = CaveMap.sample(engine, configuration.map(), workers);
        Set<String> live = new TreeSet<>();
        live.add(pack.dimensionHost());
        map.regions().keySet().forEach((String region) -> live.add("region " + region));
        map.hostBiomes().forEach((String biome) -> live.add("biome " + biome));
        Set<String> appearing = new TreeSet<>(map.hostBiomes());
        appearing.addAll(map.roomBiomes());
        for (String shape : pack.shapes()) {
            boolean carves = pack.hosts().entrySet().stream()
                    .anyMatch((Map.Entry<String, Collection<String>> host) -> live.contains(host.getKey()) && host.getValue().contains(shape));
            if (carves && !pack.shape(shape).biome().isEmpty()) {
                appearing.add(pack.shape(shape).biome());
            }
        }
        double seconds = phase("map of seed " + seed, started);
        return new CaveCensusReport.Seed(seed, map, appearing, CaveReferences.unusedShapes(pack.shapes(), pack.hosts(), live), seconds);
    }

    private static CaveCensusReport.Generated generate(Engine engine, CavePack pack, CaveReferences references, CaveCensusReport.Seed mapped,
                                                       Configuration configuration, CaveWorkers workers) throws Exception {
        long started = System.nanoTime();
        CaveShapeCells shapes = new CaveShapeCells(engine);
        CaveSites chooser = new CaveSites(engine, mapped.map(), pack, shapes);
        int radius = configuration.radius();
        List<String> biomes = references.biomes().keySet().stream().filter(mapped.appearing()::contains).filter(configuration::generates).toList();
        List<CaveSite> sites = chooser.survey(biomes, configuration.areas(), (radius << 4) + 8, workers);
        phase("choose " + sites.size() + " areas needing " + CaveSites.plans(sites) + " water plans", started);
        long planning = System.nanoTime();
        CaveGenerator generator = new CaveGenerator(engine, shapes, (IrisCave cave) -> true);
        generator.planWater(sites, radius, workers);
        phase("plan water", planning);
        long generating = System.nanoTime();
        Map<Integer, CaveTally> tallies = new HashMap<>();
        // Volumes are large, so only as many areas are open as the workers can fill.
        Semaphore open = new Semaphore(Math.max(2, workers.threads() / 2));
        List<CompletableFuture<Void>> areas = new ArrayList<>();
        AtomicInteger finished = new AtomicInteger();
        for (CaveSite site : sites) {
            open.acquire();
            areas.add(generator.generate(site, radius, workers).thenAcceptAsync((CaveVolume volume) -> {
                Map<Integer, CaveTally> measured = CaveMeasure.measure(volume, generator.blocks());
                synchronized (tallies) {
                    measured.forEach((Integer biome, CaveTally tally) ->
                            tallies.computeIfAbsent(biome, (Integer ignored) -> new CaveTally()).merge(tally));
                }
                int done = finished.incrementAndGet();
                if (done % PROGRESS_STEP == 0) {
                    phase(done + " of " + sites.size() + " areas", generating);
                }
            }, workers.executor()).whenComplete((Void ignored, Throwable failure) -> open.release()));
        }
        CompletableFuture.allOf(areas.toArray(CompletableFuture[]::new)).join();
        int chunks = sites.size() * configuration.areaChunks() * configuration.areaChunks();
        phase("generate and measure " + chunks + " chunks", generating);
        return new CaveCensusReport.Generated(mapped.seed(), sites, configuration.areaChunks(), chunks, generator, tallies, seconds(started));
    }

    /** Every chunk is joined by now. Water plans still being prefetched are of no use here, so nothing waits for them. */
    private static void requireNoReports(long seed) {
        List<Throwable> reports = RealPackProbeSupport.drainReported();
        if (!reports.isEmpty()) {
            RealPackProbeSupport.printReports(LOG_PREFIX, "seed " + seed, reports);
            throw new IllegalStateException("Seed " + seed + " reported " + reports.size() + " generation errors");
        }
    }

    private static double phase(String name, long started) {
        double seconds = seconds(started);
        System.out.printf(Locale.ROOT, "%s %s: %.1f s%n", LOG_PREFIX, name, seconds);
        return seconds;
    }

    private static double seconds(long started) {
        return (System.nanoTime() - started) / 1.0E9D;
    }
}
