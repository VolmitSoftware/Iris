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

package art.arcane.iris.structure.layout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The closed line a wall follows. It is walked in steps of one column, clockwise seen from above, so battlements and stairs
 * can be counted along it.
 */
final class WallLine {
    private static final double[] NOWHERE = {};

    private final List<WallCorner> corners;
    private final int[] firstStep;
    private final int length;
    private final int[] stepsX;
    private final int[] stepsZ;
    private final int north;
    /** Where every row of columns from {@link #north} on crosses the line. */
    private final double[][] crossings;

    /** @param loop at least three corners that do not lie on one line, in either direction */
    WallLine(List<WallCorner> loop) {
        List<WallCorner> distinct = new ArrayList<>();
        for (WallCorner corner : loop) {
            if (distinct.isEmpty() || !corner.equals(distinct.getLast())) {
                distinct.add(corner);
            }
        }
        if (distinct.size() > 1 && distinct.getFirst().equals(distinct.getLast())) {
            distinct.removeLast();
        }
        long area = WallLoop.area(distinct);
        if (distinct.size() < 3 || area == 0) {
            throw new IllegalArgumentException("A wall needs a loop to follow");
        }
        corners = area > 0 ? List.copyOf(distinct) : distinct.reversed().stream().toList();
        firstStep = new int[corners.size()];
        int steps = 0;
        for (int side = 0; side < corners.size(); side++) {
            firstStep[side] = steps;
            steps += steps(side);
        }
        length = steps;
        stepsX = new int[length];
        stepsZ = new int[length];
        for (int side = 0; side < corners.size(); side++) {
            WallCorner from = corners.get(side);
            for (int step = 0; step < steps(side); step++) {
                double along = (double) step / steps(side);
                stepsX[firstStep[side] + step] = (int) Math.round(from.x() + along * (end(side).x() - from.x()));
                stepsZ[firstStep[side] + step] = (int) Math.round(from.z() + along * (end(side).z() - from.z()));
            }
        }
        north = corners.stream().mapToInt(WallCorner::z).min().orElseThrow();
        crossings = new double[corners.stream().mapToInt(WallCorner::z).max().orElseThrow() - north][];
        for (int row = 0; row < crossings.length; row++) {
            crossings[row] = crossed(north + row);
        }
    }

    List<WallCorner> corners() {
        return corners;
    }

    int length() {
        return length;
    }

    /** The step at the start of a side, where its corner is. */
    int firstStep(int side) {
        return firstStep[side];
    }

    int side(int step) {
        int at = Math.floorMod(step, length);
        int side = corners.size() - 1;
        while (firstStep[side] > at) {
            side--;
        }
        return side;
    }

    private WallCorner end(int side) {
        return corners.get((side + 1) % corners.size());
    }

    private int steps(int side) {
        return Math.max(Math.abs(end(side).x() - corners.get(side).x()), Math.abs(end(side).z() - corners.get(side).z()));
    }

    int x(int step) {
        return stepsX[Math.floorMod(step, length)];
    }

    int z(int step) {
        return stepsZ[Math.floorMod(step, length)];
    }

    /** The way out of the loop at a side, one block long. */
    double outX(int side) {
        return (end(side).z() - corners.get(side).z()) / blocks(side);
    }

    double outZ(int side) {
        return (corners.get(side).x() - end(side).x()) / blocks(side);
    }

    private double blocks(int side) {
        return Math.hypot(end(side).x() - corners.get(side).x(), end(side).z() - corners.get(side).z());
    }

    /** Whether the loop sticks out at the start of a side, rather than being notched there. */
    boolean sticksOut(int side) {
        int before = Math.floorMod(side - 1, corners.size());
        return outX(before) * (end(side).x() - corners.get(side).x()) + outZ(before) * (end(side).z() - corners.get(side).z()) < 0;
    }

    /** How long the shorter one of the two sides is that meet at the start of a side. */
    int shorter(int side) {
        return Math.min(steps(side), steps(Math.floorMod(side - 1, corners.size())));
    }

    int longer(int side) {
        return Math.max(steps(side), steps(Math.floorMod(side - 1, corners.size())));
    }

    boolean contains(int x, int z) {
        return isInside(x, crossings(z));
    }

    /** Where a row of columns crosses the line; it does so nowhere beyond the corners and in the last row of them. */
    private double[] crossings(int z) {
        return z < north || z >= north + crossings.length ? NOWHERE : crossings[z - north];
    }

    private double[] crossed(int z) {
        double[] crossings = new double[corners.size()];
        int count = 0;
        for (int side = 0; side < corners.size(); side++) {
            WallCorner from = corners.get(side);
            WallCorner to = end(side);
            if (from.z() > z != to.z() > z) {
                crossings[count++] = (double) (to.x() - from.x()) * (z - from.z()) / (to.z() - from.z()) + from.x();
            }
        }
        return Arrays.copyOf(crossings, count);
    }

    private static boolean isInside(int x, double[] crossings) {
        boolean inside = false;
        for (double crossing : crossings) {
            inside ^= x < crossing;
        }
        return inside;
    }

    /** The nearest place of a side to the column: how far along it, from 0 to 1. */
    private double along(int side, int x, int z) {
        WallCorner from = corners.get(side);
        double sideX = end(side).x() - from.x();
        double sideZ = end(side).z() - from.z();
        return Math.clamp(((x - from.x()) * sideX + (z - from.z()) * sideZ) / (sideX * sideX + sideZ * sideZ), 0, 1);
    }

    /**
     * Where every column of an area lies on the line.
     *
     * @param reach how far from the line columns are measured; those further away are {@link Nearest#FAR}
     */
    Nearest nearest(LayoutBounds area, int reach) {
        int depth = area.depth();
        int[] steps = new int[area.width() * depth];
        double[] out = new double[steps.length];
        double[] nearest = new double[steps.length];
        Arrays.fill(out, Nearest.FAR);
        Arrays.fill(nearest, Double.MAX_VALUE);
        for (int side = 0; side < corners.size(); side++) {
            WallCorner from = corners.get(side);
            WallCorner to = end(side);
            for (int x = Math.max(area.minX(), Math.min(from.x(), to.x()) - reach); x <= Math.min(area.maxX(), Math.max(from.x(), to.x()) + reach); x++) {
                for (int z = Math.max(area.minZ(), Math.min(from.z(), to.z()) - reach); z <= Math.min(area.maxZ(), Math.max(from.z(), to.z()) + reach); z++) {
                    double along = along(side, x, z);
                    double awayX = Math.abs(x - from.x() - along * (to.x() - from.x()));
                    double awayZ = Math.abs(z - from.z() - along * (to.z() - from.z()));
                    double away = awayX * awayX + awayZ * awayZ;
                    int index = (x - area.minX()) * depth + z - area.minZ();
                    if (Math.max(awayX, awayZ) <= reach && away < nearest[index] - 1e-6) {
                        nearest[index] = away;
                        out[index] = Math.max(awayX, awayZ);
                        steps[index] = Math.floorMod(firstStep[side] + (int) Math.round(along * steps(side)), length);
                    }
                }
            }
        }
        for (int row = 0; row < depth; row++) {
            double[] crossings = crossings(area.minZ() + row);
            for (int index = row; index < out.length; index += depth) {
                if (out[index] != Nearest.FAR && isInside(area.minX() + index / depth, crossings)) {
                    out[index] = -out[index];
                }
            }
        }
        return new Nearest(area, steps, out);
    }

    /** The step of the line each column is nearest to, and how many blocks out of the loop it lies, square around its corners; negative inside. */
    record Nearest(LayoutBounds area, int[] steps, double[] out) {
        static final double FAR = 1e6;

        int step(int x, int z) {
            return steps[(x - area.minX()) * area.depth() + z - area.minZ()];
        }

        double out(int x, int z) {
            return area.contains(x, z) ? out[(x - area.minX()) * area.depth() + z - area.minZ()] : FAR;
        }
    }
}
