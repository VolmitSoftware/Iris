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

package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.procedural.BlockFace;

import java.util.Arrays;

/**
 * The settings of a roof with every range rolled.
 *
 * @param even whether it holds together face to face everywhere: a straight cone is cut from an even body as a bent one is, the others are a block thicker
 */
record RoofStyle(RoofShape shape, RoofRidge ridge, double pitch, int overhang, int flare, int parapet, boolean battlements, RoofCurves curves, RoofOrnaments ornaments, boolean even) {
    private static final double GAMBREL_KNEE = 0.34;
    private static final double GAMBREL_STEEP = 2;
    private static final double GAMBREL_SHALLOW = 0.5;

    /** A roof of straight slopes. */
    RoofStyle(RoofShape shape, RoofRidge ridge, double pitch, int overhang, int flare, int parapet, boolean battlements) {
        this(shape, ridge, pitch, overhang, flare, parapet, battlements, RoofCurves.NONE, RoofOrnaments.NONE, false);
    }

    /** Whether it is drawn as outlines on top of each other instead of one height for every column. */
    boolean isRounded() {
        return shape.isRounded() || shape == RoofShape.CONE && (even || curves.bend() > 0 || ornaments.turrets() > 0);
    }

    /** Whether its slopes curve, so that a height for every column would come out in steps. */
    boolean isCurved() {
        boolean slopes = shape == RoofShape.GABLE || shape == RoofShape.HIP || shape == RoofShape.GAMBREL || shape == RoofShape.SHED;
        return shape == RoofShape.MANSARD || slopes && curves.sweep() > 0
                || slopes && shape != RoofShape.SHED && (curves.bend() > 0 || curves.tilt() > 0 || curves.sag() > 0);
    }

    /** The side a shed roof climbs toward. */
    BlockFace climbs(RoofWing wing) {
        return wing.leansTo() != null ? wing.leansTo() : wing.ridgeEastWest() ? BlockFace.NORTH : BlockFace.WEST;
    }

    boolean ridgeEastWest(int width, int depth) {
        return switch (ridge) {
            case LONG -> width >= depth;
            case SIDEWAYS -> true;
            case FRONT_TO_BACK -> false;
        };
    }

    RoofStyle withOverhang(int blocks) {
        return new RoofStyle(shape, ridge, pitch, blocks, flare, parapet, battlements, curves, ornaments, even);
    }

    RoofStyle evenly() {
        return new RoofStyle(shape, ridge, pitch, overhang, flare, parapet, battlements, curves, ornaments, true);
    }

    RoofStyle shaped(RoofShape other) {
        return new RoofStyle(other, ridge, pitch, overhang, flare, parapet, battlements, curves, ornaments, even);
    }

    /** How high the top of the roof is, in half blocks above the underside of its edge, for each column inward from the edge. */
    int[] profile(int columns) {
        int[] tops = new int[Math.max(1, columns)];
        double height = 0;
        int knee = overhang + (int) Math.round((columns - overhang) * GAMBREL_KNEE);
        for (int column = 0; column < tops.length; column++) {
            double rise = switch (shape) {
                case GAMBREL -> column < overhang ? Math.min(1, pitch) : column < knee ? GAMBREL_STEEP * pitch : GAMBREL_SHALLOW * pitch;
                default -> column < overhang ? Math.min(1, pitch) : pitch;
            };
            if (column < flare) {
                rise = Math.min(rise, 0.5);
            }
            height += rise * 2;
            if (rise >= 1 && rise == Math.rint(rise)) {
                // Whole-block rises start on a whole block, so they can be stairs.
                height = 2 * Math.ceil(height / 2);
            }
            tops[column] = (int) Math.max(column == 0 ? 1 : tops[column - 1], Math.round(height));
        }
        return tops;
    }

    /** The top of an even slope {@code inward} blocks from the edge, in half blocks; steep ones end on whole blocks. */
    int slopeTop(double inward) {
        double height = pitch * inward + Math.min(1, pitch);
        return (int) Math.max(1, pitch >= 1 ? 2 * Math.round(height) : Math.round(2 * height));
    }

    /** The profile of a dome {@code columns} from edge to middle. */
    int[] domeProfile(int columns) {
        int[] tops = new int[Math.max(1, columns)];
        Arrays.setAll(tops, column -> {
            double fromMiddle = (tops.length - 0.5 - column) / tops.length;
            return (int) Math.max(1, Math.round(2 * pitch * tops.length * Math.sqrt(Math.max(0, 1 - fromMiddle * fromMiddle))));
        });
        return tops;
    }
}
