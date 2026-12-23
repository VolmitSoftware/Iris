package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.mantle.MantleWriter;
import art.arcane.volmlib.util.matter.slices.UpdateMatter;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.List;

/** Cave cells of one planned feature, published to the mantle chunk by chunk. */
final class CaveCells {
    private final LongArrayList positions = new LongArrayList();
    private final List<HydrologyCaveCell> cells = new ArrayList<>();
    private final LongOpenHashSet chunks = new LongOpenHashSet();

    void add(int x, int y, int z, HydrologyCaveCell cell) {
        add(CavePos.pack(x, y, z), cell);
    }

    void add(long position, HydrologyCaveCell cell) {
        positions.add(position);
        cells.add(cell);
        chunks.add(chunk(position));
    }

    void flush(MantleWriter writer) {
        for (long chunk : chunks) {
            writer.withChunkFence((int) (chunk >> 32), (int) chunk, () -> {
                for (int index = 0; index < cells.size(); index++) {
                    long position = positions.getLong(index);
                    if (chunk(position) == chunk) {
                        put(writer, CavePos.x(position), CavePos.y(position), CavePos.z(position), cells.get(index));
                    }
                }
            });
        }
    }

    /** Writes one cell unless a stronger claim holds it. Call inside the fence of the cell's chunk. */
    static void put(MantleWriter writer, int x, int y, int z, HydrologyCaveCell cell) {
        HydrologyCaveCell existing = writer.getDataIfPresent(x, y, z, HydrologyCaveCell.class);
        if (!cell.replaces(existing)) {
            return;
        }
        writer.setData(x, y, z, cell);
        if (cell.action() == HydrologyCaveAction.SPRING_SOURCE) {
            writer.setData(x, y, z, UpdateMatter.ON);
        } else if (existing != null && existing.action() == HydrologyCaveAction.SPRING_SOURCE) {
            writer.setData(x, y, z, UpdateMatter.OFF);
        }
    }

    private static long chunk(long position) {
        return ((long) (CavePos.x(position) >> 4) << 32) | (CavePos.z(position) >> 4) & 0xffffffffL;
    }
}
