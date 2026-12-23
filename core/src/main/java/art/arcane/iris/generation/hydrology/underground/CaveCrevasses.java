package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.mantle.MantleWriter;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Long cracks in cave floors, planned against the original rock like {@link CaveRunoff}. */
public final class CaveCrevasses {
    /** Blocks of open crack above the fluid or fill. */
    static final int OPEN_ABOVE_FILL = 2;
    /** Blocks of length a crack needs for each block of depth: one end rises a block a step, the other is steep. */
    static final double RUN_PER_DEPTH = 1.5D;
    private static final int TRIES = 6;
    private static final int SURFACE_DEPTH = 6;
    private static final int ROCK_BELOW = 3;
    private static final int LEAST_DEPTH = 3;
    private static final int LEAST_FORK = 5;
    private static final double TIP = 0.6D;
    private static final double[] TURNS = {0D, 0.45D, -0.45D};
    private static final int[] DX = {1, -1, 0, 0, 1, 1, -1, -1};
    private static final int[] DZ = {0, 0, 1, -1, 1, -1, 1, -1};
    private static final long SALT_SITE = 0x435245564153L;
    private static final long SALT_SHAPE = 0x534841504543L;
    private static final long SALT_FORK = 0x464f524b43L;
    private static final long SALT_LID = 0x4c4944435256L;
    private static final long SALT_RUBBLE = 0x525542424c45L;

    private final CavePolicies policies;
    private final CaveBlocks blocks;

    public CaveCrevasses(CavePolicies policies, CaveBlocks blocks) {
        this.policies = policies;
        this.blocks = blocks;
    }

    public void open(int chunkX, int chunkZ, Supplier<? extends CarvedTerrain> terrain, MantleWriter writer, long seed) {
        long chunk = CellHash.mix(seed, SALT_SITE, chunkX, chunkZ);
        double roll = CellHash.unit(chunk);
        if (roll >= policies.crevasseChance()) {
            return;
        }
        CarvedTerrain carved = terrain.get();
        CaveReach reach = CaveReach.around(chunkX, chunkZ);
        for (int attempt = 0; attempt < TRIES; attempt++) {
            long column = CellHash.mix(chunk, attempt, chunkX, chunkZ);
            int x = (chunkX << 4) + (int) (column & 15);
            int z = (chunkZ << 4) + (int) ((column >>> 4) & 15);
            IntArrayList floors = CavePoolFiller.floors(x, z, carved);
            floors.removeIf((int y) -> y < 2 || !cracks(style(carved, x, y - 1, z), roll));
            int floor = CavePoolFiller.pick(floors, x, z, column) - 1;
            if (floor > 0 && new Crack(carved, reach, style(carved, x, floor, z), column, seed).open(x, floor, z, writer)) {
                return;
            }
        }
    }

    private static boolean cracks(CavePolicy.Crevasses style, double roll) {
        return style != null && roll < style.chance();
    }

    private static CavePolicy.Crevasses style(CarvedTerrain carved, int x, int floor, int z) {
        CavePolicy policy = carved.policy(x, floor + 1, z);
        return policy == null ? null : policy.crevasses();
    }

    /** A point on the middle line of the crack: the cave floor there and the solid depth under it. */
    private record Point(double x, double z, int floor, int rock) {
        private int blockX() {
            return (int) Math.round(x);
        }

        private int blockZ() {
            return (int) Math.round(z);
        }

        private boolean sharesColumn(Point other) {
            return blockX() == other.blockX() && blockZ() == other.blockZ();
        }
    }

    /** One column of the crack, open from its bottom up to the cave floor. */
    private static final class Shaft {
        private final int floor;
        private final boolean path;
        private int bottom;
        private int middle;

        private Shaft(int floor, boolean path, int bottom, int middle) {
            this.floor = floor;
            this.path = path;
            this.bottom = bottom;
            this.middle = middle;
        }
    }

    private final class Crack {
        private final CarvedTerrain carved;
        private final CaveReach reach;
        private final CavePolicy.Crevasses style;
        private final long hash;
        private final long seed;
        private final double halfWidth;
        private final int depth;
        private final Long2ObjectLinkedOpenHashMap<Shaft> shafts = new Long2ObjectLinkedOpenHashMap<>();
        private final CaveCells cells = new CaveCells();

        private Crack(CarvedTerrain carved, CaveReach reach, CavePolicy.Crevasses style, long hash, long seed) {
            this.carved = carved;
            this.reach = reach;
            this.style = style;
            this.hash = CellHash.mix(hash, SALT_SHAPE, 0, 0);
            this.seed = seed;
            this.halfWidth = (style.width().min() + unit(1) * (style.width().max() - style.width().min())) / 2D;
            this.depth = draw(style.depth(), unit(2));
        }

        private boolean open(int x, int floor, int z, MantleWriter writer) {
            int length = draw(style.length(), unit(3));
            double heading = unit(4) * 2D * Math.PI;
            double startX = x + unit(5) - 0.5D;
            double startZ = z + unit(6) - 0.5D;
            List<Point> line = List.of();
            for (int turn = 0; turn < 2 && line.size() < style.length().min(); turn++) {
                line = line(startX, floor, startZ, heading + turn * 0.5D * Math.PI, length);
            }
            if (line.size() < style.length().min()) {
                return false;
            }
            int[] depths = depths(line);
            int deepest = 0;
            for (int at : depths) {
                deepest = Math.max(deepest, at);
            }
            if (deepest < style.depth().min() || carved.structureNear(x, floor, z)) {
                return false;
            }
            path(line, depths);
            for (int index = 0; index < line.size(); index++) {
                double along = (index + 0.5D) / line.size();
                widen(line.get(index), Math.max(TIP, halfWidth * Math.pow(Math.sin(Math.PI * along), 0.6D)), depths[index]);
            }
            fork(line, depths);
            dress();
            cells.flush(writer);
            return true;
        }

        /** The middle line, traced from the start both ways until it is long enough or runs out of sound floor. */
        private List<Point> line(double x, int floor, double z, double heading, int length) {
            Point start = point(x, floor, z);
            if (start == null) {
                return List.of();
            }
            int ahead = length / 4 + (int) (unit(7) * length / 2D);
            List<Point> forward = trace(start, heading, ahead, 0);
            List<Point> back = trace(start, heading + Math.PI, length - 1 - forward.size(), 1);
            if (forward.size() == ahead && forward.size() + 1 + back.size() < length) {
                forward = trace(start, heading, length - 1 - back.size(), 0);
            }
            List<Point> line = new ArrayList<>(back.reversed());
            line.add(start);
            line.addAll(forward);
            return line;
        }

        private List<Point> trace(Point start, double heading, int steps, int salt) {
            List<Point> points = new ArrayList<>();
            Point last = start;
            double lean = 0D;
            for (int step = 1; step <= steps; step++) {
                double wander = 0.75D * CaveNoise.at(hash + salt, step, salt, 9D);
                Point next = null;
                for (int turn = 0; turn < TURNS.length && next == null; turn++) {
                    double direction = heading + lean + wander + TURNS[turn];
                    next = point(last.x + Math.cos(direction), last.floor, last.z + Math.sin(direction));
                    lean += next == null ? 0D : TURNS[turn] * 0.6D;
                }
                if (next == null) {
                    break;
                }
                points.add(next);
                last = next;
            }
            return points;
        }

        private Point point(double x, int floor, double z) {
            int blockX = (int) Math.round(x);
            int blockZ = (int) Math.round(z);
            if (reach.margin(blockX, blockZ) < Math.ceil(halfWidth) + 1D) {
                return null;
            }
            int top = floor(blockX, floor, blockZ);
            int rock = top < 0 || style(carved, blockX, top, blockZ) != style ? 0 : rock(blockX, top, blockZ);
            return rock < LEAST_DEPTH ? null : new Point(x, z, top, rock);
        }

        /** How deep each point goes: a slope out at one end, a steep face at the other. */
        private int[] depths(List<Point> line) {
            int count = line.size();
            boolean slopeFirst = unit(8) < 0.5D;
            double most = Math.min(depth, 1D + count / RUN_PER_DEPTH);
            int[] depths = new int[count];
            int before = 0;
            for (int step = 0; step < count; step++) {
                int index = slopeFirst ? step : count - 1 - step;
                Point point = line.get(index);
                double uneven = 1.1D * CaveNoise.at(hash + 2L, index, 2, 5D);
                int wanted = (int) Math.round(Math.min(most + Math.min(0D, uneven), Math.min(1D + step * 0.9D, 1D + (count - 1 - step) * 2.4D)));
                if (step > 0) {
                    Point outside = line.get(slopeFirst ? index - 1 : index + 1);
                    wanted = Math.min(wanted, before + point.floor - outside.floor + (point.sharesColumn(outside) ? 0 : 1));
                }
                depths[index] = Math.clamp(wanted, 1, Math.min(point.rock, depth));
                before = depths[index];
            }
            return depths;
        }

        /** The columns along the middle keep their planned depth, so the slope out stays one block a step. */
        private void path(List<Point> line, int[] depths) {
            for (int index = 0; index < line.size(); index++) {
                Point point = line.get(index);
                shaft(point.blockX(), point.floor, point.blockZ(), depths[index], point.floor - depths[index] + 1, true);
                Point last = line.get(Math.max(0, index - 1));
                if (point.blockX() != last.blockX() && point.blockZ() != last.blockZ()) {
                    int corner = Math.min(depths[index], depths[index - 1]);
                    shaft(last.blockX(), last.floor, point.blockZ(), corner, last.floor - corner + 1, true);
                }
            }
        }

        private void fork(List<Point> line, int[] depths) {
            if (unit(9) >= style.forkChance()) {
                return;
            }
            int from = (int) (line.size() * (0.35D + 0.3D * unit(10)));
            Point origin = line.get(from);
            Point next = line.get(Math.min(line.size() - 1, from + 2));
            Point previous = line.get(Math.max(0, from - 2));
            double side = (unit(11) < 0.5D ? -1D : 1D) * (0.6D + 0.45D * unit(12));
            double heading = Math.atan2(next.z - previous.z, next.x - previous.x) + (unit(13) < 0.5D ? Math.PI : 0D) + side;
            List<Point> branch = trace(origin, heading, (int) (line.size() * (0.35D + 0.25D * unit(14))), 3);
            if (branch.size() < LEAST_FORK) {
                return;
            }
            int[] branchDepths = new int[branch.size()];
            for (int index = 0; index < branchDepths.length; index++) {
                double left = 1D - (index + 0.5D) / branch.size();
                branchDepths[index] = Math.clamp(Math.round(depths[from] * Math.min(1D, left * 1.6D)), 1, branch.get(index).rock);
            }
            path(branch, branchDepths);
            for (int index = 0; index < branchDepths.length; index++) {
                double left = 1D - (index + 0.5D) / branch.size();
                widen(branch.get(index), Math.max(TIP, 0.75D * halfWidth * Math.pow(left, 0.6D)), branchDepths[index]);
            }
        }

        /** Opens the columns around one point. The sides close in toward the bottom and the edge is ragged. */
        private void widen(Point point, double half, int deep) {
            int extent = (int) Math.ceil(half) + 1;
            int middle = point.floor - deep + 1;
            for (int z = point.blockZ() - extent; z <= point.blockZ() + extent; z++) {
                for (int x = point.blockX() - extent; x <= point.blockX() + extent; x++) {
                    double distance = Math.hypot(x - point.x, z - point.z);
                    double edge = half + (half > 1D ? 0.35D * CaveNoise.at(seed ^ SALT_SHAPE, x, z, 3D) : 0D);
                    if (distance <= edge && reach.margin(x, z) >= 0) {
                        double out = Math.max(0D, distance / edge - 0.5D) * 2D;
                        shaft(x, point.floor, z, Math.max(1, (int) Math.round(deep * (1D - 0.45D * out * out))), middle, false);
                    }
                }
            }
        }

        private void shaft(int x, int nearFloor, int z, int deep, int middle, boolean path) {
            long column = CavePos.pack(x, 0, z);
            Shaft known = shafts.get(column);
            if (known != null && known.path) {
                return;
            }
            int floor = known == null ? floor(x, nearFloor, z) : known.floor;
            if (floor < 0 || style(carved, x, floor, z) != style) {
                return;
            }
            int rock = rock(x, floor, z);
            if (rock < 1) {
                return;
            }
            int bottom = floor - Math.min(deep, rock) + 1;
            if (known == null) {
                shafts.put(column, new Shaft(floor, path, bottom, middle));
            } else {
                known.bottom = Math.min(known.bottom, bottom);
                known.middle = Math.min(known.middle, middle);
            }
        }

        private int floor(int x, int near, int z) {
            for (int y = near + 2; y >= near - 2; y--) {
                if (carved.voxel(x, y, z) == CaveVoxel.SOLID && carved.voxel(x, y + 1, z) == CaveVoxel.AIR) {
                    return carved.voxel(x, y + 2, z) == CaveVoxel.AIR && y <= carved.surface(x, z) - SURFACE_DEPTH ? y : -1;
                }
            }
            return -1;
        }

        /** Blocks this column can open downward: rock on every side of each and three more blocks of it underneath. */
        private int rock(int x, int floor, int z) {
            int open = 0;
            while (open < depth && sound(x, floor, floor - open, z)) {
                open++;
            }
            int below = 0;
            while (below < ROCK_BELOW && carved.voxel(x, floor - open - below, z) == CaveVoxel.SOLID) {
                below++;
            }
            return open - (ROCK_BELOW - below);
        }

        private boolean sound(int x, int floor, int y, int z) {
            if (carved.voxel(x, y, z) != CaveVoxel.SOLID) {
                return false;
            }
            for (int side = 0; side < 8; side++) {
                CaveVoxel beside = carved.voxel(x + DX[side], y, z + DZ[side]);
                if (beside == CaveVoxel.FOREIGN || side < 4 && beside == CaveVoxel.AIR && y <= floor - OPEN_ABOVE_FILL) {
                    return false;
                }
            }
            return true;
        }

        private void dress() {
            int waterline = waterline();
            LongOpenHashSet lid = lid();
            for (long column : shafts.keySet()) {
                int x = CavePos.x(column);
                int z = CavePos.z(column);
                Shaft shaft = shafts.get(column);
                boolean bridged = lid.contains(column);
                int filled = style.fluid() != null || style.fill() == null ? shaft.bottom - 1
                        : Math.min(shaft.floor - OPEN_ABOVE_FILL, shaft.middle + draw(style.bottomDepth(), unit(15)) - 1);
                boolean rubble = !bridged && !shaft.path && style.lid() != null && shaft.floor - Math.max(shaft.bottom, filled) >= LEAST_DEPTH
                        && CellHash.unit(CellHash.mix(seed, SALT_RUBBLE, x, z)) < 0.4D;
                for (int y = shaft.bottom; y <= shaft.floor; y++) {
                    NativeBlockState block = y == shaft.floor && bridged ? blocks.solid(style.lid(), x, y, z)
                            : y <= filled ? blocks.at(style.fill(), x, y, z)
                            : rubble && y == Math.max(shaft.bottom, filled + 1) ? blocks.solid(style.lid(), x, y, z) : null;
                    if (block != null) {
                        add(x, y, z, y == shaft.floor ? HydrologyCaveAction.CREVASSE_LID
                                : y <= waterline ? HydrologyCaveAction.POOL_LINING : HydrologyCaveAction.CREVASSE_BLOCK, block);
                    } else {
                        add(x, y, z, y <= waterline ? HydrologyCaveAction.CREVASSE_SOURCE : HydrologyCaveAction.CREVASSE_AIR, null);
                    }
                }
                wall(x, shaft.bottom - 1, z, shaft.bottom <= waterline, style.floor() == null ? style.walls() : style.floor());
                for (int side = 0; side < 4; side++) {
                    Shaft beside = shafts.get(CavePos.pack(x + DX[side], 0, z + DZ[side]));
                    for (int y = shaft.bottom; y < shaft.floor; y++) {
                        if (beside == null || y < beside.bottom - 1 || y < beside.bottom && y <= waterline) {
                            wall(x + DX[side], y, z + DZ[side], y <= waterline, style.walls());
                        }
                    }
                }
            }
        }

        /** The same height all along, low enough that every column keeps its open space. */
        private int waterline() {
            if (style.fluid() == null) {
                return Integer.MIN_VALUE;
            }
            int lowest = Integer.MAX_VALUE;
            int highest = Integer.MAX_VALUE;
            for (Shaft shaft : shafts.values()) {
                lowest = Math.min(lowest, shaft.bottom);
                highest = Math.min(highest, shaft.floor - OPEN_ABOVE_FILL);
            }
            return Math.min(highest, lowest + draw(style.bottomDepth(), unit(15)) - 1);
        }

        /** The columns the lid still covers. Pieces that lost their hold on the edge have fallen too. */
        private LongOpenHashSet lid() {
            LongOpenHashSet held = new LongOpenHashSet();
            if (style.lid() == null) {
                return held;
            }
            double covered = CaveNoise.threshold(style.lidCover());
            LongOpenHashSet lid = new LongOpenHashSet();
            LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
            for (long column : shafts.keySet()) {
                if (CaveNoise.at(seed ^ SALT_LID, CavePos.x(column), CavePos.z(column), 4.5D) < covered) {
                    lid.add(column);
                }
            }
            for (long column : lid) {
                for (int side = 0; side < 4; side++) {
                    if (!shafts.containsKey(beside(column, side)) && held.add(column)) {
                        queue.enqueue(column);
                    }
                }
            }
            while (!queue.isEmpty()) {
                long column = queue.dequeueLong();
                for (int side = 0; side < 4; side++) {
                    long beside = beside(column, side);
                    if (lid.contains(beside) && held.add(beside)) {
                        queue.enqueue(beside);
                    }
                }
            }
            return held;
        }

        private long beside(long column, int side) {
            return CavePos.pack(CavePos.x(column) + DX[side], 0, CavePos.z(column) + DZ[side]);
        }

        /** Rock that holds fluid back claims its cell like a pool wall does. Other rock only takes the pack's block. */
        private void wall(int x, int y, int z, boolean holdsFluid, IrisMaterialPalette palette) {
            if (carved.voxel(x, y, z) != CaveVoxel.SOLID) {
                return;
            }
            NativeBlockState block = blocks.solid(palette, x, y, z);
            if (holdsFluid) {
                add(x, y, z, block == null ? HydrologyCaveAction.SEAL_GUARD : HydrologyCaveAction.POOL_LINING, block);
            } else if (block != null) {
                add(x, y, z, HydrologyCaveAction.CREVASSE_BLOCK, block);
            }
        }

        private void add(int x, int y, int z, HydrologyCaveAction action, NativeBlockState block) {
            cells.add(x, y, z, new HydrologyCaveCell(action, style.fluid() == null ? HydrologyCaveCell.SEA_FLUID : style.fluid(), block));
        }

        private int draw(HydrologySettings.IntRange range, double unit) {
            return range.min() + (int) (unit * (range.max() - range.min() + 1));
        }

        private double unit(int salt) {
            return CellHash.unit(CellHash.mix(hash, salt, 0, 0));
        }
    }
}
