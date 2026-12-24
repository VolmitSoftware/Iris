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

/** Where the copies of a branching sit along their parent, and which way they point. */
final class BranchCopies {
    static final double GOLDEN_ANGLE_DEGREES = 137.50776405003785;

    private BranchCopies() {
    }

    static List<Double> positions(PartBranches branches, PartShape parent, RNG rng) {
        ProceduralSpan along = branches.along().rolled(rng);
        List<Double> positions = new ArrayList<>();
        if (branches.chance() != null) {
            double blocks = Math.max(1, parent.length());
            int first = (int) Math.ceil(Math.max(0, along.from()) * blocks);
            int last = (int) Math.floor(Math.min(1, along.to()) * blocks);
            for (int block = first; block <= last && positions.size() < PackLimits.MAX_PROCEDURAL_COPIES; block++) {
                double t = Math.min(1, block / blocks);
                if (rng.nextDouble() < branches.chance().at(t)) {
                    positions.add(t);
                }
            }
            return positions;
        }
        int count = Math.min(PackLimits.MAX_PROCEDURAL_COPIES, Math.max(0, (int) Math.round(branches.count().sample(rng, 0))));
        for (int index = 0; index < count; index++) {
            double fraction = along.to() - along.from() < 1e-9 ? 0 : (index + rng.d(0.25, 0.75)) / count;
            positions.add(along.from() + (along.to() - along.from()) * fraction);
        }
        return positions;
    }

    static double[] heading(PartBranches branches, PartSpot onParent, int index, int count, double azimuthOffset, double pitch, RNG rng) {
        double parentAzimuth = Vectors.isVertical(onParent.heading()) && onParent.hasOutward()
                ? onParent.outward() : Vectors.azimuth(onParent.heading());
        double turn = switch (branches.azimuth()) {
            case RANDOM -> rng.d(0, 360);
            case GOLDEN -> index * GOLDEN_ANGLE_DEGREES;
            case ALTERNATE -> (index % 2) * 180.0;
            case WHORL -> (index % branches.whorl()) * (360.0 / branches.whorl());
            case EVEN -> index * (360.0 / Math.max(1, count));
            case FAN -> branches.fan().at(onParent.parentT()) * (index - (count - 1) / 2.0);
        };
        boolean relative = branches.relative() || branches.azimuth() == BranchAzimuth.FAN;
        double azimuth = (relative ? parentAzimuth : 0) + turn + azimuthOffset;
        double finalPitch = branches.relative() ? Vectors.pitch(onParent.heading()) + pitch : pitch;
        return Vectors.direction(azimuth, Math.max(-90, Math.min(90, finalPitch)));
    }
}
