package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.hydrology.raster.ReachIndex;

import java.util.Objects;

public record IndexedWindow(WindowPlan plan, ReachIndex index) {
    public IndexedWindow {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(index, "index");
    }

    public long retainedBytes() {
        return HeapBytes.object(HeapBytes.references(2L)) + plan.retainedBytes() + index.retainedBytes();
    }
}
