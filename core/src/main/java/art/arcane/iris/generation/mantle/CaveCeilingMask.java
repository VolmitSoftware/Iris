package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.volmlib.util.math.PowerOfTwoCoordinates;


public final class CaveCeilingMask {
    static final int CONTAINMENT = 2;
    static final int ROOF = 2;
    static final int UNMASKED = Integer.MAX_VALUE;
    private static final int CHUNK = 16;
    public static final int FIELD = CHUNK + CONTAINMENT * 2;

    private CaveCeilingMask() {
    }

    public static boolean fill(int chunkX, int chunkZ, ChunkRasters rasters, int[] field, int[] ceilings) {
        ChunkWaterRaster own = ready(rasters.raster(chunkX, chunkZ), chunkX, chunkZ);
        if (own.empty()) {
            return false;
        }
        ChunkWaterRaster[] around = new ChunkWaterRaster[9];
        around[4] = own;
        int originX = (chunkX << 4) - CONTAINMENT;
        int originZ = (chunkZ << 4) - CONTAINMENT;
        for (int fz = 0; fz < FIELD; fz++) {
            int z = originZ + fz;
            int dz = (z >> 4) - chunkZ;
            for (int fx = 0; fx < FIELD; fx++) {
                int x = originX + fx;
                int slot = (dz + 1) * 3 + (x >> 4) - chunkX + 1;
                ChunkWaterRaster raster = around[slot];
                if (raster == null) {
                    raster = ready(rasters.raster(x >> 4, z >> 4), x >> 4, z >> 4);
                    around[slot] = raster;
                }
                int ceiling = raster.caveCeiling(x & 15, z & 15);
                field[fz * FIELD + fx] = ceiling == UNMASKED ? UNMASKED : ceiling - ROOF;
            }
        }
        boolean masked = false;
        for (int lz = 0; lz < CHUNK; lz++) {
            for (int lx = 0; lx < CHUNK; lx++) {
                int ceiling = UNMASKED;
                for (int fz = lz; fz <= lz + CONTAINMENT * 2; fz++) {
                    for (int fx = lx; fx <= lx + CONTAINMENT * 2; fx++) {
                        ceiling = Math.min(ceiling, field[fz * FIELD + fx]);
                    }
                }
                ceilings[PowerOfTwoCoordinates.packLocal16(lx, lz)] = ceiling;
                masked |= ceiling != UNMASKED;
            }
        }
        return masked;
    }

    /**
     * The limits under the dry ground of river valleys, or null where the chunk has none. Unlike {@link #fill} they only cut a cave
     * off: a cave does not close under them, so it keeps its shape up to the rock left over it.
     */
    public static int[] valleyCeilings(int chunkX, int chunkZ, ChunkRasters rasters) {
        ChunkWaterRaster raster = ready(rasters.raster(chunkX, chunkZ), chunkX, chunkZ);
        if (raster.empty()) {
            return null;
        }
        int[] ceilings = new int[CHUNK * CHUNK];
        boolean limited = false;
        for (int lz = 0; lz < CHUNK; lz++) {
            for (int lx = 0; lx < CHUNK; lx++) {
                int ceiling = raster.valleyCaveCeiling(lx, lz);
                ceilings[PowerOfTwoCoordinates.packLocal16(lx, lz)] = ceiling;
                limited |= ceiling != UNMASKED;
            }
        }
        return limited ? ceilings : null;
    }

    /** The lower of two sets of column limits, either of which may be null. */
    public static int[] lowest(int[] first, int[] second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        int[] lowest = new int[first.length];
        for (int column = 0; column < lowest.length; column++) {
            lowest[column] = Math.min(first[column], second[column]);
        }
        return lowest;
    }

    /** Highest y a water cave may open around a chunk. Its own river does not hold it down where the river has come down to the mouth. */
    static int[] waterCaveTops(int chunkX, int chunkZ, int shell, long ownRiver, int mouthLevel, ChunkRasters rasters) {
        int span = CHUNK + 2 * shell;
        int field = span + 2 * CONTAINMENT;
        int[] ceilings = new int[field * field];
        int originX = (chunkX << 4) - shell - CONTAINMENT;
        int originZ = (chunkZ << 4) - shell - CONTAINMENT;
        ChunkWaterRaster[] around = new ChunkWaterRaster[9];
        for (int fz = 0; fz < field; fz++) {
            int z = originZ + fz;
            for (int fx = 0; fx < field; fx++) {
                int x = originX + fx;
                int slot = ((z >> 4) - chunkZ + 1) * 3 + (x >> 4) - chunkX + 1;
                if (around[slot] == null) {
                    around[slot] = ready(rasters.raster(x >> 4, z >> 4), x >> 4, z >> 4);
                }
                boolean own = ownRiver != 0L && around[slot].featureId(x & 15, z & 15) == ownRiver && around[slot].waterHead(x & 15, z & 15) <= mouthLevel;
                int ceiling = own ? UNMASKED : around[slot].caveCeiling(x & 15, z & 15);
                ceilings[fz * field + fx] = ceiling == UNMASKED ? UNMASKED : ceiling - ROOF;
            }
        }
        int[] tops = new int[span * span];
        for (int gz = 0; gz < span; gz++) {
            for (int gx = 0; gx < span; gx++) {
                int top = UNMASKED;
                for (int fz = gz; fz <= gz + 2 * CONTAINMENT; fz++) {
                    for (int fx = gx; fx <= gx + 2 * CONTAINMENT; fx++) {
                        top = Math.min(top, ceilings[fz * field + fx]);
                    }
                }
                tops[gz * span + gx] = top;
            }
        }
        return tops;
    }

    public static ChunkWaterRaster ready(ChunkWaterRaster raster, int chunkX, int chunkZ) {
        if (raster.provisional()) {
            throw new IllegalStateException("The water raster for chunk " + chunkX + "," + chunkZ
                    + " is not planned yet, so its caves and falls cannot be generated.");
        }
        return raster;
    }

    @FunctionalInterface
    public interface ChunkRasters {
        ChunkWaterRaster raster(int chunkX, int chunkZ);
    }
}
