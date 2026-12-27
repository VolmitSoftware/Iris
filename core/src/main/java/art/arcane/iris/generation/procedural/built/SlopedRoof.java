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
 * A roof of slopes that sag, lean, tilt or curl. For every height it knows how far inward its outline lies, and moves that
 * outline sideways, so a slope may hang over.
 */
final class SlopedRoof implements RoofVolume.Shell {
    /** Lifts the slope so that it is cut into the same blocks as that of a straight roof. */
    private static final double LIFT = 0.26;
    /** How far a slope is known beyond its edges, so that it has no skin there. */
    private static final double BEYOND = 1.3;
    /** Over which share of its way a leaning slope is hollow when no flare says so. */
    private static final double HOLLOW = 1;
    private static final double FLATTEST = 0.3;
    /** Makes the ridge lean more toward its top. */
    private static final double LEANS = 1.15;
    private static final double LEAST_RISE = 1.5;
    private static final double GAMBREL_KNEE = 0.34;
    private static final double MANSARD_HOLLOW = 1.4;
    private static final double MANSARD_EAVES = 0.6;
    private static final double MOST_HANGING = 1.6;
    private static final double MANSARD_INWARD = 0.24;
    private static final double MANSARD_RISE = 0.8;
    private static final int LEAST_MANSARD = 3;
    private static final int STEPS = 8;
    private static final double FAR = 1_000;

    private final RoofStyle style;
    private final RoofCurves curves;
    private final RoofWing wing;
    private final int firstY;
    private final int reach;
    private final boolean slopesAllAround;
    private final double minX;
    private final double minZ;
    private final double maxX;
    private final double maxZ;
    /** The height over the edge for every eighth of a block inward. */
    private final double[] rises;
    /** How far the edge hangs below the top of the walls. */
    private final double drop;
    /** From the walls to the ridge. */
    private final double rise;
    private final double leanX;
    /** How far the middle of a block at a slanting edge may lie outside it. */
    private final double slack;
    private final double leanZ;

    SlopedRoof(RoofStyle style, RoofWing wing) {
        this.style = style;
        this.curves = style.curves();
        this.wing = wing;
        firstY = wing.firstY();
        reach = style.overhang();
        slopesAllAround = style.shape() == RoofShape.HIP || style.shape() == RoofShape.MANSARD;
        minX = wing.minX() - (wing.leansTo() == BlockFace.WEST ? 0 : reach);
        maxX = wing.maxX() + 1 + (wing.leansTo() == BlockFace.EAST ? 0 : reach);
        minZ = wing.minZ() - (wing.openNorth() || wing.leansTo() == BlockFace.NORTH ? 0 : reach);
        maxZ = wing.maxZ() + 1 + (wing.openSouth() || wing.leansTo() == BlockFace.SOUTH ? 0 : reach);
        double across = slopesAllAround ? Math.min(maxX - minX, maxZ - minZ) : wing.ridgeEastWest() ? maxZ - minZ : maxX - minX;
        double span = style.shape() == RoofShape.SHED ? across : across / 2;
        rises = style.shape() == RoofShape.MANSARD ? steepSides(span) : slope(span);
        drop = riseAt(reach);
        rise = rises[rises.length - 1] - drop;
        double lean = Math.min(curves.bend(), inward() - 0.5) * (curves.toward() < 2 ? 1 : -1);
        slack = wing.shape() == PlanShape.SQUARE ? 0 : 0.6;
        leanX = wing.ridgeEastWest() ? 0 : lean;
        leanZ = wing.ridgeEastWest() ? lean : 0;
    }

    private double[] slope(double span) {
        double pitch = style.pitch();
        boolean leaning = curves.bend() > 0;
        double hollow = style.flare() > 0 ? style.flare() : leaning ? HOLLOW * span : 0;
        double knee = reach + (span - reach) * GAMBREL_KNEE;
        double[] table = new double[(int) Math.round(span * STEPS) + 1];
        double straight = 0;
        for (int step = 1; step < table.length; step++) {
            double inward = (step - 0.5) / STEPS;
            double steep = inward < reach ? Math.min(1, pitch) : style.shape() != RoofShape.GAMBREL ? pitch : inward < knee ? 2 * pitch : pitch / 2;
            straight += steep / STEPS;
            double hollowed = leaning ? steep * (FLATTEST + (1 - FLATTEST) * Math.min(1, inward / hollow)) : inward < hollow ? Math.min(0.5, steep) : steep;
            table[step] = table[step - 1] + hollowed / STEPS;
        }
        if (leaning) {
            double up = straight / table[table.length - 1];
            Arrays.setAll(table, step -> table[step] * up);
        }
        return table;
    }

    /** The sides of a mansard roof, which sweep out at their foot and are almost upright at the top. */
    private double[] steepSides(double span) {
        double walls = span - reach;
        double inward = Math.max(1, Math.round(Math.min(MANSARD_INWARD * walls, walls - 1)));
        // Ends level with the top of a block.
        double height = Math.round(Math.max(LEAST_MANSARD, MANSARD_RISE * style.pitch() * walls)) - LIFT;
        double hangs = Math.min(MOST_HANGING, MANSARD_EAVES * reach);
        double[] table = new double[(int) Math.round((reach + inward) * STEPS) + 1];
        Arrays.setAll(table, step -> {
            double past = (double) step / STEPS - reach;
            return past <= 0 ? hangs * Math.pow(1 + past / Math.max(1, reach), MANSARD_HOLLOW) : hangs + height * Math.pow(past / inward, MANSARD_HOLLOW);
        });
        return table;
    }

    private double riseAt(double inward) {
        double step = Math.clamp(inward * STEPS, 0, rises.length - 1);
        int below = (int) step;
        return below == rises.length - 1 ? rises[below] : rises[below] + (rises[below + 1] - rises[below]) * (step - below);
    }

    /** How far inward the outline is at a height over the edge. */
    private double inwardAt(double height) {
        int found = Arrays.binarySearch(rises, height);
        int above = found >= 0 ? found : -found - 1;
        return above == 0 ? 0 : (above - 1 + (height - rises[above - 1]) / (rises[above] - rises[above - 1])) / STEPS;
    }

    @Override
    public boolean covers(int x, int z) {
        return wing.covers(x, z);
    }

    BuildBox columns() {
        return new BuildBox((int) minX, 0, (int) minZ, (int) maxX - 1, 0, (int) maxZ - 1);
    }

    @Override
    public double from() {
        return firstY - drop - 3;
    }

    @Override
    public double to() {
        return firstY + rise + curves.tilt() + curves.sweep() + 1;
    }

    @Override
    public RoofVolume.Column at(double x, double z) {
        int blockX = (int) Math.floor(x);
        int blockZ = (int) Math.floor(z);
        boolean covered = wing.covers(blockX, blockZ);
        boolean onWall = !wing.covers(blockX - 1, blockZ) || !wing.covers(blockX + 1, blockZ) || !wing.covers(blockX, blockZ - 1) || !wing.covers(blockX, blockZ + 1);
        double closedTo = covered && onWall ? undersideBeside(x, z) : firstY;
        double curl = curlAt(x, z);
        double scale = rise / riseAlong(x, z);
        boolean past = isPastEnd(x, z);
        double thick = thickAt(x, z);
        return y -> {
            double up = y - LIFT - curl - firstY;
            double height = up <= 0 ? up : up * scale;
            if (height + drop > rises[rises.length - 1] - sunkenAt(x, z)) {
                return RoofVolume.Part.OUTSIDE;
            }
            if (y >= firstY && y < closedTo) {
                return RoofVolume.Part.WALL;
            }
            double inward = inwardAt(height, x, z);
            if (inward >= 0 && height + drop < -thick) {
                if (covered && y >= firstY) {
                    // Between the walls and an eave that curls up from them.
                    return onWall ? RoofVolume.Part.WALL : RoofVolume.Part.INSIDE;
                }
                return height + drop > -thick - BEYOND ? RoofVolume.Part.BEYOND : RoofVolume.Part.OUTSIDE;
            }
            // The first layer closes the walls, however shallow the slope starts.
            boolean closes = covered && y >= firstY && y < firstY + 0.5;
            if (!closes && inward < inwardAt(Math.max(0, height + drop))) {
                return RoofVolume.Part.OUTSIDE;
            }
            return past ? RoofVolume.Part.BEYOND : RoofVolume.Part.INSIDE;
        };
    }

    /** Where an eave curls up quickly it is thicker, or it would come apart. */
    private double thickAt(double x, double z) {
        double curl = curlAt(x, z);
        return 0.5 + curl - Math.min(curl, Math.min(Math.min(curlAt(x - 0.5, z), curlAt(x + 0.5, z)), Math.min(curlAt(x, z - 0.5), curlAt(x, z + 0.5))));
    }

    /** The height of the highest underside of the eaves right beside a wall, up to which the wall closes the house. */
    private double undersideBeside(double x, double z) {
        double highest = firstY;
        for (int side = 0; side < 4 && reach > 0; side++) {
            double besideX = x + (side < 2 ? 2 * side - 1 : 0);
            double besideZ = z + (side < 2 ? 0 : 2 * side - 5);
            if (!wing.covers((int) Math.floor(besideX), (int) Math.floor(besideZ))) {
                highest = Math.max(highest, firstY + LIFT + curlAt(besideX, besideZ) - drop - thickAt(besideX, besideZ));
            }
        }
        return highest;
    }

    /** How far a point lies inside the edge once the lean at its height is taken back. */
    private double inwardAt(double height, double x, double z) {
        double leaning = height <= 0 ? 0 : Math.pow(Math.min(1, height / rise), LEANS);
        double atX = x - leanX * leaning;
        double atZ = z - leanZ * leaning;
        if (wing.shape() != PlanShape.SQUARE) {
            return wing.shape().inward(atX - (minX + maxX) / 2, atZ - (minZ + maxZ) / 2, (maxX - minX) / 2) + 0.5;
        }
        double inwardX = Math.min(atX - minX, maxX - atX);
        double inwardZ = Math.min(wing.openNorth() ? FAR : atZ - minZ, wing.openSouth() ? FAR : maxZ - atZ);
        if (slopesAllAround) {
            return Math.min(inwardX, inwardZ);
        }
        if (style.shape() == RoofShape.SHED) {
            return switch (style.climbs(wing)) {
                case NORTH -> maxZ - z;
                case SOUTH -> z - minZ;
                case WEST -> maxX - x;
                default -> x - minX;
            };
        }
        return wing.ridgeEastWest() ? inwardZ : inwardX;
    }

    /** Whether the slope only goes on there for want of an edge, past the walls under its ends or the high side of a shed. */
    private boolean isPastEnd(double x, double z) {
        return x < minX || x > maxX || z < minZ && !wing.openNorth() || z > maxZ && !wing.openSouth();
    }

    /** The height from the walls to the ridge over a point. */
    private double riseAlong(double x, double z) {
        double from = wing.ridgeEastWest() ? minX : minZ;
        double to = wing.ridgeEastWest() ? maxX : maxZ;
        double at = Math.clamp(wing.ridgeEastWest() ? x : z, from, to);
        double share = (at - from) / (to - from);
        // Where it runs into another roof it hangs lowest.
        double middle = wing.openNorth() && !wing.openSouth() ? from : wing.openSouth() && !wing.openNorth() ? to : (from + to) / 2;
        double away = (at - middle) / Math.max(to - middle, middle - from);
        double sag = style.shape() == RoofShape.SHED ? 0 : curves.sag() * (1 - away * away);
        return Math.max(LEAST_RISE, rise + curves.tilt() * (curves.tiltsUp() ? share : 1 - share) - sag);
    }

    private double sunkenAt(double x, double z) {
        return style.shape() == RoofShape.MANSARD && inwardAt(rise, x, z) > inward() + 1 ? 0.5 : 0;
    }

    private double curlAt(double x, double z) {
        if (curves.sweep() == 0 || wing.shape() != PlanShape.SQUARE) {
            return 0;
        }
        double north = wing.openNorth() ? FAR : z - minZ;
        double south = wing.openSouth() ? FAR : maxZ - z;
        return curves.sweep() * RoofCurves.curl(curves.sweep(), maxX - minX, wing.leansTo() == BlockFace.WEST ? maxX - x : wing.leansTo() == BlockFace.EAST ? x - minX : Math.min(x - minX, maxX - x))
                * RoofCurves.curl(curves.sweep(), maxZ - minZ, wing.leansTo() == BlockFace.NORTH ? south : wing.leansTo() == BlockFace.SOUTH ? north : Math.min(north, south));
    }

    /** Whether the block lies along an edge of the roof. */
    boolean isTrim(int x, int y, int z) {
        double middleX = x + 0.5;
        double middleZ = z + 0.5;
        double up = y + 0.5 - curlAt(middleX, middleZ) - firstY;
        double height = up <= 0 ? up : up * rise / riseAlong(middleX, middleZ);
        double inward = inwardAt(height, middleX, middleZ);
        if (style.shape() != RoofShape.SHED && height + drop < 1.6 && inwardAt(0, middleX, middleZ) >= -slack && inwardAt(0, middleX, middleZ) < 1 && inward < 1) {
            return true;
        }
        if (slopesAllAround) {
            return style.shape() == RoofShape.MANSARD && height > rise - 0.8 && inward > inward() - 0.1 - slack && inward <= inward() + 1 + slack;
        }
        boolean atEnd = wing.ridgeEastWest() ? x == (int) minX || x == (int) maxX - 1 : z == (int) minZ && !wing.openNorth() || z == (int) maxZ - 1 && !wing.openSouth();
        boolean near = Math.abs(inward - inwardAt(Math.clamp(height + drop, 0, rises[rises.length - 1]))) < 3;
        return reach > 0 && near && (atEnd || style.shape() == RoofShape.SHED && height + drop < 1.6 && inward < 1);
    }

    /** Whether the column is in a wall under an end of the roof, which goes up to the slope. */
    boolean isUnderEnd(int x, int z) {
        if (slopesAllAround || !wing.covers(x, z)) {
            return false;
        }
        boolean sides = x == wing.minX() || x == wing.maxX();
        boolean fronts = z == wing.minZ() && !wing.openNorth() || z == wing.maxZ() && !wing.openSouth();
        return wing.ridgeEastWest() ? sides || style.shape() == RoofShape.SHED && fronts : fronts || style.shape() == RoofShape.SHED && sides;
    }

    /** The side the roof climbs toward at a column; null at the ridge and on a flat top. */
    BlockFace climbsAt(int x, int z) {
        double middleX = x + 0.5 - leanX;
        double middleZ = z + 0.5 - leanZ;
        if (style.shape() == RoofShape.SHED) {
            return style.climbs(wing);
        }
        double fromX = middleX - (minX + maxX) / 2;
        double fromZ = middleZ - (minZ + maxZ) / 2;
        boolean slopesX = slopesAllAround ? (maxX - minX) / 2 - Math.abs(fromX) < (maxZ - minZ) / 2 - Math.abs(fromZ) : !wing.ridgeEastWest();
        double from = slopesX ? fromX : fromZ;
        if (Math.abs(from) < 0.5) {
            return null;
        }
        return slopesX ? from < 0 ? BlockFace.EAST : BlockFace.WEST : from < 0 ? BlockFace.SOUTH : BlockFace.NORTH;
    }

    /** Whether the column is part of the flat top, but not of its rim. */
    boolean isWithinTop(int x, int z) {
        return style.shape() == RoofShape.MANSARD && inwardAt(rise, x + 0.5, z + 0.5) > inward() + 1 + slack;
    }

    /** Whether the column is part of the flat top. */
    boolean isOnTop(int x, int z) {
        return inwardAt(rise, x + 0.5, z + 0.5) > inward() - slack / 4;
    }

    double leanX() {
        return leanX;
    }

    double leanZ() {
        return leanZ;
    }

    /** From the edge of the roof to the ridge or the flat top, measured inward. */
    double inward() {
        return (rises.length - 1D) / STEPS;
    }
}
