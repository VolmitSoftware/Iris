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

import art.arcane.iris.pack.PackLimits;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;

/**
 * The space a colony grows into: its crown, standing off the base along the way the colony grows.
 *
 * @param axis   the way the colony grows
 * @param across the way a fan lies along
 * @param near   the middle of the crown's near end
 */
record CrownSpace(double[] axis, double[] across, double[] beside, double[] base, double[] near, double trunk, double sweep,
                  double radius, double height, double hollow, double flatten, ColonyCrown form, ProceduralValue profile, CrownInfluence influence) {
    private static final int TRIES_PER_POINT = 40;

    static CrownSpace of(PartColony colony, PartSpot spot, RNG rng) {
        double t = spot.parentT();
        double facing = colony.facing() != null ? colony.facing().sample(rng, t) : spot.hasOutward() ? spot.outward() : rng.d(0, 360);
        double[] axis = spot.heading().clone();
        if (colony.pitch() != null || colony.azimuth() != null) {
            double pitch = colony.pitch() != null ? colony.pitch().sample(rng, t) : Vectors.pitch(spot.heading());
            axis = Vectors.direction(colony.azimuth() != null ? colony.azimuth().sample(rng, t) : facing, pitch);
        }
        double[] across = Vectors.across(axis, Vectors.direction(facing, 0));
        double radius = Math.max(PackLimits.MIN_PROCEDURAL_RADIUS, Math.min(PackLimits.MAX_PROCEDURAL_BLOB_RADIUS, colony.radius().sample(rng, t)));
        double height = Math.max(1, Math.min(PackLimits.MAX_PROCEDURAL_STEM_LENGTH, colony.height().sample(rng, t)));
        double trunk = Math.max(0, Math.min(PackLimits.MAX_PROCEDURAL_STEM_LENGTH, colony.trunk().sample(rng, t)));
        double sweep = colony.sweep().sample(rng, t);
        double hollow = Math.max(0, Math.min(0.95, colony.hollow().sample(rng, t)));
        double flatten = Math.max(0, Math.min(1, colony.flatten().sample(rng, t)));
        double[] near = Vectors.addScaled(Vectors.addScaled(spot.origin(), axis, trunk), across, sweep);
        return new CrownSpace(axis, across, Vectors.normalize(Vectors.cross(axis, across), across), spot.origin().clone(), near, trunk, sweep,
                radius, height, hollow, flatten, colony.crown(), colony.profile() == null ? null : colony.profile().fix(rng), colony.influence(spot.origin(), rng));
    }

    /** Up to {@code count} spots spread at random through the crown. */
    List<double[]> scatter(int count, RNG rng) {
        List<double[]> points = new ArrayList<>(count);
        for (int attempt = 0; attempt < count * TRIES_PER_POINT && points.size() < count; attempt++) {
            double t = rng.nextDouble();
            double u = rng.d(-1, 1);
            double w = rng.d(-1, 1);
            if (!inCrown(t, u, w) || (hollow > 0 && inCrown(0.5 + (t - 0.5) / hollow, u / hollow, w / hollow))) {
                continue;
            }
            double[] point = Vectors.addScaled(near, axis, t * height);
            point = Vectors.addScaled(point, across, u * radius);
            point = Vectors.addScaled(point, beside, w * radius * (1 - flatten));
            if (!influence.excludes(point[0], point[1], point[2])) points.add(point);
        }
        return points;
    }

    private boolean inCrown(double t, double u, double w) {
        if (t < 0 || t > 1) {
            return false;
        }
        double width = profile == null ? form.width(t) : profile.at(t);
        return width > 0 && u * u + w * w <= width * width;
    }

    /** The trunk's middle {@code distance} blocks up, bending toward a crown that sits off to one side. */
    double[] trunkAt(double distance) {
        double bend = trunk <= 0 ? 0 : distance / trunk;
        return Vectors.addScaled(Vectors.addScaled(base, axis, distance), across, sweep * 0.6 * bend * bend);
    }

    /** How far along the crown a position is, from its near end (0) to its far end (1). */
    double along(double[] position) {
        return Math.max(0, Math.min(1, Vectors.dot(Vectors.subtract(position, near), axis) / height));
    }

    /** How far out a position is, from the crown's middle line (0) to its edge (1). */
    double outness(double[] position) {
        double[] offset = Vectors.subtract(position, near);
        return Math.min(1, Vectors.length(Vectors.subtract(offset, Vectors.scale(axis, Vectors.dot(offset, axis)))) / radius);
    }

    /** The compass direction away from the middle line; {@code fallback} for a position on it. */
    double outward(double[] position, double fallback) {
        double[] offset = Vectors.subtract(position, near);
        return Math.hypot(offset[0], offset[2]) < 0.75 ? fallback : Vectors.azimuth(offset);
    }
}
