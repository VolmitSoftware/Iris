package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.runtime.ScratchPool;
import it.unimi.dsi.fastutil.HashCommon;

import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicIntegerArray;

final class Terrain3DFragmentFilter {
    private static final int MAXIMUM_FRAGMENT_VOLUME = 512;
    private static final int VISITED_CAPACITY = 2048;
    private static final int UNKNOWN = 0;
    private static final int KEEP = 1;
    private static final int REMOVE = 2;

    private static final ScratchPool<Traversal> TRAVERSALS = new ScratchPool<>(Traversal::new);
    private final ColumnSource source;

    Terrain3DFragmentFilter(ColumnSource source) {
        this.source = Objects.requireNonNull(source, "Raw density columns");
    }

    double height(int x, int z) {
        Density found = source.column(x, z);
        if (found instanceof Terrain3DColumn column) {
            return column.shaped() ? column.topY() : column.baseHeight();
        }
        DensityColumn density = (DensityColumn) found;
        Terrain3DColumn raw = density.raw;
        if (!raw.shaped()) {
            return raw.baseHeight();
        }
        Terrain3DColumn resolved = density.resolved;
        if (resolved != null) {
            return resolved.topY();
        }
        for (int span = raw.spanCount() - 1; span > 0; span--) {
            if (density.state(span) == UNKNOWN) {
                classify(x, z, density, span);
            }
            if (density.state(span) == KEEP) {
                return raw.floor(span);
            }
        }
        return raw.floor(0);
    }

    Terrain3DColumn column(int x, int z) {
        Density found = source.column(x, z);
        if (found instanceof Terrain3DColumn column) {
            return column;
        }
        DensityColumn density = (DensityColumn) found;
        Terrain3DColumn resolved = density.resolved;
        if (resolved != null) {
            return resolved;
        }
        Terrain3DColumn raw = density.raw;
        int removed = 0;
        for (int span = 1; span < raw.spanCount(); span++) {
            if (density.state(span) == UNKNOWN) {
                classify(x, z, density, span);
            }
            if (density.state(span) == REMOVE) {
                removed++;
            }
        }
        resolved = removed == 0 ? raw : retainSpans(density, removed);
        density.resolved = resolved;
        return resolved;
    }

    private void classify(int x, int z, DensityColumn density, int span) {
        Traversal traversal = TRAVERSALS.borrow();
        try {
            traversal.classify(this, x, z, density, span);
        } finally {
            TRAVERSALS.release(traversal);
        }
    }

    private Terrain3DColumn retainSpans(DensityColumn density, int removed) {
        Terrain3DColumn raw = density.raw;
        int[] boundaries = new int[(raw.spanCount() - removed) * 2];
        int index = 0;
        for (int span = 0; span < raw.spanCount(); span++) {
            if (density.state(span) != REMOVE) {
                boundaries[index++] = raw.ceiling(span);
                boundaries[index++] = raw.floor(span);
            }
        }
        return new Terrain3DColumn(raw.baseHeight(), raw.minY(), raw.shaped(), boundaries);
    }

    /** Starts without decisions. Classifying writes them, so two filters must not share the result. */
    static Density density(Terrain3DColumn raw) {
        Objects.requireNonNull(raw, "Raw density column");
        return raw.spanCount() == 1 ? raw : new DensityColumn(raw);
    }

    static long retainedBytes(Density density) {
        return density instanceof Terrain3DColumn column ? column.retainedBytes() : ((DensityColumn) density).retainedBytes();
    }

    private static Terrain3DColumn raw(Density density) {
        return density instanceof Terrain3DColumn column ? column : ((DensityColumn) density).raw;
    }

    @FunctionalInterface
    interface ColumnSource {
        Density column(int x, int z);
    }

    /**
     * Either a column with one span, which has nothing to classify and stands for itself, or a {@link DensityColumn}.
     */
    interface Density {
    }

    private static final class DensityColumn implements Density {
        private final Terrain3DColumn raw;
        private final AtomicIntegerArray states;
        private volatile Terrain3DColumn resolved;

        private DensityColumn(Terrain3DColumn raw) {
            this.raw = raw;
            states = new AtomicIntegerArray(raw.spanCount() - 1);
        }

        private long retainedBytes() {
            Terrain3DColumn current = resolved;
            long bytes = HeapBytes.object(HeapBytes.references(3L)) + raw.retainedBytes()
                    + HeapBytes.object(HeapBytes.REFERENCE) + HeapBytes.ints(states.length());
            return current == null || current == raw ? bytes : bytes + current.retainedBytes();
        }

        private int state(int span) {
            return span == 0 ? KEEP : states.get(span - 1);
        }
    }

    private static final class Traversal {
        private final int[] xs = new int[MAXIMUM_FRAGMENT_VOLUME + 1];
        private final int[] zs = new int[MAXIMUM_FRAGMENT_VOLUME + 1];
        private final int[] spans = new int[MAXIMUM_FRAGMENT_VOLUME + 1];
        private final DensityColumn[] columns = new DensityColumn[MAXIMUM_FRAGMENT_VOLUME + 1];
        private final int[] visited = new int[VISITED_CAPACITY];
        private final int[] visitedSlots = new int[MAXIMUM_FRAGMENT_VOLUME + 1];
        private int count;
        private int volume;
        private int decision;

        private void classify(Terrain3DFragmentFilter filter, int x, int z, DensityColumn density, int span) {
            try {
                visit(x, z, density, span);
                for (int cursor = 0; cursor < count && decision == UNKNOWN; cursor++) {
                    Terrain3DColumn raw = columns[cursor].raw;
                    int bottom = raw.ceiling(spans[cursor]);
                    int top = raw.floor(spans[cursor]);
                    inspect(filter, (long) xs[cursor] - 1, zs[cursor], bottom, top);
                    inspect(filter, (long) xs[cursor] + 1, zs[cursor], bottom, top);
                    inspect(filter, xs[cursor], (long) zs[cursor] - 1, bottom, top);
                    inspect(filter, xs[cursor], (long) zs[cursor] + 1, bottom, top);
                }
                int result = decision == UNKNOWN ? REMOVE : decision;
                for (int index = 0; index < count; index++) {
                    columns[index].states.set(spans[index] - 1, result);
                }
            } finally {
                for (int index = 0; index < count; index++) {
                    visited[visitedSlots[index]] = 0;
                }
                Arrays.fill(columns, 0, count, null);
                count = 0;
                volume = 0;
                decision = UNKNOWN;
            }
        }

        private void inspect(Terrain3DFragmentFilter filter, long x, long z, int bottom, int top) {
            if (decision != UNKNOWN) {
                return;
            }
            if (x < Integer.MIN_VALUE || x > Integer.MAX_VALUE
                    || z < Integer.MIN_VALUE || z > Integer.MAX_VALUE) {
                decision = KEEP;
                return;
            }
            Density density = filter.source.column((int) x, (int) z);
            Terrain3DColumn raw = raw(density);
            for (int span = 0; span < raw.spanCount(); span++) {
                if (raw.ceiling(span) > top || decision != UNKNOWN) {
                    return;
                }
                if (raw.floor(span) >= bottom) {
                    visit((int) x, (int) z, density, span);
                }
            }
        }

        private void visit(int x, int z, Density found, int span) {
            // The lowest span is ground, so a column with one span ends the search here.
            if (span == 0) {
                decision = KEEP;
                return;
            }
            DensityColumn density = (DensityColumn) found;
            int state = density.state(span);
            if (state != UNKNOWN) {
                decision = state;
                return;
            }
            int slot = visitedSlot(x, z, span);
            if (visited[slot] != 0) {
                return;
            }
            visited[slot] = count + 1;
            visitedSlots[count] = slot;
            xs[count] = x;
            zs[count] = z;
            spans[count] = span;
            columns[count++] = density;
            volume += density.raw.floor(span) - density.raw.ceiling(span) + 1;
            if (volume > MAXIMUM_FRAGMENT_VOLUME) {
                decision = KEEP;
            }
        }

        private int visitedSlot(int x, int z, int span) {
            long coordinate = (long) x << 32 ^ z & 0xffffffffL;
            int slot = (int) HashCommon.mix(coordinate ^ span * 0x9e3779b97f4a7c15L)
                    & (VISITED_CAPACITY - 1);
            while (visited[slot] != 0) {
                int index = visited[slot] - 1;
                if (xs[index] == x && zs[index] == z && spans[index] == span) {
                    return slot;
                }
                slot = (slot + 1) & (VISITED_CAPACITY - 1);
            }
            return slot;
        }
    }
}
