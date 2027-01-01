package art.arcane.iris.generation.mantle;

import art.arcane.iris.integration.Identifier;

import java.util.Arrays;

/** What the mantle held before each mutation of a commit, so that a failed commit can be undone. */
final class PlacementJournal {
    private final MantleWriter writer;
    private final MutationLog log;
    private final PlacementOverlay overlay;
    // The kinds kept for a position so far, by log index.
    private final byte[] kept;
    // Log index of each original. The log still has the coordinates.
    private int[] places;
    private byte[] kinds;
    private Object[] originals;
    private int count;

    PlacementJournal(MantleWriter writer, MutationLog log, PlacementOverlay overlay) {
        this.writer = writer;
        this.log = log;
        this.overlay = overlay;
        kept = new byte[log.size()];
        places = new int[log.size()];
        kinds = new byte[log.size()];
        originals = new Object[log.size()];
    }

    /** Keeps everything the mutation is about to replace or clear that no earlier one at the position did. */
    void capture(int index) {
        int previous = log.previous(index);
        MutationKind kind = log.kind(index);
        int known = previous == MutationLog.NONE ? 0 : kept[previous];
        // Other types share a bit, so the earlier mutations have to tell them apart.
        boolean first = kind == MutationKind.OTHER
                ? overlay.deciding(previous, log.type(index)) == PlacementOverlay.NONE
                : (known & kind.bit) == 0;
        if (first) {
            keep(index, kind, held(index, log.type(index)));
            known |= kind.bit;
        }
        if (kind == MutationKind.BLOCK) {
            known = keepCleared(index, MutationKind.TILE, known);
            known = keepCleared(index, MutationKind.TREE_MATERIAL, known);
            if ((known & MutationKind.IDENTIFIER.bit) == 0) {
                Identifier identifier = held(index, Identifier.class);
                if (identifier != null || log.custom(index)) {
                    keep(index, MutationKind.IDENTIFIER, identifier);
                    known |= MutationKind.IDENTIFIER.bit;
                }
            }
        }
        kept[index] = (byte) known;
    }

    /** Puts every original back, the last one first, and adds what fails on the way to the cause. */
    void rollBack(Throwable failure) {
        for (int entry = count - 1; entry >= 0; entry--) {
            int index = places[entry];
            MutationKind kind = MutationKind.at(kinds[entry]);
            Class<?> type = kind == MutationKind.OTHER ? log.type(index) : kind.type;
            try {
                writer.restoreData(log.x(index), log.y(index), log.z(index), type, originals[entry]);
            } catch (Throwable rollbackFailure) {
                if (rollbackFailure != failure) {
                    failure.addSuppressed(rollbackFailure);
                }
            }
        }
    }

    /** Keeps what a block write is about to clear without naming it. */
    private int keepCleared(int index, MutationKind kind, int known) {
        if ((known & kind.bit) != 0) {
            return known;
        }
        Object value = held(index, kind.type);
        if (value == null) {
            return known;
        }
        keep(index, kind, value);
        return known | kind.bit;
    }

    private <T> T held(int index, Class<T> type) {
        return writer.getDataIfPresent(log.x(index), log.y(index), log.z(index), type);
    }

    private void keep(int index, MutationKind kind, Object original) {
        if (count == places.length) {
            // A block write keeps up to four originals, and a short log leaves no room for them.
            int capacity = count + (count >> 1) + 4;
            places = Arrays.copyOf(places, capacity);
            kinds = Arrays.copyOf(kinds, capacity);
            originals = Arrays.copyOf(originals, capacity);
        }
        places[count] = index;
        kinds[count] = (byte) kind.ordinal();
        originals[count] = original;
        count++;
    }
}
