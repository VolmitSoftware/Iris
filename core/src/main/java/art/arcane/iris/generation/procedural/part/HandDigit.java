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

import java.util.List;

/**
 * A finger or thumb.
 *
 * @param bones from the knuckle to the tip
 * @param nail  null without one
 * @param stump the bone that shows where it is broken off; null when it is whole
 */
record HandDigit(List<HandBone> bones, HandBone nail, HandBone stump) {
    HandDigit movedBy(double[] offset) {
        return new HandDigit(bones.stream().map(bone -> bone.movedBy(offset)).toList(),
                nail == null ? null : nail.movedBy(offset), stump == null ? null : stump.movedBy(offset));
    }

    /** What sticks out farthest. */
    HandBone end() {
        return nail != null ? nail : stump != null ? stump : bones.getLast();
    }

    double[] tip() {
        return end().to();
    }

    double length() {
        return bones.stream().mapToDouble(HandBone::length).sum();
    }

    /** The bone {@code t} of the way from the knuckle to the tip, as long as it is up to there. */
    HandBone upTo(double t) {
        double left = Math.clamp(t, 0, 1) * length();
        for (HandBone bone : bones) {
            double length = bone.length();
            if (left <= length || bone == bones.getLast()) {
                double share = length <= 0 ? 0 : Math.min(1, left / length);
                return new HandBone(bone.from(), bone.at(share), bone.radiusFrom(), bone.radiusFrom() + (bone.radiusTo() - bone.radiusFrom()) * share, bone.back());
            }
            left -= length;
        }
        throw new IllegalStateException("A finger without bones");
    }

    double farthest(double[] way) {
        return Math.max(end().farthest(way), bones.stream().mapToDouble(bone -> bone.farthest(way)).max().orElseThrow());
    }

    boolean touches(HandDigit other, double share) {
        for (HandBone bone : bones) {
            for (HandBone near : other.bones) {
                if (bone.touches(near, share)) {
                    return true;
                }
            }
        }
        return false;
    }
}
