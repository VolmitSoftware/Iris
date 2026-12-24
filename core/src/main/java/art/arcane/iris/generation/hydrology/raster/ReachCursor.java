package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.water.Reach;

import java.util.Arrays;
import java.util.function.Predicate;

final class ReachCursor {
    /** A stretch is 32 segments; reach points lie about a block apart. */
    static final int STRETCH_SHIFT = 5;

    final Choice channel = new Choice();
    final Choice bank = new Choice();
    final Choice nearest = new Choice();
    final Choice edge = new Choice();
    final Waters waters = new Waters();
    /** Every contour reach whose bank may shape this column, wet or dry. */
    final Waters contourBanks = new Waters();
    /**
     * As {@link #contourBanks} for reaches with a valley, but one entry for every stretch of a reach. The nearest place on a winding river
     * jumps from one arm to another, so a valley taken from that place alone would end in a wall.
     */
    final Waters valleyStretches = new Waters(STRETCH_SHIFT);
    private final ReachGeometry.Lookup brinks;

    ReachCursor() {
        this(null);
    }

    ReachCursor(ReachGeometry.Lookup brinks) {
        this.brinks = brinks;
    }

    void resolveChannel() {
        waters.resolve(channel, brinks);
    }

    /** Keeps the waters that hold water at this column; the others become bank candidates, and the channel is chosen again. */
    void keepWet(Predicate<Choice> wet) {
        waters.keep(wet, bank);
        resolveChannel();
    }

    void reset() {
        channel.reset();
        bank.reset();
        nearest.reset();
        edge.reset();
        waters.reset();
        contourBanks.reset();
        valleyStretches.reset();
    }

    ReachHit hit() {
        if (channel.reach != null) {
            return channel.hit(ReachHit.Coverage.CHANNEL);
        }
        if (bank.reach != null) {
            return bank.hit(ReachHit.Coverage.BANK);
        }
        return nearest.reach == null ? null : nearest.hit(ReachHit.Coverage.OUTSIDE);
    }

    static final class Choice {
        Reach reach;
        int segment;
        int index = -1;
        double t;
        double distance = Double.POSITIVE_INFINITY;
        double x;
        double z;

        void reset() {
            reach = null;
            segment = 0;
            index = -1;
            t = 0D;
            distance = Double.POSITIVE_INFINITY;
        }

        /** Takes the candidate if it lies nearer to the column at {@code columnX, columnZ} than the one held. */
        void offer(Reach candidate, int candidateSegment, int candidateIndex, double candidateT, double candidateDistance, double columnX, double columnZ) {
            if (candidateDistance < distance || candidateDistance == distance && reach != null && (candidate.id() < reach.id()
                    || candidate.id() == reach.id() && candidateSegment < segment)) {
                set(candidate, candidateSegment, candidateIndex, candidateT, candidateDistance, columnX, columnZ);
            }
        }

        void offer(Choice candidate) {
            offer(candidate.reach, candidate.segment, candidate.index, candidate.t, candidate.distance, candidate.x, candidate.z);
        }

        int point() {
            return t < 0.5D ? segment : segment + 1;
        }

        int grade() {
            return reach.grade()[point()];
        }

        double halfWidth() {
            float[] widths = reach.halfWidth();
            return widths[segment] + t * (widths[segment + 1] - widths[segment]);
        }

        double depth() {
            float[] depths = reach.depth();
            return depths[segment] + t * (depths[segment + 1] - depths[segment]);
        }

        double lineX() {
            float[] xs = reach.xs();
            return xs[segment] + t * (xs[segment + 1] - xs[segment]);
        }

        double lineZ() {
            float[] zs = reach.zs();
            return zs[segment] + t * (zs[segment + 1] - zs[segment]);
        }

        private void set(Choice other) {
            set(other.reach, other.segment, other.index, other.t, other.distance, other.x, other.z);
        }

        private void set(Reach candidate, int candidateSegment, int candidateIndex, double candidateT, double candidateDistance, double columnX, double columnZ) {
            reach = candidate;
            segment = candidateSegment;
            index = candidateIndex;
            t = candidateT;
            distance = candidateDistance;
            x = columnX;
            z = columnZ;
        }

        private ReachHit hit(ReachHit.Coverage coverage) {
            return new ReachHit(reach, segment, (float) t, (float) distance, coverage);
        }
    }

    static final class Waters {
        private static final int WHOLE_REACH = 31;

        private Choice[] entries = {new Choice(), new Choice(), new Choice(), new Choice()};
        private int size;
        /** The entry found last. Segments come in the order of their reach, so the next one mostly belongs to it too. */
        private int last;
        private final int entryShift;

        /** One entry for every reach. */
        Waters() {
            this(WHOLE_REACH);
        }

        /** One entry for every {@code 1 << entryShift} segments of a reach. */
        private Waters(int entryShift) {
            this.entryShift = entryShift;
        }

        void reset() {
            size = 0;
        }

        boolean isEmpty() {
            return size == 0;
        }

        int size() {
            return size;
        }

        Choice get(int entry) {
            return entries[entry];
        }

        void offer(Reach reach, int segment, int index, double t, double distance, double x, double z) {
            Choice held = held(reach, segment);
            if (held != null) {
                if (distance < held.distance || distance == held.distance && segment < held.segment) {
                    held.set(reach, segment, index, t, distance, x, z);
                }
                return;
            }
            if (size == entries.length) {
                grow();
            }
            last = size;
            entries[size++].set(reach, segment, index, t, distance, x, z);
        }

        /** What is held for this part of the reach, or null. */
        Choice held(Reach reach, int segment) {
            long id = reach.id();
            int part = segment >> entryShift;
            if (last < size && holds(last, id, part)) {
                return entries[last];
            }
            for (int entry = 0; entry < size; entry++) {
                if (holds(entry, id, part)) {
                    last = entry;
                    return entries[entry];
                }
            }
            return null;
        }

        private boolean holds(int entry, long id, int part) {
            Choice held = entries[entry];
            return held.segment >> entryShift == part && held.reach.id() == id;
        }

        private void keep(Predicate<Choice> wet, Choice bank) {
            int kept = 0;
            for (int entry = 0; entry < size; entry++) {
                Choice held = entries[entry];
                if (!wet.test(held)) {
                    bank.offer(held);
                    continue;
                }
                entries[entry] = entries[kept];
                entries[kept++] = held;
            }
            size = kept;
        }

        private void resolve(Choice channel, ReachGeometry.Lookup brinks) {
            channel.reset();
            if (size == 0) {
                return;
            }
            Choice owner = entries[0];
            for (int entry = 1; entry < size; entry++) {
                if (owns(entries[entry], owner, brinks)) {
                    owner = entries[entry];
                }
            }
            channel.set(owner);
        }

        private static boolean owns(Choice candidate, Choice held, ReachGeometry.Lookup brinks) {
            int candidateGrade = brinks == null ? candidate.grade() : candidate.reach.grade()[brinks.point(candidate)];
            int heldGrade = brinks == null ? held.grade() : held.reach.grade()[brinks.point(held)];
            if (candidateGrade != heldGrade) {
                return candidateGrade < heldGrade;
            }
            double candidateWidth = candidate.halfWidth();
            double heldWidth = held.halfWidth();
            if (candidateWidth != heldWidth) {
                return candidateWidth > heldWidth;
            }
            if (candidate.distance != held.distance) {
                return candidate.distance < held.distance;
            }
            if (candidate.reach.id() != held.reach.id()) {
                return candidate.reach.id() < held.reach.id();
            }
            return candidate.segment < held.segment;
        }

        private void grow() {
            int grown = 2 * entries.length;
            Choice[] larger = Arrays.copyOf(entries, grown);
            for (int entry = entries.length; entry < grown; entry++) {
                larger[entry] = new Choice();
            }
            entries = larger;
        }
    }
}
