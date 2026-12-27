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

/**
 * A point on an arm or finger and the ways from it, each at a right angle to the others.
 *
 * @param ahead toward the fingertip
 * @param palm  the way it bends
 * @param side  toward the thumb
 */
record HandFrame(double[] at, double[] ahead, double[] palm, double[] side) {
    static HandFrame of(double[] at, double[] ahead, double[] palm, boolean right) {
        return new HandFrame(at, ahead, palm, Vectors.scale(Vectors.cross(ahead, palm), right ? 1 : -1));
    }

    /** Bent toward the palm. */
    HandFrame flexed(double degrees) {
        double cos = Math.cos(Math.toRadians(degrees));
        double sin = Math.sin(Math.toRadians(degrees));
        return new HandFrame(at, blend(ahead, cos, palm, sin), blend(palm, cos, ahead, -sin), side);
    }

    /** Bent toward the thumb. */
    HandFrame splayed(double degrees) {
        double cos = Math.cos(Math.toRadians(degrees));
        double sin = Math.sin(Math.toRadians(degrees));
        return new HandFrame(at, blend(ahead, cos, side, sin), palm, blend(side, cos, ahead, -sin));
    }

    /** Turned about the way it goes. */
    HandFrame twisted(double degrees) {
        double cos = Math.cos(Math.toRadians(degrees));
        double sin = Math.sin(Math.toRadians(degrees));
        return new HandFrame(at, ahead, blend(palm, cos, side, sin), blend(side, cos, palm, -sin));
    }

    HandFrame turned(double[] axis, double degrees) {
        return new HandFrame(at, turned(ahead, axis, degrees), turned(palm, axis, degrees), turned(side, axis, degrees));
    }

    HandFrame on(double blocks) {
        return to(Vectors.addScaled(at, ahead, blocks));
    }

    HandFrame to(double[] point) {
        return new HandFrame(point, ahead, palm, side);
    }

    HandFrame movedBy(double[] offset) {
        return to(Vectors.add(at, offset));
    }

    /** So far toward the thumb, ahead and out of the palm. */
    double[] point(double thumbward, double onward, double palmward) {
        return new double[]{
                at[0] + side[0] * thumbward + ahead[0] * onward + palm[0] * palmward,
                at[1] + side[1] * thumbward + ahead[1] * onward + palm[1] * palmward,
                at[2] + side[2] * thumbward + ahead[2] * onward + palm[2] * palmward};
    }

    private static double[] blend(double[] a, double shareA, double[] b, double shareB) {
        return new double[]{a[0] * shareA + b[0] * shareB, a[1] * shareA + b[1] * shareB, a[2] * shareA + b[2] * shareB};
    }

    private static double[] turned(double[] way, double[] axis, double degrees) {
        double cos = Math.cos(Math.toRadians(degrees));
        double sin = Math.sin(Math.toRadians(degrees));
        return Vectors.addScaled(blend(way, cos, Vectors.cross(axis, way), sin), axis, Vectors.dot(axis, way) * (1 - cos));
    }
}
