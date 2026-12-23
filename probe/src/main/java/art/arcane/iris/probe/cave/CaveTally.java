package art.arcane.iris.probe.cave;

import java.util.Map;
import java.util.TreeMap;

/** What was measured in the cells of one biome. */
public final class CaveTally {
    private final CaveLengths headroom = new CaveLengths();
    private final CaveLengths spans = new CaveLengths();
    private final CaveCounter floors = new CaveCounter();
    private final CaveCounter walls = new CaveCounter();
    private final CaveCounter ceilings = new CaveCounter();
    private final CaveCounter inside = new CaveCounter();
    private final Map<Integer, Long> sources = new TreeMap<>();
    private final Map<String, Integer> lights = new TreeMap<>();
    private final long[] filled = new long[CaveBlocks.Kind.values().length];
    private long cells;
    private long clippedSpans;

    void cell() {
        cells++;
    }

    void carved(CaveBlocks.Block block, int source) {
        filled[block.kind().ordinal()]++;
        sources.merge(source, 1L, Long::sum);
        if (block.kind() != CaveBlocks.Kind.AIR) {
            inside.add(block.id(), 1L);
        }
        light(block);
    }

    void light(CaveBlocks.Block block) {
        if (block.light() > 0) {
            lights.merge(block.name(), block.light(), Math::max);
        }
    }

    void span(int length, boolean clipped) {
        spans.add(length);
        clippedSpans += clipped ? 1L : 0L;
    }

    public void merge(CaveTally other) {
        headroom.merge(other.headroom);
        spans.merge(other.spans);
        floors.merge(other.floors);
        walls.merge(other.walls);
        ceilings.merge(other.ceilings);
        inside.merge(other.inside);
        other.sources.forEach((Integer source, Long count) -> sources.merge(source, count, Long::sum));
        other.lights.forEach((String block, Integer level) -> lights.merge(block, level, Math::max));
        for (int kind = 0; kind < filled.length; kind++) {
            filled[kind] += other.filled[kind];
        }
        cells += other.cells;
        clippedSpans += other.clippedSpans;
    }

    /** Cells below the surface, solid or not. */
    public long cells() {
        return cells;
    }

    public long carved() {
        long carved = 0L;
        for (long count : filled) {
            carved += count;
        }
        return carved;
    }

    public long open() {
        return filled(CaveBlocks.Kind.AIR) + filled(CaveBlocks.Kind.DECOR);
    }

    /** Carved cells that ended up holding this kind of block. */
    public long filled(CaveBlocks.Kind kind) {
        return filled[kind.ordinal()];
    }

    public CaveLengths headroom() {
        return headroom;
    }

    public CaveLengths spans() {
        return spans;
    }

    /** Spans that run off the generated area, which are at least as long as recorded. */
    public long clippedSpans() {
        return clippedSpans;
    }

    public CaveCounter floors() {
        return floors;
    }

    public CaveCounter walls() {
        return walls;
    }

    public CaveCounter ceilings() {
        return ceilings;
    }

    public CaveCounter inside() {
        return inside;
    }

    public Map<Integer, Long> sources() {
        return sources;
    }

    /** Glowing blocks in or around the open cells with their light level. */
    public Map<String, Integer> lights() {
        return lights;
    }
}
