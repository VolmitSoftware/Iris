package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.structure.layout.DungeonLink.Step;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Searches one level for the way with the fewest blocks and turns. Its arrays are used again for the next search. */
final class CorridorSearch {
    private static final int TURN_COST = 5;
    private static final int MAX_VISITS = 6_000;
    /** A way through open rock is found by then, so only a longer search is worth a look at whether there is one. */
    private static final int EASY_VISITS = 256;
    private static final byte FLOODED = 16;
    /** Clockwise, so a turn adds or takes one. */
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};

    private final int stretch;
    private CorridorLevel level;
    private int goal;
    private int longest;
    private int[] forward;
    /** One bit for each side a column was left from, and {@link #FLOODED}. */
    private byte[] closed = new byte[0];

    private int[] columns = new int[1024];
    private int[] lengths = new int[1024];
    private int[] turns = new int[1024];
    private int[] before = new int[1024];
    private byte[] sides = new byte[1024];
    private int places;

    /** A binary heap. What comes first among equals is part of the result, so it moves them as {@link java.util.PriorityQueue} does. */
    private long[] ranks = new long[1024];
    private int[] heap = new int[1024];
    private int waiting;

    CorridorSearch(int stretch) {
        this.stretch = stretch;
    }

    /**
     * The columns after {@code start} up to and with {@code end}; null when no way is short enough. A turn is followed by a
     * straight stretch, so the line never touches itself.
     */
    List<Step> find(CorridorLevel level, Step start, Step end, BlockFace arrival, int longest) {
        this.level = level;
        this.longest = longest;
        goal = level.index(end.x(), end.z());
        int origin = level.index(start.x(), start.z());
        if (level.distance(origin, goal) > longest) {
            return null;
        }
        forward = new int[]{-level.row(), 1, level.row(), -1};
        closed = closed.length < level.size() ? new byte[level.size()] : closed;
        places = 0;
        waiting = 0;
        add(origin, side(start.ahead()), 0, 0, -1);
        int found = search(origin, side(arrival.opposite()));
        for (int place = 0; place < places; place++) {
            closed[columns[place]] = 0;
        }
        return found < 0 ? null : steps(found);
    }

    /** @param away the side one may not arrive at the goal by */
    private int search(int origin, int away) {
        for (int visits = 0; waiting > 0 && visits < MAX_VISITS; visits++) {
            if (visits == EASY_VISITS && !isJoined(origin)) {
                return -1;
            }
            int place = next();
            int column = columns[place];
            int side = sides[place];
            if (column == goal && side != away) {
                return place;
            }
            if ((closed[column] & 1 << side) != 0) {
                continue;
            }
            closed[column] |= (byte) (1 << side);
            for (int turn = -1; turn <= 1; turn++) {
                int ahead = side + turn & 3;
                int steps = turn == 0 ? 1 : stretch;
                int to = lengths[place] + steps > longest ? -1 : walk(column, forward[ahead], steps);
                if (to >= 0) {
                    add(to, ahead, lengths[place] + steps, turns[place] + Math.abs(turn), place);
                }
            }
        }
        return -1;
    }

    /** The column that many steps away, or -1 when one on the way is closed. */
    private int walk(int from, int step, int steps) {
        int column = from;
        for (int index = 0; index < steps; index++) {
            column += step;
            if (!level.isOpen(column)) {
                return -1;
            }
        }
        return column;
    }

    /** Whether any way over columns not known to be closed is short enough, without a look at turns. */
    private boolean isJoined(int origin) {
        int[] flood = new int[Math.min(level.size(), 2 * longest * (longest + 1) + 1)];
        int size = 0;
        int next = 0;
        boolean joined = false;
        if (!level.isTaken(goal)) {
            flood[size++] = goal;
            closed[goal] |= FLOODED;
        }
        for (int length = 1; next < size && !joined; length++) {
            for (int end = size; next < end && !joined; next++) {
                for (int step : forward) {
                    int column = flood[next] + step;
                    joined |= column == origin;
                    if (!level.isTaken(column) && (closed[column] & FLOODED) == 0 && length + level.distance(column, origin) <= longest) {
                        closed[column] |= FLOODED;
                        flood[size++] = column;
                    }
                }
            }
        }
        for (int index = 0; index < size; index++) {
            closed[flood[index]] &= ~FLOODED;
        }
        return joined;
    }

    private void add(int column, int side, int length, int turned, int from) {
        if (places == columns.length) {
            int size = 2 * places;
            columns = Arrays.copyOf(columns, size);
            lengths = Arrays.copyOf(lengths, size);
            turns = Arrays.copyOf(turns, size);
            before = Arrays.copyOf(before, size);
            sides = Arrays.copyOf(sides, size);
            ranks = Arrays.copyOf(ranks, size);
            heap = Arrays.copyOf(heap, size);
        }
        columns[places] = column;
        lengths[places] = length;
        turns[places] = turned;
        before[places] = from;
        sides[places] = (byte) side;
        rise(rank(column, side, length + turned * TURN_COST), places++);
    }

    /** Lower goes first. Ties are broken by position, so the same map always gives the same way. */
    private long rank(int column, int side, int cost) {
        int left = level.distance(column, goal);
        int row = level.row();
        return (((long) (cost + left) << 14 | left) << 14 | (column & row - 1)) << 16 | (long) (column / row) << 2 | SIDES[side].ordinal() - BlockFace.NORTH.ordinal();
    }

    private void rise(long rank, int place) {
        int slot = waiting++;
        while (slot > 0) {
            int parent = slot - 1 >>> 1;
            if (rank >= ranks[parent]) {
                break;
            }
            ranks[slot] = ranks[parent];
            heap[slot] = heap[parent];
            slot = parent;
        }
        ranks[slot] = rank;
        heap[slot] = place;
    }

    private int next() {
        int first = heap[0];
        long rank = ranks[--waiting];
        int place = heap[waiting];
        int slot = 0;
        while (slot < waiting >>> 1) {
            int child = 2 * slot + 1;
            if (child + 1 < waiting && ranks[child] > ranks[child + 1]) {
                child++;
            }
            if (rank <= ranks[child]) {
                break;
            }
            ranks[slot] = ranks[child];
            heap[slot] = heap[child];
            slot = child;
        }
        ranks[slot] = rank;
        heap[slot] = place;
        return first;
    }

    private List<Step> steps(int found) {
        List<Step> steps = new ArrayList<>(lengths[found]);
        for (int place = found; before[place] >= 0; place = before[place]) {
            int column = columns[place];
            for (int step = lengths[place] - lengths[before[place]]; step > 0; step--) {
                steps.add(new Step(level.x(column), level.z(column), level.floor(), SIDES[sides[place]], false));
                column -= forward[sides[place]];
            }
        }
        Collections.reverse(steps);
        return steps;
    }

    private static int side(BlockFace face) {
        return switch (face) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
    }
}
