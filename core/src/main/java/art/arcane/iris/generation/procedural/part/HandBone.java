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
 * A round piece from one point to another.
 *
 * @param back away from the palm
 */
record HandBone(double[] from, double[] to, double radiusFrom, double radiusTo, double[] back) {
    HandBone movedBy(double[] offset) {
        return new HandBone(Vectors.add(from, offset), Vectors.add(to, offset), radiusFrom, radiusTo, back);
    }

    double length() {
        return Vectors.length(Vectors.subtract(to, from));
    }

    double[] at(double t) {
        return Vectors.addScaled(from, Vectors.subtract(to, from), t);
    }

    /** How far it goes along {@code way}, from the origin. */
    double farthest(double[] way) {
        return Math.max(Vectors.dot(from, way) + radiusFrom, Vectors.dot(to, way) + radiusTo);
    }

    /** Whether the two come closer than {@code share} of what both are thick. */
    boolean touches(HandBone other, double share) {
        return distance(other) < (radiusFrom + radiusTo + other.radiusFrom + other.radiusTo) * 0.5 * share;
    }

    /** From middle line to middle line, where they are nearest. */
    double distance(HandBone other) {
        double[] way = Vectors.subtract(to, from);
        double[] otherWay = Vectors.subtract(other.to, other.from);
        double[] between = Vectors.subtract(from, other.from);
        double length = Math.max(1e-9, Vectors.dot(way, way));
        double otherLength = Math.max(1e-9, Vectors.dot(otherWay, otherWay));
        double inLine = Vectors.dot(way, otherWay);
        double along = Vectors.dot(way, between);
        double otherAlong = Vectors.dot(otherWay, between);
        double flat = length * otherLength - inLine * inLine;
        double t = flat > 1e-9 ? Math.clamp((inLine * otherAlong - along * otherLength) / flat, 0, 1) : 0;
        double otherT = (inLine * t + otherAlong) / otherLength;
        if (otherT < 0 || otherT > 1) {
            otherT = Math.clamp(otherT, 0, 1);
            t = Math.clamp((inLine * otherT - along) / length, 0, 1);
        }
        return Vectors.length(Vectors.subtract(at(t), other.at(otherT)));
    }
}
