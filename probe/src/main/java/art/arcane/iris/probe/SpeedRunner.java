package art.arcane.iris.probe;

import art.arcane.iris.generation.chunk.SectionBuffer;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.mantle.ChunkArea;
import art.arcane.iris.generation.mantle.DistantInvocation;
import art.arcane.iris.generation.mantle.MantleComponent;
import art.arcane.iris.generation.mantle.MantlePass;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.generation.runtime.GenerationMeter.Chunk;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.WrongEngineBroException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

/** Generates the sites of a speed test in a fresh engine. */
final class SpeedRunner {
    private final int workers;
    private final Runnable generated;

    /** @param generated is told of every finished chunk */
    SpeedRunner(int workers, Runnable generated) {
        this.workers = workers;
        this.generated = generated;
    }

    /**
     * One worker takes one site at a time, so that they do not wait for each other.
     *
     * @param planned the round whose water plans the world of this one has, null for none
     */
    SpeedRound round(Engine engine, List<SpeedSite> sites, SpeedRound planned) throws InterruptedException, ExecutionException {
        planWater(engine, sites);
        AtomicBoolean failed = new AtomicBoolean();
        try (ExecutorService pool = Executors.newFixedThreadPool(workers, Thread.ofPlatform().name("Iris Speed Test ", 1).factory())) {
            List<Future<?>> running = new ArrayList<>(sites.size());
            for (SpeedSite site : sites) {
                running.add(pool.submit(() -> {
                    try {
                        generate(engine, site, failed);
                        return null;
                    } catch (Throwable failure) {
                        failed.set(true);
                        throw failure;
                    }
                }));
            }
            for (Future<?> site : running) {
                site.get();
            }
        }
        GenerationMeter.Reading reading = GenerationMeter.read();
        Map<Chunk, ChunkArea> structures = structures(engine, sites);
        GenerationMeter.read();
        return new SpeedRound(reading, sites, structures, planned);
    }

    private static void planWater(Engine engine, List<SpeedSite> sites) {
        HydrologyRuntime water = engine.getComplex().getHydrologyRuntime();
        if (water.enabled()) {
            CompletableFuture.allOf(sites.stream().map(site -> water.prepareWindowsAround(site.chunkX(), site.chunkZ(),
                    site.chunkX() + site.side() - 1, site.chunkZ() + site.side() - 1, 1)).toArray(CompletableFuture<?>[]::new)).join();
        }
    }

    private void generate(Engine engine, SpeedSite site, AtomicBoolean failed) throws WrongEngineBroException {
        int height = engine.getTarget().getHeight();
        for (Chunk chunk : site.chunks(0)) {
            if (failed.get()) {
                return;
            }
            try (GenerationMeter.Section ignored = GenerationMeter.stage(GenerationMeter.Stage.OTHER, chunk.x(), chunk.z())) {
                engine.generate(chunk.x() << 4, chunk.z() << 4, new SectionBuffer(height), new StudioRegion.Unread<>(height), false);
            }
            generated.run();
        }
    }

    /** What the structures that touch the sites touch in all. */
    private static Map<Chunk, ChunkArea> structures(Engine engine, List<SpeedSite> sites) {
        Map<Chunk, ChunkArea> starts = new HashMap<>();
        for (MantlePass pass : engine.getMantle().getComponents()) {
            for (MantleComponent component : pass.components()) {
                if (component.getStage() == GenerationMeter.Stage.STRUCTURES && engine.getMantle().shouldGenerateComponent(component)) {
                    for (SpeedSite site : sites) {
                        for (Chunk chunk : site.chunks(0)) {
                            for (DistantInvocation start : component.getDistantInvocations(chunk.x(), chunk.z())) {
                                starts.put(new Chunk(start.chunkX(), start.chunkZ()), start.touches());
                            }
                        }
                    }
                }
            }
        }
        return starts;
    }

    /** How much of the chunk each biome covers. */
    static Map<String, Double> biomes(Engine engine, Chunk chunk) {
        IrisComplex complex = engine.getComplex();
        return shares(chunk, (x, z) -> complex.getTrueBiomeStream().get(x, z).getLoadKey());
    }

    static Map<String, Double> regions(Engine engine, Chunk chunk) {
        IrisComplex complex = engine.getComplex();
        return shares(chunk, (x, z) -> complex.getRegionStream().get(x, z).getLoadKey());
    }

    private static Map<String, Double> shares(Chunk chunk, ColumnName name) {
        Map<String, Double> shares = new HashMap<>();
        for (int x = 2; x < 16; x += 4) {
            for (int z = 2; z < 16; z += 4) {
                shares.merge(name.at((chunk.x() << 4) + x, (chunk.z() << 4) + z), 1.0 / 16.0, Double::sum);
            }
        }
        return shares;
    }

    @FunctionalInterface
    private interface ColumnName {
        String at(double x, double z);
    }
}
