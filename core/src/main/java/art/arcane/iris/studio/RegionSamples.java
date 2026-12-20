package art.arcane.iris.studio;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/** Samples the active pack at chunk centers, independently of saved chunk history. */
public final class RegionSamples {
    private final ProceduralStream<IrisRegion> regions;
    private final Map<String, LongAdder> counts = new ConcurrentHashMap<>();
    private final Map<String, Long> weights = new TreeMap<>();
    private final long totalWeight;

    public RegionSamples(Engine engine) {
        regions = engine.getComplex().getRegionStream();
        if (engine.getDimension().hasWeightedRegions()) {
            List<Weighted<IrisRegion>> entries = engine.getDimension().getWeightedRegions(engine.getData());
            for (Weighted<IrisRegion> entry : entries) {
                weights.merge(entry.value().getLoadKey(), (long) entry.weight(), Long::sum);
            }
            totalWeight = Weighted.totalWeight(entries);
            weights.keySet().forEach(key -> counts.put(key, new LongAdder()));
        } else {
            totalWeight = 0;
            engine.getComplex().noisePickedRegions().forEach(region -> counts.put(region.getLoadKey(), new LongAdder()));
        }
    }

    public void sample(int chunkX, int chunkZ) {
        IrisRegion region = regions.get((chunkX << 4) + 8, (chunkZ << 4) + 8);
        counts.computeIfAbsent(region.getLoadKey(), ignored -> new LongAdder()).increment();
    }

    public List<Row> rows(int expected) {
        long actual = counts.values().stream().mapToLong(LongAdder::sum).sum();
        if (actual != expected) {
            throw new IllegalStateException("Region samples completed " + actual + " of " + expected);
        }
        return new TreeMap<>(counts).entrySet().stream().map(entry -> {
            long weight = weights.getOrDefault(entry.getKey(), 0L);
            return new Row(entry.getKey(), weight, totalWeight == 0 ? 0 : 100D * weight / totalWeight,
                    100D * entry.getValue().sum() / expected);
        }).toList();
    }

    public boolean weighted() {
        return totalWeight > 0;
    }

    public record Row(String key, long weight, double bandPercent, double observedPercent) {}
}
