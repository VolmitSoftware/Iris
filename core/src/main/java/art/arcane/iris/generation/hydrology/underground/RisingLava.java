package art.arcane.iris.generation.hydrology.underground;

import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.BitSet;

/** Fills a hollow from its deepest block, one layer after the other, and remembers in which layer each block goes under. */
final class RisingLava {
    private final DeepCaves caves;
    private final int bottom;
    private final IntArrayList blocks = new IntArrayList();
    private final IntArrayList ends = new IntArrayList();
    private final IntArrayList surfaces = new IntArrayList();
    private final IntArrayList floors = new IntArrayList();

    private RisingLava(DeepCaves caves, int deepest) {
        this.caves = caves;
        this.bottom = caves.y(deepest);
    }

    /** @param most the fill ends in the layer before it takes more blocks than this */
    static RisingLava in(DeepCaves caves, int deepest, int highest, int most) {
        RisingLava lava = new RisingLava(caves, deepest);
        lava.fill(deepest, highest, most);
        return lava;
    }

    private void fill(int deepest, int highest, int most) {
        IntArrayList[] waiting = new IntArrayList[highest - bottom + 1];
        BitSet seen = new BitSet();
        waiting[0] = IntArrayList.of(deepest);
        seen.set(deepest);
        for (int level = bottom; level <= highest; level++) {
            IntArrayList stack = waiting[level - bottom];
            int surface = 0;
            int floor = 0;
            while (stack != null && !stack.isEmpty()) {
                int index = stack.popInt();
                int y = caves.y(index);
                blocks.add(index);
                if (y == level) {
                    surface++;
                    if (caves.solid(index - caves.layer)) {
                        floor++;
                    }
                }
                for (int side = 0; side < 6; side++) {
                    int next = index + (side < 4 ? caves.side(side) : side == 4 ? caves.layer : -caves.layer);
                    int height = side < 4 ? y : side == 4 ? y + 1 : y - 1;
                    if (height > highest || !caves.open(next) || seen.get(next)) {
                        continue;
                    }
                    seen.set(next);
                    if (height <= level) {
                        stack.add(next);
                    } else {
                        if (waiting[height - bottom] == null) {
                            waiting[height - bottom] = new IntArrayList();
                        }
                        waiting[height - bottom].add(next);
                    }
                }
            }
            if (blocks.size() > most) {
                return;
            }
            ends.add(blocks.size());
            surfaces.add(surface);
            floors.add(floor);
        }
    }

    int bottom() {
        return bottom;
    }

    int highest() {
        return bottom + ends.size() - 1;
    }

    int surface(int level) {
        return surfaces.getInt(level - bottom);
    }

    /** Dry floor that the lava would cover if it rose from here by up to two blocks, where one can stand beside it. */
    int banks(int level) {
        int banks = 0;
        for (int above = level + 1; above <= Math.min(level + 2, highest()); above++) {
            banks += floors.getInt(above - bottom);
        }
        return banks;
    }

    /** The blocks under a surface at this level. */
    IntArrayList blocks(int level) {
        return new IntArrayList(blocks.subList(0, ends.getInt(level - bottom)));
    }
}
