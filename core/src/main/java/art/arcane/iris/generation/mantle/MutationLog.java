package art.arcane.iris.generation.mantle;

import art.arcane.iris.structure.object.ObjectWaterRule;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

final class MutationLog {
    private static final byte CUSTOM = 1;
    private static final byte CANOPY = 2;
    private static final byte ENTERS_WATER = 4;
    private static final byte FORCED = 8;

    // Only the page directory needs copying when a large placement grows the log.
    private static final int PAGE_SIZE = 128;
    private Page[] pages = new Page[4];
    private int size;

    private static final class Page {
        final int[] x = new int[PAGE_SIZE];
        final int[] y = new int[PAGE_SIZE];
        final int[] z = new int[PAGE_SIZE];
        final Object[] values = new Object[PAGE_SIZE];
        final byte[] flags = new byte[PAGE_SIZE];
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
        int number = size / PAGE_SIZE;
        if (number == pages.length) {
            pages = Arrays.copyOf(pages, number * 2);
        }
        Page page = pages[number];
        if (page == null) {
            pages[number] = page = new Page();
        }
        int offset = size % PAGE_SIZE;
        page.x[offset] = blockX;
        page.y[offset] = blockY;
        page.z[offset] = blockZ;
        page.values[offset] = value;
        page.flags[offset] = (byte) ((custom ? CUSTOM : 0) | (canopy ? CANOPY : 0)
                | (rule == ObjectWaterRule.ENTERS_WATER ? ENTERS_WATER : 0) | (rule == ObjectWaterRule.FORCED ? FORCED : 0));
        size++;
    }

    int size() {
        return size;
    }

    void truncate(int length) {
        Objects.checkFromToIndex(length, size, size);
        while (size > length) {
            int number = (size - 1) / PAGE_SIZE;
            int start = number * PAGE_SIZE;
            int keep = Math.max(length, start);
            Arrays.fill(pages[number].values, keep - start, size - start, null);
            size = keep;
        }
    }

    int x(int index) {
        return pages[index / PAGE_SIZE].x[index % PAGE_SIZE];
    }

    int y(int index) {
        return pages[index / PAGE_SIZE].y[index % PAGE_SIZE];
    }

    int z(int index) {
        return pages[index / PAGE_SIZE].z[index % PAGE_SIZE];
    }

    Object value(int index) {
        return pages[index / PAGE_SIZE].values[index % PAGE_SIZE];
    }

    private byte flags(int index) {
        return pages[index / PAGE_SIZE].flags[index % PAGE_SIZE];
    }

    boolean custom(int index) {
        return (flags(index) & CUSTOM) != 0;
    }

    boolean canopy(int index) {
        return (flags(index) & CANOPY) != 0;
    }

    ObjectWaterRule waterRule(int index) {
        byte flags = flags(index);
        if ((flags & FORCED) != 0) {
            return ObjectWaterRule.FORCED;
        }
        return (flags & ENTERS_WATER) != 0 ? ObjectWaterRule.ENTERS_WATER : ObjectWaterRule.KEEP_OUT;
    }

    Class<?> type(int index) {
        return custom(index) ? NativeBlockState.class : ObjectSourcePlan.typeOf(value(index));
    }
}
