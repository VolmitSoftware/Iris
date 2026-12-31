package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.water.Reach;

import java.util.Arrays;
import java.util.function.Predicate;

final class ReachCursor {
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
    final Waters valleyStretches = new Waters();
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

    /** Forgets everything, for a lookup among so many reaches and stretches. */
    void reset(int reaches, int stretches) {
        channel.reset();
        bank.reset();
        nearest.reset();
        edge.reset();
        waters.reset(reaches);
        contourBanks.reset(reaches);
        valleyStretches.reset(stretches);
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
        /** What the raster has worked out for this place. Any other place forgets it. */
        int waterPoint = -1;
        double edge = Double.NaN;
        private ContourProfile.Site site;
        private boolean hasSite;

        void reset() {
            reach = null;
            segment = 0;
            index = -1;
            t = 0D;
            distance = Double.POSITIVE_INFINITY;
            forget();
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

        ContourProfile.Site site(ReachGeometry.Lookup brinks) {
            if (!hasSite) {
                ReachTrend trend = brinks.trend(reach);
                siteBuffer().set(reach.tier(), halfWidth(), distance, trend.inside(this), trend.side(this), brinks.head(this),
                        trend.level(this), reach.tier().form().hasValley() ? trend.fall(this) : 0D, (int) x, (int) z);
                hasSite = true;
            }
            return site;
        }

        private ContourProfile.Site siteBuffer() {
            if (site == null) {
                site = new ContourProfile.Site();
            }
            return site;
        }

        private void set(Choice other) {
            set(other.reach, other.segment, other.index, other.t, other.distance, other.x, other.z);
            waterPoint = other.waterPoint;
            edge = other.edge;
            // Resolving a channel must leave both choices free to move independently.
            if (other.hasSite) {
                siteBuffer().set(other.site);
                hasSite = true;
            }
        }

        private void set(Reach candidate, int candidateSegment, int candidateIndex, double candidateT, double candidateDistance, double columnX, double columnZ) {
            reach = candidate;
            segment = candidateSegment;
            index = candidateIndex;
            t = candidateT;
            distance = candidateDistance;
            x = columnX;
            z = columnZ;
            forget();
        }

        private void forget() {
            waterPoint = -1;
            edge = Double.NaN;
            hasSite = false;
        }

        private ReachHit hit(ReachHit.Coverage coverage) {
            return new ReachHit(reach, segment, (float) t, (float) distance, coverage);
        }
    }

    /** One place for every number: a reach, or a stretch of one. */
    static final class Waters {
        private Choice[] entries = {new Choice(), new Choice(), new Choice(), new Choice()};
        private int[] numbers = new int[4];
        private int size;
        /** The entry of each number, or -1. */
        private int[] entryOf = {-1, -1, -1, -1};

        void reset(int known) {
            for (int entry = 0; entry < size; entry++) {
                entryOf[numbers[entry]] = -1;
            }
            size = 0;
            if (entryOf.length < known) {
                entryOf = new int[Math.max(known, 2 * entryOf.length)];
                Arrays.fill(entryOf, -1);
            }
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

        void offer(int number, Reach reach, int segment, int index, double t, double distance, double x, double z) {
            int entry = entryOf[number];
            if (entry >= 0) {
                Choice held = entries[entry];
                if (distance < held.distance || distance == held.distance && segment < held.segment) {
                    held.set(reach, segment, index, t, distance, x, z);
                }
                return;
            }
            if (size == entries.length) {
                grow();
            }
            entryOf[number] = size;
            numbers[size] = number;
            entries[size++].set(reach, segment, index, t, distance, x, z);
        }

        /** What is held for a number, or null. */
        Choice held(int number) {
            int entry = entryOf[number];
            return entry < 0 ? null : entries[entry];
        }

        private void keep(Predicate<Choice> wet, Choice bank) {
            int kept = 0;
            for (int entry = 0; entry < size; entry++) {
                Choice held = entries[entry];
                int number = numbers[entry];
                if (!wet.test(held)) {
                    bank.offer(held);
                    entryOf[number] = -1;
                    continue;
                }
                entries[entry] = entries[kept];
                entries[kept] = held;
                numbers[kept] = number;
                entryOf[number] = kept++;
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
            numbers = Arrays.copyOf(numbers, grown);
        }
    }
}
