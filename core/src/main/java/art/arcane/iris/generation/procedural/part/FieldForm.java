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

/**
 * Which blocks a field fills, measured from the middle of its base with y counting up its layers. Everything random
 * about it is rolled once, so asking about a block twice gives the same answer.
 */
final class FieldForm {
    /** How far erosion at 1 cuts in and pushes out, as a fraction of the radius. */
    private static final double EROSION_DEPTH = 0.75;
    /** How much of its height the top may lose, so a low form is not worn away whole. */
    private static final double DEEPEST_TOP_WEAR = 0.3;
    private static final double SOFT_LAYER_CUT = 0.42;
    private static final double HARD_LAYER_CUT = 0.08;
    private static final double WIDEST_AT = 0.28;
    private static final double BASE_WIDTH = 0.86;
    /** An undercut at 1 leaves this much less than the whole width at the foot, and ends this far up. */
    private static final double DEEPEST_UNDERCUT = 0.65;
    private static final double UNDERCUT_ENDS_AT = 0.4;
    private static final double MIDDLE_AT = 0.45;
    private static final double CRACK_WIDTH_BLOCKS = 1.1;
    private static final double CRACK_WANDER_BLOCKS = 1.6;
    private static final double MOST_SLIP = 0.3;
    private static final double ROUNDING = 1.0E-6;

    private final double radius;
    private final int layers;
    private final int direction;
    private final double stretch;
    private final double[] along;
    private final double lean;
    private final ProceduralValue profile;
    private final double erosion;
    private final double scale;
    /** How far from the middle line a block may lie at most, and how far bending space moves it to each side. */
    private final double widest;
    private final double farthestBend;
    private final double ledges;
    private final double[] layerTops;
    private final double[] dip;
    private final double holes;
    private final double holeSize;
    private final double shell;
    private final double terrace;
    private final double undercut;
    private final double[][] facets;
    private final Crack[] cracks;
    private final long seed;

    private FieldForm(PartField field, PartSpot spot, RNG rng) {
        double t = spot.parentT();
        double height = field.height().sample(rng, t);
        radius = Math.max(PackLimits.MIN_PROCEDURAL_RADIUS, Math.min(PackLimits.MAX_PROCEDURAL_BLOB_RADIUS, field.radius().sample(rng, t)));
        layers = layersOf(height);
        direction = height < 0 ? -1 : 1;
        stretch = Math.max(1, Math.min(PackLimits.MAX_PROCEDURAL_FIELD_STRETCH, field.stretch().sample(rng, t)));
        double facing = field.facing() != null ? field.facing().sample(rng, t) : spot.hasOutward() ? spot.outward() : rng.d(0, 360);
        along = Vectors.direction(facing, 0);
        lean = field.lean().sample(rng, t);
        profile = field.profile() == null ? null : field.profile().fix(rng);
        erosion = fraction(field.erosion(), rng, t);
        scale = Math.max(1, field.scale().sample(rng, t));
        ledges = fraction(field.ledges(), rng, t);
        layerTops = ledges > 0 ? layerTops(field.layer(), rng) : new double[0];
        double tilt = ledges > 0 ? Math.tan(Math.toRadians(Math.max(-80, Math.min(80, field.dip().sample(rng, t))))) : 0;
        dip = Vectors.scale(Vectors.direction(tilt == 0 ? 0 : rng.d(0, 360), 0), tilt);
        holes = fraction(field.holes(), rng, t);
        holeSize = Math.max(1, field.holeSize().sample(rng, t));
        shell = Math.max(0, field.shell().sample(rng, t));
        terrace = Math.max(0, field.terraces().sample(rng, t));
        undercut = fraction(field.undercut(), rng, t);
        facets = facets((int) Math.max(0, Math.min(PackLimits.MAX_PROCEDURAL_FIELD_FACETS, Math.round(field.facets().sample(rng, t)))), rng);
        cracks = cracks((int) Math.max(0, Math.min(PackLimits.MAX_PROCEDURAL_FIELD_CRACKS, Math.round(field.cracks().sample(rng, t)))), rng);
        seed = rng.nextLong();
        double depth = radius * erosion * EROSION_DEPTH;
        // A curve that leaves the stretch between its ends does so at its start.
        widest = (profile == null ? 1 : Math.max(0, Math.max(profile.at(0), profile.highest()))) * radius + FieldNoise.FARTHEST_OUT * depth;
        farthestBend = 0.5 * Math.min(depth, scale);
    }

    static int layersOf(double height) {
        return (int) Math.max(1, Math.min(PackLimits.MAX_PROCEDURAL_STEM_LENGTH, Math.round(Math.abs(height))));
    }

    static FieldForm of(PartField field, PartSpot spot, RNG rng) {
        return new FieldForm(field, spot, rng);
    }

    private static double fraction(ProceduralValue value, RNG rng, double t) {
        return Math.max(0, Math.min(1, value.sample(rng, t)));
    }

    /** The heights the rock layers end at, enough of them for any dip the form has room for. */
    private double[] layerTops(ProceduralValue thickness, RNG rng) {
        double[] tops = new double[4 * layers + 8 * (int) Math.ceil(radius) + 8];
        double top = -tops.length / 2.0;
        for (int index = 0; index < tops.length; index++) {
            top += Math.max(1, thickness.sample(rng, 0));
            tops[index] = top;
        }
        return tops;
    }

    /**
     * Flat faces around the form, each a direction and how far from the middle it cuts, in half widths: one over the top,
     * walls that may lean out over their foot, and slopes between them.
     */
    private static double[][] facets(int count, RNG rng) {
        double[][] planes = new double[count][];
        int walls = (int) Math.ceil(count * 0.6);
        double start = count == 0 ? 0 : rng.d(0, 360);
        for (int index = 0; index < count; index++) {
            double azimuth;
            double pitch;
            double distance;
            if (index == 0) {
                azimuth = start;
                pitch = rng.d(62, 86);
                distance = rng.d(0.72, 0.9);
            } else if (index <= walls) {
                azimuth = start + (index + rng.d(-0.3, 0.3)) * 360 / walls;
                pitch = rng.d(-30, 22);
                distance = rng.d(0.55, 0.9);
            } else {
                azimuth = start + index * BranchCopies.GOLDEN_ANGLE_DEGREES;
                pitch = rng.d(28, 58);
                distance = rng.d(0.62, 0.85);
            }
            double[] normal = Vectors.direction(azimuth, pitch);
            planes[index] = new double[]{normal[0], normal[1], normal[2], distance};
        }
        return planes;
    }

    private Crack[] cracks(int count, RNG rng) {
        Crack[] all = new Crack[count];
        double start = count == 0 ? 0 : rng.d(0, 360);
        for (int index = 0; index < count; index++) {
            double[] normal = Vectors.direction(start + index * BranchCopies.GOLDEN_ANGLE_DEGREES, rng.d(-24, 24));
            all[index] = new Crack(normal, rng.d(0.05, 0.55) * radius, rng.d(0.35, 0.8), rng.d(0, MOST_SLIP), index);
        }
        return all;
    }

    /**
     * A split through the form.
     *
     * @param offset how far from the middle it runs, in blocks
     * @param depth  how far in from the surface it is open, as a share of the way to the middle
     * @param slip   how much of its height the piece beyond it has lost
     */
    private record Crack(double[] normal, double offset, double depth, double slip, int index) {
        double beyond(double x, double y, double z) {
            return x * normal[0] + y * normal[1] + z * normal[2] - offset;
        }
    }

    int reach() {
        return reach(radius, stretch, erosion, lean);
    }

    static int reach(double radius, double stretch, double erosion, double lean) {
        return (int) Math.ceil(radius * stretch * (1 + erosion * EROSION_DEPTH * 0.5) + Math.abs(lean)) + 1;
    }

    /** The farthest its blocks lie to each side of its spot, whatever wears it: the lowest and highest x, then z. */
    double[] sides() {
        double outX = widest * Math.hypot(stretch * along[0], along[2]) + farthestBend;
        double outZ = widest * Math.hypot(stretch * along[2], along[0]) + farthestBend;
        return new double[]{Math.min(0, lean * along[0]) - outX, Math.max(0, lean * along[0]) + outX,
                Math.min(0, lean * along[2]) - outZ, Math.max(0, lean * along[2]) + outZ};
    }

    int layers() {
        return layers;
    }

    /** 1 when it stands on its base, -1 when it hangs from it. */
    int direction() {
        return direction;
    }

    double shell() {
        return shell;
    }

    /** The middle line {@code t} of the way up. */
    double[] middle(double t) {
        double shift = lean * t;
        return new double[]{along[0] * shift, t * (layers - 1), along[2] * shift};
    }

    /** How far out a block is, from the middle line (0) to the edge of the uncut form (1). */
    double edge(int x, int y, int z) {
        double t = (y + 0.5) / layers;
        return Math.min(1, across(x, z, t) / (width(t) * radius + 1));
    }

    boolean isSolid(int x, int y, int z) {
        return isInReach(x, z) && isFilled(x, y, z);
    }

    /** False only for a column that has no solid block at any height, however space is bent. */
    private boolean isInReach(int x, int z) {
        double lengthwise = x * along[0] + z * along[2];
        double sideways = x * along[2] - z * along[0];
        double beyondLean = lengthwise - Math.max(Math.min(0, lean), Math.min(Math.max(0, lean), lengthwise));
        // Space bends along both axes at once; the rest is room for rounding.
        double farthest = widest + 1.5 * farthestBend + 0.01;
        return beyondLean * beyondLean / (stretch * stretch) + sideways * sideways <= farthest * farthest;
    }

    private boolean isFilled(int x, int y, int z) {
        double depth = radius * erosion * EROSION_DEPTH;
        double warpX = x;
        double warpY = y + 0.5;
        double warpZ = z;
        if (depth > 0) {
            // Bending space before measuring gives overhangs and bulges a plain bumpy surface never has.
            double bend = Math.min(depth, scale);
            warpX += bend * (FieldNoise.smooth(x, y, z, scale * 1.7, seed) - 0.5);
            warpZ += bend * (FieldNoise.smooth(x, y, z, scale * 1.7, seed + 1) - 0.5);
            // Only ever down, so the top is worn too instead of running into the ceiling.
            warpY += Math.min(bend, layers * DEEPEST_TOP_WEAR) * FieldNoise.smooth(x, y * 0.5, z, scale * 1.7, seed + 2);
        }
        double stepped = terrace > 1 ? (Math.floor(warpY / terrace) + 0.5) * terrace : warpY;
        double t = stepped / layers;
        for (Crack crack : cracks) {
            if (crack.beyond(x, y - middleHeight(), z) > 0) {
                t = Math.max(t, stepped / (layers * (1 - crack.slip())));
            }
        }
        if (t > 1 || !isWithinFacets(x, y, z)) {
            return false;
        }
        double limit = width(Math.max(0, t)) * radius * (1 - footCut(x, y, z));
        if (ledges > 0) {
            limit *= 1 - ledges * layerCut(x, y, z);
        }
        double left = limit - across(warpX, warpZ, t);
        // Between these the wear decides.
        if (depth <= 0 || left < -depth * (FieldNoise.FARTHEST_OUT + ROUNDING) || left > depth * (1 + ROUNDING)) {
            return left >= 0;
        }
        return left - depth * FieldNoise.eroded(x, y, z, scale, seed + 3) >= 0;
    }

    /** How far from the middle line a spot is, measured shorter along a stretched form's length. */
    private double across(double x, double z, double t) {
        double shift = lean * t;
        double lengthwise = (x - along[0] * shift) * along[0] + (z - along[2] * shift) * along[2];
        double sideways = (x - along[0] * shift) * along[2] - (z - along[2] * shift) * along[0];
        return Math.hypot(lengthwise / stretch, sideways);
    }

    /** How much of its width the foot has lost here, more on some sides than on others. */
    private double footCut(int x, int y, int z) {
        double t = (y + 0.5) / layers;
        if (undercut <= 0 || t >= UNDERCUT_ENDS_AT) {
            return 0;
        }
        double away = Math.max(0.001, Math.hypot(x, z));
        double side = FieldNoise.smooth(x / away * 6, 0, z / away * 6, 6, seed + 6);
        return DEEPEST_UNDERCUT * undercut * (0.35 + 0.65 * side) * Math.sqrt(1 - t / UNDERCUT_ENDS_AT);
    }

    private double middleHeight() {
        return layers * MIDDLE_AT;
    }

    private double width(double t) {
        if (profile != null) {
            return Math.max(0, profile.at(t));
        }
        if (facets.length > 0) {
            // The flat faces are the form; the round envelope only trims their corners.
            return 1;
        }
        if (t < WIDEST_AT) {
            return BASE_WIDTH + (1 - BASE_WIDTH) * t / WIDEST_AT;
        }
        double over = (t - WIDEST_AT) / (1 - WIDEST_AT);
        return Math.sqrt(Math.max(0, 1 - over * over));
    }

    /** How much of its width the rock layer here has lost: soft layers wear back, hard ones stand out. */
    private double layerCut(int x, int y, int z) {
        double height = y + 0.5 + x * dip[0] + z * dip[2];
        int low = 0;
        int high = layerTops.length - 1;
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (layerTops[middle] < height) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        double wear = 0.6 + 0.4 * PartNoise.hash(low, 0, 0, seed + 4);
        return wear * (low % 2 == 0 ? SOFT_LAYER_CUT : HARD_LAYER_CUT);
    }

    private boolean isWithinFacets(int x, int y, int z) {
        if (facets.length == 0) {
            return true;
        }
        double[] point = inHalfWidths(x, y, z);
        for (double[] plane : facets) {
            if (point[0] * plane[0] + point[1] * plane[1] + point[2] * plane[2] > plane[3]) {
                return false;
            }
        }
        return true;
    }

    /** A block measured from the middle of the form, 1 being its edge along its length, up or across. */
    private double[] inHalfWidths(int x, int y, int z) {
        double shift = lean * (y + 0.5) / layers;
        double lengthwise = ((x - along[0] * shift) * along[0] + (z - along[2] * shift) * along[2]) / (radius * stretch);
        double sideways = ((x - along[0] * shift) * along[2] - (z - along[2] * shift) * along[0]) / radius;
        double up = y + 0.5 - middleHeight();
        return new double[]{lengthwise, up / (up > 0 ? layers - middleHeight() : middleHeight()), sideways};
    }

    boolean hasCracks() {
        return cracks.length > 0;
    }

    /** Whether a block lies in one of the splits, which narrow out toward the middle. */
    boolean isCracked(int x, int y, int z) {
        double[] point = inHalfWidths(x, y, z);
        double inward = 1 - Math.max(Math.hypot(point[0], point[2]), Math.max(0, point[1]));
        for (Crack crack : cracks) {
            double wander = CRACK_WANDER_BLOCKS * 2 * (FieldNoise.smooth(x, y, z, 5, seed + 11 + crack.index()) - 0.5);
            double open = CRACK_WIDTH_BLOCKS * 0.5 * (1 - Math.max(0, inward) / crack.depth() * 0.5);
            if (inward < crack.depth() && Math.abs(crack.beyond(x, y - middleHeight(), z) + wander) < open) {
                return true;
            }
        }
        return false;
    }

    double holes() {
        return holes;
    }

    double holeSize() {
        return holeSize;
    }

    long pocketSeed() {
        return seed + 5;
    }
}
