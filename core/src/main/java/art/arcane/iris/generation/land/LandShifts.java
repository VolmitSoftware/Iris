package art.arcane.iris.generation.land;

import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.world.history.GenerationBlend;

import java.util.Arrays;

/** How many blocks the ground of each land column moves up at the border. */
final class LandShifts implements AutoCloseable {
    private static final int WIDTH = 16;
    private static final int COLUMNS = WIDTH * WIDTH;
    private static final int WATER = 40;
    private static final int NEAR = 28;
    /** Points where two lands meet count for this many blocks more than the distance to them, because no other side adapts there. */
    private static final int MEETING = 8;
    /** The columns of the cell around a point move as far as the point does. */
    private static final int CLOSE = 3;
    /** A column that holds nobody back, because it is not of the land or has no ground. */
    private static final short FREE = Short.MAX_VALUE;
    private static final short[] NONE = new short[COLUMNS];
    private static final int FAR = LandLimits.FAR;

    private final LandPlan plan;
    private final LandDistances distances;
    private final LandDifferences differences;
    private final LandMeetings meetings;
    private final LandLimits limits;
    private final LandGrounds grounds;
    private final LandCache<short[]> wishes;
    private final LandCache<short[]> shifts;

    LandShifts(LandPlan plan, LandDistances distances, LandDifferences differences, LandMeetings meetings, LandLimits limits, LandGrounds grounds,
               MemoryBudget budget) {
        this.plan = plan;
        this.distances = distances;
        this.differences = differences;
        this.meetings = meetings;
        this.limits = limits;
        this.grounds = grounds;
        wishes = new LandCache<>("Land wishes", budget, LandShifts::bytes, this::wish);
        shifts = new LandCache<>("Land shifts", budget, LandShifts::bytes, this::spread);
    }

    int at(int blockX, int blockZ) {
        return shifts.get(blockX >> 4, blockZ >> 4)[(blockX & WIDTH - 1) * WIDTH + (blockZ & WIDTH - 1)];
    }

    private static int bytes(short[] columns) {
        return columns == NONE ? 0 : 2 * COLUMNS;
    }

    /** What each column would do if its neighbours did not matter. */
    private short[] wish(int chunkX, int chunkZ) {
        LandPlan.Reach reach = plan.reach(chunkX, chunkZ);
        if (reach == LandPlan.Reach.IRIS || reach == LandPlan.Reach.BESIDE || distances.isAlone(chunkX >> 2, chunkZ >> 2)) {
            return NONE;
        }
        int minX = chunkX * WIDTH;
        int minZ = chunkZ * WIDTH;
        double[] apart = new double[COLUMNS];
        int[] owners = new int[COLUMNS];
        double furthest = 0D;
        for (int column = 0; column < COLUMNS; column++) {
            int blockX = minX + column / WIDTH;
            int blockZ = minZ + column % WIDTH;
            owners[column] = plan.owner(blockX, blockZ);
            int square = owners[column] == LandPlan.IRIS ? Integer.MAX_VALUE : distances.squareAt(blockX, blockZ);
            if (square != Integer.MAX_VALUE) {
                apart[column] = Math.sqrt(square);
                furthest = Math.max(furthest, apart[column]);
            }
        }
        if (furthest == 0D) {
            return NONE;
        }
        BorderPoints iris = around(differences::between, minX, minZ, (int) Math.ceil(furthest) + NEAR);
        BorderPoints met = around(meetings::between, minX, minZ, plan.border());
        double[] wanted = new double[COLUMNS];
        Arrays.fill(wanted, Double.NaN);
        boolean bends = false;
        for (int column = 0; column < COLUMNS; column++) {
            int blockX = minX + column / WIDTH;
            int blockZ = minZ + column % WIDTH;
            if (apart[column] > 0D && apart[column] <= grounds.setting(blockX, blockZ).getBorder()) {
                wanted[column] = pull(iris, met, owners[column], blockX, blockZ, apart[column]);
                bends |= Math.abs(wanted[column]) >= 0.5D;
            }
        }
        if (!bends && met.size() == 0) {
            return NONE;
        }
        short[] wish = new short[COLUMNS];
        for (int land = 0; land < grounds.lands().size(); land++) {
            limit(land, minX, minZ, owners, wanted, met, wish);
        }
        return wish;
    }

    private static BorderPoints around(Points points, int minX, int minZ, int radius) {
        return points.between(minX - radius, minZ - radius, minX + WIDTH - 1 + radius, minZ + WIDTH - 1 + radius);
    }

    private static double pull(BorderPoints iris, BorderPoints met, int land, int blockX, int blockZ, double distance) {
        Sum sum = new Sum();
        sum.add(iris, land, blockX, blockZ, distance, NEAR);
        sum.add(met, land, blockX, blockZ, distance, MEETING);
        return sum.weights == 0D ? 0D : sum.pulls / sum.weights;
    }

    /** Keeps a column as close to the points where its land meets another one as one block more for each step allows. */
    private static double meet(BorderPoints met, int land, int blockX, int blockZ, double shift) {
        double lowest = Double.NEGATIVE_INFINITY;
        double highest = Double.POSITIVE_INFINITY;
        for (int point = 0; point < met.size(); point++) {
            if (met.land(point) == land) {
                double apart = Math.max(Math.abs(met.x(point) - blockX) + Math.abs(met.z(point) - blockZ) - CLOSE, 0);
                lowest = Math.max(lowest, met.pull(point) - apart);
                highest = Math.min(highest, met.pull(point) + apart);
            }
        }
        return lowest > highest ? (lowest + highest) / 2D : Math.clamp(shift, lowest, highest);
    }

    private void limit(int land, int minX, int minZ, int[] owners, double[] wanted, BorderPoints met, short[] wish) {
        int[] water = null;
        for (int column = 0; column < COLUMNS; column++) {
            int blockX = minX + column / WIDTH;
            int blockZ = minZ + column % WIDTH;
            if (owners[column] != land) {
                continue;
            }
            if (water == null) {
                water = water(land, minX, minZ);
            }
            if (grounds.heights(land, blockX, blockZ).floor(blockX, blockZ) == grounds.bottom(land)) {
                wish[column] = FREE;
            } else if (water[column] > 0 && !Double.isNaN(wanted[column])) {
                double shift = wanted[column] * GenerationBlend.smootherstep(Math.sqrt(water[column]) / WATER);
                wish[column] = (short) Math.clamp(Math.round(meet(met, land, blockX, blockZ, shift)), -limits.sink(land, blockX, blockZ),
                        limits.rise(land, blockX, blockZ));
            }
        }
    }

    /** The square of the distance from each column to the next of the same land that has a fluid on its ground, up to 40 blocks. */
    private int[] water(int land, int minX, int minZ) {
        int size = WIDTH + 2 * WATER;
        int[] rows = new int[size * WIDTH];
        boolean[] wet = new boolean[size];
        for (int x = 0; x < size; x++) {
            int blockX = minX - WATER + x;
            for (int z = 0; z < size; z++) {
                int blockZ = minZ - WATER + z;
                wet[z] = plan.owner(blockX, blockZ) == land && grounds.heights(land, blockX, blockZ).isWet(blockX, blockZ);
            }
            for (int z = 0; z < WIDTH; z++) {
                int step = 0;
                while (step <= WATER && !wet[z + WATER - step] && !wet[z + WATER + step]) {
                    step++;
                }
                rows[x * WIDTH + z] = step > WATER ? FAR : step * step;
            }
        }
        int[] nearest = new int[COLUMNS];
        Arrays.fill(nearest, WATER * WATER);
        for (int column = 0; column < COLUMNS; column++) {
            for (int apart = -WATER; apart <= WATER; apart++) {
                int row = column / WIDTH + WATER + apart;
                nearest[column] = Math.min(nearest[column], rows[row * WIDTH + column % WIDTH] + apart * apart);
            }
        }
        return nearest;
    }

    /** Lets no column move more than one block further than its neighbour, by holding back the one that moves more. */
    private short[] spread(int chunkX, int chunkZ) {
        short[] own = wishes.get(chunkX, chunkZ);
        int most = 0;
        for (short wish : own) {
            most = wish == FREE ? most : Math.max(most, Math.abs(wish));
        }
        if (most == 0) {
            return NONE;
        }
        boolean[] owns = new boolean[grounds.lands().size()];
        for (int column = 0; column < COLUMNS; column++) {
            int owner = plan.owner(chunkX * WIDTH + column / WIDTH, chunkZ * WIDTH + column % WIDTH);
            if (owner != LandPlan.IRIS) {
                owns[owner] = true;
            }
        }
        short[] shifts = new short[COLUMNS];
        for (int land = 0; land < owns.length; land++) {
            if (owns[land]) {
                spread(land, chunkX * WIDTH, chunkZ * WIDTH, most, shifts);
            }
        }
        return shifts;
    }

    private void spread(int land, int minX, int minZ, int most, short[] shifts) {
        // A column further away than the largest shift cannot hold another one back.
        int margin = most + 1;
        int size = WIDTH + 2 * margin;
        int[] wish = new int[size * size];
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                int blockX = minX - margin + x;
                int blockZ = minZ - margin + z;
                wish[x * size + z] = plan.owner(blockX, blockZ) != land ? FREE
                        : wishes.get(blockX >> 4, blockZ >> 4)[(blockX & WIDTH - 1) * WIDTH + (blockZ & WIDTH - 1)];
            }
        }
        int[] sinks = new int[wish.length];
        int[] rises = new int[wish.length];
        for (int place = 0; place < wish.length; place++) {
            sinks[place] = wish[place] == FREE ? FAR : Math.max(-wish[place], 0);
            rises[place] = wish[place] == FREE ? FAR : besideSink(wish, size, place) ? 0 : Math.max(wish[place], 0);
        }
        LandLimits.hold(sinks, size);
        LandLimits.hold(rises, size);
        for (int column = 0; column < COLUMNS; column++) {
            int place = (column / WIDTH + margin) * size + column % WIDTH + margin;
            if (wish[place] != FREE) {
                shifts[column] = (short) (rises[place] - sinks[place]);
            }
        }
    }

    private static boolean besideSink(int[] wish, int size, int place) {
        int x = place / size;
        int z = place % size;
        return x > 0 && wish[place - size] < 0 || x < size - 1 && wish[place + size] < 0
                || z > 0 && wish[place - 1] < 0 || z < size - 1 && wish[place + 1] < 0;
    }

    @Override
    public void close() {
        wishes.close();
        shifts.close();
    }

    @FunctionalInterface
    private interface Points {
        BorderPoints between(int minX, int minZ, int maxX, int maxZ);
    }

    /** What the points around a column want it to do. */
    private static final class Sum {
        private double pulls;
        private double weights;

        private void add(BorderPoints points, int land, int blockX, int blockZ, double distance, int near) {
            double radius = distance + near;
            int border = 0;
            double left = 0D;
            for (int point = 0; point < points.size(); point++) {
                double apartX = points.x(point) - blockX;
                double apartZ = points.z(point) - blockZ;
                double square = apartX * apartX + apartZ * apartZ;
                if (points.land(point) != land || square >= radius * radius) {
                    continue;
                }
                if (points.border(point) != border) {
                    border = points.border(point);
                    left = 1D - GenerationBlend.smootherstep((distance - 1D) / (border - 1D));
                }
                double weight = 1D - Math.sqrt(square) / radius;
                weight *= weight;
                weights += weight;
                pulls += weight * points.pull(point) * left;
            }
        }
    }
}
