package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.grid.ValueNoise;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Rock groups at the water's edge: now and then a big outcrop with smaller rocks against it, more often a low ledge along the bank or a
 * few loose stones. Every rock widens downward until it meets the bed or the bank, so it stands in the ground and not on it.
 */
final class RiverRocks {
    static final double NONE = Double.NEGATIVE_INFINITY;

    private static final int SPACING = 34;
    private static final double OUTCROP_SHARE = 0.25D;
    private static final double LEDGE_SHARE = 0.4D;

    private static final double CROWN_SHARE = 0.5D;
    private static final double SHOULDER_FALL = 0.8D;
    private static final double FLANK_FALL = 0.2D;
    private static final double LEAN = 0.5D;
    private static final double FACE_STEEPNESS = 0.65D;
    private static final double OUTLINE_NOISE = 0.24D;
    private static final int OUTLINE_SCALE = 4;
    private static final double UNEVEN_TOP = 0.22D;
    private static final int UNEVEN_SCALE = 3;
    private static final double DEEPEST_FLANK = 12D;

    private static final double SHORE_REACH = 2.5D;
    private static final double SHORE_FALL = 0.8D;
    private static final double HIGHEST_CROWN = 2D;
    private static final double BURIED = 2D;
    private static final double WATER_REACH = 1.5D;
    private static final double WATER_REACH_PER_WIDTH = 0.25D;
    private static final double WATER_FALL = 0.9D;
    private static final double BEND_FADE = 0.4D;

    private static final double GROWTH_START = 0.5D;
    private static final double GROWTH_BLOCKS = 3D;
    private static final int GROWTH_SCALE = 4;
    private static final double SCREE_DEPTH = 1.3D;
    private static final double SCREE_SWING = 1.5D;
    private static final int SCREE_SCALE = 4;

    private static final double AXIS_SWING = 0.5D;
    private static final long SALT = 0x524f434b53L;
    private static final long SALT_GROWTH = 0x524f434b4752L;
    private static final long SALT_SCREE = 0x524f434b5343L;

    private final long seed;
    private final Map<Cell, List<Rock>> groups = new HashMap<>();
    /** The rocks a column can touch, for the cell of the last column. */
    private final List<Rock> around = new ArrayList<>();
    private Cell aroundCell;

    RiverRocks(long seed) {
        this.seed = seed;
    }

    private record Cell(int x, int z, float density) {
    }

    /** One rock of a group. Its lengths are in shares of the tier's rock size, its place is in blocks. */
    private interface Rock {
        double top(ContourProfile.Site site, double gap, double size, double outline);
    }

    private record Boulder(double groupX, double groupZ, double offsetX, double offsetZ, double axisX, double axisZ, double length, double width,
                           double crown) implements Rock {
        @Override
        public double top(ContourProfile.Site site, double gap, double size, double outline) {
            double dx = site.x() - groupX - offsetX * size;
            double dz = site.z() - groupZ - offsetZ * size;
            double along = (dx * axisX + dz * axisZ) / (length * size);
            double aside = (dz * axisX - dx * axisZ) / (width * size);
            double centre = Math.cbrt(Math.abs(along * along * along) + Math.abs(aside * aside * aside)) * outline;
            return slab(crown * size, Math.max(0D, centre - CROWN_SHARE) * width * size, Math.clamp(aside, -1D, 1D));
        }
    }

    /** A low band of rock that follows one bank, with its face to the water. */
    private record Ledge(double centreX, double centreZ, double bank, double length, double width, double crown) implements Rock {
        private static final double OUT_OF_WATER = 0.8D;
        private static final double FULL_LENGTH_SHARE = 0.5D;

        @Override
        public double top(ContourProfile.Site site, double gap, double size, double outline) {
            double along = Math.hypot(site.x() - centreX, site.z() - centreZ) / (length * size) * outline;
            if (site.side() != bank || along >= 1D) {
                return NONE;
            }
            double aside = (gap - OUT_OF_WATER) / (width * size) * outline;
            double ending = Math.max(0D, along - FULL_LENGTH_SHARE) / (1D - FULL_LENGTH_SHARE);
            return slab(crown * size, Math.max(0D, Math.abs(aside) - CROWN_SHARE) * width * size, Math.clamp(-aside, -1D, 1D))
                    - ending * ending * (crown * size + 1D);
        }
    }

    /** Height of a leaning slab {@code flank} blocks past its crown; {@code raised} is 1 at its steep face and -1 at its sloping back. */
    private static double slab(double crown, double flank, double raised) {
        if (flank > DEEPEST_FLANK) {
            return NONE;
        }
        return crown * (1D + LEAN * raised) - (1D + FACE_STEEPNESS * raised) * (SHOULDER_FALL * flank + FLANK_FALL * flank * flank);
    }

    /**
     * The surface of the rock at a column, or {@link #NONE}. Rocks sink away from the shore on both sides and stay off the inside of bends,
     * where the river lays gravel.
     */
    double top(ContourProfile.Site site, double gap) {
        HydrologyTier.Rocks rocks = site.tier().form().rocks();
        if (!rocks.enabled() || gap > SHORE_REACH + (HIGHEST_CROWN * rocks.size() + BURIED) / SHORE_FALL) {
            return NONE;
        }
        double sunk = SHORE_FALL * Math.max(0D, gap - SHORE_REACH)
                + WATER_FALL * Math.max(0D, -gap - WATER_REACH - WATER_REACH_PER_WIDTH * site.halfWidth())
                + rocks.size() * Math.clamp(site.inside() / BEND_FADE, 0D, 1D);
        List<Rock> near = around(Math.floorDiv(site.x(), SPACING), Math.floorDiv(site.z(), SPACING), rocks.density());
        if (near.isEmpty()) {
            return NONE;
        }
        double outline = 1D + OUTLINE_NOISE * ValueNoise.at(seed, SALT, site.x(), site.z(), OUTLINE_SCALE);
        double highest = NONE;
        for (int index = 0; index < near.size(); index++) {
            highest = Math.max(highest, near.get(index).top(site, gap, rocks.size(), outline));
        }
        if (highest == NONE) {
            return NONE;
        }
        double uneven = UNEVEN_TOP * rocks.size() * ValueNoise.at(seed, SALT, site.z(), site.x(), UNEVEN_SCALE);
        return site.level() + highest + uneven - sunk;
    }

    /** Whether soil and plants have crept over the rock here, in patches that close up away from the water. */
    boolean overgrown(ContourProfile.Site site, double gap) {
        double grown = Math.clamp((gap - GROWTH_START) / GROWTH_BLOCKS, 0D, 1D);
        return (1D + ValueNoise.at(seed, SALT_GROWTH, site.x(), site.z(), GROWTH_SCALE)) / 2D < grown;
    }

    /** Whether broken stone lies on the ground here, with the flank of a rock less than a few blocks below. */
    boolean scree(ContourProfile.Site site, double depth) {
        return depth < SCREE_DEPTH + SCREE_SWING * ValueNoise.at(seed, SALT_SCREE, site.x(), site.z(), SCREE_SCALE);
    }

    private List<Rock> around(int cellX, int cellZ, float density) {
        if (aroundCell == null || aroundCell.x() != cellX || aroundCell.z() != cellZ || aroundCell.density() != density) {
            around.clear();
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    around.addAll(group(cellX + dx, cellZ + dz, density));
                }
            }
            aroundCell = new Cell(cellX, cellZ, density);
        }
        return around;
    }

    private List<Rock> group(int cellX, int cellZ, float density) {
        return groups.computeIfAbsent(new Cell(cellX, cellZ, density), cell -> build(cell.x(), cell.z(), cell.density()));
    }

    private List<Rock> build(int cellX, int cellZ, float density) {
        Draw draw = new Draw(cellX, cellZ);
        double x = (cellX + draw.next()) * SPACING;
        double z = (cellZ + draw.next()) * SPACING;
        if (draw.next() >= density * RoughStretches.at(seed, (int) Math.floor(x), (int) Math.floor(z))) {
            return List.of();
        }
        List<Rock> rocks = new ArrayList<>();
        double kind = draw.next();
        if (kind < OUTCROP_SHARE) {
            outcrop(rocks, x, z, draw);
        } else if (kind < OUTCROP_SHARE + LEDGE_SHARE) {
            ledge(rocks, x, z, draw);
        } else {
            stones(rocks, x, z, draw);
        }
        return List.copyOf(rocks);
    }

    private static void outcrop(List<Rock> rocks, double x, double z, Draw draw) {
        double axis = Math.PI * draw.next();
        double width = draw.between(1.1D, 1.8D);
        rocks.add(new Boulder(x, z, 0D, 0D, Math.cos(axis), Math.sin(axis), width * draw.between(1.2D, 1.8D), width, width * draw.between(0.45D, 0.65D)));
        int leaning = draw.count(2, 5);
        for (int index = 0; index < leaning; index++) {
            scatter(rocks, x, z, axis, draw, width * draw.between(0.9D, 1.4D), width * draw.between(0.35D, 0.65D));
        }
        int loose = draw.count(2, 4);
        for (int index = 0; index < loose; index++) {
            scatter(rocks, x, z, axis, draw, width * draw.between(1.6D, 2.3D), draw.between(0.25D, 0.45D));
        }
    }

    private static void ledge(List<Rock> rocks, double x, double z, Draw draw) {
        double bank = draw.next() < 0.5D ? -1D : 1D;
        double length = draw.between(2.8D, 5D);
        rocks.add(new Ledge(x, z, bank, length, draw.between(0.7D, 1.2D), draw.between(0.3D, 0.55D)));
        double axis = Math.PI * draw.next();
        int loose = draw.count(1, 4);
        for (int index = 0; index < loose; index++) {
            scatter(rocks, x, z, axis, draw, length * draw.between(0.3D, 1.1D), draw.between(0.25D, 0.5D));
        }
    }

    private static void stones(List<Rock> rocks, double x, double z, Draw draw) {
        double axis = Math.PI * draw.next();
        int count = draw.count(2, 5);
        for (int index = 0; index < count; index++) {
            scatter(rocks, x, z, axis, draw, draw.between(0.2D, 1.8D), draw.between(0.25D, 0.55D));
        }
    }

    private static void scatter(List<Rock> rocks, double x, double z, double axis, Draw draw, double away, double width) {
        double toward = 2D * Math.PI * draw.next();
        double turned = axis + AXIS_SWING * (draw.next() - 0.5D);
        rocks.add(new Boulder(x, z, away * Math.cos(toward), away * Math.sin(toward), Math.cos(turned), Math.sin(turned),
                width * draw.between(1.1D, 1.7D), width, width * draw.between(0.5D, 1D)));
    }

    private final class Draw {
        private final int cellX;
        private final int cellZ;
        private int drawn;

        Draw(int cellX, int cellZ) {
            this.cellX = cellX;
            this.cellZ = cellZ;
        }

        double next() {
            return CellHash.unit(CellHash.mix(seed, SALT + ++drawn, cellX, cellZ));
        }

        double between(double least, double most) {
            return least + (most - least) * next();
        }

        int count(int least, int most) {
            return least + (int) ((most - least + 1) * next());
        }
    }
}
