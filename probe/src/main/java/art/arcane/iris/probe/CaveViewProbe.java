package art.arcane.iris.probe;

import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.mantle.CaveShapeCells;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.probe.cave.CaveGenerator;
import art.arcane.iris.probe.cave.CaveMap;
import art.arcane.iris.probe.cave.CavePack;
import art.arcane.iris.probe.cave.CaveSite;
import art.arcane.iris.probe.cave.CaveSites;
import art.arcane.iris.probe.cave.CaveVolume;
import art.arcane.iris.probe.cave.CaveWorkers;
import art.arcane.iris.probe.cave.view.CaveViewer;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntPredicate;

/** Generates caves of a real pack and draws their insides, a section and a floor plan. */
public final class CaveViewProbe {
    private static final String LOG_PREFIX = "[cave-view]";
    private static final int EXIT_NOTHING_TO_SHOW = 1;
    private static final int EXIT_FAILED = 2;
    /** Enough lines to meet every biome that covers a thousandth of the map. */
    private static final CaveMap.Options MAP = new CaveMap.Options(32768, 512, 64, 4);
    /** Volumes generated ahead of the one being drawn. */
    private static final int AHEAD = 3;
    private static final int COORDINATE_REACH = 24;

    private CaveViewProbe() {
    }

    record Configuration(File pack, String dimension, long seed, int workers, Path output, Path clientJar, List<String> targets, int radius, int views) {
        static Configuration parse(String[] arguments) {
            if (arguments.length != 9) {
                throw new IllegalArgumentException("Expected: <pack> <dimension> <seed> <workers> <output> <clientJar> <targets> <radius> <views>");
            }
            Configuration configuration = new Configuration(new File(arguments[0]), arguments[1], Long.parseLong(arguments[2]),
                    Integer.parseInt(arguments[3]), Path.of(arguments[4]), Path.of(arguments[5]),
                    Arrays.stream(arguments[6].split(",")).map(String::trim).filter((String target) -> !target.isEmpty()).toList(),
                    Integer.parseInt(arguments[7]), Integer.parseInt(arguments[8]));
            if (!Files.isRegularFile(configuration.clientJar())) {
                throw new IllegalArgumentException("No client jar at " + configuration.clientJar());
            }
            return configuration;
        }
    }

    public static void main(String[] arguments) {
        int exitCode = EXIT_FAILED;
        try {
            exitCode = run(Configuration.parse(arguments)) ? 0 : EXIT_NOTHING_TO_SHOW;
        } catch (Throwable failure) {
            System.out.println(LOG_PREFIX + " FAIL");
            failure.printStackTrace(System.out);
        }
        System.exit(exitCode);
    }

    private static boolean run(Configuration configuration) throws Exception {
        StubPlatform.vanillaSolidity(true);
        Files.createDirectories(configuration.output());
        boolean complete = true;
        long started = System.nanoTime();
        try (RealPackProbeSupport.Workspace workspace = RealPackProbeSupport.openWorkspace(configuration.pack(), configuration.dimension(), LOG_PREFIX);
             CaveWorkers workers = new CaveWorkers(configuration.workers());
             CaveViewer viewer = new CaveViewer(configuration.clientJar(), configuration.output());
             RealPackProbeSupport.EngineSession session = workspace.openEngine(configuration.seed(), false, "seed " + configuration.seed())) {
            phase("open pack and engine", started);
            Engine engine = session.engine();
            CavePack pack = new CavePack(engine);
            CaveShapeCells shapes = new CaveShapeCells(engine);
            long choosing = System.nanoTime();
            List<CaveSite> sites = new ArrayList<>();
            CaveSites chooser = configuration.targets().stream().allMatch(CaveViewProbe::coordinates) ? null
                    : new CaveSites(engine, CaveMap.sample(engine, MAP, workers), pack, shapes);
            for (String target : configuration.targets()) {
                CaveSite site = site(target, pack, chooser, configuration.radius(), workers);
                if (site == null) {
                    System.out.println(LOG_PREFIX + " " + target + " does not appear on seed " + configuration.seed());
                    complete = false;
                } else {
                    System.out.println(LOG_PREFIX + " " + target + " at " + site.blockX() + ", " + site.blockZ() + " (" + site.origin() + ")");
                    sites.add(site);
                }
            }
            phase("choose " + sites.size() + " places", choosing);
            CaveGenerator generator = new CaveGenerator(engine, shapes, (IrisCave cave) -> configuration.targets().contains(cave.getLoadKey()));
            long planning = System.nanoTime();
            generator.planWater(sites, configuration.radius(), workers);
            phase("plan water", planning);
            List<CompletableFuture<CaveVolume>> volumes = new ArrayList<>();
            for (int index = 0; index < sites.size(); index++) {
                while (volumes.size() < Math.min(sites.size(), index + 1 + AHEAD)) {
                    volumes.add(generator.generate(sites.get(volumes.size()), configuration.radius(), workers));
                }
                CaveSite site = sites.get(index);
                long generating = System.nanoTime();
                CaveVolume volume = volumes.set(index, null).join();
                phase("generate " + site.target(), generating);
                long drawing = System.nanoTime();
                List<Path> files = viewer.draw(site.target().replaceAll("[^A-Za-z0-9.-]+", "_"), site.target() + "   seed " + configuration.seed(),
                        volume, generator.blocks(), target(site, volume, generator), configuration.views());
                phase("draw " + site.target(), drawing);
                files.forEach((Path file) -> System.out.println(LOG_PREFIX + "   " + file));
                if (files.isEmpty()) {
                    System.out.println(LOG_PREFIX + " " + site.target() + " has no place to stand at " + site.blockX() + ", " + site.blockZ());
                    complete = false;
                }
            }
            if (!viewer.unmodelled().isEmpty()) {
                System.out.println(LOG_PREFIX + " drawn as plain boxes: " + viewer.unmodelled());
            }
        }
        phase("whole run", started);
        return complete;
    }

    private static boolean coordinates(String target) {
        return target.matches("-?\\d+:(-?\\d+:)?-?\\d+");
    }

    private static CaveSite site(String target, CavePack pack, CaveSites chooser, int radius, CaveWorkers workers) throws Exception {
        if (coordinates(target)) {
            String[] parts = target.split(":");
            return new CaveSite(target, "coordinates", Integer.parseInt(parts[0]) >> 4, Integer.parseInt(parts[parts.length - 1]) >> 4,
                    parts.length == 3 ? Integer.valueOf(parts[1]) : null);
        }
        int reach = radius << 4;
        if (pack.shapes().contains(target)) {
            return chooser.shape(target, reach, workers);
        }
        return chooser.read(() -> chooser.biome(target, 1, reach)).stream().findFirst().orElse(null);
    }

    /** Which carved cells of the volume belong to the target. */
    private static IntPredicate target(CaveSite site, CaveVolume volume, CaveGenerator generator) {
        if (site.origin().equals("coordinates")) {
            int layer = volume.width() * volume.width();
            int middleX = site.blockX() - volume.originX();
            int middleZ = site.blockZ() - volume.originZ();
            return (int index) -> volume.source(index) != 0 && Math.abs(index % volume.width() - middleX) <= COORDINATE_REACH
                    && Math.abs(index / volume.width() % volume.width() - middleZ) <= COORDINATE_REACH
                    && (site.worldY() == null || Math.abs(index / layer + volume.minY() - site.worldY()) <= COORDINATE_REACH);
        }
        if (site.origin().equals("shape")) {
            int shape = generator.sources().id(site.target());
            return (int index) -> volume.source(index) == shape;
        }
        int biome = generator.biomes().id(site.target());
        if (site.origin().startsWith(CaveGenerator.ROOM)) {
            int room = generator.sources().id(site.origin());
            return (int index) -> volume.source(index) == room && volume.biome(index) == biome;
        }
        return (int index) -> volume.source(index) != 0 && volume.biome(index) == biome;
    }

    private static void phase(String name, long started) {
        System.out.printf(Locale.ROOT, "%s %s: %.1f s%n", LOG_PREFIX, name, (System.nanoTime() - started) / 1.0E9D);
    }
}
