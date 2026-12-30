package art.arcane.iris.generation.procedural.part;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import static art.arcane.iris.generation.procedural.part.PartCanvas.*;

/** Snapshot of the highest occupied block in each column, in object coordinates. */
final class SkyColumns {
    private final Long2IntOpenHashMap tops = new Long2IntOpenHashMap();

    SkyColumns(PartCanvas canvas) {
        canvas.sample(canvas.cells().size());
        tops.defaultReturnValue(Integer.MIN_VALUE);
        for (long at : canvas.cells().keySet()) {
            long column = key(x(at), 0, z(at));
            if (y(at) > tops.get(column)) tops.put(column, y(at));
        }
    }

    boolean lit(int x, int y, int z) {
        return y >= tops.get(key(x, 0, z));
    }
}
