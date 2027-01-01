package art.arcane.iris.generation.mantle;

import art.arcane.iris.integration.Identifier;
import art.arcane.iris.structure.object.ObjectWaterRule;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.HashCommon;

/**
 * Finds the last mutation of a position in the log. Each mutation points to the one before it at the same position, so
 * the log alone holds what an object pass wrote and rolling back only moves the last mutation.
 */
final class PlacementOverlay {
    static final int NONE = MutationLog.NONE;

    private final MutationLog log;
    // Log index plus one per position, zero when empty. The coordinates are compared in the log.
    private int[] slots = new int[64];
    private int positions;
    // A bit per column by its hash, so most columns nobody wrote to need no look at each height.
    private final long[] columns = new long[16];

    PlacementOverlay(MutationLog log) {
        this.log = log;
    }

    /** False when nothing was written to the column. Rolled back mutations and other columns may leave it true. */
    boolean mayHold(int x, int z) {
        int column = (int) columnHash(x, z);
        return (columns[(column >>> 6) & (columns.length - 1)] & (1L << column)) != 0L;
    }

    int last(int x, int y, int z) {
        return slots[slot(x, y, z)] - 1;
    }

    void add(int x, int y, int z, Object value, boolean custom, boolean canopy, ObjectWaterRule rule) {
        int slot = slot(x, y, z);
        int previous = slots[slot] - 1;
        if (previous == NONE) {
            if ((positions + 1) * 2 > slots.length) {
                grow();
                slot = slot(x, y, z);
            }
            positions++;
            int column = (int) columnHash(x, z);
            columns[(column >>> 6) & (columns.length - 1)] |= 1L << column;
        }
        log.add(x, y, z, value, custom, canopy, rule, previous);
        slots[slot] = log.size();
    }

    /** Leaves no trace of what was written since, so that the next object neither leans on it nor gives way to it. */
    void rollBack(int checkpoint) {
        for (int index = log.size() - 1; index >= checkpoint; index--) {
            int slot = slot(log.x(index), log.y(index), log.z(index));
            int previous = log.previous(index);
            slots[slot] = previous + 1;
            if (previous == NONE) {
                positions--;
                closeGap(slot);
            }
        }
        log.truncate(checkpoint);
    }

    /** The mutation that decides what its position holds of the type, {@link #NONE} when the pass left that alone. */
    int deciding(int last, Class<?> type) {
        MutationKind kind = MutationKind.ofType(type);
        for (int index = last; index != NONE && (log.written(index) & kind.decidedBy) != 0; index = log.previous(index)) {
            MutationKind written = log.kind(index);
            if ((written.bit & kind.decidedBy) != 0 && (written != MutationKind.OTHER || log.type(index) == type)) {
                return index;
            }
        }
        return NONE;
    }

    /** What a deciding mutation leaves of the type, null when it is a block that clears it. */
    Object value(int deciding, Class<?> type) {
        Object value = log.value(deciding);
        if (log.custom(deciding)) {
            NativeBlockState state = (NativeBlockState) value;
            if (type == NativeBlockState.class) {
                return state.placementBaseState();
            }
            return type == Identifier.class ? Identifier.fromString(state.deferredPlacementKey()) : null;
        }
        return log.type(deciding) == type ? value : null;
    }

    /** The type's value the pass left at the position of this mutation, null when it cleared or never wrote it. */
    <T> T find(int last, Class<T> type) {
        int deciding = deciding(last, type);
        return deciding == NONE ? null : type.cast(value(deciding, type));
    }

    private int slot(int x, int y, int z) {
        int mask = slots.length - 1;
        int slot = home(x, y, z) & mask;
        while (slots[slot] != 0 && !log.isAt(slots[slot] - 1, x, y, z)) {
            slot = (slot + 1) & mask;
        }
        return slot;
    }

    static int home(int x, int y, int z) {
        return (int) HashCommon.mix(columnHash(x, z) + y);
    }

    private static long columnHash(int x, int z) {
        return HashCommon.mix(((long) x << 32) | (z & 0xffffffffL));
    }

    private void grow() {
        int[] smaller = slots;
        slots = new int[smaller.length * 2];
        for (int last : smaller) {
            if (last != 0) {
                slots[slot(log.x(last - 1), log.y(last - 1), log.z(last - 1))] = last;
            }
        }
    }

    /** Moves later entries of the probe run up, so that none of them is cut off by the emptied slot. */
    private void closeGap(int gap) {
        int mask = slots.length - 1;
        for (int slot = (gap + 1) & mask; slots[slot] != 0; slot = (slot + 1) & mask) {
            int index = slots[slot] - 1;
            int home = home(log.x(index), log.y(index), log.z(index)) & mask;
            if (((slot - home) & mask) >= ((slot - gap) & mask)) {
                slots[gap] = slots[slot];
                slots[slot] = 0;
                gap = slot;
            }
        }
    }
}
