package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.Reach;

import java.util.List;
import java.util.Objects;

public record RegionPlan(RegionKey key, List<Reach> majorReaches, List<Pond> lakes) {
    public RegionPlan {
        Objects.requireNonNull(key, "key");
        majorReaches = List.copyOf(majorReaches);
        lakes = List.copyOf(lakes);
    }

    public long retainedBytes() {
        long bytes = HeapBytes.object(HeapBytes.references(3L)) + HeapBytes.object(2L * Integer.BYTES)
                + HeapBytes.list(majorReaches.size()) + HeapBytes.list(lakes.size());
        for (Reach reach : majorReaches) {
            bytes += reach.retainedBytes();
        }
        for (Pond lake : lakes) {
            bytes += lake.retainedBytes();
        }
        return bytes;
    }
}
