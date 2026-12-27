/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.generation.procedural.part;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongIterator;

import java.util.List;

/** The blocks of hands before they are placed, where later pieces paint over earlier ones. Where only the reach is wanted it passes on boxes instead. */
final class HandCells {
    static final int[] DOWN = {0, -1, 0};
    static final int[] UP = {0, 1, 0};
    /** The four level ways first. */
    static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, DOWN, UP};
    /** A furrow is as wide as this share of the radius, and so many times as long as it is wide. */
    private static final double FURROW_WIDTH = 0.42;
    private static final double FURROW_LENGTH = 3.3;
    private static final double FURROW_DEPTH = 0.5;
    private static final double MOST_FURROWED = 1 + FURROW_DEPTH * 0.45;
    /** An arm is flatter than wide. */
    static final double ARM_WIDTH = 1.1;
    static final double ARM_DEPTH = 0.9;
    private static final double SLICE_OVERLAP = 0.8;

    private static final double[] NOWHERE = new double[3];

    /** @param on how far along {@code way} from {@code from} the middle of the piece is beside the block */
    private record Cell(int role, float edge, float along, PartCanvas.Axis axis, double[] from, double[] way, double on) {
        double[] middle() {
            return Vectors.addScaled(from, way, on);
        }
    }

    /**
     * How a piece is painted.
     *
     * @param alongFrom how far along the whole hand it starts, from 0 to 1
     * @param roughness from 0 to 1
     */
    record Paint(int role, double alongFrom, double alongTo, double roughness, long seed) {
        Paint(int role, double along) {
            this(role, along, along, 0, 0);
        }

        double along(double t) {
            return Math.clamp(alongFrom + (alongTo - alongFrom) * t, 0, 1);
        }
    }

    private final PartFill fill;
    private final Long2ObjectOpenHashMap<Cell> cells = new Long2ObjectOpenHashMap<>();
    private final ReachedBox box = new ReachedBox();

    HandCells(PartFill fill) {
        this.fill = fill;
    }

    /** Whether nothing has to be drawn, since only the box around it counts. */
    boolean isOnlyBox(int role, double[] from, double[] to, double radius) {
        double[] low = new double[3];
        double[] high = new double[3];
        long samples = 1;
        for (int side = 0; side < low.length; side++) {
            low[side] = Math.min(from[side], to[side]) - radius;
            high[side] = Math.max(from[side], to[side]) + radius;
            samples *= (long) (high[side] - low[side]) + 1;
        }
        fill.canvas().sample(samples);
        if (fill.measures()) {
            box.add((int) Math.ceil(low[0]), (int) Math.ceil(low[1]), (int) Math.ceil(low[2]), (int) Math.floor(high[0]), (int) Math.floor(high[1]), (int) Math.floor(high[2]));
            fill.withRole(role).reach(low[0], low[1], low[2], high[0], high[1], high[2]);
        }
        return fill.measures();
    }

    void put(int x, int y, int z, int role, double edge, double along, PartCanvas.Axis axis, double[] middle) {
        put(x, y, z, role, edge, along, axis, middle, NOWHERE, 0);
    }

    /** A block of a piece whose middle beside it is {@code on} along {@code way} from {@code from}. */
    void put(int x, int y, int z, int role, double edge, double along, PartCanvas.Axis axis, double[] from, double[] way, double on) {
        put(x, y, z, new Cell(role, (float) edge, (float) along, axis, from, way, on));
    }

    private void put(int x, int y, int z, Cell cell) {
        cells.put(PartCanvas.key(x, y, z), cell);
    }

    boolean isOpen(long key) {
        return !cells.containsKey(key);
    }

    void remove(long key) {
        cells.remove(key);
    }

    /** The box around all of it. */
    ReachedBox box() {
        if (!fill.measures()) {
            box.add(cells.keySet());
        }
        return box;
    }

    void line(double[] from, double[] to, Paint paint) {
        // The blocks its ends lie in reach half a block further.
        if (isOnlyBox(paint.role, from, to, 0.5)) {
            return;
        }
        double[] way = Vectors.subtract(to, from);
        PartCanvas.Axis axis = PartCanvas.Axis.along(way);
        BlockLine.walk(from, to, (x, y, z, t) -> put(x, y, z, new Cell(paint.role, 0, (float) paint.along(t), axis, from, way, t)));
    }

    /** A round piece whose middle is {@code waist} thinner than its ends, around a line of blocks that never breaks. */
    void bone(HandBone bone, double waist, Paint paint) {
        line(bone.from(), bone.to(), paint);
        double most = Math.max(bone.radiusFrom(), bone.radiusTo()) * (1 + (MOST_FURROWED - 1) * paint.roughness);
        double length = bone.length();
        if (most < 0.5 || length < 1e-6) {
            return;
        }
        double[] ahead = Vectors.scale(Vectors.subtract(bone.to(), bone.from()), 1 / length);
        double[] back = Vectors.across(ahead, bone.back());
        Tube tube = new Tube(bone, length, ahead, Vectors.cross(ahead, back), back, waist, 0);
        // Short pieces keep the boxes to look through small.
        int pieces = Math.max(1, (int) (length / (2 * most + 2)));
        for (int piece = 0; piece < pieces; piece++) {
            double from = piece / (double) pieces;
            double to = (piece + 1.0) / pieces;
            double[] start = bone.at(from);
            double[] end = bone.at(to);
            if (!isOnlyBox(paint.role, start, end, most)) {
                sweep(tube, start, end, most, piece == 0 ? -most : from * length, piece == pieces - 1 ? length + most : to * length, paint);
            }
        }
    }

    /**
     * One piece of an arm that goes on before and after it, wider toward {@code side} than toward the bone's back.
     *
     * @param before how long the arm is up to there
     */
    void slice(HandBone bone, double[] side, double before, Paint paint) {
        line(bone.from(), bone.to(), paint);
        double most = Math.max(bone.radiusFrom(), bone.radiusTo()) * ARM_WIDTH * (1 + (MOST_FURROWED - 1) * paint.roughness);
        double length = bone.length();
        if (length < 1e-6 || most < 0.5 || isOnlyBox(paint.role, bone.from(), bone.to(), most)) {
            return;
        }
        double[] ahead = Vectors.scale(Vectors.subtract(bone.to(), bone.from()), 1 / length);
        Tube tube = new Tube(bone, length, ahead, Vectors.scale(side, 1 / ARM_WIDTH), Vectors.scale(bone.back(), 1 / ARM_DEPTH), 0, before);
        sweep(tube, bone.from(), bone.to(), most, -SLICE_OVERLAP, length + SLICE_OVERLAP, paint);
    }

    /**
     * @param across  one way across the bone, the shorter the wider it is there
     * @param beside  the other one
     * @param furrows where along its furrows it starts
     */
    private record Tube(HandBone bone, double length, double[] ahead, double[] across, double[] beside, double waist, double furrows) {
    }

    private void sweep(Tube tube, double[] boxFrom, double[] boxTo, double most, double start, double end, Paint paint) {
        double[] from = tube.bone.from();
        double[] ahead = tube.ahead;
        double[] across = tube.across;
        double[] beside = tube.beside;
        double radiusFrom = tube.bone.radiusFrom();
        double wider = tube.bone.radiusTo() - radiusFrom;
        PartCanvas.Axis axis = PartCanvas.Axis.along(ahead);
        double lastX = Math.max(boxFrom[0], boxTo[0]) + most;
        double lastY = Math.max(boxFrom[1], boxTo[1]) + most;
        int firstZ = (int) Math.ceil(Math.min(boxFrom[2], boxTo[2]) - most);
        int lastZ = (int) Math.floor(Math.max(boxFrom[2], boxTo[2]) + most);
        for (int x = (int) Math.ceil(Math.min(boxFrom[0], boxTo[0]) - most); x <= lastX; x++) {
            for (int y = (int) Math.ceil(Math.min(boxFrom[1], boxTo[1]) - most); y <= lastY; y++) {
                double dx = x - from[0], dy = y - from[1];
                double level = dx * ahead[0] + dy * ahead[1];
                double one = level + (firstZ - from[2]) * ahead[2];
                double other = level + (lastZ - from[2]) * ahead[2];
                if (Math.max(one, other) < start || Math.min(one, other) > end) {
                    continue;
                }
                int fromZ = firstZ;
                int toZ = lastZ;
                if (Math.abs(ahead[2]) > 0.01) {
                    one = from[2] + (start - level) / ahead[2];
                    other = from[2] + (end - level) / ahead[2];
                    fromZ = Math.max(fromZ, (int) Math.floor(Math.min(one, other)));
                    toZ = Math.min(toZ, (int) Math.ceil(Math.max(one, other)));
                }
                for (int z = fromZ; z <= toZ; z++) {
                    double dz = z - from[2];
                    double along = level + dz * ahead[2];
                    if (along < start || along > end) {
                        continue;
                    }
                    double on = Math.clamp(along, 0, tube.length);
                    double u = dx * across[0] + dy * across[1] + dz * across[2];
                    double w = dx * beside[0] + dy * beside[1] + dz * beside[2];
                    double past = along - on;
                    double out = Math.sqrt(u * u + w * w + past * past);
                    double t = on / tube.length;
                    double radius = (radiusFrom + wider * t) * (tube.waist == 0 ? 1 : 1 - tube.waist * Math.sin(Math.PI * t));
                    if (isInside(out, radius, tube.furrows + along, u, w, paint.roughness, paint.seed)) {
                        put(x, y, z, new Cell(paint.role, (float) (out / (radius + 1)), (float) paint.along(t), axis, from, ahead, on));
                    }
                }
            }
        }
    }

    /** Whether a point {@code out} from the middle of a furrowed bone is still inside. */
    private static boolean isInside(double out, double radius, double along, double u, double w, double roughness, long seed) {
        if (roughness <= 0 || radius < 0.9) {
            return out <= radius;
        }
        if (out > radius * MOST_FURROWED) {
            return false;
        }
        return out <= radius * (1 - FURROW_DEPTH * 0.55 * roughness)
                || out <= radius * (1 + roughness * FURROW_DEPTH * (PartNoise.patches(along / FURROW_LENGTH, u, w, radius * FURROW_WIDTH, seed) - 0.55));
    }

    /** A pitted ball. */
    void ball(double[] middle, double radius, Paint paint) {
        if (radius < 0.8 || isOnlyBox(paint.role, middle, middle, radius)) {
            return;
        }
        for (int x = (int) Math.ceil(middle[0] - radius); x <= middle[0] + radius; x++) {
            for (int y = (int) Math.ceil(middle[1] - radius); y <= middle[1] + radius; y++) {
                for (int z = (int) Math.ceil(middle[2] - radius); z <= middle[2] + radius; z++) {
                    double out = Math.sqrt((x - middle[0]) * (x - middle[0]) + (y - middle[1]) * (y - middle[1]) + (z - middle[2]) * (z - middle[2]));
                    if (out <= radius * (1 - 0.3 * paint.roughness * PartNoise.hash(x, y, z, paint.seed))) {
                        put(x, y, z, paint.role, out / (radius + 1), paint.alongFrom, PartCanvas.Axis.NONE, middle);
                    }
                }
            }
        }
    }

    /** Takes away what is not joined to one of the points by the sides of its blocks. */
    void keepJoined(List<double[]> points) {
        if (fill.measures()) {
            return;
        }
        BlockBits left = new BlockBits(cells.keySet());
        for (LongIterator keys = cells.keySet().iterator(); keys.hasNext(); ) {
            long key = keys.nextLong();
            left.add(PartCanvas.x(key), PartCanvas.y(key), PartCanvas.z(key));
        }
        LongArrayFIFOQueue open = new LongArrayFIFOQueue();
        int joined = 0;
        for (double[] point : points) {
            joined += take(left, open, BlockLine.round(point[0]), BlockLine.round(point[1]), BlockLine.round(point[2]));
        }
        while (!open.isEmpty()) {
            long from = open.dequeueLong();
            for (int[] side : SIDES) {
                joined += take(left, open, PartCanvas.x(from) + side[0], PartCanvas.y(from) + side[1], PartCanvas.z(from) + side[2]);
            }
        }
        if (joined < cells.size()) {
            cells.keySet().removeIf((long key) -> left.has(PartCanvas.x(key), PartCanvas.y(key), PartCanvas.z(key)));
        }
    }

    /** Moves a block from those {@code left} to the {@code open} ones and returns how many it moved. */
    private static int take(BlockBits left, LongArrayFIFOQueue open, int x, int y, int z) {
        if (!left.remove(x, y, z)) {
            return 0;
        }
        open.enqueue(PartCanvas.key(x, y, z));
        return 1;
    }

    static long keyOf(double[] point) {
        return PartCanvas.key(BlockLine.round(point[0]), BlockLine.round(point[1]), BlockLine.round(point[2]));
    }

    static long beside(long key, int[] side) {
        return PartCanvas.key(PartCanvas.x(key) + side[0], PartCanvas.y(key) + side[1], PartCanvas.z(key) + side[2]);
    }

    void place() {
        fill.makeRoom(cells.size());
        PartFill painted = fill;
        for (Long2ObjectMap.Entry<Cell> entry : cells.long2ObjectEntrySet()) {
            Cell cell = entry.getValue();
            long key = entry.getLongKey();
            painted = painted.withRole(cell.role);
            painted.place(PartCanvas.x(key), PartCanvas.y(key), PartCanvas.z(key), Math.min(1, cell.edge), cell.along, cell.axis, cell.middle());
        }
    }
}
