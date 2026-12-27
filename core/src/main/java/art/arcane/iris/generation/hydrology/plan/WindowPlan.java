package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.hydrology.underground.WaterCave;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.Reach;

import java.util.List;
import java.util.Objects;

public record WindowPlan(WindowKey key, List<Reach> reaches, List<Pond> ponds, List<WaterCave> caves, OnwardCourses onward) {
    public WindowPlan {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(onward, "onward");
        reaches = List.copyOf(reaches);
        ponds = List.copyOf(ponds);
        caves = List.copyOf(caves);
    }

    public long retainedBytes() {
        long bytes = HeapBytes.object(HeapBytes.references(5L)) + HeapBytes.object(2L * Integer.BYTES)
                + HeapBytes.list(reaches.size()) + HeapBytes.list(ponds.size()) + HeapBytes.list(caves.size());
        for (Reach reach : reaches) {
            bytes += reach.retainedBytes();
        }
        for (Pond pond : ponds) {
            bytes += pond.retainedBytes();
        }
        for (WaterCave cave : caves) {
            bytes += cave.retainedBytes();
        }
        return bytes + onward.retainedBytes();
    }

    public WindowPlan(WindowKey key, List<Reach> reaches, List<Pond> ponds) {
        this(key, reaches, ponds, List.of(), OnwardCourses.NONE);
    }
}
