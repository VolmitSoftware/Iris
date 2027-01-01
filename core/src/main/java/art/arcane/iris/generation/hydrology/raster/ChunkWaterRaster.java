package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;

import java.util.Arrays;

/** The water columns of one chunk. An array whose columns all agree is not kept, and its {@code every} field holds the value. */
public final class ChunkWaterRaster {
    public static final int MAX_SHORE_DISTANCE = 32;
    public static final ChunkWaterRaster PROVISIONAL = new ChunkWaterRaster(true);
    public static final ChunkWaterRaster EMPTY = new ChunkWaterRaster(false);
    static final int COLUMNS = 256;
    static final double SHAPED_OFFSET_SCALE = 127D;
    private static final short DRY = Short.MIN_VALUE;
    private static final WaterRole[] ROLES = WaterRole.values();

    private final boolean provisional;
    /** The wide arrays replace the short ones in a chunk with a value that does not fit. */
    private final short[] terrain;
    private final int[] wideTerrain;
    private final short[] head;
    private final int[] wideHead;
    private final int everyHead;
    private final byte[] role;
    private final WaterRole everyRole;
    private final byte[] tier;
    private final HydrologyTier[] tiers;
    private final HydrologyTier everyTier;
    private final byte[] feature;
    private final long[] features;
    private final long everyFeature;
    private final byte[] fluid;
    private final String[] fluids;
    private final String everyFluid;
    private final boolean caveMask;
    private final byte[] shoreDistance;
    private final byte everyShoreDistance;
    /** Whether the chunk has offsets at all. All of them can be zero, and {@link #shapedOffset} is null then. */
    private final boolean shaped;
    private final byte[] shapedOffset;
    private final boolean[] rock;
    private final byte[] valleyRoof;

    private ChunkWaterRaster(boolean provisional) {
        this.provisional = provisional;
        this.terrain = null;
        this.wideTerrain = null;
        this.head = null;
        this.wideHead = null;
        this.everyHead = Integer.MIN_VALUE;
        this.role = null;
        this.everyRole = WaterRole.NONE;
        this.tier = null;
        this.tiers = null;
        this.everyTier = null;
        this.feature = null;
        this.features = null;
        this.everyFeature = 0L;
        this.fluid = null;
        this.fluids = null;
        this.everyFluid = null;
        this.caveMask = false;
        this.shoreDistance = null;
        this.everyShoreDistance = MAX_SHORE_DISTANCE;
        this.shaped = false;
        this.shapedOffset = null;
        this.rock = null;
        this.valleyRoof = null;
    }

    ChunkWaterRaster(Heights terrain, Heads head, byte[] role, Palette<HydrologyTier> tiers, LongPalette features, Palette<String> fluids,
                     boolean caveMask, byte[] shoreDistance, byte[] shapedOffset, boolean[] rock, byte[] valleyRoof) {
        if (role.length != COLUMNS || shoreDistance.length != COLUMNS
                || (shapedOffset != null && shapedOffset.length != COLUMNS) || (rock != null && rock.length != COLUMNS)
                || (valleyRoof != null && valleyRoof.length != COLUMNS)) {
            throw new IllegalArgumentException("A chunk water raster needs " + COLUMNS + " entries per array");
        }
        this.provisional = false;
        this.terrain = terrain.narrow;
        this.wideTerrain = terrain.wide;
        this.head = head.narrow == null || same(head.narrow) ? null : head.narrow;
        this.wideHead = head.wide;
        this.everyHead = head.narrow == null ? Integer.MIN_VALUE : unpackHead(head.narrow[0]);
        this.role = same(role) ? null : role;
        this.everyRole = ROLES[role[0]];
        this.tier = tiers.indices;
        this.tiers = tiers.values();
        this.everyTier = tiers.seen[0];
        this.feature = features.indices;
        this.features = features.values();
        this.everyFeature = features.seen[0];
        this.fluid = fluids.indices;
        this.fluids = fluids.values();
        this.everyFluid = fluids.seen[0];
        this.caveMask = caveMask;
        this.shoreDistance = same(shoreDistance) ? null : shoreDistance;
        this.everyShoreDistance = shoreDistance[0];
        this.shaped = shapedOffset != null;
        this.shapedOffset = shapedOffset == null || shapedOffset[0] == 0 && same(shapedOffset) ? null : shapedOffset;
        this.rock = rock;
        this.valleyRoof = valleyRoof;
    }

    /** Whether the column is part of a rock group, above or below the water. One with the bank role has bank blocks grown over its top. */
    public boolean rock(int lx, int lz) {
        int index = index(lx, lz);
        return rock != null && rock[index];
    }

    public int terrainHeight(int lx, int lz) {
        int index = index(lx, lz);
        if (empty()) {
            throw new IllegalStateException((provisional ? "A provisional" : "An empty") + " water raster has no terrain heights; use the natural height");
        }
        return terrainAt(index);
    }

    /** Fractional correction for map shading. Generation reads terrainHeight directly. */
    public double bankOffset(int lx, int lz) {
        if (!shaped) {
            return 0D;
        }
        int index = index(lx, lz);
        return shapedOffset == null ? 0D : shapedOffset[index] / SHAPED_OFFSET_SCALE;
    }

    public int waterHead(int lx, int lz) {
        return headAt(index(lx, lz));
    }

    public WaterRole role(int lx, int lz) {
        int index = index(lx, lz);
        return role == null ? everyRole : ROLES[role[index]];
    }

    public HydrologyTier tier(int lx, int lz) {
        int index = index(lx, lz);
        return tier == null ? everyTier : tiers[tier[index] & 0xFF];
    }

    public long featureId(int lx, int lz) {
        int index = index(lx, lz);
        return feature == null ? everyFeature : features[feature[index] & 0xFF];
    }

    public String fluid(int lx, int lz) {
        int index = index(lx, lz);
        return fluid == null ? everyFluid : fluids[fluid[index] & 0xFF];
    }

    public int caveCeiling(int lx, int lz) {
        int index = index(lx, lz);
        return caveMask && headAt(index) != Integer.MIN_VALUE ? terrainAt(index) - 1 : Integer.MAX_VALUE;
    }

    /** The highest block a cave may carve in a dry column of a river valley, or {@link Integer#MAX_VALUE} without a limit. */
    public int valleyCaveCeiling(int lx, int lz) {
        int index = index(lx, lz);
        return caveMask && valleyRoof != null && valleyRoof[index] > 0 ? terrainAt(index) - valleyRoof[index] : Integer.MAX_VALUE;
    }

    public int shoreDistance(int lx, int lz) {
        int index = index(lx, lz);
        return shoreDistance == null ? everyShoreDistance : shoreDistance[index];
    }

    public long retainedBytes() {
        return HeapBytes.object(HeapBytes.references(18L) + Long.BYTES + Integer.BYTES + 4L) + HeapBytes.of(rock) + HeapBytes.of(valleyRoof)
                + bytes(terrain) + HeapBytes.of(wideTerrain) + bytes(head) + HeapBytes.of(wideHead) + HeapBytes.of(role)
                + HeapBytes.of(tier) + HeapBytes.of(tiers) + HeapBytes.of(feature) + HeapBytes.of(features) + HeapBytes.of(fluid)
                + HeapBytes.of(fluids) + HeapBytes.of(shoreDistance) + HeapBytes.of(shapedOffset);
    }

    public boolean provisional() {
        return provisional;
    }

    public boolean empty() {
        return terrain == null && wideTerrain == null;
    }

    private int terrainAt(int index) {
        return terrain != null ? terrain[index] : wideTerrain[index];
    }

    private int headAt(int index) {
        if (head != null) {
            return unpackHead(head[index]);
        }
        return wideHead == null ? everyHead : wideHead[index];
    }

    private static int unpackHead(short stored) {
        return stored == DRY ? Integer.MIN_VALUE : stored;
    }

    private static boolean same(byte[] values) {
        return Arrays.equals(values, 0, COLUMNS - 1, values, 1, COLUMNS);
    }

    private static boolean same(short[] values) {
        return Arrays.equals(values, 0, COLUMNS - 1, values, 1, COLUMNS);
    }

    private static long bytes(short[] array) {
        return array == null ? 0L : HeapBytes.array(array.length, Short.BYTES);
    }

    private static int index(int lx, int lz) {
        if (((lx | lz) & ~15) != 0) {
            throw new IndexOutOfBoundsException("Chunk column " + lx + "," + lz + " is outside 0..15");
        }
        return lz << 4 | lx;
    }

    /** Collects terrain heights, as ints from the first one that does not fit a short. */
    static final class Heights {
        private short[] narrow = new short[COLUMNS];
        private int[] wide;

        void set(int column, int height) {
            if (wide == null && height != (short) height) {
                wide = new int[COLUMNS];
                for (int index = 0; index < COLUMNS; index++) {
                    wide[index] = narrow[index];
                }
                narrow = null;
            }
            if (wide == null) {
                narrow[column] = (short) height;
            } else {
                wide[column] = height;
            }
        }
    }

    /** Collects water heads like {@link Heights}. A real head equal to {@link #DRY} needs ints too. */
    static final class Heads {
        private short[] narrow = new short[COLUMNS];
        private int[] wide;

        void set(int column, int head) {
            boolean dry = head == Integer.MIN_VALUE;
            if (wide == null && !dry && (head != (short) head || head == DRY)) {
                wide = new int[COLUMNS];
                for (int index = 0; index < COLUMNS; index++) {
                    wide[index] = unpackHead(narrow[index]);
                }
                narrow = null;
            }
            if (wide == null) {
                narrow[column] = dry ? DRY : (short) head;
            } else {
                wide[column] = head;
            }
        }
    }

    /** Indices and values stay null while there is only one value. */
    static final class Palette<T> {
        private byte[] indices;
        private final T[] seen;
        private int size;

        Palette(T[] seen) {
            if (seen.length != COLUMNS) {
                throw new IllegalArgumentException("A raster palette needs room for " + COLUMNS + " values");
            }
            this.seen = seen;
        }

        void set(int column, T value) {
            int found = 0;
            while (found < size && seen[found] != value) {
                found++;
            }
            if (found == size) {
                seen[size++] = value;
                if (size == 2) {
                    indices = new byte[COLUMNS];
                }
            }
            if (indices != null) {
                indices[column] = (byte) found;
            }
        }

        private T[] values() {
            return indices == null ? null : Arrays.copyOf(seen, size);
        }
    }

    static final class LongPalette {
        private byte[] indices;
        private final long[] seen = new long[COLUMNS];
        private int size;

        void set(int column, long value) {
            int found = 0;
            while (found < size && seen[found] != value) {
                found++;
            }
            if (found == size) {
                seen[size++] = value;
                if (size == 2) {
                    indices = new byte[COLUMNS];
                }
            }
            if (indices != null) {
                indices[column] = (byte) found;
            }
        }

        private long[] values() {
            return indices == null ? null : Arrays.copyOf(seen, size);
        }
    }
}
