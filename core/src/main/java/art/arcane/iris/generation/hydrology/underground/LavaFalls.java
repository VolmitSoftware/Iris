package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Lets lava fall out of cracks in the cave walls, onto a lake or onto the start of a stream. */
final class LavaFalls {
    private static final int LOWEST = 5;
    private static final int HIGHEST = 17;
    private static final int APART = 13;
    private static final int TRIES = 60;
    private static final int VIEW = 5;
    /** Blocks that a fall may be wider than one. */
    private static final int WIDEST = 5;
    private static final int[] LEVELS = {0, -1, 1, -2, 2};
    private static final int[] BAYS = {0, 1, -1};
    private static final long SALT_SPOT = 0x4c53504f54L;
    private static final long SALT_LIP = 0x4c4c4950L;

    private record Spot(int index, int side, int height, double worth) {
    }

    private final DeepCaves caves;
    private final LavaWorks works;
    private final long seed;

    LavaFalls(DeepCaves caves, LavaWorks works, long seed) {
        this.caves = caves;
        this.works = works;
        this.seed = seed;
    }

    /** @param lake the blocks of the lake under a surface at {@code level} */
    void ontoLake(IntArrayList lake, int level, int count) {
        if (count <= 0) {
            return;
        }
        List<Spot> spots = new ArrayList<>();
        for (int index : lake) {
            if (caves.y(index) == level) {
                for (int side = 0; side < 4; side++) {
                    look(index, side, spots);
                }
            }
        }
        spots.sort(Comparator.comparingDouble(Spot::worth).reversed().thenComparingInt(Spot::index).thenComparingInt(Spot::side));
        List<Spot> chosen = new ArrayList<>();
        for (int tried = 0; tried < Math.min(TRIES, spots.size()) && chosen.size() < count; tried++) {
            Spot spot = spots.get(tried);
            if (chosen.stream().allMatch(other -> Math.hypot(caves.x(spot.index) - caves.x(other.index),
                    caves.z(spot.index) - caves.z(other.index)) >= APART) && open(spot)) {
                chosen.add(spot);
            }
        }
    }

    private void look(int surface, int side, List<Spot> spots) {
        int step = caves.side(side);
        int height = 0;
        while (height < HIGHEST && caves.y(surface) + height + 2 < caves.height && caves.open(surface + (height + 1) * caves.layer)) {
            height++;
        }
        long roll = CellHash.mix(seed ^ side, SALT_SPOT, blockX(surface), blockZ(surface));
        int highest = height - 1;
        if (highest < LOWEST) {
            return;
        }
        int lip = LOWEST + (int) ((roll >>> 32 & 0xffff) * (highest - LOWEST + 1) >>> 16);
        int wall = surface + lip * caves.layer + step;
        if (caves.at(wall) != DeepCaves.ROCK || caves.at(wall + step) != DeepCaves.ROCK) {
            return;
        }
        int view = 0;
        while (view < VIEW && caves.open(surface + 2 * caves.layer - (view + 1) * step)) {
            view++;
        }
        spots.add(new Spot(surface, side, lip, 0.6D * lip + 2D * view + 6D * CellHash.unit(roll)));
    }

    /** Opens the crack and widens it along the wall, following its bays and bulges. */
    private boolean open(Spot spot) {
        long roll = CellHash.mix(seed, SALT_LIP, blockX(spot.index), blockZ(spot.index));
        if (!works.crack(spot.index + spot.height * caves.layer, spot.side, true)) {
            return false;
        }
        int step = caves.side(spot.side);
        int across = caves.side(spot.side + 1 & 3);
        int wide = (int) ((roll >>> 40 & 0xffff) * (WIDEST + 1) >>> 16);
        for (int way = -1; way <= 1; way += 2) {
            int surface = spot.index;
            int lip = spot.height;
            for (int number = 0; number < (way < 0 ? wide / 2 : wide - wide / 2); number++) {
                int next = -1;
                for (int trial = 0; trial < 3 * LEVELS.length && next < 0; trial++) {
                    int beside = surface + way * across + BAYS[trial / LEVELS.length] * step;
                    int height = lip + LEVELS[trial % LEVELS.length];
                    if (height >= LOWEST && works.crack(beside + height * caves.layer, spot.side, (roll >>> number & 1) == 0)) {
                        next = beside;
                        lip = height;
                    }
                }
                if (next < 0) {
                    break;
                }
                surface = next;
            }
        }
        return true;
    }

    /** Opens a low crack in a wall beside the first block of a stream. */
    void ontoStream(int start) {
        long roll = CellHash.mix(seed ^ caves.y(start), SALT_LIP, blockX(start), blockZ(start));
        for (int trial = 0; trial < 16; trial++) {
            int side = (int) (roll + trial) & 3;
            int height = 1 + (int) ((roll >>> 8) + (trial >> 2) & 3);
            if (works.crack(start + height * caves.layer, side, false)) {
                return;
            }
        }
    }

    private int blockX(int index) {
        return caves.minX + caves.x(index);
    }

    private int blockZ(int index) {
        return caves.minZ + caves.z(index);
    }
}
