package art.arcane.iris.generation.locator;

import art.arcane.iris.generation.cave.CaveHost;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.mantle.CaveProbe;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.volmlib.util.math.Position2;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Sample nearby chunks first, then survey progressively wider rings for distant host biomes. */
final class NamedCaveSearch {
    private final IrisCave design;
    private volatile CaveProbe.Match match;

    NamedCaveSearch(IrisCave design) {
        this.design = design;
    }

    CaveProbe.Match match() {
        return match;
    }

    private boolean hosts(CaveHost host) {
        if (host == null) return false;
        var bindings = host.getCaveBindings();
        if (design.noise() != null) return design.noise() == bindings.noise();
        return host.getCaveMode() != CaveHost.Mode.DISABLE
                && bindings.shapes().stream().anyMatch(cave -> cave == design);
    }

    CompletableFuture<Position2> find(Engine engine, Position2 origin, long deadline, Consumer<Integer> checks, CaveRange range) {
        CompletableFuture<Position2> result = new CompletableFuture<>();
        CompletableFuture.runAsync(() -> {
            try (var lease = engine.acquireGenerationLease("named_cave_locator");
                 var ignored = IrisContext.open(engine, lease.sessionId(), null)) {
                var dimension = engine.getDimension();
                boolean global = hosts(dimension) || dimension.getCarving().stream()
                        .anyMatch(entry -> entry.isEnabled() && hosts(entry.getRealBiome(engine.getData())));
                var probe = new CaveProbe(engine, design);
                int checked = 0;
                for (int radius = 0; radius <= (range == null ? 2048 : range.chunkRadius()); ) {
                    int stride = radius < 4 ? 1 : radius < 32 ? 4 : 8;
                    int ring = radius / stride;
                    for (int i = 0; i < Math.max(1, ring * 8); i++) {
                        if (result.isDone() || engine.isClosing() || System.nanoTime() >= deadline
                                || Thread.currentThread().isInterrupted()) {
                            result.complete(null);
                            return;
                        }
                        Position2 chunk = HintedLocator.ringPosition(origin, ring, stride, i);
                        if (chunk == null) continue;
                        checks.accept(++checked);
                        int x = (chunk.getX() << 4) + 8, z = (chunk.getZ() << 4) + 8;
                        // Designs describe active generation only. Avoid requesting saved data for owned chunks.
                        if (!GenerationLocatorPolicy.allowsActivePrediction(engine, chunk)) continue;
                        if (!global && !hosts(engine.getComplex().getRegionStream().get(x, z))
                                && !hosts(engine.getComplex().getCaveBiomeStream().get(x, z))
                                && !hosts(engine.getComplex().getNaturalTrueBiomeStream().get(x, z))) continue;
                        match = GenerationLocatorPolicy.evaluateValueScoped(engine, chunk,
                                () -> probe.sample(engine, lease.sessionId(), chunk.getX(), chunk.getZ()));
                        if (match != null && (range == null || range.contains(match.position()))) {
                            result.complete(chunk);
                            return;
                        }
                    }
                    radius += stride;
                }
                result.complete(null);
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        return result;
    }
}
