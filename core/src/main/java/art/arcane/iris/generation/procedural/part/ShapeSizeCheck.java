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

/** Finds shapes whose own numbers make some variant too large to draw. A number from a param or a curve counts for the least it can be. */
public final class ShapeSizeCheck {
    private ShapeSizeCheck() {
    }

    /** Throws an {@link IllegalArgumentException} when the part's shape is one of them. */
    public static void run(ProceduralPart part, String path) {
        if (part.stem() != null) {
            stem(part.stem(), path + ".stem");
        }
        if (part.blob() != null) {
            blob(part.blob(), path + ".blob");
        }
        if (part.field() != null) {
            field(part.field(), path + ".field");
        }
        if (part.hand() != null) {
            hand(part.hand(), path + ".hand");
        }
    }

    private static void stem(PartStem stem, String path) {
        ProceduralValue taper = stem.taper().params().isEmpty() ? stem.taper() : ProceduralValue.constant(0);
        ProceduralValue widest = taper.isCurve() ? taper : ProceduralValue.constant(taper.highest());
        boolean isOwnLength = stem.lengthScale().params().isEmpty() && stem.lengthScale().highest() <= 0;
        double length = isOwnLength ? Math.clamp(most(stem.length()), 1, PackLimits.MAX_PROCEDURAL_STEM_LENGTH) : 1;
        double radius = most(stem.radius());
        double roughness = most(stem.roughness());
        require(path, StemShape.reach(radius * Math.max(0, widest.highest()), roughness), StemShape.samples(length, radius, widest, roughness));
    }

    private static void blob(PartBlob blob, String path) {
        double radius = BlobShape.clampRadius(most(blob.radius()));
        double up = blob.height() == null ? radius : BlobShape.clampRadius(most(blob.height()));
        double down = blob.depth() == null ? up : Math.min(PackLimits.MAX_PROCEDURAL_BLOB_RADIUS, most(blob.depth()));
        double roughness = most(blob.roughness());
        int reachX = BlobShape.reach(radius * most(blob.stretchX()), roughness);
        int reachZ = BlobShape.reach(radius * most(blob.stretchZ()), roughness);
        require(path, Math.max(reachX, reachZ), BlobShape.samples(reachX, reachZ, up, down));
    }

    private static void field(PartField field, String path) {
        double radius = Math.clamp(most(field.radius()), PackLimits.MIN_PROCEDURAL_RADIUS, PackLimits.MAX_PROCEDURAL_BLOB_RADIUS);
        double stretch = Math.clamp(most(field.stretch()), 1, PackLimits.MAX_PROCEDURAL_FIELD_STRETCH);
        int reach = FieldForm.reach(radius, stretch, Math.min(1, most(field.erosion())), farthest(field.lean()));
        long side = 2L * reach + 1;
        require(path, reach, side * side * FieldForm.layersOf(farthest(field.height())));
    }

    private static void hand(PartHand hand, String path) {
        double size = Math.clamp(most(hand.size()), PackLimits.MIN_PROCEDURAL_HAND_SIZE, PackLimits.MAX_PROCEDURAL_HAND_SIZE);
        double arm = most(hand.arm().length());
        require(path, HandShape.reach(size, arm), (long) HandShape.samples(size, arm, most(hand.thickness()) * most(hand.arm().thickness())));
    }

    /** The most a size comes to in some variant. */
    private static double most(ProceduralValue value) {
        return value.params().isEmpty() ? Math.max(0, value.isCurve() ? value.lowest() : value.highest()) : 0;
    }

    /** The farthest from 0 a number that may be negative gets in some variant. */
    private static double farthest(ProceduralValue value) {
        return value.params().isEmpty() && !value.isCurve() ? Math.max(Math.abs(value.lowest()), Math.abs(value.highest())) : 0;
    }

    private static void require(String path, double reach, long samples) {
        if (reach > PackLimits.MAX_PROCEDURAL_REACH) {
            throw new IllegalArgumentException(path + " reaches further than " + PackLimits.MAX_PROCEDURAL_REACH + " blocks");
        }
        if (samples > PackLimits.MAX_PROCEDURAL_SAMPLES) {
            throw new IllegalArgumentException(path + " covers more than " + PackLimits.MAX_PROCEDURAL_SAMPLES + " blocks");
        }
    }
}
