package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.mantle.MantleWriter;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

public final class CavePoolFiller {
    public static final int REACH = 16;
    static final int SURFACE_DEPTH = 3;
    private static final int SETTLE_LIMIT = 4096;
    private static final int LEVEL_REACH = 3;
    private static final long NOWHERE = Long.MIN_VALUE;
    private static final long SALT_SITES = 0x43415645534954L;
    private static final long SALT_COLUMN = 0x434156434f4c00L;
    private static final long SALT_FLOOR = 0x4341564652L << 20;
    private static final long SALT_DENSITY = 0x43415644454e53L;
    private static final long SALT_STREAM = 0x53545245414dL;
    private static final long SALT_RADIUS = 0x43415652414400L;
    private static final int[] DX = {1, -1, 0, 0};
    private static final int[] DZ = {0, 0, 1, -1};

    private final HydrologySettings.CavePools pools;
    private final CavePolicy.Pools base;
    private final CavePolicies policies;
    private final CaveBlocks blocks;
    private final Set<String> fluids;
    private final float density;
    private final int deepLine;

    public CavePoolFiller(HydrologySettings settings, int worldMinimumY) {
        this(settings, CavePolicies.none(settings), CaveBlocks.NONE, worldMinimumY);
    }

    public CavePoolFiller(HydrologySettings settings, CavePolicies policies, CaveBlocks blocks, int worldMinimumY) {
        this.pools = settings.underground().cavePools();
        this.base = CavePolicy.Pools.of(pools);
        this.policies = policies;
        this.blocks = blocks;
        this.fluids = settings.fluids().keySet();
        this.density = settings.density();
        this.deepLine = pools.deepFluidMaxY() - worldMinimumY;
        int height = settings.maxY() - settings.minY();
        if (pools.enabled() && pools.deepFluid() != null && (deepLine < 0 || deepLine >= height)) {
            throw new IllegalStateException("Hydrology underground.cavePools.deepFluidMaxY " + pools.deepFluidMaxY()
                    + " is outside this world, which spans Y " + worldMinimumY + " to " + (worldMinimumY + height - 1));
        }
    }

    public void fill(int chunkX, int chunkZ, Supplier<? extends CarvedTerrain> terrain, MantleWriter writer, long seed) {
        if (!pools.enabled() || density == 0f) {
            return;
        }
        int attempts = attempts(policies.density(), seed, chunkX, chunkZ);
        CarvedTerrain carved = null;
        for (int attempt = 0; attempt < attempts; attempt++) {
            if (density < 1f && CellHash.unit(CellHash.mix(seed, SALT_DENSITY + attempt, chunkX, chunkZ)) >= density) {
                continue;
            }
            if (carved == null) {
                carved = terrain.get();
            }
            long column = CellHash.mix(seed, SALT_COLUMN + attempt, chunkX, chunkZ);
            int x = (chunkX << 4) + (int) (column & 15);
            int z = (chunkZ << 4) + (int) ((column >>> 4) & 15);
            IntArrayList floors = floors(x, z, carved);
            int any = pick(floors, x, z, seed);
            for (int floor = 0; floor < floors.size(); floor++) {
                int y = floors.getInt(floor);
                CavePolicy.Pools style = style(carved, x, y, z);
                if ((style != base || y == any) && attempt < attempts(style.density(), seed, chunkX, chunkZ)) {
                    pool(chunkX, chunkZ, attempt, carved, style, x, y, z, writer, seed);
                }
            }
        }
    }

    private void pool(int chunkX, int chunkZ, int attempt, CarvedTerrain carved, CavePolicy.Pools style, int x, int y, int z,
                      MantleWriter writer, long seed) {
        int radius = radius(style, CellHash.mix(seed, SALT_RADIUS + attempt, x, z));
        if (style.streamChance() > 0 && CellHash.unit(CellHash.mix(seed, SALT_STREAM + attempt, x, z)) < style.streamChance()
                && CaveRunoff.stream(carved, writer, x, y - 1, z, seed, Math.min(radius, REACH - 1), this::siteFluid)) {
            return;
        }
        CaveReach reach = CaveReach.around(chunkX, chunkZ);
        int boxX = reach.centerX(x, radius);
        int boxZ = reach.centerZ(z, radius);
        long site = style.cut() == 0 ? NOWHERE : level(carved, boxX, y, boxZ) ? CavePos.pack(boxX, y, boxZ)
                : level(carved, x, y, z) ? CavePos.pack(x, y, z) : NOWHERE;
        if (site == NOWHERE) {
            site = settle(carved, reach, boxX, boxZ, radius, style.cut() > 0 ? radius : 0, x, y, z, seed);
        }
        if (site == NOWHERE) {
            return;
        }
        CavePolicy.Pools chosen = style(carved, CavePos.x(site), CavePos.y(site), CavePos.z(site));
        if (attempt < attempts(chosen.density(), seed, chunkX, chunkZ)) {
            place(carved, reach, chosen, boxX, boxZ, Math.min(radius, chosen.radius().max()), site, writer, seed);
        }
    }

    private void place(CarvedTerrain carved, CaveReach reach, CavePolicy.Pools style, int boxX, int boxZ, int radius, long site,
                       MantleWriter writer, long seed) {
        int x = CavePos.x(site);
        int y = CavePos.y(site);
        int z = CavePos.z(site);
        if (Math.abs(x - boxX) > radius || Math.abs(z - boxZ) > radius) {
            return;
        }
        String fluid = siteFluid(carved, x, y, z);
        CavePool natural = new CavePoolSearch(carved, style, this::fluid, fluid, boxX, boxZ, radius, x, y, z, seed).pool();
        List<CavePool> flight = style.cut() == 0 ? natural == null ? List.of() : List.of(natural)
                : new CavePoolCutter(carved, style, this::fluid, fluid, x, z, Math.min(radius, reach.margin(x, z)), seed).cut(natural, y - 1);
        int area = 0;
        for (CavePool pool : flight) {
            area += pool.area();
        }
        if (area < style.minArea() || style.cut() > 0 && (area == 0 || carved.structureNear(x, y, z))) {
            return;
        }
        CaveCells cells = new CaveCells();
        new CavePoolDresser(carved, reach, style, blocks, fluid, seed).dress(flight, cells);
        cells.flush(writer);
    }

    private static int attempts(double density, long seed, int chunkX, int chunkZ) {
        int whole = (int) density;
        return whole + (CellHash.unit(CellHash.mix(seed, SALT_SITES, chunkX, chunkZ)) < density - whole ? 1 : 0);
    }

    private static int radius(CavePolicy.Pools style, long hash) {
        HydrologySettings.IntRange range = style.radius();
        return range.min() + (int) (CellHash.unit(hash) * (range.max() - range.min() + 1));
    }

    private CavePolicy.Pools style(CarvedTerrain carved, int x, int y, int z) {
        CavePolicy policy = carved.policy(x, y, z);
        return policy == null || policy.pools() == null ? base : policy.pools();
    }

    /** The lowest air block above each open floor in this column. */
    static IntArrayList floors(int x, int z, CarvedTerrain carved) {
        IntArrayList floors = new IntArrayList();
        int top = carved.surface(x, z) - SURFACE_DEPTH;
        boolean below = carved.voxel(x, 0, z) == CaveVoxel.SOLID;
        for (int y = 1; y <= top; y++) {
            CaveVoxel voxel = carved.voxel(x, y, z);
            if (voxel == CaveVoxel.AIR && below) {
                floors.add(y);
            }
            below = voxel == CaveVoxel.SOLID;
        }
        return floors;
    }

    /** One of these floors, or -1 if there are none. */
    static int pick(IntArrayList floors, int x, int z, long seed) {
        int chosen = -1;
        long chosenHash = Long.MAX_VALUE;
        for (int floor = 0; floor < floors.size(); floor++) {
            int y = floors.getInt(floor);
            long hash = floorHash(seed, x, y, z);
            if (hash < chosenHash) {
                chosenHash = hash;
                chosen = y;
            }
        }
        return chosen;
    }

    /** Whether the cave floor lies right under this block and stays level for a few blocks on every side, so a pool can be cut here. */
    private static boolean level(CarvedTerrain carved, int x, int y, int z) {
        for (int side = 0; side < 4; side++) {
            for (int step = 0; step <= LEVEL_REACH; step++) {
                int sideX = x + DX[side] * step;
                int sideZ = z + DZ[side] * step;
                if (carved.voxel(sideX, y, sideZ) != CaveVoxel.AIR || carved.voxel(sideX, y - 1, sideZ) != CaveVoxel.SOLID) {
                    return false;
                }
            }
        }
        return true;
    }

    /** The lowest floor in the box a drop of water reaches from here, among those with this much reach on every side. */
    private static long settle(CarvedTerrain carved, CaveReach reach, int boxX, int boxZ, int radius, int margin, int startX, int startY, int startZ,
                               long seed) {
        long start = CavePos.pack(startX, startY, startZ);
        long best = reach.margin(startX, startZ) >= margin ? start : NOWHERE;
        long bestHash = floorHash(seed, startX, startY, startZ);
        LongOpenHashSet visited = new LongOpenHashSet();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        visited.add(start);
        queue.enqueue(start);
        while (!queue.isEmpty() && visited.size() <= SETTLE_LIMIT) {
            long cell = queue.dequeueLong();
            int x = CavePos.x(cell);
            int y = CavePos.y(cell);
            int z = CavePos.z(cell);
            CaveVoxel below = carved.voxel(x, y - 1, z);
            if (below == CaveVoxel.AIR) {
                long fall = CavePos.pack(x, y - 1, z);
                if (visited.add(fall)) {
                    queue.enqueue(fall);
                }
                continue;
            }
            if (below != CaveVoxel.SOLID) {
                continue;
            }
            long hash = floorHash(seed, x, y, z);
            if ((best == NOWHERE || y < CavePos.y(best) || y == CavePos.y(best) && hash < bestHash) && reach.margin(x, z) >= margin) {
                best = cell;
                bestHash = hash;
            }
            for (int direction = 0; direction < 4; direction++) {
                int nextX = x + DX[direction];
                int nextZ = z + DZ[direction];
                if (Math.abs(nextX - boxX) > radius || Math.abs(nextZ - boxZ) > radius) {
                    continue;
                }
                long next = CavePos.pack(nextX, y, nextZ);
                if (!visited.contains(next) && carved.voxel(nextX, y, nextZ) == CaveVoxel.AIR) {
                    visited.add(next);
                    queue.enqueue(next);
                }
            }
        }
        return best;
    }

    private static long floorHash(long seed, int x, int y, int z) {
        return CellHash.mix(seed, SALT_FLOOR + y, x, z);
    }

    private String fluid(CarvedTerrain carved, int x, int y, int z) {
        String policy = carved.caveFluid(x, y, z);
        if (policy != null) {
            return policy;
        }
        return pools.deepFluid() != null && y <= deepLine ? pools.deepFluid() : pools.fluid();
    }

    private String siteFluid(CarvedTerrain carved, int x, int y, int z) {
        String fluid = fluid(carved, x, y, z);
        if (!fluids.contains(fluid)) {
            throw new IllegalStateException("Cave pool at " + x + "," + y + "," + z + " names fluid '" + fluid
                    + "', which is not one of the hydrology fluids " + fluids);
        }
        return fluid;
    }
}
