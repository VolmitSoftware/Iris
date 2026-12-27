package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongArrays;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Sinks pools into the cave floor around a site. A cell is only cut where the original rock beside and below it is
 * solid, so every pool is walled by rock it never touched, and the floor next to lower ground stays as a lip.
 */
final class CavePoolCutter {
    private static final int BLOCKED = -1;
    private static final int SURFACE_DEPTH = 6;
    private static final int SMALLEST_IN_FLIGHT = 8;
    private static final int UNKNOWN = Integer.MIN_VALUE;
    private static final byte FLUID_MATCHES = 1;
    private static final byte FLUID_DIFFERS = 2;
    private static final LongOpenHashSet NOTHING = new LongOpenHashSet(0);
    private static final double SHORE_WOBBLE = 0.36D;
    private static final double MOST_STRETCH = 0.35D;
    private static final double BED_SCALE = 4D;
    private static final long SALT_SHORE = 0x43555453484fL;
    private static final long SALT_BED = 0x435554424544L;
    private static final long SALT_TURN = 0x4355545455524eL;
    private static final int[] DX = {1, -1, 0, 0, 1, 1, -1, -1};
    private static final int[] DZ = {0, 0, 1, -1, 1, -1, 1, -1};

    private final CarvedTerrain carved;
    private final CavePolicy.Pools style;
    private final CaveRunoff.Fluid fluids;
    private final String fluid;
    private final int siteX;
    private final int siteZ;
    private final long shoreSeed;
    private final long bedSeed;
    private final int span;
    private final double spread;
    private final double shoreScale;
    private final double along;
    private final double across;
    private final double stretch;
    private final int smallest;
    private final double[] distances;
    private final LongOpenHashSet taken = new LongOpenHashSet();
    private final Long2IntOpenHashMap roofs = new Long2IntOpenHashMap();
    private final Long2ByteOpenHashMap fluidMatches = new Long2ByteOpenHashMap();

    CavePoolCutter(CarvedTerrain carved, CavePolicy.Pools style, CaveRunoff.Fluid fluids, String fluid, int siteX, int siteZ, int reach, long seed) {
        this.carved = carved;
        this.style = style;
        this.fluids = fluids;
        this.fluid = fluid;
        this.siteX = siteX;
        this.siteZ = siteZ;
        this.shoreSeed = CellHash.mix(seed, SALT_SHORE, siteX, siteZ);
        this.bedSeed = seed ^ SALT_BED;
        this.span = 2 * reach + 1;
        double widest = Math.sqrt(style.maxArea() / Math.PI);
        this.spread = style.steps() > 1 ? reach : Math.min(reach, widest * (1D + MOST_STRETCH));
        this.shoreScale = Math.clamp(spread * 0.6D, 4D, 12D);
        double turn = CellHash.unit(CellHash.mix(shoreSeed, SALT_TURN, siteX, siteZ)) * Math.PI;
        this.along = Math.cos(turn);
        this.across = Math.sin(turn);
        this.stretch = 1D + MOST_STRETCH * CellHash.unit(CellHash.mix(shoreSeed, SALT_TURN + 1L, siteX, siteZ));
        this.smallest = style.steps() > 1 ? Math.min(SMALLEST_IN_FLIGHT, style.minArea()) : style.minArea();
        this.distances = new double[span * span];
        Arrays.fill(distances, Double.NaN);
        roofs.defaultReturnValue(UNKNOWN);
    }

    /** The pools of one flight from the lowest up. The first takes in the natural pool here, or starts in the floor block. */
    List<CavePool> cut(CavePool natural, int floorY) {
        List<CavePool> flight = new ArrayList<>();
        LongOpenHashSet standing = natural == null ? new LongOpenHashSet() : new LongOpenHashSet(natural.wet());
        int level = natural == null ? floorY : natural.level();
        LongArrayList edge = new LongArrayList();
        for (long cell : standing) {
            if (CavePos.y(cell) == level) {
                edge.add(CavePos.pack(CavePos.x(cell), 0, CavePos.z(cell)));
            }
        }
        if (edge.isEmpty()) {
            edge.add(CavePos.pack(siteX, 0, siteZ));
        }
        taken.addAll(standing);
        for (int step = 0; step < style.steps(); step++) {
            LongOpenHashSet region = region(edge, level);
            CavePool pool = pool(region, level, step == 0 ? natural : null, standing);
            if (pool != null) {
                flight.add(pool);
            }
            if (region.isEmpty()) {
                break;
            }
            edge = new LongArrayList(region);
            level += style.cut();
            standing = new LongOpenHashSet();
        }
        return flight;
    }

    /** Columns joined to the edge whose floor the pool at this level may cut, no more than the largest pool holds. */
    private LongOpenHashSet region(LongArrayList edge, int level) {
        LongOpenHashSet seen = new LongOpenHashSet(edge);
        LongOpenHashSet region = new LongOpenHashSet();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        for (long column : edge) {
            if (top(CavePos.x(column), level, CavePos.z(column)) != BLOCKED) {
                region.add(column);
            }
            queue.enqueue(column);
        }
        while (!queue.isEmpty()) {
            long column = queue.dequeueLong();
            for (int side = 0; side < 4; side++) {
                int x = CavePos.x(column) + DX[side];
                int z = CavePos.z(column) + DZ[side];
                long next = CavePos.pack(x, 0, z);
                if (distance(x, z) <= spread && seen.add(next) && top(x, level, z) != BLOCKED) {
                    region.add(next);
                    queue.enqueue(next);
                }
            }
        }
        if (region.size() <= style.maxArea()) {
            return region;
        }
        long[] nearest = region.toLongArray();
        LongArrays.quickSort(nearest, (first, second) -> {
            int order = Double.compare(distance(CavePos.x(first), CavePos.z(first)), distance(CavePos.x(second), CavePos.z(second)));
            return order != 0 ? order : Long.compare(first, second);
        });
        return new LongOpenHashSet(nearest, 0, style.maxArea());
    }

    private CavePool pool(LongOpenHashSet region, int level, CavePool natural, LongOpenHashSet standing) {
        LongOpenHashSet cut = new LongOpenHashSet();
        LongArrayList cleared = new LongArrayList();
        for (long column : region) {
            int x = CavePos.x(column);
            int z = CavePos.z(column);
            if (holds(x, level, z, standing) && sameFluidBeside(x, level, z)) {
                cut.add(column);
            }
        }
        int joined = dropPuddles(cut, level, standing);
        if (natural != null && natural.area() + joined < smallest) {
            return pool(region, level, null, NOTHING);
        }
        if (cut.isEmpty()) {
            return natural;
        }
        LongOpenHashSet wet = new LongOpenHashSet(standing);
        for (long column : cut) {
            int x = CavePos.x(column);
            int z = CavePos.z(column);
            wet.add(CavePos.pack(x, level, z));
            for (int y = top(x, level, z); y > level; y--) {
                cleared.add(CavePos.pack(x, y, z));
            }
        }
        int area = cut.size() + (natural == null ? 0 : natural.area());
        for (int y = level - 1; y > level - style.maxDepth() && !cut.isEmpty(); y--) {
            cut = deepen(cut, y, standing);
            for (long column : cut) {
                wet.add(CavePos.pack(CavePos.x(column), y, CavePos.z(column)));
            }
        }
        taken.addAll(wet);
        return new CavePool(level, wet.toLongArray(), walls(wet), cleared.toLongArray(), area);
    }

    /** Uneven floor breaks a cut into several bodies. Those too small to be a pool go, and the columns joined to the natural pool are counted. */
    private int dropPuddles(LongOpenHashSet cut, int level, LongOpenHashSet standing) {
        LongOpenHashSet seen = new LongOpenHashSet();
        LongArrayList puddles = new LongArrayList();
        LongArrayList body = new LongArrayList();
        int joined = 0;
        for (long start : cut) {
            if (!seen.add(start)) {
                continue;
            }
            body.clear();
            body.add(start);
            boolean joins = false;
            for (int index = 0; index < body.size(); index++) {
                int x = CavePos.x(body.getLong(index));
                int z = CavePos.z(body.getLong(index));
                for (int side = 0; side < 4; side++) {
                    long next = CavePos.pack(x + DX[side], 0, z + DZ[side]);
                    joins |= standing.contains(CavePos.pack(x + DX[side], level, z + DZ[side]));
                    if (cut.contains(next) && seen.add(next)) {
                        body.add(next);
                    }
                }
            }
            if (joins) {
                joined += body.size();
            } else if (body.size() < smallest) {
                puddles.addAll(body);
            }
        }
        for (long column : puddles) {
            cut.remove(column);
        }
        return joined;
    }

    /** The columns that also hold fluid one block further down: the bed slopes in from the shore and wavers. */
    private LongOpenHashSet deepen(LongOpenHashSet above, int y, LongOpenHashSet standing) {
        LongOpenHashSet deeper = new LongOpenHashSet();
        for (long column : above) {
            int x = CavePos.x(column);
            int z = CavePos.z(column);
            int sides = CaveNoise.at(bedSeed + y, x, z, BED_SCALE) > 0D ? 8 : 4;
            boolean inside = true;
            for (int side = 0; side < sides && inside; side++) {
                inside = above.contains(CavePos.pack(x + DX[side], 0, z + DZ[side]))
                        || standing.contains(CavePos.pack(x + DX[side], y + 1, z + DZ[side]));
            }
            if (inside && holds(x, y, z, standing)) {
                deeper.add(column);
            }
        }
        return deeper;
    }

    /** Whether this rock cell can become fluid: rock beside it, two blocks of rock under it, or fluid of its own pool. */
    private boolean holds(int x, int y, int z, LongOpenHashSet standing) {
        if (y < 3 || taken.contains(CavePos.pack(x, y, z)) || carved.voxel(x, y, z) != CaveVoxel.SOLID) {
            return false;
        }
        for (int side = 0; side < 4; side++) {
            if (!closed(x + DX[side], y, z + DZ[side], standing)) {
                return false;
            }
        }
        return closed(x, y - 1, z, standing) && (standing.contains(CavePos.pack(x, y - 1, z)) || closed(x, y - 2, z, standing));
    }

    private boolean closed(int x, int y, int z, LongOpenHashSet standing) {
        long cell = CavePos.pack(x, y, z);
        return standing.contains(cell) || !taken.contains(cell) && carved.voxel(x, y, z) == CaveVoxel.SOLID;
    }

    private boolean sameFluidBeside(int x, int level, int z) {
        int bottom = Math.max(1, level - style.maxDepth());
        for (int side = 0; side < 4; side++) {
            if (!sameFluid(x + DX[side], level, z + DZ[side]) || !sameFluid(x + DX[side], bottom, z + DZ[side])) {
                return false;
            }
        }
        return sameFluid(x, level, z) && sameFluid(x, bottom, z);
    }

    private boolean sameFluid(int x, int y, int z) {
        long cell = CavePos.pack(x, y, z);
        byte known = fluidMatches.get(cell);
        if (known == 0) {
            known = fluid.equals(fluids.at(carved, x, y, z)) ? FLUID_MATCHES : FLUID_DIFFERS;
            fluidMatches.put(cell, known);
        }
        return known == FLUID_MATCHES;
    }

    private long[] walls(LongOpenHashSet wet) {
        LongOpenHashSet walls = new LongOpenHashSet();
        for (long cell : wet) {
            int x = CavePos.x(cell);
            int y = CavePos.y(cell);
            int z = CavePos.z(cell);
            for (int side = 0; side < 4; side++) {
                wall(x + DX[side], y, z + DZ[side], wet, walls);
            }
            wall(x, y - 1, z, wet, walls);
        }
        return walls.toLongArray();
    }

    private void wall(int x, int y, int z, LongOpenHashSet wet, LongOpenHashSet walls) {
        long cell = CavePos.pack(x, y, z);
        if (!wet.contains(cell)) {
            walls.add(cell);
        }
    }

    /** Top floor block of a column whose floor lies between the level and as far above it as the pool cuts, or BLOCKED. */
    private int top(int x, int level, int z) {
        if (level < 3 || carved.voxel(x, level, z) != CaveVoxel.SOLID) {
            return BLOCKED;
        }
        int top = level;
        while (carved.voxel(x, top + 1, z) == CaveVoxel.SOLID) {
            if (++top == level + style.cut()) {
                return BLOCKED;
            }
        }
        if (top > carved.surface(x, z) - SURFACE_DEPTH || carved.voxel(x, top + 1, z) != CaveVoxel.AIR
                || carved.voxel(x, top + 2, z) != CaveVoxel.AIR || top >= roof(x, z)) {
            return BLOCKED;
        }
        for (int y = level; y <= top; y++) {
            for (int side = 0; side < 4; side++) {
                if (carved.voxel(x + DX[side], y, z + DZ[side]) == CaveVoxel.FOREIGN) {
                    return BLOCKED;
                }
            }
        }
        return top;
    }

    private int roof(int x, int z) {
        long column = CavePos.pack(x, 0, z);
        int known = roofs.get(column);
        if (known == UNKNOWN) {
            known = CavePoolSearch.roof(carved, x, z);
            roofs.put(column, known);
        }
        return known;
    }

    /** Distance from the site, pulled longer one way and rippled so that the shore is not a circle. */
    private double distance(int x, int z) {
        int reach = span / 2;
        int localX = x - siteX + reach;
        int localZ = z - siteZ + reach;
        if (localX < 0 || localX >= span || localZ < 0 || localZ >= span) {
            return Double.POSITIVE_INFINITY;
        }
        int index = localZ * span + localX;
        if (Double.isNaN(distances[index])) {
            double length = (x - siteX) * along + (z - siteZ) * across;
            double width = ((z - siteZ) * along - (x - siteX) * across) * stretch;
            distances[index] = Math.hypot(length, width) * (1D + SHORE_WOBBLE * Math.max(0D, CaveNoise.at(shoreSeed, x, z, shoreScale) + 0.4D));
        }
        return distances[index];
    }
}
