package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.cache.ConcurrentClockCache;
import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.memory.CacheMeter;
import art.arcane.iris.generation.memory.ChunksInFlight;
import art.arcane.iris.generation.memory.ClockCacheParticipant;
import art.arcane.iris.generation.memory.MemoryBudget;

import java.util.Arrays;
import java.util.Objects;

/**
 * What the grid points of the round blends link, in blocks of 8 by 8 points shared by every thread. Most blocks lie
 * within one kind of terrain, and such a block answers for all of its points at once.
 */
final class RoundLinks {
    private static final int SHIFT = 3;
    private static final int MASK = (1 << SHIFT) - 1;
    private static final int POINTS = 1 << 2 * SHIFT;
    private static final long KEY_MASK = (1L << 28) - 1L;

    private final Object source;
    private final ConcurrentClockCache<Block> blocks = new ConcurrentClockCache<>(ConcurrentClockCache.WAYS);
    private final CacheMeter meter = new CacheMeter();
    private final ClockCacheParticipant<Block> participant = new ClockCacheParticipant<>("Round blend links", blocks, Block::bytes,
            Block.SHELL_BYTES + HeapBytes.array(POINTS, 1L), ChunksInFlight.COUNT, meter);

    RoundLinks(Object source) {
        this.source = Objects.requireNonNull(source, "source");
    }

    Object source() {
        return source;
    }

    MemoryBudget.Participant participant() {
        return participant;
    }

    static long blockOf(long line) {
        return line >> SHIFT;
    }

    /** The first line of the block after that of this line. */
    static long nextBlock(long line) {
        return (line | MASK) + 1L;
    }

    Block get(int group, long row, long column) {
        Block block = blocks.get(key(group, row, column));
        if (block == null || !block.is(group, row, column)) {
            return null;
        }
        meter.hit();
        return block;
    }

    Block put(Block block, long nanos) {
        meter.miss(nanos);
        Block kept = blocks.putIfAbsent(key(block.group, block.row, block.column), block);
        return kept.is(block.group, block.row, block.column) ? kept : block;
    }

    private static long key(int group, long row, long column) {
        return (long) group << 56 | (row & KEY_MASK) << 28 | column & KEY_MASK;
    }

    @FunctionalInterface
    interface Points {
        GeneratorBounds at(long row, long column);
    }

    static final class Block {
        private static final long SHELL_BYTES = HeapBytes.object(2L * Long.BYTES + Integer.BYTES + HeapBytes.references(2L));

        private final int group;
        private final long row;
        private final long column;
        /** The different ranges in the block. */
        private final GeneratorBounds[] kinds;
        /** Which of them each point links, or null when all link the first. */
        private final byte[] points;

        Block(int group, long row, long column, Points source) {
            this.group = group;
            this.row = row;
            this.column = column;
            GeneratorBounds[] found = new GeneratorBounds[POINTS];
            byte[] kindOf = new byte[POINTS];
            int count = 0;
            for (int index = 0; index < POINTS; index++) {
                GeneratorBounds linked = source.at((row << SHIFT) + (index >> SHIFT), (column << SHIFT) + (index & MASK));
                int kind = 0;
                while (kind < count && found[kind] != linked) {
                    kind++;
                }
                if (kind == count) {
                    found[count++] = linked;
                }
                kindOf[index] = (byte) kind;
            }
            kinds = Arrays.copyOf(found, count);
            points = count == 1 ? null : kindOf;
        }

        boolean is(int group, long row, long column) {
            return this.group == group && this.row == row && this.column == column;
        }

        int kinds() {
            return kinds.length;
        }

        GeneratorBounds links(int kind) {
            return kinds[kind];
        }

        int kindAt(long row, long column) {
            return points == null ? 0 : points[(int) (row & MASK) << SHIFT | (int) column & MASK];
        }

        /** The one range in the part of this block that intersects the sample rectangle, or null for a mix. */
        GeneratorBounds uniform(long firstRow, long lastRow, long firstColumn, long lastColumn) {
            if (points == null) {
                return kinds[0];
            }
            int top = (int) Math.max(0L, firstRow - (row << SHIFT));
            int bottom = (int) Math.min(MASK, lastRow - (row << SHIFT));
            int left = (int) Math.max(0L, firstColumn - (column << SHIFT));
            int right = (int) Math.min(MASK, lastColumn - (column << SHIFT));
            int kind = points[(top << SHIFT) + left];
            for (int line = top; line <= bottom; line++) {
                int end = (line << SHIFT) + right;
                for (int point = (line << SHIFT) + left; point <= end; point++) {
                    if (points[point] != kind) {
                        return null;
                    }
                }
            }
            return kinds[kind];
        }

        private long bytes() {
            return SHELL_BYTES + HeapBytes.array(kinds.length, HeapBytes.REFERENCE) + (points == null ? 0L : HeapBytes.array(POINTS, 1L));
        }
    }
}
