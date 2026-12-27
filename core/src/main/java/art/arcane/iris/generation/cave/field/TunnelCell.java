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

package art.arcane.iris.generation.cave.field;

/**
 * The lines along which two of three fields are both zero, near one lattice cell. A field's slope is taken as the same
 * all over the cell, so its value at a block tells how far the block is from the sheet where the field is zero, and two
 * values how far it is from the line where two sheets meet.
 *
 * <p>Every distance is measured against a tunnel's size: with the slopes multiplied by the tunnel's half width and half
 * height, an oval tunnel is a circle of radius 1 and nothing has to be divided.
 */
final class TunnelCell {
    static final int SHEETS = 3;
    /** Where two sheets run nearly side by side the line between them is ill-defined; they count as crossing at least this squarely. */
    private static final double LEAST_CROSSING = 0.03D;
    private static final double MOST_TOGETHER = 1D - LEAST_CROSSING;
    /** Keeps rounding from ruling out a block that lies right on a tunnel's wall. */
    private static final double ROUNDING_SLACK = 1D + 1E-9D;

    private final double[] slopesX = new double[SHEETS];
    private final double[] slopesY = new double[SHEETS];
    private final double[] slopesZ = new double[SHEETS];
    private double leastSteepness;
    /** Squared slopes along X and Z together and along Y, and the products of two sheets' slopes, taken apart the same way. */
    private double flat0;
    private double flat1;
    private double flat2;
    private double upright0;
    private double upright1;
    private double upright2;
    private double flat01;
    private double flat02;
    private double flat12;
    private double upright01;
    private double upright02;
    private double upright12;
    private double[] values0;
    private double[] values1;
    private double[] values2;

    /**
     * Loads the three sheets around a cell.
     *
     * @param radius         half the width of the widest tunnel
     * @param heightRadius   half the height of the tallest one
     * @param leastSteepness the least squared slope a sheet counts as having
     * @return the blocks that lie within that size of two of the sheets, a bit for each by its number in {@link LatticeCell}
     */
    long load(LatticeCell sheet0, LatticeCell sheet1, LatticeCell sheet2, double radius, double heightRadius, double leastSteepness) {
        this.leastSteepness = leastSteepness;
        keepSlopes(0, sheet0);
        keepSlopes(1, sheet1);
        keepSlopes(2, sheet2);
        flat0 = flat(0, 0);
        flat1 = flat(1, 1);
        flat2 = flat(2, 2);
        upright0 = upright(0, 0);
        upright1 = upright(1, 1);
        upright2 = upright(2, 2);
        double squaredRadius = radius * radius;
        double squaredHeight = heightRadius * heightRadius;
        double reach0 = reach(flat0, upright0, squaredRadius, squaredHeight) * ROUNDING_SLACK;
        double reach1 = reach(flat1, upright1, squaredRadius, squaredHeight) * ROUNDING_SLACK;
        double reach2 = reach(flat2, upright2, squaredRadius, squaredHeight) * ROUNDING_SLACK;
        boolean near0 = comesWithin(sheet0, reach0);
        boolean near1 = comesWithin(sheet1, reach1);
        boolean near2 = comesWithin(sheet2, reach2);
        if (!(near0 ? near1 | near2 : near1 & near2)) {
            return 0L;
        }
        flat01 = flat(0, 1);
        flat02 = flat(0, 2);
        flat12 = flat(1, 2);
        upright01 = upright(0, 1);
        upright02 = upright(0, 2);
        upright12 = upright(1, 2);
        values0 = sheet0.atBlocks();
        values1 = sheet1.atBlocks();
        values2 = sheet2.atBlocks();
        long within0 = near0 ? blocksWithin(values0, reach0) : 0L;
        long within1 = near1 ? blocksWithin(values1, reach1) : 0L;
        long within2 = near2 ? blocksWithin(values2, reach2) : 0L;
        return (within0 & within1) | (within0 & within2) | (within1 & within2);
    }

    /** Whether a block of the cell lies in a tunnel of this half width and half height. */
    boolean isInside(int block, double radius, double heightRadius) {
        double squaredRadius = radius * radius;
        double squaredHeight = heightRadius * heightRadius;
        double value0 = values0[block];
        double value1 = values1[block];
        double value2 = values2[block];
        double reach0 = reach(flat0, upright0, squaredRadius, squaredHeight);
        double reach1 = reach(flat1, upright1, squaredRadius, squaredHeight);
        double reach2 = reach(flat2, upright2, squaredRadius, squaredHeight);
        return isNearLine(value0, value1, reach0, reach1, (squaredRadius * flat01) + (squaredHeight * upright01))
                || isNearLine(value0, value2, reach0, reach2, (squaredRadius * flat02) + (squaredHeight * upright02))
                || isNearLine(value1, value2, reach1, reach2, (squaredRadius * flat12) + (squaredHeight * upright12));
    }

    private void keepSlopes(int sheet, LatticeCell cell) {
        slopesX[sheet] = cell.slopeX();
        slopesY[sheet] = cell.slopeY();
        slopesZ[sheet] = cell.slopeZ();
    }

    private double flat(int first, int second) {
        return (slopesX[first] * slopesX[second]) + (slopesZ[first] * slopesZ[second]);
    }

    private double upright(int first, int second) {
        return slopesY[first] * slopesY[second];
    }

    /** The largest square a sheet's value has in a tunnel of this size: a line is never closer than its sheets. */
    private double reach(double flat, double upright, double squaredRadius, double squaredHeight) {
        return Math.max((squaredRadius * flat) + (squaredHeight * upright), squaredRadius * leastSteepness);
    }

    private static boolean comesWithin(LatticeCell cell, double reach) {
        double distance = cell.distanceFromZero();
        return distance * distance <= reach;
    }

    private static long blocksWithin(double[] values, double reach) {
        long blocks = 0L;
        for (int block = 0; block < LatticeCell.BLOCKS; block++) {
            blocks |= (values[block] * values[block] <= reach ? 1L : 0L) << block;
        }
        return blocks;
    }

    private static boolean isNearLine(double first, double second, double firstReach, double secondReach, double together) {
        double product = firstReach * secondReach;
        double crossing = product - (together * together);
        double shared = together;
        // Flooring only the crossing understates the distance to nearly parallel sheets, so the share they have in common is bound too.
        if (crossing < product * LEAST_CROSSING) {
            shared = Math.copySign(Math.sqrt(product * MOST_TOGETHER), together);
            crossing = product * LEAST_CROSSING;
        }
        return (secondReach * first * first) - (2D * shared * first * second) + (firstReach * second * second) < crossing;
    }
}
