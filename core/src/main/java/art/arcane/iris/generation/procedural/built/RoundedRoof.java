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

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

/** Fills the roofs that swell, curl or hang over, as outlines stacked half a block at a time: witch hats, onions, mushrooms and bent cones. */
final class RoundedRoof {
    private static final double HALF = 0.5;
    private static final double ROUND = 2;
    private static final double SQUAREST = 40;
    /** The radius that still leaves a whole block at the tip. */
    private static final double THINNEST = 0.55;
    /** From here on a tip is drawn block by block, so that it never comes apart. */
    private static final double THIN = 0.8;
    /** Down to this radius a bent spire is drawn as level outlines, which are smoother than balls. */
    private static final double STOUT = 1.7;
    /** Where on the way from the bend to the tip it starts to droop. */
    private static final double DROOPS_FROM = 0.6;
    private static final double RIM = 1.6;
    /** Where between its widest part and its tip an onion has drawn in to a needle. */
    private static final double NEEDLE_FROM = 0.8;
    private static final int LARGE_CAP = 7;
    /** Half the width of a house or tower from which on the turrets on its brim are more than one block wide. */
    private static final double STOUT_TURRETS = 5;
    /** How far from the middle turrets are clear of the peak. */
    private static final double TURRETS_FROM = 2.5;
    /** The first two turrets stand across from each other. */
    private static final int[] QUARTERS = {0, 2, 1, 3};

    private final RoofVolume volume;
    private final RoofStyle style;
    private final RoofCurves curves;
    private final RoofWing wing;
    private final BuildBox area;
    private final double middleX;
    private final double middleZ;
    private final double halfX;
    private final double halfZ;
    /** Half the shorter side of the walls. */
    private final double radius;
    private final double edge;
    private final RoofTip tip = new RoofTip();

    RoundedRoof(RoofVolume volume, RoofStyle style, RoofWing wing, BuildBox area) {
        this.volume = volume;
        this.style = style;
        this.curves = style.curves();
        this.wing = wing;
        this.area = area;
        middleX = (wing.minX() + wing.maxX() + 1) / 2D;
        middleZ = (wing.minZ() + wing.maxZ() + 1) / 2D;
        halfX = (wing.maxX() - wing.minX() + 1) / 2D;
        halfZ = (wing.maxZ() - wing.minZ() + 1) / 2D;
        radius = Math.min(halfX, halfZ);
        edge = radius + style.overhang();
    }

    void fill() {
        // Whatever the shape leaves open at the corners of the walls.
        for (int x = wing.minX(); x <= wing.maxX(); x++) {
            for (int z = wing.minZ(); z <= wing.maxZ(); z++) {
                if (wing.covers(x, z)) {
                    volume.fillBlock(x, wing.firstY(), z);
                }
            }
        }
        switch (style.shape()) {
            case WITCH_HAT -> fillHat();
            case ONION -> fillOnion();
            case MUSHROOM -> fillMushroom();
            default -> fillCone();
        }
    }

    /** @param underBrim whether only its underside is open */
    BuildRole roleOf(int y, boolean underBrim) {
        int above = y - wing.firstY();
        return switch (style.shape()) {
            case WITCH_HAT -> above > 0 && above <= (radius < LARGE_CAP ? 1 : 2) ? BuildRole.TRIM : BuildRole.ROOF;
            case ONION -> above == 0 ? BuildRole.TRIM : BuildRole.ROOF;
            case MUSHROOM -> above == 0 && underBrim ? BuildRole.GILL : BuildRole.ROOF;
            default -> BuildRole.ROOF;
        };
    }

    /** Whether a block under the brim of a toadstool is one of the gills and not a gap between two. They run from the stem to the rim. */
    boolean isGill(int x, int z) {
        int gills = 4 * (int) Math.max(2, Math.round(edge * 0.8));
        double around = Math.atan2(z + HALF - middleZ, x + HALF - middleX) / (2 * Math.PI) + HALF;
        return Math.floorMod((int) Math.round(around * 2 * gills), 2) == 0;
    }

    /** The part of the volume its stripes run over. */
    RoofRibs ribs(int topY) {
        return new RoofRibs(middleX, middleZ, Math.max(halfX, halfZ) + style.overhang(), wing.firstY(), Math.max(1, topY + 1 - wing.firstY()));
    }

    /** The turrets on its brim, spread over the quarters between its sides. */
    List<BrimTurret> turrets() {
        List<BrimTurret> turrets = new ArrayList<>();
        boolean isStout = radius > STOUT_TURRETS;
        double away = edge - (isStout ? 2.5 : 1.5);
        // A cone rises right from its edge, so a stem has to clear it first.
        int buried = style.shape() == RoofShape.CONE ? (int) Math.round(style.pitch() * (edge - away)) - 1 : 0;
        int count = away >= TURRETS_FROM && (style.shape() == RoofShape.WITCH_HAT || style.shape() == RoofShape.CONE) ? style.ornaments().turrets() : 0;
        for (int index = 0; index < count; index++) {
            int quarter = (style.ornaments().turned() + QUARTERS[index]) % 4;
            double aside = away * Math.sqrt(HALF);
            int x = (int) Math.floor(middleX + (quarter == 0 || quarter == 3 ? -1 : 1) * (halfX - radius + aside));
            int z = (int) Math.floor(middleZ + (quarter < 2 ? -1 : 1) * (halfZ - radius + aside));
            turrets.add(new BrimTurret(x, wing.firstY() + 1, z, 1 + (int) Math.round(radius / 3) + buried, isStout));
        }
        return turrets;
    }

    RoofTip tip() {
        return tip;
    }

    double edge() {
        return edge;
    }

    private void fillHat() {
        double foot = Math.min(radius + 0.3, edge / 1.4);
        double hollow = 1.25 + 0.4 * Math.min(1, curves.bend() / 4D);
        double square = squareness(edge, radius + 0.6);
        int firstY = wing.firstY();
        layer(firstY, firstY + HALF, edge, 1, square);
        layer(firstY + HALF, firstY + 1, edge - 0.8, 1, square);
        fillSpire(firstY + 1, Math.max(3, 1.35 * style.pitch() * radius), 0.3, square, t -> foot * (1 - Math.pow(t, 1 / hollow)));
    }

    private void fillCone() {
        double height = style.pitch() * edge;
        // Its lowest layer is as wide as the eaves.
        fillSpire(wing.firstY(), height, 0.2, squareness(edge, radius), t -> edge * (1 - Math.max(0, t - 0.2 / height)));
    }

    private void fillOnion() {
        double foot = Math.min(radius, 0.8 * edge);
        double swell = Math.max(1.5, edge * (0.4 + 0.15 * style.pitch()));
        double height = swell + edge * (0.6 + 1.2 * style.pitch());
        fillSpire(wing.firstY() + 1, height, 0.5, ROUND, t -> {
            double low = 1 - t * height / swell;
            double up = Math.min(1, (t * height - swell) / (NEEDLE_FROM * (height - swell)));
            return low > 0 ? foot + (edge - foot) * Math.sqrt(1 - low * low) : edge * Math.pow((1 + Math.cos(Math.PI * up)) / 2, 1.25);
        });
    }

    /**
     * A shape that gets thin toward its top and may hang over there.
     *
     * @param bendsFrom where on its height it starts to bend, from 0 to 1
     * @param square    the power of its outline at the foot, which gets round further up
     * @param width     half its width at every height from 0 to 1
     */
    private void fillSpire(double fromY, double height, double bendsFrom, double square, DoubleUnaryOperator width) {
        double bend = curves.bend();
        double droop = Math.min(0.6 * bend, height / 3);
        double upright = bend == 0 ? 1 : bendsFrom;
        double widest = Math.max(edge, width.applyAsDouble(0));
        for (double y = 0; y < upright * height; y += HALF) {
            double t = (y + 0.25) / height;
            double wide = width.applyAsDouble(t);
            if (wide < THIN && t > HALF) {
                upright = t;
                break;
            }
            layer(fromY + y, fromY + y + HALF, wide, stretchAt(wide / widest), Math.max(ROUND, square * (1 - t / 0.35)));
        }
        int steps = (int) Math.ceil(8 * (height + bend));
        for (int step = 0; step <= steps; step++) {
            double t = upright + (1 - upright) * step / steps;
            double u = Math.max(0, (t - bendsFrom) / (1 - bendsFrom));
            double drooping = Math.max(0, (u - DROOPS_FROM) / (1 - DROOPS_FROM));
            double wide = Math.max(THINNEST, width.applyAsDouble(t));
            double x = leaned(middleX, Math.cos(curves.angle()) * bend * u * u, wide, area.minX(), area.maxX() + 1);
            double y = fromY + t * height - droop * drooping * drooping;
            double z = leaned(middleZ, Math.sin(curves.angle()) * bend * u * u, wide, area.minZ(), area.maxZ() + 1);
            if (wide >= STOUT && drooping == 0) {
                double shiftX = x - middleX;
                double shiftZ = z - middleZ;
                volume.fill(y - 0.25, y + 0.25, area, (px, pz) -> isInside(px - shiftX, pz - shiftZ, wide, stretchAt(wide / widest), ROUND));
            } else if (wide >= THIN) {
                volume.fillBall(x, y, z, wide);
            } else {
                tip.to((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
            }
        }
        tip.fill(volume);
    }

    /** Where the middle of a roof is after it has moved away, held inside the plot. A thin tip over an even width leaves the middle for one of the blocks beside it. */
    private double leaned(double middle, double away, double wide, int least, int most) {
        double aside = middle == Math.rint(middle) ? HALF * Math.clamp((2 - wide) / (2 - THIN), 0, 1) : 0;
        return Math.clamp(middle + aside + away, least + Math.min(wide, middle - least), most - Math.min(wide, most - middle));
    }

    /** Long roofs draw in faster along their length, so that they end in one tip too. */
    private static double stretchAt(double share) {
        return Math.pow(Math.min(1, share), 1.4);
    }

    private void fillMushroom() {
        double height = Math.max(2, 0.65 * style.pitch() * edge);
        double pointed = Math.clamp((style.pitch() - 1) / 2, 0, 1);
        double curl = edge < LARGE_CAP ? 1 : 2;
        double square = squareness(edge, radius);
        for (double y = -curl; y < height; y += HALF) {
            double at = y + 0.25;
            double up = Math.max(0, at) / height;
            double wide = at < 0 ? edge - HALF * at * at / (curl * curl)
                    : edge * ((1 - pointed) * Math.pow(1 - Math.pow(up, 1.7), 0.6) + pointed * Math.pow(1 - up, 0.65));
            double power = Math.max(ROUND, square * (1 - 2 * up));
            volume.fill(wing.firstY() + y, wing.firstY() + y + HALF, area, (x, z) -> isInside(x, z, wide, 1, power)
                    && (at >= 0 || !isInside(x, z, edge - RIM, 1, power)));
        }
    }

    private void layer(double from, double to, double wide, double stretch, double power) {
        volume.fill(from, to, area, (x, z) -> isInside(x, z, wide, stretch, power));
    }

    /**
     * @param wide    half its width along the shorter walls
     * @param stretch how much of what the long walls are longer it is longer too
     * @param power   2 for a round outline, more for one that comes closer to a square
     */
    private boolean isInside(double x, double z, double wide, double stretch, double power) {
        double acrossX = Math.abs(x - middleX) / (wide + stretch * (halfX - radius));
        double acrossZ = Math.abs(z - middleZ) / (wide + stretch * (halfZ - radius));
        return switch (wing.shape()) {
            case OCTAGON -> Math.max(Math.max(acrossX, acrossZ), (acrossX + acrossZ) * Math.sqrt(HALF)) <= 1;
            case ROUND, DISC -> acrossX * acrossX + acrossZ * acrossZ <= 1;
            case SQUARE -> power >= SQUAREST ? Math.max(acrossX, acrossZ) <= 1 : Math.pow(acrossX, power) + Math.pow(acrossZ, power) <= 1;
        };
    }

    /** The least square outline of a width that still covers the corners of something square. */
    private static double squareness(double edge, double covered) {
        double share = (covered - 0.2) / edge;
        return share >= 0.99 ? SQUAREST : Math.clamp(Math.log(HALF) / Math.log(share), ROUND, SQUAREST);
    }
}
