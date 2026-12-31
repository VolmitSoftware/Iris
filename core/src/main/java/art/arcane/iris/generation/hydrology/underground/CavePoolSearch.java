package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;

import java.util.Arrays;

/** Finds the highest level at which the rock around a floor holds a pool on its own. */
final class CavePoolSearch {
    private static final int SURFACE_DEPTH = CavePoolFiller.SURFACE_DEPTH;
    private static final long SALT_FREEBOARD = 0x43415646524244L;
    private static final CaveVoxel[] VOXELS = CaveVoxel.values();
    private static final int[] DX = {1, -1, 0, 0, 0, 0};
    private static final int[] DY = {0, 0, 0, 0, 1, -1};
    private static final int[] DZ = {0, 0, 1, -1, 0, 0};
    private static final int UP = 4;
    private static final int DOWN = 5;
    private static final byte FLUID_MATCH = 1;
    private static final byte FLUID_DIFFERS = 2;

    private final CarvedTerrain carved;
    private final CavePolicy.Pools pools;
    private final CaveRunoff.Fluid fluids;
    private final int siteX;
    private final int siteY;
    private final int siteZ;
    private final long seed;
    private final int radius;
    private final int depth;
    private final int size;
    private final int originX;
    private final int originY;
    private final int originZ;
    private final String fluid;
    private final byte[] voxels;
    private final byte[] fluidMatches;
    private final int[] limits;
    private final byte[] seen;
    private final byte[] walled;
    private final byte[] counted;
    private int[] queue = new int[256];
    private int[] walls = new int[256];

    CavePoolSearch(CarvedTerrain carved, CavePolicy.Pools pools, CaveRunoff.Fluid fluids, String fluid, int boxX, int boxZ, int radius,
                   int siteX, int siteY, int siteZ, long seed) {
        this.carved = carved;
        this.pools = pools;
        this.fluids = fluids;
        this.siteX = siteX;
        this.siteY = siteY;
        this.siteZ = siteZ;
        this.seed = seed;
        this.radius = radius;
        this.depth = pools.maxDepth();
        this.size = radius * 2 + 3;
        this.originX = boxX - radius - 1;
        this.originY = siteY - depth;
        this.originZ = boxZ - radius - 1;
        this.fluid = fluid;
        int volume = size * size * (depth * 2 + 1);
        this.voxels = new byte[volume];
        this.fluidMatches = new byte[volume];
        this.limits = new int[size * size];
        this.seen = new byte[volume];
        this.walled = new byte[volume];
        this.counted = new byte[size * size];
        Arrays.fill(limits, Integer.MIN_VALUE);
    }

    /** The pool here, or null where the rock holds none. Its area is not checked against the smallest one asked for. */
    CavePool pool() {
        Level[] passed = new Level[depth];
        int count = 0;
        for (int level = siteY; level < siteY + depth; level++) {
            // Each flood needs its own nonzero mark. Configured pools use at most 16 levels.
            if (count > 0 && count % 255 == 0) {
                Arrays.fill(seen, (byte) 0);
                Arrays.fill(walled, (byte) 0);
                Arrays.fill(counted, (byte) 0);
            }
            Level result = flood(level, (byte) (count % 255 + 1));
            if (result == null) {
                break;
            }
            passed[count++] = result;
        }
        int chosen = count - 1 - freeboard();
        return chosen < 0 ? null : pool(siteY + chosen, passed[chosen]);
    }

    private int freeboard() {
        HydrologySettings.IntRange range = pools.freeboard();
        long hash = CellHash.mix(seed, SALT_FREEBOARD + siteY, siteX, siteZ);
        return range.min() + (int) Math.floorMod(hash, (long) range.max() - range.min() + 1L);
    }

    private Level flood(int level, byte stamp) {
        int bottom = level - depth + 1;
        int start = index(siteX - originX, siteY - originY, siteZ - originZ);
        int queued = 1;
        int wallCount = 0;
        int area = 1;
        queue[0] = start;
        seen[start] = stamp;
        counted[start % (size * size)] = stamp;
        for (int head = 0; head < queued; head++) {
            int cell = queue[head];
            int column = cell % (size * size);
            int localX = column % size;
            int localZ = column / size;
            int localY = cell / (size * size);
            int y = originY + localY;
            if (y > limit(localX, localZ) || !sameFluid(cell, localX, localY, localZ)) {
                return null;
            }
            for (int direction = 0; direction < 6; direction++) {
                int neighbourY = y + DY[direction];
                int neighbourX = localX + DX[direction];
                int neighbourZ = localZ + DZ[direction];
                int neighbour = index(neighbourX, localY + DY[direction], neighbourZ);
                CaveVoxel voxel = voxel(neighbourX, localY + DY[direction], neighbourZ, neighbour);
                if (voxel == CaveVoxel.FOREIGN || direction == DOWN && neighbourY < bottom && voxel != CaveVoxel.SOLID) {
                    return null;
                }
                if (voxel == CaveVoxel.SOLID) {
                    if (walled[neighbour] != stamp) {
                        walled[neighbour] = stamp;
                        walls = grow(walls, wallCount);
                        walls[wallCount++] = neighbour;
                    }
                    continue;
                }
                if (direction == UP && neighbourY > level) {
                    continue;
                }
                if (Math.abs(neighbourX - radius - 1) > radius || Math.abs(neighbourZ - radius - 1) > radius) {
                    return null;
                }
                if (seen[neighbour] == stamp) {
                    continue;
                }
                seen[neighbour] = stamp;
                queue = grow(queue, queued);
                queue[queued++] = neighbour;
                int neighbourColumn = neighbour % (size * size);
                if (counted[neighbourColumn] != stamp) {
                    counted[neighbourColumn] = stamp;
                    if (++area > pools.maxArea()) {
                        return null;
                    }
                }
            }
        }
        return new Level(Arrays.copyOf(queue, queued), Arrays.copyOf(walls, wallCount), area);
    }

    private CavePool pool(int height, Level level) {
        return new CavePool(height, world(level.cells()), world(level.walls()), new long[0], level.area());
    }

    private long[] world(int[] cells) {
        long[] positions = new long[cells.length];
        for (int index = 0; index < cells.length; index++) {
            positions[index] = world(cells[index]);
        }
        return positions;
    }

    private long world(int cell) {
        int column = cell % (size * size);
        return CavePos.pack(originX + column % size, originY + cell / (size * size), originZ + column / size);
    }

    private int index(int localX, int localY, int localZ) {
        return (localY * size + localZ) * size + localX;
    }

    private CaveVoxel voxel(int localX, int localY, int localZ, int index) {
        byte known = voxels[index];
        if (known == 0) {
            CaveVoxel read = carved.voxel(originX + localX, originY + localY, originZ + localZ);
            voxels[index] = (byte) (read.ordinal() + 1);
            return read;
        }
        return VOXELS[known - 1];
    }

    private boolean sameFluid(int index, int localX, int localY, int localZ) {
        byte known = fluidMatches[index];
        if (known == 0) {
            known = fluid.equals(fluids.at(carved, originX + localX, originY + localY, originZ + localZ)) ? FLUID_MATCH : FLUID_DIFFERS;
            fluidMatches[index] = known;
        }
        return known == FLUID_MATCH;
    }

    private int limit(int localX, int localZ) {
        int column = localZ * size + localX;
        int known = limits[column];
        if (known != Integer.MIN_VALUE) {
            return known;
        }
        int x = originX + localX;
        int z = originZ + localZ;
        int surface = carved.surface(x, z);
        int lowest = Math.min(surface, Math.min(Math.min(carved.surface(x + 1, z), carved.surface(x - 1, z)),
                Math.min(carved.surface(x, z + 1), carved.surface(x, z - 1))));
        int limit = Math.min(roof(carved, x, z), lowest - SURFACE_DEPTH);
        limits[column] = limit;
        return limit;
    }

    /** The highest rock of a column. All that lies above it is open to the sky. */
    static int roof(CarvedTerrain carved, int x, int z) {
        int open = carved.surface(x, z);
        while (open > 0 && carved.voxel(x, open, z) == CaveVoxel.AIR) {
            open--;
        }
        return open;
    }

    private static int[] grow(int[] values, int count) {
        return count < values.length ? values : Arrays.copyOf(values, values.length * 2);
    }

    private record Level(int[] cells, int[] walls, int area) {
    }
}
