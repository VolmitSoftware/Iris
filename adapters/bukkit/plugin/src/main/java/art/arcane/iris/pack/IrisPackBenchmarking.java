package art.arcane.iris.pack;

import art.arcane.iris.world.IrisCreator;
import art.arcane.iris.world.IrisToolbelt;


import art.arcane.iris.world.IrisWorldStorage;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.world.WorldCreationServices;
import art.arcane.iris.world.lifecycle.WorldLifecycleService;
import art.arcane.iris.world.pregen.PregenTask;
import art.arcane.iris.world.pregen.PregenBenchmark;
import art.arcane.iris.world.pregen.PregenBenchmarkSession;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.platform.generation.PlatformChunkGenerator;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.bukkit.WorldIdentity;
import art.arcane.volmlib.util.exceptions.IrisException;
import art.arcane.volmlib.util.format.Form;
import art.arcane.volmlib.util.io.IO;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;
import org.bukkit.World;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;


public final class IrisPackBenchmarking implements PregenBenchmark {
    private final WorldCreationServices worldCreation;
    private final PrecisionStopwatch stopwatch = new PrecisionStopwatch();
    private final IrisDimension dimension;
    private final int radius;
    private final boolean gui;

    public IrisPackBenchmarking(IrisDimension dimension, int radius, boolean gui, WorldCreationServices worldCreation) {
        this.worldCreation = worldCreation;
        this.dimension = dimension;
        this.radius = radius;
        this.gui = gui;
        runBenchmark();
    }

    private void runBenchmark() {
        Thread.ofVirtual()
                .name("PackBenchmarking")
                .start(() -> {
                    IrisLogging.info("Setting up benchmark environment ");
                    IrisToolbelt.applyPregenPerformanceProfile();
                    IO.delete(IrisWorldStorage.dimensionRoot("benchmark"));
                    createBenchmark();
                    while (!IrisToolbelt.isIrisWorld(benchmarkWorld())) {
                        Scheduler.sleep(1000);
                        IrisLogging.debug("Iris PackBenchmark: Waiting...");
                    }
                    IrisLogging.info("Starting Benchmark!");
                    stopwatch.begin();
                    startBenchmark();
                });

    }

    @Override
    public void finishedBenchmark(KList<Integer> cps, double overallCps) {
        try {
            String time = Form.duration((long) stopwatch.getMilliseconds());
            World benchmarkWorld = benchmarkWorld();
            if (benchmarkWorld == null) {
                throw new IllegalStateException("Benchmark world is not loaded.");
            }
            Engine engine = IrisToolbelt.access(benchmarkWorld).getEngine();
            IrisLogging.info("-----------------");
            IrisLogging.info("Results:");
            IrisLogging.info("- Total time: " + time);
            IrisLogging.info("- Average CPS: " + overallCps);
            IrisLogging.info("  - Median CPS: " + calculateMedian(cps));
            IrisLogging.info("  - Highest CPS: " + findHighest(cps));
            IrisLogging.info("  - Lowest CPS: " + findLowest(cps));
            IrisLogging.info("-----------------");
            IrisLogging.info("Creating a report..");
            File results = IrisPlatforms.get().dataFile("packbenchmarks", dimension.getName() + " " + LocalDateTime.now(Clock.systemDefaultZone()).toString().replace(':', '-') + ".txt");
            KMap<String, Double> metrics = engine.getMetrics().pull();
            try (FileWriter writer = new FileWriter(results)) {
                writer.write("-----------------\n");
                writer.write("Results:\n");
                writer.write("Dimension: " + dimension.getName() + "\n");
                writer.write("- Date of Benchmark: " + LocalDateTime.now(Clock.systemDefaultZone()) + "\n");
                writer.write("\n");
                writer.write("Metrics");
                for (String m : metrics.k()) {
                    double i = metrics.get(m);
                    writer.write("- " + m + ": " + i);
                }
                writer.write("- " + metrics);
                writer.write("Benchmark: " + LocalDateTime.now(Clock.systemDefaultZone()) + "\n");
                writer.write("- Total time: " + time + "\n");
                writer.write("- Average CPS: " + overallCps + "\n");
                writer.write("  - Median CPS: " + calculateMedian(cps) + "\n");
                writer.write("  - Highest CPS: " + findHighest(cps) + "\n");
                writer.write("  - Lowest CPS: " + findLowest(cps) + "\n");
                writer.write("-----------------\n");
                IrisLogging.debug("Finished generating an Iris pack benchmark report.");
            } catch (IOException e) {
                IrisLogging.reportError("Failed to write the Iris pack benchmark report.", e);
            }

            Scheduler.supplyOnServerThread(() -> {
                World world = benchmarkWorld();
                if (world == null) {
                    return null;
                }
                IrisToolbelt.evacuate(world);
                return world;
            }).thenCompose(world -> {
                if (world == null) {
                    return CompletableFuture.completedFuture(false);
                }
                PlatformChunkGenerator generator = IrisToolbelt.access(world);
                CompletableFuture<Void> closeFuture = generator == null
                        ? CompletableFuture.completedFuture(null)
                        : generator.closeAsync();
                return closeFuture.thenCompose(unused -> WorldLifecycleService.get().unloadAsync(world, true));
            }).whenComplete((unloaded, throwable) -> {
                if (throwable != null) {
                    IrisLogging.reportError("Failed to close the benchmark world.", throwable);
                } else if (!Boolean.TRUE.equals(unloaded)) {
                    IrisLogging.error("Failed to unload the benchmark world.");
                }
            });

            stopwatch.end();
        } catch (Exception e) {
            IrisLogging.reportError("Iris pack benchmarking failed.", e);
        }
    }

    private void createBenchmark() {
        try {
            new IrisCreator(worldCreation)
                    .dimension(dimension.getLoadKey())
                    .name("benchmark")
                    .seed(1337)
                    .studio(false)
                    .benchmark(true)
                    .create();
        } catch (IrisException e) {
            throw new RuntimeException(e);
        }
    }

    private void startBenchmark() {
        PregenBenchmarkSession.run(this, () -> IrisToolbelt.pregenerate(PregenTask
                .builder()
                .gui(gui)
                .radiusX(radius)
                .radiusZ(radius)
                .build(), benchmarkWorld()
        ));
    }

    private static World benchmarkWorld() {
        return WorldIdentity.resolve(IrisWorldStorage.keyFromName("benchmark")).orElse(null);
    }

    private double calculateMedian(KList<Integer> list) {
        if (list.isEmpty()) {
            return 0D;
        }
        KList<Integer> sorted = new KList<>(list);
        Collections.sort(sorted);
        int middle = sorted.size() / 2;

        if (sorted.size() % 2 == 1) {
            return sorted.get(middle);
        } else {
            return (sorted.get(middle - 1) + sorted.get(middle)) / 2.0;
        }
    }

    private int findLowest(KList<Integer> list) {
        return list.isEmpty() ? 0 : Collections.min(list);
    }

    private int findHighest(KList<Integer> list) {
        return list.isEmpty() ? 0 : Collections.max(list);
    }
}
