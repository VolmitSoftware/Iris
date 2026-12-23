package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.List;

/** Turns planned pools into cave cells, with the crust, bed and rim the policy asks for. */
final class CavePoolDresser {
    private static final double CRUST_SCALE = 7D;
    private static final double RIM_SCALE = 5D;
    private static final double RIM_WOBBLE = 0.8D;
    private static final long SALT_CRUST = 0x4352555354L;
    private static final long SALT_RIM = 0x52494dL;
    private static final int[] DX = {1, -1, 0, 0, 1, 1, -1, -1};
    private static final int[] DZ = {0, 0, 1, -1, 1, -1, 1, -1};

    private final CarvedTerrain carved;
    private final CaveReach reach;
    private final CavePolicy.Pools style;
    private final CaveBlocks blocks;
    private final String fluid;
    private final long seed;
    private final HydrologyCaveCell wet;
    private final HydrologyCaveCell guard;
    private final HydrologyCaveCell air;

    CavePoolDresser(CarvedTerrain carved, CaveReach reach, CavePolicy.Pools style, CaveBlocks blocks, String fluid, long seed) {
        this.carved = carved;
        this.reach = reach;
        this.style = style;
        this.blocks = blocks;
        this.fluid = fluid;
        this.seed = seed;
        this.wet = new HydrologyCaveCell(HydrologyCaveAction.POOL_SOURCE, fluid);
        this.guard = new HydrologyCaveCell(HydrologyCaveAction.SEAL_GUARD, fluid);
        this.air = new HydrologyCaveCell(HydrologyCaveAction.POOL_AIR, fluid);
    }

    void dress(List<CavePool> flight, CaveCells out) {
        LongOpenHashSet columns = new LongOpenHashSet();
        if (style.rim() != null) {
            for (CavePool pool : flight) {
                for (long cell : pool.wet()) {
                    columns.add(column(cell));
                }
            }
        }
        for (CavePool pool : flight) {
            if (style.dressed()) {
                dress(pool, columns, out);
            } else {
                fill(pool, out);
            }
            for (long cell : pool.cleared()) {
                out.add(cell, air);
            }
        }
    }

    private void fill(CavePool pool, CaveCells out) {
        for (long cell : pool.wet()) {
            out.add(cell, wet);
        }
        for (long cell : pool.walls()) {
            out.add(cell, guard);
        }
    }

    private void dress(CavePool pool, LongOpenHashSet columns, CaveCells out) {
        double crusted = CaveNoise.threshold(style.crustCover());
        for (long cell : pool.wet()) {
            NativeBlockState crust = style.crust() == null || CavePos.y(cell) != pool.level()
                    || CaveNoise.at(seed ^ SALT_CRUST, CavePos.x(cell), CavePos.z(cell), CRUST_SCALE) >= crusted
                    ? null : solid(style.crust(), cell);
            out.add(cell, crust == null ? wet : new HydrologyCaveCell(HydrologyCaveAction.POOL_CRUST, fluid, crust));
        }
        LongOpenHashSet walls = new LongOpenHashSet(pool.walls());
        for (long cell : pool.walls()) {
            NativeBlockState lining = CavePos.y(cell) < pool.level() ? solid(style.bed(), cell)
                    : CavePos.y(cell) == pool.level() && floor(cell) ? solid(style.rim(), cell) : null;
            out.add(cell, lining == null ? guard : new HydrologyCaveCell(HydrologyCaveAction.POOL_LINING, fluid, lining));
        }
        if (style.rim() != null) {
            rim(pool, walls, columns, out);
        }
    }

    /** Spreads outward from the shore over floor within one block of the surface. */
    private void rim(CavePool pool, LongOpenHashSet walls, LongOpenHashSet columns, CaveCells out) {
        LongOpenHashSet seen = new LongOpenHashSet();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        LongArrayFIFOQueue shores = new LongArrayFIFOQueue();
        for (long cell : pool.wet()) {
            if (CavePos.y(cell) == pool.level()) {
                seen.add(column(cell));
                queue.enqueue(column(cell));
                shores.enqueue(column(cell));
            }
        }
        while (!queue.isEmpty()) {
            long from = queue.dequeueLong();
            long shore = shores.dequeueLong();
            for (int side = 0; side < 8; side++) {
                int x = CavePos.x(from) + DX[side];
                int z = CavePos.z(from) + DZ[side];
                long column = CavePos.pack(x, 0, z);
                double distance = Math.hypot(x - CavePos.x(shore), z - CavePos.z(shore));
                if (distance > 1D && distance > style.rimWidth() + RIM_WOBBLE * CaveNoise.at(seed ^ SALT_RIM, x, z, RIM_SCALE)
                        || !reach.holds(x, z) || !seen.add(column)) {
                    continue;
                }
                int y = shoreFloor(x, pool.level(), z);
                if (y < 0) {
                    continue;
                }
                long cell = CavePos.pack(x, y, z);
                NativeBlockState block = walls.contains(cell) || columns.contains(column) ? null : solid(style.rim(), cell);
                if (block != null) {
                    out.add(cell, new HydrologyCaveCell(HydrologyCaveAction.POOL_RIM, fluid, block));
                }
                queue.enqueue(column);
                shores.enqueue(shore);
            }
        }
    }

    private int shoreFloor(int x, int level, int z) {
        for (int y = level + 1; y >= level - 1; y--) {
            if (floor(CavePos.pack(x, y, z))) {
                return y;
            }
        }
        return -1;
    }

    private boolean floor(long cell) {
        int x = CavePos.x(cell);
        int y = CavePos.y(cell);
        int z = CavePos.z(cell);
        return carved.voxel(x, y, z) == CaveVoxel.SOLID && carved.voxel(x, y + 1, z) == CaveVoxel.AIR;
    }

    private NativeBlockState solid(IrisMaterialPalette palette, long cell) {
        return blocks.solid(palette, CavePos.x(cell), CavePos.y(cell), CavePos.z(cell));
    }

    private static long column(long cell) {
        return CavePos.pack(CavePos.x(cell), 0, CavePos.z(cell));
    }
}
