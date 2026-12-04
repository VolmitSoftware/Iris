package art.arcane.iris.probe;


import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.hydrology.water.Reach;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Measurements of one tidal arm on the column raster: widths, wall runs, seams, edges and boundary contact. */
final class TidalArmMeasures {
    private static final double SLOT_RISE = 16D;

    private TidalArmMeasures() {
    }

    static ArmStats armStats(Reach arm, TidalReachProbe.Columns columns, long[] edgeHistogram, long[] wallHistogram) {
        ArmStats stats = new ArmStats();
        float[] widths = arm.halfWidth();
        int points = widths.length;
        stats.mouthHalf = average(widths, Math.max(0, points - 1 - Math.max(1, points / 16)), points);
        stats.headHalf = average(widths, Math.min(points - 1, points / 8), Math.min(points, points / 8 + Math.max(1, points / 16)));
        int beside = 0;
        for (int point = 0; point < points; point++) {
            float radius = widths[point] + 10f;
            boolean sea = false;
            for (int direction = 0; direction < 8 && !sea; direction++) {
                double angle = 2D * Math.PI * direction / 8D;
                sea = columns.ocean((int) Math.floor(arm.xs()[point] + radius * Math.cos(angle)), (int) Math.floor(arm.zs()[point] + radius * Math.sin(angle)));
            }
            beside += sea ? 1 : 0;
        }
        stats.besideShare = beside / (double) points;
        int[] box = TidalReachProbe.box(arm, Math.round(columns.plans.settings().underground().seaInlets().mouthHalfWidth().max()) + columns.plans.settings().underground().seaInlets().bankBand() + 4);
        Set<Long> wet = new HashSet<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        Set<Long> reached = new HashSet<>();
        for (int z = box[1]; z <= box[3]; z++) {
            for (int x = box[0]; x <= box[2]; x++) {
                boolean own = columns.feature(x, z) == arm.id() && columns.role(x, z) == WaterRole.INLET;
                if (own) {
                    wet.add(TidalReachProbe.key(x, z));
                    stats.wet++;
                    if (columns.head(x, z) != columns.sea) {
                        stats.disconnected++;
                    }
                    for (int[] side : TidalReachProbe.SIDES) {
                        int nx = x + side[0];
                        int nz = z + side[1];
                        if (columns.head(nx, nz) == Integer.MIN_VALUE && columns.height(nx, nz) < columns.sea && !columns.ocean(nx, nz)) {
                            stats.lowerDry++;
                        }
                        if (columns.head(nx, nz) == Integer.MIN_VALUE && columns.ocean(nx, nz) && reached.add(TidalReachProbe.key(x, z))) {
                            queue.add(new int[]{x, z});
                        }
                    }
                    if (columns.ocean(x, z) && reached.add(TidalReachProbe.key(x, z))) {
                        queue.add(new int[]{x, z});
                    }
                } else if (TidalReachProbe.inside(arm, x, z)) {
                    stats.overlap++;
                }
                if (columns.feature(x, z) == arm.id() && (columns.role(x, z) == WaterRole.BANK || columns.role(x, z) == WaterRole.SHORE)) {
                    stats.cut = Math.max(stats.cut, columns.natural(x, z) - columns.height(x, z));
                }
            }
        }
        while (!queue.isEmpty()) {
            int[] column = queue.poll();
            for (int[] side : TidalReachProbe.SIDES) {
                long next = TidalReachProbe.key(column[0] + side[0], column[1] + side[1]);
                if (wet.contains(next) && reached.add(next)) {
                    queue.add(new int[]{column[0] + side[0], column[1] + side[1]});
                }
            }
        }
        stats.disconnected += wet.size() - reached.size();
        seams(arm, columns, box, stats);
        long[] edges = new long[TidalReachProbe.HISTOGRAM];
        edges(arm, columns, edges);
        long total = 0L;
        long high = 0L;
        for (int step = 0; step < TidalReachProbe.HISTOGRAM; step++) {
            edgeHistogram[step] += edges[step];
            total += edges[step];
            high += step >= 4 ? edges[step] : 0L;
        }
        stats.edge4 = total == 0L ? 0D : high / (double) total;
        long seen = 0L;
        for (int step = 0; step < TidalReachProbe.HISTOGRAM; step++) {
            seen += edges[step];
            if (seen >= 0.9D * total) {
                stats.edgeP90 = step;
                break;
            }
        }
        long[] wallCounts = new long[TidalReachProbe.HISTOGRAM];
        stats.slotRun = walls(arm, columns, wallCounts, columns.plans.settings().underground().seaInlets().bankBand());
        long wallTotal = 0L;
        long wallHigh = 0L;
        for (int step = 0; step < TidalReachProbe.HISTOGRAM; step++) {
            wallHistogram[step] += wallCounts[step];
            wallTotal += wallCounts[step];
            wallHigh += step >= 8 ? wallCounts[step] : 0L;
        }
        stats.wall8 = wallTotal == 0L ? 0D : wallHigh / (double) wallTotal;
        long wallSeen = 0L;
        for (int step = 0; step < TidalReachProbe.HISTOGRAM; step++) {
            wallSeen += wallCounts[step];
            if (wallSeen >= 0.9D * wallTotal) {
                stats.wallP90 = step;
                break;
            }
        }
        double headX = arm.xs()[0];
        double headZ = arm.zs()[0];
        int ahead = Math.min(arm.xs().length - 1, 8);
        double span = Math.max(1e-3D, Math.hypot(headX - arm.xs()[ahead], headZ - arm.zs()[ahead]));
        int[] forward = profile(columns, headX, headZ, (headX - arm.xs()[ahead]) / span, (headZ - arm.zs()[ahead]) / span, arm.halfWidth()[0], 32);
        stats.headRise8 = forward[Math.min(8, forward.length - 1)] - columns.sea;
        stats.headSteep = TidalReachMetrics.steepestRise(forward, 4);
        headWalls(arm, columns, stats);
        boundary(arm, columns, box, stats);
        return stats;
    }

    private static void headWalls(Reach arm, TidalReachProbe.Columns columns, ArmStats stats) {
        double headX = arm.xs()[0];
        double headZ = arm.zs()[0];
        int ahead = Math.min(arm.xs().length - 1, 8);
        double span = Math.max(1e-3D, Math.hypot(headX - arm.xs()[ahead], headZ - arm.zs()[ahead]));
        double tx = (headX - arm.xs()[ahead]) / span;
        double tz = (headZ - arm.zs()[ahead]) / span;
        int rays = 13;
        int[] within16 = new int[rays];
        int[] within24 = new int[rays];
        for (int ray = 0; ray < rays; ray++) {
            double angle = Math.toRadians(-90D + 15D * ray);
            double dx = tx * Math.cos(angle) - tz * Math.sin(angle);
            double dz = tx * Math.sin(angle) + tz * Math.cos(angle);
            int[] heights = new int[28];
            for (int out = 0; out < heights.length; out++) {
                double reach = arm.halfWidth()[0] + out + 1D;
                heights[out] = columns.height((int) Math.floor(headX + dx * reach), (int) Math.floor(headZ + dz * reach));
                if (out >= 4) {
                    int rise = heights[out] - heights[out - 4];
                    within24[ray] = Math.max(within24[ray], rise);
                    within16[ray] = out <= 16 ? Math.max(within16[ray], rise) : within16[ray];
                }
            }
        }
        stats.headWall16 = TidalReachMetrics.adjacentRaysAtLeast(within16, 16) ? 1 : 0;
        stats.headWall24 = TidalReachMetrics.adjacentRaysAtLeast(within24, 16) ? 1 : 0;
        stats.headWallTall = TidalReachMetrics.adjacentRaysAtLeast(within24, 24) ? 1 : 0;
    }

    static void boundary(Reach arm, TidalReachProbe.Columns columns, int[] box, ArmStats stats) {
        for (int z = box[1]; z <= box[3]; z++) {
            for (int x = box[0]; x <= box[2]; x++) {
                WaterRole role = columns.role(x, z);
                if (columns.feature(x, z) != arm.id() || role != WaterRole.BANK && role != WaterRole.SHORE) {
                    continue;
                }
                for (int[] side : TidalReachProbe.SIDES) {
                    int nx = x + side[0];
                    int nz = z + side[1];
                    long other = columns.feature(nx, nz);
                    if (other == arm.id()) {
                        continue;
                    }
                    int added = Math.abs(columns.height(x, z) - columns.height(nx, nz)) - Math.abs(columns.natural(x, z) - columns.natural(nx, nz));
                    stats.maxBoundary = Math.max(stats.maxBoundary, added);
                    stats.boundary8 += added >= 8 ? 1 : 0;
                }
            }
        }
    }

    private static int[] profile(TidalReachProbe.Columns columns, double x, double z, double nx, double nz, double half, int length) {
        int[] heights = new int[length + 1];
        for (int out = 0; out <= length; out++) {
            double d = half + out;
            heights[out] = Math.max(columns.sea, columns.height((int) Math.floor(x + nx * d), (int) Math.floor(z + nz * d)));
        }
        return heights;
    }

    static double walls(Reach reach, TidalReachProbe.Columns columns, long[] histogram, int band) {
        float[] xs = reach.xs();
        float[] zs = reach.zs();
        List<double[]> stations = new ArrayList<>();
        double next = 0D;
        double along = 0D;
        for (int point = 1; point < xs.length; point++) {
            along += Math.hypot(xs[point] - xs[point - 1], zs[point] - zs[point - 1]);
            double dx = xs[point] - xs[point - 1];
            double dz = zs[point] - zs[point - 1];
            double span = Math.hypot(dx, dz);
            if (along < next || span <= 0D) {
                continue;
            }
            next = along + 2D;
            double rise = Double.POSITIVE_INFINITY;
            double[] sides = new double[2];
            for (int side = 0; side < 2; side++) {
                double sign = side == 0 ? 1D : -1D;
                int[] heights = profile(columns, xs[point], zs[point], -dz / span * sign, dx / span * sign, reach.halfWidth()[point], band);
                int surface = columns.head((int) Math.floor(xs[point]), (int) Math.floor(zs[point]));
                int base = surface == Integer.MIN_VALUE ? heights[0] : surface;
                sides[side] = heights[Math.min(8, band)] - base;
                histogram[Math.clamp((long) TidalReachMetrics.steepestRise(heights, 4), 0, TidalReachProbe.HISTOGRAM - 1)]++;
            }
            stations.add(sides);
        }
        double[] left = new double[stations.size()];
        double[] right = new double[stations.size()];
        for (int station = 0; station < left.length; station++) {
            left[station] = stations.get(station)[0];
            right[station] = stations.get(station)[1];
        }
        return TidalReachMetrics.longestSlotRun(left, right, SLOT_RISE, 2D);
    }

    private static void seams(Reach arm, TidalReachProbe.Columns columns, int[] box, ArmStats stats) {
        for (int line = Math.ceilDiv(box[0], WindowKey.SIZE) * WindowKey.SIZE; line <= box[2]; line += WindowKey.SIZE) {
            for (int z = box[1]; z <= box[3]; z++) {
                seam(arm, columns, line - 1, z, line, z, stats);
            }
        }
        for (int line = Math.ceilDiv(box[1], WindowKey.SIZE) * WindowKey.SIZE; line <= box[3]; line += WindowKey.SIZE) {
            for (int x = box[0]; x <= box[2]; x++) {
                seam(arm, columns, x, line - 1, x, line, stats);
            }
        }
    }

    private static void seam(Reach arm, TidalReachProbe.Columns columns, int ax, int az, int bx, int bz, ArmStats stats) {
        if (columns.feature(ax, az) != arm.id() && columns.feature(bx, bz) != arm.id()) {
            return;
        }
        int headA = columns.head(ax, az);
        int headB = columns.head(bx, bz);
        if (headA != Integer.MIN_VALUE && headB != Integer.MIN_VALUE && headA != headB) {
            stats.seamHead++;
        }
        int shaped = Math.abs(columns.height(ax, az) - columns.height(bx, bz));
        int natural = Math.abs(columns.natural(ax, az) - columns.natural(bx, bz));
        if (shaped - natural >= 4) {
            stats.seamTerrain++;
        }
    }

    private static double average(float[] values, int from, int to) {
        double sum = 0D;
        for (int index = from; index < to; index++) {
            sum += values[index];
        }
        return to <= from ? 0D : sum / (to - from);
    }

    static void edges(Reach reach, TidalReachProbe.Columns columns, long[] histogram) {
        float[] xs = reach.xs();
        float[] zs = reach.zs();
        double next = 0D;
        double along = 0D;
        for (int point = 1; point < xs.length; point++) {
            along += Math.hypot(xs[point] - xs[point - 1], zs[point] - zs[point - 1]);
            if (along < next) {
                continue;
            }
            next = along + 2D;
            double dx = xs[point] - xs[point - 1];
            double dz = zs[point] - zs[point - 1];
            double span = Math.hypot(dx, dz);
            if (span <= 0D) {
                continue;
            }
            for (int side = -1; side <= 1; side += 2) {
                double nx = -dz / span * side;
                double nz = dx / span * side;
                edge(reach, columns, xs[point], zs[point], nx, nz, reach.halfWidth()[point], histogram);
            }
        }
    }

    private static void edge(Reach reach, TidalReachProbe.Columns columns, double x, double z, double nx, double nz, double half, long[] histogram) {
        int surface = Integer.MIN_VALUE;
        for (double out = Math.max(0D, half - 3D); out <= half + 10D; out += 0.5D) {
            int cx = (int) Math.floor(x + nx * out);
            int cz = (int) Math.floor(z + nz * out);
            int head = columns.head(cx, cz);
            if (head != Integer.MIN_VALUE) {
                surface = head;
                if (columns.feature(cx, cz) != reach.id()) {
                    return;
                }
                continue;
            }
            if (surface == Integer.MIN_VALUE) {
                return;
            }
            if (columns.ocean(cx, cz)) {
                return;
            }
            histogram[Math.clamp(columns.height(cx, cz) - surface, 0, TidalReachProbe.HISTOGRAM - 1)]++;
            return;
        }
    }

    static final class ArmStats {
        double mouthHalf;
        double headHalf;
        double besideShare;
        int wet;
        int disconnected;
        int overlap;
        int lowerDry;
        int cut;
        int seamHead;
        int seamTerrain;
        double edgeP90;
        double edge4;
        double wallP90;
        double wall8;
        double slotRun;
        int headRise8;
        double headSteep;
        int headWall16;
        int headWall24;
        int headWallTall;
        int maxBoundary;
        int boundary8;
    }
}
