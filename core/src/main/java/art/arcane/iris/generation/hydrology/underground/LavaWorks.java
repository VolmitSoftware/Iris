package art.arcane.iris.generation.hydrology.underground;

import it.unimi.dsi.fastutil.ints.IntArrayList;

/** Puts lava into the caves so that it stays there: every source is walled in, and lava only leaves one over a fall. */
final class LavaWorks {
    private static final int HIGHEST_FALL = 24;
    private static final int HIGHEST_LEVEE = 3;

    private final DeepCaves caves;

    LavaWorks(DeepCaves caves) {
        this.caves = caves;
    }

    /** Sinks a source into the block under a floor. */
    boolean dig(int index) {
        if (caves.at(index) == DeepCaves.SOURCE) {
            return true;
        }
        if (!caves.solid(index) || index < 2 * caves.layer || !caves.roomy(caves.x(index), caves.z(index))) {
            return false;
        }
        caves.set(index, DeepCaves.SOURCE);
        return true;
    }

    /** Fills the dip around a block up to its height, unless that takes more than {@code most} blocks. */
    boolean pond(int start, int most) {
        if (!caves.open(start)) {
            return caves.at(start) == DeepCaves.SOURCE;
        }
        int level = caves.y(start);
        IntArrayList queue = IntArrayList.of(start);
        caves.set(start, DeepCaves.SOURCE);
        for (int next = 0; next < queue.size(); next++) {
            int index = queue.getInt(next);
            for (int side = 0; side < 6; side++) {
                int beside = index + (side < 4 ? caves.side(side) : side == 4 ? caves.layer : -caves.layer);
                if (caves.y(beside) > level || caves.solid(beside) || caves.at(beside) == DeepCaves.SOURCE || caves.flowing(beside)) {
                    continue;
                }
                if (caves.at(beside) == DeepCaves.FOREIGN || queue.size() >= most) {
                    return false;
                }
                caves.set(beside, DeepCaves.SOURCE);
                queue.add(beside);
            }
        }
        return true;
    }

    /** Lets lava fall from {@code top}, which lies beside a source, down to the source it lands on. */
    boolean pour(int top) {
        int landing = top;
        while (caves.open(landing) && top - landing < HIGHEST_FALL * caves.layer) {
            landing -= caves.layer;
        }
        if (landing == top) {
            return caves.flowing(top) || caves.at(top) == DeepCaves.SOURCE;
        }
        if (caves.at(landing) == DeepCaves.LIP) {
            caves.set(landing, DeepCaves.FALL);
        } else if (caves.at(landing) != DeepCaves.SOURCE && caves.at(landing) != DeepCaves.FALL) {
            return false;
        }
        for (int index = landing + caves.layer; index < top; index += caves.layer) {
            caves.set(index, DeepCaves.FALL);
        }
        caves.set(top, caves.flowing(top + caves.layer) ? DeepCaves.FALL : DeepCaves.LIP);
        return true;
    }

    /** Walls in every source put down since {@code saved}. False where one would run off into the cave. */
    boolean contain(int saved) {
        for (int number = saved; number < caves.saved(); number++) {
            int index = caves.changed(number);
            if (caves.at(index) != DeepCaves.SOURCE) {
                continue;
            }
            int under = index - caves.layer;
            if (caves.open(under)) {
                caves.set(under, DeepCaves.BLOCK);
            } else if (caves.at(under) == DeepCaves.FOREIGN || caves.flowing(under)) {
                return false;
            }
            for (int side = 0; side < 4; side++) {
                int beside = index + caves.side(side);
                if (caves.at(beside) == DeepCaves.FOREIGN || caves.open(beside) && !hold(beside)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Lets lava fall onto lava under this block, or builds the rock under it up to a bank. */
    private boolean hold(int index) {
        int ground = index;
        while (caves.open(ground) && index - ground < HIGHEST_FALL * caves.layer) {
            ground -= caves.layer;
        }
        if (caves.at(ground) == DeepCaves.SOURCE || caves.flowing(ground)) {
            return pour(index);
        }
        if (!caves.solid(ground) || index - ground > HIGHEST_LEVEE * caves.layer) {
            return false;
        }
        for (int block = ground + caves.layer; block <= index; block += caves.layer) {
            caves.set(block, DeepCaves.BLOCK);
        }
        return true;
    }

    /** Opens a crack in the wall on one side of a block, with lava in it that falls from there. */
    boolean crack(int lip, int side, boolean tall) {
        int step = caves.side(side);
        int mouth = lip + step;
        int back = mouth + step;
        int across = caves.side(side + 1 & 3);
        if (caves.y(lip) + 4 >= caves.height || !caves.open(lip) || !caves.open(lip + caves.layer) || caves.at(mouth) != DeepCaves.ROCK || caves.at(back) != DeepCaves.ROCK
                || !caves.solid(back + step) || !caves.roomy(caves.x(back), caves.z(back)) || !walled(mouth, across) || !walled(back, across)) {
            return false;
        }
        int saved = caves.saved();
        caves.set(mouth, DeepCaves.SOURCE);
        caves.set(back, DeepCaves.SOURCE);
        if (!pour(lip)) {
            caves.restore(saved);
            return false;
        }
        int above = mouth + caves.layer;
        for (int height = 0; height < (tall ? 2 : 1) && caves.at(above) == DeepCaves.ROCK && dry(above); height++) {
            caves.set(above, DeepCaves.CLEARED);
            above += caves.layer;
        }
        return true;
    }

    private boolean walled(int index, int across) {
        return caves.solid(index - caves.layer) && held(index + across) && held(index - across);
    }

    private boolean held(int index) {
        return caves.solid(index) || caves.at(index) == DeepCaves.SOURCE;
    }

    /** Whether opening this block lets no lava out. */
    private boolean dry(int index) {
        for (int side = 0; side < 4; side++) {
            if (!caves.solid(index + caves.side(side)) && !caves.open(index + caves.side(side))) {
                return false;
            }
        }
        return caves.solid(index + caves.layer) || caves.open(index + caves.layer);
    }
}
