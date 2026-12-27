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

package art.arcane.iris.generation.cave.field;

import art.arcane.iris.generation.cave.CavePillarShape;

/**
 * One pillar of a cavern: a silhouette sized to the floor and ceiling where it stands. {@link #outside} tells how far a
 * block is from its rock, so the same pillar comes out of every chunk it reaches into.
 *
 * <p>Heights inside a silhouette are blocks above the floor and below the ceiling at the pillar's middle. Where the
 * room is deeper or higher beside the middle, the pillar carries on and narrows.
 */
final class PillarStand {
    private static final double TAU = Math.PI * 2D;
    private static final double SMALLEST_RADIUS = 0.8D;
    /** How many blocks the pillar narrows per block it carries on past the floor or ceiling at its middle. */
    private static final double NARROWING_PAST_ROOM = 0.35D;
    private static final double PAST_ROOM_SLACK = 2D;
    private static final double BEARING_RADII = 1.15D;
    private static final double LEAN_REACH_RADII = 2D;
    private static final double LEAN_REACH_BLOCKS = 6D;
    private static final double LARGEST_GRAIN_BLOCKS = 2.5D;
    private static final int PART_VALUES = 8;
    /** A pillar is no thicker than this share of the room's height, so a low room does not fill up. */
    private static final double THICKEST_RADIUS_PER_HEIGHT = 0.55D;
    /** Where the outermost columns of a bundle stand, in radii from its middle. */
    private static final double HEXAGONS_OUT_TO = 1.9D;

    private final CavePillarShape shape;
    private final double x;
    private final double z;
    private final double floor;
    private final double height;
    private final double radius;
    private final double foot;
    private final double head;
    private final double leanX;
    private final double leanZ;
    private final double turnCos;
    private final double turnSin;
    private final double grain;
    private final double reach;
    private final Dice dice;
    private final double first;
    private final double second;
    private final double third;
    private final double[] parts;

    /** The size of one pillar, before its silhouette is worked out. {@code floor} and {@code height} are of the room at its middle. */
    record Size(double x, double z, double floor, double height, double radius, double foot, double head, double lean, double roughness) {
    }

    /** The least and the most that a pillar may take of a value. */
    record Span(double least, double most) {
    }

    /**
     * What one height makes of a pillar, the same in every column: where its middle lies, how wide it is, and where its
     * parts are. The heights of a chunk are looked at one after the other, so each is worked out once for all its columns.
     *
     * @param parts what {@link #clusterAt} or, for the legs of a rooted pillar, {@link #tips} makes of this height
     */
    record Level(double y, double axisX, double axisZ, double up, double down, double past, double width, double[] parts, double[] branches) {
    }

    /** What the pillars of one form may take at one place. */
    record Choice(Span thickness, Span foot, Span head, Span lean, Span roughness) {
    }

    /** The pillar of a form in a room, where it takes a value of its own from each span. */
    static PillarStand grown(CavePillarShape shape, double x, double z, double floor, double height, Choice choice, long seed) {
        Dice dice = choosing(seed);
        double radius = Math.min(taken(choice.thickness(), dice.roll(8)) / 2D, height * THICKEST_RADIUS_PER_HEIGHT);
        return new PillarStand(shape, new Size(x, z, floor, height, radius, taken(choice.foot(), dice.roll(9)), taken(choice.head(), dice.roll(10)),
                taken(choice.lean(), dice.roll(11)), taken(choice.roughness(), dice.roll(12))), seed);
    }

    /** The dice that choose the form and the size of the pillar with this seed. */
    static Dice choosing(long seed) {
        return new Dice(Dice.mix(seed));
    }

    private static double taken(Span span, double share) {
        return blend(span.least(), span.most(), share);
    }

    PillarStand(CavePillarShape shape, Size size, long seed) {
        this.shape = shape;
        this.dice = new Dice(seed);
        this.x = size.x();
        this.z = size.z();
        this.floor = size.floor();
        this.height = size.height();
        this.radius = Math.max(SMALLEST_RADIUS, size.radius());
        this.foot = size.foot();
        this.head = size.head();
        double drift = Math.min(size.lean() * height, (radius * LEAN_REACH_RADII) + LEAN_REACH_BLOCKS);
        double leanTurn = dice.roll(0) * TAU;
        this.leanX = Math.cos(leanTurn) * drift;
        this.leanZ = Math.sin(leanTurn) * drift;
        double turn = dice.roll(1) * TAU;
        this.turnCos = Math.cos(turn);
        this.turnSin = Math.sin(turn);
        this.first = dice.roll(2);
        this.second = dice.roll(3);
        this.third = dice.roll(4);
        this.grain = size.roughness() * Math.min(LARGEST_GRAIN_BLOCKS, thinnest(shape, radius) * 0.6D);
        this.reach = reach(shape, radius, foot, head, size.lean());
        this.parts = switch (shape) {
            case CLUSTER -> cluster();
            case SHARDS -> shards();
            case ROOTED -> legs();
            default -> new double[0];
        };
    }

    /** How far a pillar of this size may reach sideways from its middle, in blocks. */
    static double reach(CavePillarShape shape, double radius, double foot, double head, double lean) {
        double widest = Math.max(1D, Math.max(foot, head));
        double radii = switch (shape) {
            case COLUMN, CONE, HOURGLASS, STALAGMITE, STALACTITE, JAWS, UMBRELLA, TWISTED, BEADED -> widest;
            case CHIMNEY, TIERED -> widest * 1.15D;
            case HOODOO -> Math.max(foot * 1.15D, head * 1.2D);
            case HEXAGONS -> HEXAGONS_OUT_TO + 0.4D;
            case SPIRAL -> 1.6D;
            case CLUSTER -> 2.2D;
            case ROOTED -> Math.max(foot, head) * 1.6D + 0.8D;
            case BLADE -> 2.4D * Math.max(1D, foot);
            case ARCH -> 3.4D;
            case CURTAIN -> 3.2D;
            case BROKEN -> Math.max(1D, foot) + 4.8D;
            case SHARDS -> 5.4D;
        };
        double leanReach = lean <= 0D ? 0D : ((radius * LEAN_REACH_RADII) + LEAN_REACH_BLOCKS) / 2D;
        return (radii * radius) + leanReach + LARGEST_GRAIN_BLOCKS;
    }

    private static double thinnest(CavePillarShape shape, double radius) {
        return switch (shape) {
            case BLADE, CLUSTER, SHARDS, ROOTED, CHIMNEY, ARCH -> Math.max(SMALLEST_RADIUS, radius * 0.35D);
            case CURTAIN, SPIRAL -> SMALLEST_RADIUS;
            case HEXAGONS -> 0D;
            default -> radius;
        };
    }

    double x() {
        return x;
    }

    double z() {
        return z;
    }

    double reach() {
        return reach;
    }

    /** Blocks above the floor at the pillar's middle. */
    double above(double y) {
        return y - floor;
    }

    /** Blocks under the ceiling at the pillar's middle. */
    double below(double y) {
        return floor + height - y;
    }

    /** Whether the pillar carries on past the room above or under this block, which its wide foot and head do not. */
    boolean bears(double blockX, double y, double blockZ) {
        return switch (shape) {
            case ARCH, CLUSTER, SHARDS, ROOTED, BLADE, CURTAIN, HEXAGONS, BROKEN -> true;
            default -> Math.hypot(blockX - axisX(y), blockZ - axisZ(y)) <= radius * BEARING_RADII;
        };
    }

    /** How far the roughness moves the surface at most, in blocks. */
    double grain() {
        return grain;
    }

    /**
     * Roughly how many blocks the block is outside the pillar's rock; 0 or less inside it.
     *
     * @param unevenness a smooth noise from -1 to 1 that roughens the surface
     */
    double outside(double blockX, double y, double blockZ, double unevenness) {
        return smoothOutside(blockX, blockZ, level(y)) + (unevenness * grain);
    }

    /** {@link #outside} without the roughness. */
    double smoothOutside(double blockX, double blockZ, Level level) {
        return silhouette(blockX - level.axisX(), blockZ - level.axisZ(), level) + level.past();
    }

    /**
     * How far from the pillar's middle, {@link Level#axisX} and {@link Level#axisZ}, a block of this height can lie at
     * most for {@link #smoothOutside} to be {@code outside} or less. Negative where no block does.
     */
    double farthest(Level level, double outside) {
        double left = outside - level.past();
        double up = level.up();
        double down = level.down();
        return switch (shape) {
            case COLUMN, CONE, HOURGLASS, UMBRELLA, TIERED, BEADED -> left + level.width();
            case STALAGMITE -> farthestOfSpike(left, up, stalagmiteLength(), foot);
            case STALACTITE -> farthestOfSpike(left, down, stalactiteLength(), head);
            case JAWS -> Math.max(farthestOfSpike(left, up, lowerJaw(), foot), farthestOfSpike(left, down, height - jawGap() - lowerJaw(), head));
            case HOODOO -> left + (radius * Math.max(Math.max(foot, 0.5D) * 1.13D, head));
            case CHIMNEY -> left + (radius * Math.max(foot, 0.75D));
            case TWISTED -> (left / 0.8D) + (radius * 1.1D * flared(up, down));
            case HEXAGONS -> Math.max(0D, left) + (radius * HEXAGONS_OUT_TO) + hexagonSize();
            case SPIRAL -> left + Math.max(SMALLEST_RADIUS, radius * 1.5D);
            case BLADE -> cornerAt(left + (radius * ((1.7D * Math.max(foot, 0.8D)) + 0.45D)), left + Math.max(0.9D, radius * 0.34D));
            case ARCH -> farthestOfArch(left);
            case CURTAIN -> cornerAt(left + (radius * 2.8D), left + 0.85D + Math.min(1.8D, radius * 0.5D));
            case BROKEN -> farthestOfBroken(left, up, down);
            case CLUSTER -> farthestOfCluster(left, level.parts());
            case ROOTED -> left + Math.max(radius * 0.85D, Math.max(farthestTip(level.parts()), farthestTip(level.branches())));
            case SHARDS -> Double.POSITIVE_INFINITY;
        };
    }

    private double farthestOfSpike(double left, double along, double length, double base) {
        if (along < length) {
            return left + spikeRadius(along, length, base);
        }
        double pastTip = along - length;
        return left < pastTip ? -1D : Math.sqrt((left * left) - (pastTip * pastTip));
    }

    private double farthestOfArch(double left) {
        double half = archHalf();
        double tube = left + (Math.max(1.2D, radius * 0.45D) * 1.6D);
        return cornerAt(half * (1D + (tube / Math.min(half, archCrown()))), tube);
    }

    private double farthestOfBroken(double left, double up, double down) {
        double standing = left + (radius * flared(up, down));
        double across = left + (radius * 0.88D);
        if (up - (radius * 0.7D) > across) {
            return standing;
        }
        return Math.max(standing, cornerAt(left + (radius * (Math.max(1D, foot) + 0.5D)) + fallenLength(), across));
    }

    private double farthestOfCluster(double left, double[] here) {
        double farthest = -1D;
        for (int part = 0; part < here.length / 2; part++) {
            double pastTip = here[(part * 2) + 1];
            double reaches = pastTip >= 0D ? left < pastTip ? Double.NEGATIVE_INFINITY : left : left + here[part * 2];
            farthest = Math.max(farthest, Math.hypot(parts[part * PART_VALUES], parts[(part * PART_VALUES) + 1]) + reaches);
        }
        return farthest;
    }

    /** How far the thick end of a leg lies from the pillar's middle. */
    private static double farthestTip(double[] tips) {
        double farthest = 0D;
        for (int at = 1; at < tips.length; at += 2) {
            farthest = Math.max(farthest, Math.hypot(tips[at], tips[at + 1]) + tips[0]);
        }
        return farthest;
    }

    /** The distance of the corner of a rectangle from its middle, negative for one turned inside out. */
    private static double cornerAt(double halfLength, double halfWidth) {
        return halfLength < 0D || halfWidth < 0D ? -1D : Math.hypot(halfLength, halfWidth);
    }

    Level level(double y) {
        double rise = y - floor;
        double drop = height - rise;
        double up = Math.max(0D, Math.min(height, rise));
        double down = Math.max(0D, Math.min(height, drop));
        double past = Math.max(0D, Math.max(-rise, -drop) - PAST_ROOM_SLACK) * NARROWING_PAST_ROOM;
        double split = split();
        double[] partsHere = switch (shape) {
            case CLUSTER -> clusterAt(up, down);
            case ROOTED -> up < split ? tips(up / split, foot) : new double[0];
            default -> new double[0];
        };
        double[] branches = switch (shape) {
            case ROOTED -> head > 1D && down < split ? tips(down / split, head) : new double[0];
            default -> new double[0];
        };
        return new Level(y, axisX(y), axisZ(y), up, down, past, width(up, down), partsHere, branches);
    }

    /** How far a round pillar reaches from its middle at one height; 0 for the other forms. */
    private double width(double up, double down) {
        double share = up / height;
        return switch (shape) {
            case COLUMN -> radius * flared(up, down);
            case CONE -> radius * blend(foot, 0.3D, Math.pow(share, 0.7D));
            case HOURGLASS -> radius * blend(0.35D, share < 0.5D ? foot : head, Math.pow(Math.abs((2D * share) - 1D), 1.6D));
            case UMBRELLA -> umbrella(up, down);
            case TIERED -> tiered(up, share);
            case BEADED -> radius * (0.34D + (0.72D * Math.sqrt(Math.abs(Math.sin((Math.PI * up / beadHeight()) + (first * Math.PI))))));
            default -> 0D;
        };
    }

    private double axisX(double y) {
        return x + (leanX * leanShare(y));
    }

    private double axisZ(double y) {
        return z + (leanZ * leanShare(y));
    }

    private double leanShare(double y) {
        return Math.max(0D, Math.min(1D, (y - floor) / height)) - 0.5D;
    }

    private double silhouette(double dx, double dz, Level level) {
        double distance = Math.sqrt((dx * dx) + (dz * dz));
        double up = level.up();
        double down = level.down();
        return switch (shape) {
            case COLUMN, CONE, HOURGLASS, UMBRELLA, TIERED, BEADED -> distance - level.width();
            case STALAGMITE -> spike(distance, up, stalagmiteLength(), foot);
            case STALACTITE -> spike(distance, down, stalactiteLength(), head);
            case JAWS -> jaws(distance, up, down);
            case HOODOO -> hoodoo(distance, up);
            case CHIMNEY -> chimney(distance, dx, dz, up);
            case TWISTED -> twisted(distance, dx, dz, up, down);
            case HEXAGONS -> hexagons(dx, dz, up, down);
            case SPIRAL -> spiral(distance, dx, dz, up);
            case BLADE -> blade(dx, dz, up);
            case ARCH -> arch(dx, dz, up);
            case CURTAIN -> curtain(dx, dz, down);
            case BROKEN -> broken(distance, dx, dz, up, down);
            case CLUSTER -> cluster(dx, dz, level.parts());
            case SHARDS -> shards(dx, dz, up, down);
            case ROOTED -> rooted(distance, dx, dz, level);
        };
    }

    /** The width of a column against its middle: wider within a few radii of floor and ceiling. */
    private double flared(double up, double down) {
        double flareHeight = Math.min(height * 0.45D, (radius * 2.2D) + 2D);
        return 1D + ((foot - 1D) * easeOut(up / flareHeight)) + ((head - 1D) * easeOut(down / flareHeight));
    }

    private double spike(double distance, double along, double length, double base) {
        if (along >= length) {
            return Math.hypot(distance, along - length);
        }
        return distance - spikeRadius(along, length, base);
    }

    private double spikeRadius(double along, double length, double base) {
        return radius * base * Math.pow(1D - (along / length), 0.75D);
    }

    private double stalagmiteLength() {
        return height * (0.3D + (0.45D * first));
    }

    private double stalactiteLength() {
        return height * (0.3D + (0.5D * first));
    }

    private double jaws(double distance, double up, double down) {
        return Math.min(spike(distance, up, lowerJaw(), foot), spike(distance, down, height - jawGap() - lowerJaw(), head));
    }

    private double jawGap() {
        return Math.min(height * 0.3D, 1.5D + (first * 3D));
    }

    private double lowerJaw() {
        return (height - jawGap()) * (0.35D + (0.35D * second));
    }

    private double hoodoo(double distance, double up) {
        double top = height * (0.5D + (0.35D * first));
        double cap = Math.max(1.6D, Math.min(top * 0.22D, 7D));
        double stemTop = top - cap;
        double stemShare = Math.min(1D, up / stemTop);
        double bands = 1D + (0.13D * Math.sin((up * TAU / (3.5D + (2D * second))) + (third * TAU)));
        double stem = distance - (radius * blend(foot, 0.5D, smooth(stemShare)) * bands);
        double domed = Math.max(0D, up - stemTop) / cap;
        double capstone = distance - (radius * head * Math.sqrt(Math.max(0D, 1D - (0.65D * domed * domed))));
        return Math.min(Math.max(stem, up - stemTop), Math.max(capstone, Math.max(up - top, stemTop - up)));
    }

    private double umbrella(double up, double down) {
        double spread = Math.min(height * 0.5D, (radius * Math.max(1D, head)) + 2D);
        double opening = Math.max(0D, 1D - (down / spread));
        double flareHeight = Math.min(height * 0.3D, (radius * 1.5D) + 1D);
        return radius * (1D + ((foot - 1D) * easeOut(up / flareHeight)) + ((head - 1D) * Math.pow(opening, 2.2D)));
    }

    private double chimney(double distance, double dx, double dz, double up) {
        double angle = Math.atan2(dz, dx);
        double top = (height * (0.4D + (0.5D * first))) + (1.4D * Math.sin((3D * angle) + (second * TAU)));
        double outer = radius * blend(foot, 0.75D, Math.pow(Math.min(1D, up / top), 0.6D));
        double wall = Math.max(1.3D, radius * 0.3D);
        double shell = Math.max(distance - outer, (outer - wall) - distance);
        double doorHeight = Math.min(top * 0.35D, Math.max(2.5D, radius * 0.9D));
        if (up < doorHeight) {
            int doors = 2 + (int) (third * 2D);
            double turnToDoor = Math.abs(wrap((angle * doors) + (second * TAU))) / doors;
            double doorHalfWidth = Math.max(0.9D, radius * 0.35D) * Math.sqrt(1D - (up / doorHeight));
            shell = Math.max(shell, doorHalfWidth - (Math.sin(Math.min(Math.PI / 2D, turnToDoor)) * outer));
        }
        return Math.max(shell, up - top);
    }

    private double twisted(double distance, double dx, double dz, double up, double down) {
        int strands = 2 + (int) (first * 3D);
        double turns = (second < 0.5D ? -1D : 1D) * (0.6D + third) * up / Math.max(6D, radius * 4D);
        double angle = Math.atan2(dz, dx);
        double lobe = 0.74D + (0.36D * Math.cos(strands * (angle - (turns * TAU / strands))));
        return (distance - (radius * lobe * flared(up, down))) * 0.8D;
    }

    private double tiered(double up, double share) {
        double tier = Math.max(3D, Math.min(9D, radius * (0.9D + (0.5D * first))));
        double inTier = ((up / tier) + second) % 1D;
        return radius * (0.5D + (0.65D * (1D - inTier))) * blend(foot, head, share);
    }

    private double beadHeight() {
        return Math.max(3D, radius * (1.6D + (0.6D * second)));
    }

    private double hexagons(double dx, double dz, double up, double down) {
        double cell = hexagonSize();
        double along = ((dx * turnCos) + (dz * turnSin)) / cell;
        double across = ((dz * turnCos) - (dx * turnSin)) / cell;
        double q = along * (2D / 3D);
        double r = (across / Math.sqrt(3D)) - (along / 3D);
        long column = roundHexagon(q, r);
        int columnQ = (int) (column >> 32);
        int columnR = (int) column;
        double centerAlong = 1.5D * columnQ * cell;
        double centerAcross = Math.sqrt(3D) * (columnR + (columnQ / 2D)) * cell;
        double ring = Math.sqrt((centerAlong * centerAlong) + (centerAcross * centerAcross)) / radius;
        if (ring > HEXAGONS_OUT_TO) {
            return (ring - HEXAGONS_OUT_TO) * radius;
        }
        double roll = dice.roll(31 + (columnQ * 57) + (columnR * 1117));
        if (ring <= 0.85D) {
            return -1D;
        }
        double steps = (HEXAGONS_OUT_TO - ring) / (HEXAGONS_OUT_TO - 0.85D);
        double fromFloor = height * steps * (0.12D + (0.75D * roll));
        double fromCeiling = height * steps * 0.55D * dice.roll(77 + (columnQ * 131) + (columnR * 2539));
        return Math.min(up - fromFloor, down - fromCeiling);
    }

    private double hexagonSize() {
        return Math.max(1.6D, Math.min(3.2D, radius * 0.45D));
    }

    /** The six-sided cell around an axial position, its q in the high half and its r in the low half. */
    private static long roundHexagon(double q, double r) {
        double s = -q - r;
        double roundQ = Math.rint(q);
        double roundR = Math.rint(r);
        double roundS = Math.rint(s);
        double offQ = Math.abs(roundQ - q);
        double offR = Math.abs(roundR - r);
        double offS = Math.abs(roundS - s);
        if (offQ > offR && offQ > offS) {
            roundQ = -roundR - roundS;
        } else if (offR > offS) {
            roundR = -roundQ - roundS;
        }
        return ((long) (int) roundQ << 32) | ((int) roundR & 0xFFFFFFFFL);
    }

    private double spiral(double distance, double dx, double dz, double up) {
        double core = distance - Math.max(SMALLEST_RADIUS, radius * 0.32D);
        double pitch = Math.max(5D, Math.min(14D, radius * (1.5D + (0.6D * first))));
        double turn = (Math.atan2(dz, dx) / TAU) + second;
        double rampAt = ((up / pitch) - (third < 0.5D ? turn : -turn)) % 1D;
        double fromRamp = Math.min(Math.abs(rampAt), Math.min(Math.abs(rampAt - 1D), Math.abs(rampAt + 1D))) * pitch;
        return Math.min(core, Math.max(distance - (radius * 1.5D), fromRamp - Math.max(0.9D, radius * 0.2D)));
    }

    private double blade(double dx, double dz, double up) {
        double bow = radius * 0.45D * Math.sin((up * 0.22D) + (second * TAU));
        double along = Math.abs((dx * turnCos) + (dz * turnSin) + bow);
        double across = Math.abs((dz * turnCos) - (dx * turnSin));
        double top = (first > 0.55D ? height + 4D : height * (0.55D + (0.4D * second)))
                - (2.5D * Math.abs(Math.sin((along * 0.8D) + (third * TAU))));
        double length = radius * 1.7D * blend(foot, 0.8D, Math.sqrt(Math.min(1D, up / height)));
        double thickness = Math.max(0.9D, radius * 0.34D) * (1D - (0.5D * Math.min(1D, along / length)));
        return Math.max(Math.max(along - length, across - thickness), up - top);
    }

    private double arch(double dx, double dz, double up) {
        double along = Math.abs((dx * turnCos) + (dz * turnSin));
        double across = Math.abs((dz * turnCos) - (dx * turnSin));
        double half = archHalf();
        double crown = archCrown();
        double onCurve = Math.hypot(along / half, up / crown);
        double off = Math.abs(onCurve - 1D) * Math.min(half, crown);
        double tube = Math.max(1.2D, radius * 0.45D) * (1D + (0.6D * easeOut(up / (crown * 0.5D))));
        return Math.hypot(off, across) - tube;
    }

    private double archHalf() {
        return radius * 2.5D;
    }

    private double archCrown() {
        return Math.min(height * 0.9D, archHalf() * (1D + (0.9D * first)));
    }

    private double curtain(double dx, double dz, double down) {
        double along = (dx * turnCos) + (dz * turnSin);
        double across = (dz * turnCos) - (dx * turnSin);
        double half = radius * 2.8D;
        double edge = Math.max(0D, 1D - ((along * along) / (half * half)));
        double fold = Math.min(1.8D, radius * 0.5D) * Math.sin((along * 0.6D) + (first * TAU));
        double length = height * (0.35D + (0.5D * second)) * edge * (0.75D + (0.25D * Math.sin((along * 0.45D) + (third * TAU))));
        return Math.max(Math.abs(across - fold) - 0.85D, Math.max(Math.abs(along) - half, down - length));
    }

    private double broken(double distance, double dx, double dz, double up, double down) {
        double along = (dx * turnCos) + (dz * turnSin);
        double across = (dz * turnCos) - (dx * turnSin);
        double stumpTop = (height * (0.14D + (0.24D * first))) + (along * 0.55D);
        double stubLength = (height * (0.12D + (0.22D * second))) - (along * 0.45D);
        double column = distance - (radius * flared(up, down));
        double standing = Math.min(Math.max(column, up - stumpTop), Math.max(column, down - stubLength));
        double fallenLength = fallenLength();
        double fallenAt = along - (radius * (Math.max(1D, foot) + 0.5D));
        double drum = Math.max(2.4D, radius * 1.7D);
        double crack = fallenAt < 0D ? 0D : (0.45D - Math.min(fallenAt % drum, drum - (fallenAt % drum)));
        double fallenUp = up - (radius * 0.7D);
        double fallen = Math.max(Math.sqrt((fallenUp * fallenUp) + (across * across)) - (radius * 0.88D), Math.max(-fallenAt, fallenAt - fallenLength));
        return Math.min(standing, Math.max(fallen, crack));
    }

    private double fallenLength() {
        return Math.min(height * 0.4D, radius * 4.2D);
    }

    /** Thin columns and spikes: where each stands, its radius, and how far it comes up from the floor and down from the ceiling. */
    private double[] cluster() {
        int count = 4 + (int) (first * 5D);
        double[] made = new double[count * PART_VALUES];
        for (int part = 0; part < count; part++) {
            int at = part * PART_VALUES;
            double turn = ((part / (double) count) + (0.12D * dice.roll(40 + at))) * TAU;
            double out = part == 0 ? 0D : radius * (0.7D + (0.9D * dice.roll(41 + at)));
            made[at] = Math.cos(turn) * out;
            made[at + 1] = Math.sin(turn) * out;
            made[at + 2] = Math.max(SMALLEST_RADIUS, radius * (0.24D + (0.22D * dice.roll(42 + at))));
            double kind = part == 0 ? 0D : dice.roll(43 + at);
            made[at + 3] = kind < 0.3D ? height * 2D : kind < 0.7D ? height * (0.2D + (0.6D * dice.roll(44 + at))) : 0D;
            made[at + 4] = kind >= 0.7D ? height * (0.2D + (0.6D * dice.roll(45 + at))) : 0D;
        }
        return made;
    }

    /** For each part of a cluster how wide it is at one height, then how far that height is past its tip, or -1 below the tip. */
    private double[] clusterAt(double up, double down) {
        int count = parts.length / PART_VALUES;
        double[] made = new double[count * 2];
        for (int part = 0; part < count; part++) {
            int at = part * PART_VALUES;
            double fromFloor = parts[at + 3];
            double along = fromFloor > 0D ? up : down;
            double length = fromFloor > 0D ? fromFloor : parts[at + 4];
            made[(part * 2) + 1] = -1D;
            if (fromFloor > height) {
                made[part * 2] = parts[at + 2] * flared(up, down);
            } else if (along < length) {
                made[part * 2] = parts[at + 2] * 1.5D * Math.pow(1D - (along / length), 0.6D);
            } else {
                made[(part * 2) + 1] = along - length;
            }
        }
        return made;
    }

    private double cluster(double dx, double dz, double[] here) {
        double nearest = Double.POSITIVE_INFINITY;
        for (int part = 0; part < here.length / 2; part++) {
            double offX = dx - parts[part * PART_VALUES];
            double offZ = dz - parts[(part * PART_VALUES) + 1];
            double distance = Math.sqrt((offX * offX) + (offZ * offZ));
            double pastTip = here[(part * 2) + 1];
            nearest = Math.min(nearest, pastTip >= 0D ? Math.hypot(distance, pastTip) : distance - here[part * 2]);
        }
        return nearest;
    }

    /** Crystals: where each grows from, the direction it points in, its length and radius, and whether it hangs from the ceiling. */
    private double[] shards() {
        int count = 4 + (int) (first * 5D);
        boolean twinned = second > 0.5D;
        double[] made = new double[count * PART_VALUES];
        for (int part = 0; part < count; part++) {
            int at = part * PART_VALUES;
            boolean hangs = twinned && part % 2 == 1;
            double turn = ((part / (double) count) + (0.15D * dice.roll(40 + at))) * TAU;
            double tilt = part < 2 ? 0.12D : 0.25D + (0.6D * dice.roll(41 + at));
            double length = Math.min(height * (part < 2 ? 0.85D : 0.25D + (0.5D * dice.roll(42 + at))), radius * 7D);
            made[at] = Math.cos(turn) * radius * 0.35D;
            made[at + 1] = Math.sin(turn) * radius * 0.35D;
            made[at + 2] = Math.sin(tilt) * Math.cos(turn);
            made[at + 3] = Math.cos(tilt);
            made[at + 4] = Math.sin(tilt) * Math.sin(turn);
            made[at + 5] = length;
            made[at + 6] = Math.max(SMALLEST_RADIUS, radius * (part < 2 ? 0.55D : 0.3D + (0.2D * dice.roll(43 + at))));
            made[at + 7] = hangs ? 1D : 0D;
        }
        return made;
    }

    private double shards(double dx, double dz, double up, double down) {
        double nearest = Double.POSITIVE_INFINITY;
        for (int at = 0; at < parts.length; at += PART_VALUES) {
            double fromX = dx - parts[at];
            double fromY = parts[at + 7] > 0D ? down : up;
            double fromZ = dz - parts[at + 1];
            double length = parts[at + 5];
            double along = Math.min(length, (fromX * parts[at + 2]) + (fromY * parts[at + 3]) + (fromZ * parts[at + 4]));
            double offX = fromX - (along * parts[at + 2]);
            double offY = fromY - (along * parts[at + 3]);
            double offZ = fromZ - (along * parts[at + 4]);
            double point = Math.max(0D, Math.min(1D, (length - along) / (length * 0.4D)));
            nearest = Math.min(nearest, Math.sqrt((offX * offX) + (offY * offY) + (offZ * offZ)) - (parts[at + 6] * point));
        }
        return nearest;
    }

    /** The direction of each leg and how much it curls. */
    private double[] legs() {
        int count = 4 + (int) (first * 4D);
        double[] made = new double[count * PART_VALUES];
        for (int leg = 0; leg < count; leg++) {
            int at = leg * PART_VALUES;
            made[at] = ((leg / (double) count) + (0.14D * dice.roll(40 + at))) * TAU;
            made[at + 1] = 0.7D * (dice.roll(41 + at) - 0.5D);
            made[at + 2] = 0.75D + (0.5D * dice.roll(42 + at));
        }
        return made;
    }

    /** How high the legs of a rooted pillar meet, and how far under the ceiling its branches do. */
    private double split() {
        return Math.min(height * (head > 1D ? 0.42D : 0.55D), radius * (3D + (3D * second)));
    }

    private double rooted(double distance, double dx, double dz, Level level) {
        double split = split();
        double trunk = distance - (radius * 0.85D);
        double middle = Math.max(trunk, Math.max((split * 0.7D) - level.up(), head <= 1D ? Double.NEGATIVE_INFINITY : (split * 0.7D) - level.down()));
        return Math.min(middle, Math.min(outsideTips(dx, dz, level.parts()), outsideTips(dx, dz, level.branches())));
    }

    /** How thick the legs are {@code share} of the way from their tips to the trunk, then the x and z of each. */
    private double[] tips(double share, double width) {
        double out = radius * ((width * 1.5D * Math.pow(1D - share, 1.4D)) + (0.35D * (1D - share)) + 0.25D);
        int count = parts.length / PART_VALUES;
        double[] made = new double[1 + (count * 2)];
        made[0] = Math.max(SMALLEST_RADIUS, radius * (0.3D + (0.3D * share)));
        for (int leg = 0; leg < count; leg++) {
            int at = leg * PART_VALUES;
            double turn = parts[at] + (parts[at + 1] * (1D - share));
            double legOut = out * parts[at + 2];
            made[1 + (leg * 2)] = Math.cos(turn) * legOut;
            made[2 + (leg * 2)] = Math.sin(turn) * legOut;
        }
        return made;
    }

    private static double outsideTips(double dx, double dz, double[] tips) {
        if (tips.length == 0) {
            return Double.POSITIVE_INFINITY;
        }
        double nearest = Double.POSITIVE_INFINITY;
        for (int at = 1; at < tips.length; at += 2) {
            double offX = dx - tips[at];
            double offZ = dz - tips[at + 1];
            nearest = Math.min(nearest, (offX * offX) + (offZ * offZ));
        }
        return Math.sqrt(nearest) - tips[0];
    }

    private static double blend(double from, double to, double share) {
        return from + ((to - from) * share);
    }

    private static double smooth(double share) {
        return share * share * (3D - (2D * share));
    }

    private static double easeOut(double share) {
        double left = 1D - Math.min(1D, share);
        return left * left;
    }

    private static double wrap(double angle) {
        return angle - (TAU * Math.rint(angle / TAU));
    }

    /** Random shares of one pillar, the same on every server. */
    static final class Dice {
        private static final double UNIT = 0x1.0p-53D;
        private final long seed;

        Dice(long seed) {
            this.seed = seed;
        }

        /** Throw number {@code index}, from 0 to 1. */
        double roll(int index) {
            return (mix(seed + (index * 0x9E3779B97F4A7C15L)) >>> 11) * UNIT;
        }

        static long mix(long value) {
            long mixed = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
            mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
            return mixed ^ (mixed >>> 31);
        }
    }
}
