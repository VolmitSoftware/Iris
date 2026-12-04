package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.hydrology.underground.Grotto;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.Reach;

import java.util.List;
import java.util.Objects;

public record WindowPlan(WindowKey key, List<Reach> reaches, List<Pond> ponds, List<Grotto> grottos) {
    public WindowPlan {
        Objects.requireNonNull(key, "key");
        reaches = List.copyOf(reaches);
        ponds = List.copyOf(ponds);
        grottos = List.copyOf(grottos);
    }

    public long retainedBytes() {
        long bytes = HeapBytes.object(HeapBytes.references(4L)) + HeapBytes.object(2L * Integer.BYTES)
                + HeapBytes.list(reaches.size()) + HeapBytes.list(ponds.size()) + HeapBytes.list(grottos.size());
        for (Reach reach : reaches) {
            bytes += reach.retainedBytes();
        }
        for (Pond pond : ponds) {
            bytes += pond.retainedBytes();
        }
        for (Grotto grotto : grottos) {
            bytes += grotto.retainedBytes();
        }
        return bytes;
    }

    public WindowPlan(WindowKey key, List<Reach> reaches, List<Pond> ponds) {
        this(key, reaches, ponds, List.of());
    }
}
