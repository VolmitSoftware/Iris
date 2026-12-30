package art.arcane.iris.generation.cave.field;

import art.arcane.iris.generation.hydrology.underground.WaterCaveCorridor;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.noise.OffsetNoiseGenerator;
import art.arcane.volmlib.util.noise.SimplexNoise;

import java.util.Arrays;

/**
 * A tunnel with three sheets and optional warps, or a cavern with a fixed threshold and up to two fields.
 * Only plain single-octave simplex leaves have an equivalent device program. The identity of the
 * program scopes cached masks to the particular shape, pack, seed and engine that built it.
 */
public final class TunnelProgram {
    public static final int CELLS = 32;
    public static final int BLOCKS = CELLS * ChunkLattice.CELL_BLOCKS;
    public static final int REGION_CELLS = 512 / ChunkLattice.CELL_BLOCKS;

    /** A 128-block-high band of either a local tile or a complete MCA region. */
    public static final class Masks {
        private final int side;
        private final long[] words;
        /** Offset of the device's gate bytes, or -1 after packing into bit sets. */
        private final int flags;
        private final int[] offsets;
        // A gate of 3 reserves the decision for Java if rounding could change a block.
        private final long[] deferred;

        public Masks(boolean region, boolean exact) {
            side = region ? REGION_CELLS : CELLS;
            offsets = null;
            deferred = null;
            flags = exact ? side * side * CELLS : 0;
            words = new long[flags + side * side * CELLS / Long.BYTES];
        }

        private Masks(int side, long[] words, int[] offsets, long[] deferred) {
            this.deferred = deferred;
            this.side = side;
            this.words = words;
            this.flags = -1;
            this.offsets = offsets;
        }

        /** Adopt device storage after validating every lookup range, gate and deferral. */
        public static Masks packed(int side, long[] words, int[] starts, long[] retry) {
            int groups = side * side * CELLS / Long.SIZE;
            if ((side != CELLS && side != REGION_CELLS) || starts.length != groups || words.length < groups * 2
                    || retry != null && retry.length != groups) {
                throw new IllegalArgumentException("Incorrect tunnel packet dimensions");
            }
            int used = 2 * groups;
            long deferred = 0;
            for (int i = 0; i < groups; ++i) {
                long occupied = words[i + groups];
                long later = retry == null ? 0 : retry[i];
                int count = Long.bitCount(occupied);
                if (((occupied | later) & ~words[i]) != 0 || (later & occupied) != 0
                        || starts[i] < 2 * groups || starts[i] > words.length - count) {
                    throw new IllegalArgumentException("Invalid tunnel group " + i);
                }
                used += count;
                deferred |= later;
            }
            if (used != words.length) throw new IllegalArgumentException("Incorrect packed tunnel length");
            for (int i = 2 * groups; i < used; i++) {
                if (words[i] == 0L) throw new IllegalArgumentException("Empty tunnel mask " + i);
            }
            return new Masks(side, words, starts, deferred == 0 ? null : retry);
        }

        public boolean exact() {
            return flags > 0 || offsets != null;
        }

        public int bytes() {
            return words.length * Long.BYTES + (offsets == null ? 0 : offsets.length * Integer.BYTES)
                    + (deferred == null ? 0 : deferred.length * Long.BYTES);
        }

        /**
         * Both kernels write a gate byte per cell. Cache those gates as bits. For exact
         * results a second bit set identifies nonempty carve masks, which follow in cell
         * order. The start of each group of 64 cells keeps mask lookup to one bit count.
         */
        public Masks compact() {
            if (flags < 0) {
                return this;
            }
            int groups = side * side * CELLS / Long.SIZE;
            int[] starts = exact() ? new int[groups] : null;
            int count = 0;
            for (int i = 0; i < flags; i++) {
                if (words[i] != 0L) {
                    count++;
                }
            }
            int next = starts == null ? groups : 2 * groups;
            long[] packed = new long[next + count];
            long[] retry = null;
            for (int group = 0; group < groups; group++) {
                long gates = 0;
                for (int word = 0; word < 8; word++) {
                    long bytes = words[flags + group * 8 + word];
                    gates |= Long.compress(bytes, 0x0101010101010101L) << (word * 8);
                    if ((bytes & 0x0202020202020202L) != 0) {
                        if (retry == null) retry = new long[groups];
                        retry[group] |= Long.compress(bytes, 0x0202020202020202L) << (word * 8);
                    }
                }
                packed[group] = gates;
                if (starts != null) {
                    starts[group] = next;
                    long occupied = 0;
                    for (long remaining = gates; remaining != 0; remaining &= remaining - 1) {
                        int cell = Long.numberOfTrailingZeros(remaining);
                        long mask = words[group * Long.SIZE + cell];
                        if (mask != 0L) {
                            occupied |= 1L << cell;
                            packed[next++] = mask;
                        }
                    }
                    packed[groups + group] = occupied;
                }
            }
            return new Masks(side, packed, starts, retry);
        }

        public static int wordsFor(int side) {
            // One carve mask and one byte indicating whether the cell passed the widest-radius test.
            int cells = side * side * CELLS;
            return cells + cells / Long.BYTES;
        }

        public int side() {
            return side;
        }

        public long[] words() {
            return words;
        }

        int index(int cellX, int cellY, int cellZ) {
            return (cellY * side + (cellX & (side - 1))) * side + (cellZ & (side - 1));
        }

        /** The first cell with blocks the device decided to carve, or -1. */
        private int firstCarved() {
            int cells = side * side * CELLS;
            for (int index = 0; index < cells; index++) {
                if (offsets != null && (index & 63) == 0 && words[offsets.length + (index >>> 6)] == 0L) {
                    index += 63;
                } else if (mask(index) != 0L && decided(index)) {
                    return index;
                }
            }
            return -1;
        }

        boolean possible(int index) {
            if (flags < 0) {
                return (words[index >>> 6] & (1L << (index & 63))) != 0;
            }
            return ((words[flags + (index >>> 3)] >>> ((index & 7) * 8)) & 255) != 0;
        }

        boolean decided(int index) {
            if (flags < 0) {
                return offsets != null && (deferred == null || (deferred[index >>> 6] & (1L << (index & 63))) == 0);
            }
            return flags > 0 && (words[flags + (index >>> 3)] & (2L << ((index & 7) * 8))) == 0;
        }

        long mask(int index) {
            if (offsets == null) {
                return flags > 0 ? words[index] : 0L;
            }
            int group = index >>> 6;
            long occupied = words[offsets.length + group];
            long bit = 1L << (index & 63);
            return (occupied & bit) == 0L ? 0L : words[offsets[group] + Long.bitCount(occupied & (bit - 1L))];
        }
    }

    private final Object identity = new Object();
    private int verifiedSizes;
    private final LatticeShape reference;
    private final double[] parameters;

    private TunnelProgram(LatticeShape reference, double[] parameters) {
        this.reference = reference;
        this.parameters = parameters;
    }

    static TunnelProgram room(CavernShape shape, Field3 field, double threshold) {
        if (!Double.isFinite(threshold) || Math.abs(threshold) > 2) return null;
        Field3[] fields = new Field3[9];
        double[] settings = new double[16];
        settings[2] = threshold;
        settings[14] = 1; // OpenCL selects the room field instead of three intersecting tunnel sheets.
        if (field instanceof CaveNoise.Detailed layers) {
            if (!(layers.weight() >= 0 && layers.weight() <= 1)) return null;
            fields[0] = layers.base();
            fields[1] = layers.detail();
            settings[1] = layers.weight();
        } else {
            fields[0] = field;
        }
        return compile(shape, fields, settings);
    }

    public boolean room() {
        return reference instanceof CavernShape;
    }

    static TunnelProgram compile(LatticeShape shape, Field3[] fields, double[] settings) {
        // Eight words per field. Keep both input scales separate from the generator scale
        // and frequency, since combining them changes rounding near lattice boundaries.
        double[] parameters = Arrays.copyOf(settings, 16 + 8 * fields.length);
        for (int field = 0; field < fields.length; field++) {
            if (fields[field] == null) {
                continue;
            }
            if (!(fields[field] instanceof CaveNoise.Scaled scaled)
                    || !(scaled.sampler() instanceof CngNoiseFactory.CngSampler sampler)) {
                return null;
            }
            CNG cng = sampler.noise();
            if (cng.getClass() != CNG.class || !cng.isIdentitySignedFastPath() || !cng.isUnityOpacity()
                    || cng.getFracture() != null || cng.getCache() != null
                    || !(cng.getGen() instanceof OffsetNoiseGenerator offset)
                    || !(offset.getBase() instanceof SimplexNoise simplex) || simplex.getOctaves() != 1) {
                return null;
            }
            var noise = simplex.getFastNoise();
            int at = 16 + field * 8;
            parameters[at] = 1;
            parameters[at + 1] = scaled.horizontal();
            parameters[at + 2] = scaled.vertical();
            parameters[at + 3] = cng.getEffectiveScale();
            parameters[at + 4] = offset.getOffsetX();
            parameters[at + 5] = offset.getOffsetZ();
            parameters[at + 6] = noise.getFrequency();
            parameters[at + 7] = Double.longBitsToDouble(noise.getSeed());
        }
        return new TunnelProgram(shape, parameters);
    }

    public Object identity() {
        return identity;
    }

    /**
     * Check one chunk of a tile until a tile of this size has passed. An exact tile passes only with
     * a chunk that has carved cells, because a chunk without any cannot show a packing fault.
     */
    public synchronized boolean verify(int x, int y, int z, Masks masks) {
        int flag = masks.exact() ? masks.side() : masks.side() << 1;
        if ((verifiedSizes & flag) != 0) {
            return true;
        }
        int carved = masks.exact() ? masks.firstCarved() : -1;
        int cellX = carved < 0 ? 0 : carved / masks.side() & (masks.side() - 1);
        int cellZ = carved < 0 ? 0 : carved & (masks.side() - 1);
        if (!matches(x + (cellX >> 2 << 4), y, z + (cellZ >> 2 << 4), masks)) {
            return false;
        }
        if (carved >= 0 || !masks.exact()) {
            verifiedSizes |= flag;
        }
        return true;
    }

    public double[] parameters() {
        return parameters.clone();
    }

    /** Compare a full chunk of the first tile against the scalar carver before publishing any masks. */
    public boolean matches(int x, int y, int z, Masks masks) {
        if (reference instanceof CavernShape room) {
            return room.matchesRoom(x, y, z, masks);
        }
        double[] weights = new double[256];
        Arrays.fill(weights, 1D);
        CaveLimits.Columns columns = CaveLimits.Columns.of(weights);
        Arrays.fill(columns.depthMinY(), y - 1);
        Arrays.fill(columns.depthMaxY(), y + BLOCKS);
        Arrays.fill(columns.topY(), y + BLOCKS);
        CaveLimits free = new CaveLimits(columns, new HeightBand(y, y + BLOCKS - 1), null, WaterCaveCorridor.NONE, x, z);
        long[] expected = new long[CELLS * 16];
        reference.carveOnCpu(ChunkLattice.covering(x, z, y, y + BLOCKS - 1), free, (dx, by, dz) -> {
            int dy = by - y;
            int cell = (dy >> 2) * 16 + (dx >> 2) * 4 + (dz >> 2);
            int bit = (dy & 3) * 16 + (dx & 3) * 4 + (dz & 3);
            expected[cell] |= 1L << bit;
        });
        for (int i = 0; i < expected.length; i++) {
            int index = masks.index((x >> 2) + ((i >> 2) & 3), i >> 4, (z >> 2) + (i & 3));
            if ((masks.decided(index) && expected[i] != masks.mask(index)) || (expected[i] != 0 && !masks.possible(index))) {
                return false;
            }
        }
        return true;
    }
}
