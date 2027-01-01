package art.arcane.iris.generation.mantle;

import art.arcane.iris.structure.object.ObjectWaterRule;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

final class MutationLog {
    /** Before the first mutation of a position. */
    static final int NONE = -1;

    private static final int CUSTOM = 1 << MutationKind.BITS;
    private static final int CANOPY = CUSTOM << 1;
    private static final int ENTERS_WATER = CANOPY << 1;
    private static final int FORCED = ENTERS_WATER << 1;
    private static final int KIND_MASK = CUSTOM - 1;
    private static final int WRITTEN_SHIFT = Byte.SIZE;
    private static final int WRITTEN_MASK = 0xff;

    // Only the page directory needs copying when a large placement grows the log.
    private static final int PAGE_SHIFT = 7;
    private static final int PAGE_SIZE = 1 << PAGE_SHIFT;
    private static final int PAGE_MASK = PAGE_SIZE - 1;
    private static final int X = 0;
    private static final int Y = 1;
    private static final int Z = 2;
    private static final int PREVIOUS = 3;
    private static final int CELL_SHIFT = 2;

    private Page[] pages = new Page[4];
    private int size;

    private static final class Page {
        final int[] cells = new int[PAGE_SIZE << CELL_SHIFT];
        final Object[] values = new Object[PAGE_SIZE];
        final short[] flags = new short[PAGE_SIZE];
    }

    static MutationLog of(List<ObjectDestinationTransaction.Mutation> mutations) {
        MutationLog log = new MutationLog();
        for (ObjectDestinationTransaction.Mutation mutation : mutations) {
            Objects.requireNonNull(mutation, "mutation");
            ObjectDestinationTransaction.DataKey key = mutation.key();
            switch (mutation) {
                case ObjectDestinationTransaction.SetMutation set -> {
                    Object value = Objects.requireNonNull(set.value(), "mutation value");
                    if (ObjectSourcePlan.typeOf(value) != key.type()) {
                        throw new IllegalArgumentException("Object mutation type " + key.type().getName()
                                + " does not match its value " + value.getClass().getName());
                    }
                    log.add(key.x(), key.y(), key.z(), value, false, set.canopy(), ObjectWaterRule.KEEP_OUT);
                }
                case ObjectDestinationTransaction.CustomBlockMutation block -> log.add(key.x(), key.y(), key.z(),
                        Objects.requireNonNull(block.state(), "custom block state"), true, block.canopy(), ObjectWaterRule.KEEP_OUT);
            }
        }
        return log;
    }

    void add(int blockX, int blockY, int blockZ, Object value, boolean custom, boolean canopy, ObjectWaterRule rule) {
        add(blockX, blockY, blockZ, value, custom, canopy, rule, NONE);
    }

    /** @param previous the last mutation of the same position so far, {@link #NONE} when this is its first */
    void add(int blockX, int blockY, int blockZ, Object value, boolean custom, boolean canopy, ObjectWaterRule rule, int previous) {
        MutationKind kind = custom ? MutationKind.BLOCK : MutationKind.ofValue(value);
        int written = kind.bit | (previous == NONE ? 0 : written(previous));
        int number = size >> PAGE_SHIFT;
        if (number == pages.length) {
            pages = Arrays.copyOf(pages, number * 2);
        }
        Page page = pages[number];
        if (page == null) {
            pages[number] = page = new Page();
        }
        int offset = size & PAGE_MASK;
        int cell = offset << CELL_SHIFT;
        page.cells[cell + X] = blockX;
        page.cells[cell + Y] = blockY;
        page.cells[cell + Z] = blockZ;
        page.cells[cell + PREVIOUS] = previous;
        page.values[offset] = value;
        page.flags[offset] = (short) (kind.ordinal() | (custom ? CUSTOM : 0) | (canopy ? CANOPY : 0)
                | (rule == ObjectWaterRule.ENTERS_WATER ? ENTERS_WATER : 0) | (rule == ObjectWaterRule.FORCED ? FORCED : 0)
                | written << WRITTEN_SHIFT);
        size++;
    }

    int size() {
        return size;
    }

    void truncate(int length) {
        Objects.checkFromToIndex(length, size, size);
        while (size > length) {
            int number = (size - 1) >> PAGE_SHIFT;
            int start = number << PAGE_SHIFT;
            int keep = Math.max(length, start);
            Arrays.fill(pages[number].values, keep - start, size - start, null);
            size = keep;
        }
    }

    int x(int index) {
        return cell(index, X);
    }

    int y(int index) {
        return cell(index, Y);
    }

    int z(int index) {
        return cell(index, Z);
    }

    int previous(int index) {
        return cell(index, PREVIOUS);
    }

    boolean isAt(int index, int blockX, int blockY, int blockZ) {
        int[] cells = pages[index >> PAGE_SHIFT].cells;
        int cell = (index & PAGE_MASK) << CELL_SHIFT;
        return cells[cell + X] == blockX && cells[cell + Z] == blockZ && cells[cell + Y] == blockY;
    }

    Object value(int index) {
        return pages[index >> PAGE_SHIFT].values[index & PAGE_MASK];
    }

    private int cell(int index, int part) {
        return pages[index >> PAGE_SHIFT].cells[((index & PAGE_MASK) << CELL_SHIFT) + part];
    }

    private int flags(int index) {
        return pages[index >> PAGE_SHIFT].flags[index & PAGE_MASK];
    }

    MutationKind kind(int index) {
        return MutationKind.at(flags(index) & KIND_MASK);
    }

    /** The bits of every kind this mutation and the ones before it wrote to the position. */
    int written(int index) {
        return (flags(index) >> WRITTEN_SHIFT) & WRITTEN_MASK;
    }

    boolean custom(int index) {
        return (flags(index) & CUSTOM) != 0;
    }

    boolean canopy(int index) {
        return (flags(index) & CANOPY) != 0;
    }

    ObjectWaterRule waterRule(int index) {
        int flags = flags(index);
        if ((flags & FORCED) != 0) {
            return ObjectWaterRule.FORCED;
        }
        return (flags & ENTERS_WATER) != 0 ? ObjectWaterRule.ENTERS_WATER : ObjectWaterRule.KEEP_OUT;
    }

    Class<?> type(int index) {
        MutationKind kind = kind(index);
        return kind == MutationKind.OTHER ? value(index).getClass() : kind.type;
    }
}
