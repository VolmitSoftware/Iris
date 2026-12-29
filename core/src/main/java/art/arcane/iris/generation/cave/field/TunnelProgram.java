package art.arcane.iris.generation.cave.field;

import art.arcane.iris.generation.hydrology.underground.WaterCaveCorridor;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.noise.OffsetNoiseGenerator;
import art.arcane.volmlib.util.noise.SimplexNoise;

import java.util.Arrays;

/**
 * A fixed set of three sheets, three coordinate warps and optional presence, width and height fields.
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
        private final int flags;
        private final int[] offsets;

        public Masks(boolean region, boolean exact) {
            side = region ? REGION_CELLS : CELLS;
            offsets = null;
            flags = exact ? side * side * CELLS : 0;
            words = new long[flags + side * side * CELLS / Long.BYTES];
        }

        private Masks(int side, long[] words, int[] offsets) {
            this.side = side;
            this.words = words;
            this.flags = 0;
            this.offsets = offsets;
        }

        public boolean exact() {
            return flags != 0 || offsets != null;
        }

        public int bytes() {
            return words.length * Long.BYTES + (offsets == null ? 0 : offsets.length * Integer.BYTES);
        }

        /**
         * Most cells are entirely rock. Keep one byte per cell, zero for a closed gate,
         * one for an open gate with no carved blocks, otherwise an index relative to
         * the start of this group of 128 cells. Only non-empty masks need eight bytes.
         */
        public Masks compact() {
            if (flags == 0) {
                return this;
            }
            int count = 0;
            for (int i = 0; i < flags; i++) {
                if (words[i] != 0L) {
                    count++;
                }
            }
            int[] starts = new int[flags >>> 7];
            int next = flags >>> 3;
            long[] packed = new long[next + count];
            for (int group = 0; group < starts.length; group++) {
                int start = next;
                starts[group] = start;
                for (int i = group << 7; i < (group + 1) << 7; i += 8) {
                    long codes = words[flags + (i >>> 3)];
                    if (codes != 0) {
                        for (int offset = 0; offset < 8; offset++) {
                            long mask = words[i + offset];
                            if (mask != 0L) {
                                codes += (long) (next - start + 1) << (offset * 8);
                                packed[next++] = mask;
                            }
                        }
                    }
                    packed[i >>> 3] = codes;
                }
            }
            return new Masks(side, packed, starts);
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

        private int code(int index) {
            return (int) (words[flags + (index >>> 3)] >>> ((index & 7) * 8)) & 255;
        }

        boolean possible(int index) {
            return code(index) != 0;
        }

        long mask(int index) {
            if (offsets == null) {
                return words[index];
            }
            int code = code(index);
            return code <= 1 ? 0L : words[offsets[index >>> 7] + code - 2];
        }
    }

    private final Object identity = new Object();
    private int verifiedSizes;
    private final TunnelShape reference;
    private final double[] parameters;

    private TunnelProgram(TunnelShape reference, double[] parameters) {
        this.reference = reference;
        this.parameters = parameters;
    }

    static TunnelProgram compile(TunnelShape shape, Field3[] fields, double[] settings) {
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

    public synchronized boolean verify(int x, int y, int z, Masks masks) {
        int flag = masks.exact() ? masks.side() : masks.side() << 1;
        if ((verifiedSizes & flag) != 0) {
            return true;
        }
        if (!matches(x, y, z, masks)) {
            return false;
        }
        verifiedSizes |= flag;
        return true;
    }

    public double[] parameters() {
        return parameters.clone();
    }

    /** Compare a full chunk of the first tile against the scalar carver before publishing any masks. */
    public boolean matches(int x, int y, int z, Masks masks) {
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
            if ((masks.exact() && expected[i] != masks.mask(index)) || (expected[i] != 0 && !masks.possible(index))) {
                return false;
            }
        }
        return true;
    }
}
