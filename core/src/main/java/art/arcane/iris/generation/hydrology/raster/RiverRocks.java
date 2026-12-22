package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.grid.ValueNoise;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Rock groups at the water's edge. A group is one big rock with smaller ones against it and a few loose stones around, all lying and
 * leaning the same way. Every rock widens downward until it meets the bed or the bank, so it stands in the ground and not on it.
 */
final class RiverRocks {
    static final double NONE = Double.NEGATIVE_INFINITY;

    private static final int SPACING = 26;
    private static final double CROWN_SHARE = 0.5D;
    private static final double SHOULDER_FALL = 0.8D;
    private static final double FLANK_FALL = 0.2D;
    private static final double LEAN = 0.5D;
    private static final double FACE_STEEPNESS = 0.65D;
    private static final double OUTLINE_NOISE = 0.24D;
    private static final int OUTLINE_SCALE = 4;
    private static final double LEDGE_NOISE = 0.22D;
    private static final int LEDGE_SCALE = 3;
    private static final double DEEPEST_FLANK = 12D;

    private static final double SHORE_REACH = 2.5D;
    private static final double SHORE_FALL = 0.8D;
    private static final double HIGHEST_CROWN = 1.6D;
    private static final double BURIED = 2D;
    private static final double WATER_REACH = 1.5D;
    private static final double WATER_REACH_PER_WIDTH = 0.25D;
    private static final double WATER_FALL = 0.9D;
    private static final double BEND_FADE = 0.4D;

    private static final int MIN_LEANING = 2;
    private static final int LEANING_SPREAD = 3;
    private static final int MIN_LOOSE = 2;
    private static final int LOOSE_SPREAD = 4;
    private static final double AXIS_SWING = 0.5D;
    private static final long SALT = 0x524f434b53L;

    private final long seed;
    private final Map<Cell, List<Rock>> groups = new HashMap<>();

    RiverRocks(long seed) {
        this.seed = seed;
    }

    private record Cell(int x, int z, float density) {
    }

    /** One rock, in shares of the tier's rock size around its own centre; the centre is in blocks. */
    private record Rock(double groupX, double groupZ, double offsetX, double offsetZ, double axisX, double axisZ, double length, double width,
                        double crown) {
        double top(double x, double z, double size, double outline) {
            double dx = x - groupX - offsetX * size;
            double dz = z - groupZ - offsetZ * size;
            double along = (dx * axisX + dz * axisZ) / (length * size);
            double aside = (dz * axisX - dx * axisZ) / (width * size);
            double centre = Math.cbrt(Math.abs(along * along * along) + Math.abs(aside * aside * aside)) * outline;
            double flank = Math.max(0D, centre - CROWN_SHARE) * width * size;
            if (flank > DEEPEST_FLANK) {
                return NONE;
            }
            double raised = Math.clamp(aside, -1D, 1D);
            double steepness = 1D + FACE_STEEPNESS * raised;
            return crown * size * (1D + LEAN * raised) - steepness * (SHOULDER_FALL * flank + FLANK_FALL * flank * flank);
        }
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
        double outline = 1D + OUTLINE_NOISE * ValueNoise.at(seed, SALT, site.x(), site.z(), OUTLINE_SCALE);
        double highest = NONE;
        int cellX = Math.floorDiv(site.x(), SPACING);
        int cellZ = Math.floorDiv(site.z(), SPACING);
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (Rock rock : group(cellX + dx, cellZ + dz, rocks.density())) {
                    highest = Math.max(highest, rock.top(site.x(), site.z(), rocks.size(), outline));
                }
            }
        }
        if (highest == NONE) {
            return NONE;
        }
        double ledges = LEDGE_NOISE * rocks.size() * ValueNoise.at(seed, SALT, site.z(), site.x(), LEDGE_SCALE);
        return site.level() + highest + ledges - sunk;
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
        double axis = Math.PI * draw.next();
        List<Rock> rocks = new ArrayList<>();
        double mainLength = draw.between(1.3D, 1.9D);
        rocks.add(rock(x, z, 0D, 0D, axis, mainLength, 1D, draw.between(0.6D, 0.9D)));
        int leaning = MIN_LEANING + (int) (LEANING_SPREAD * draw.next());
        for (int index = 0; index < leaning; index++) {
            double width = draw.between(0.4D, 0.7D);
            addAround(rocks, x, z, axis, draw, draw.between(0.9D, 1.4D), width, width * draw.between(0.7D, 1.1D));
        }
        int loose = MIN_LOOSE + (int) (LOOSE_SPREAD * draw.next());
        for (int index = 0; index < loose; index++) {
            double width = draw.between(0.25D, 0.4D);
            addAround(rocks, x, z, axis, draw, draw.between(1.7D, 2.8D), width, width * draw.between(0.5D, 1D));
        }
        return List.copyOf(rocks);
    }

    private static void addAround(List<Rock> rocks, double x, double z, double axis, Draw draw, double away, double width, double crown) {
        double toward = 2D * Math.PI * draw.next();
        rocks.add(rock(x, z, away * Math.cos(toward), away * Math.sin(toward), axis + AXIS_SWING * (draw.next() - 0.5D),
                width * draw.between(1.1D, 1.6D), width, crown));
    }

    private static Rock rock(double x, double z, double offsetX, double offsetZ, double axis, double length, double width, double crown) {
        return new Rock(x, z, offsetX, offsetZ, Math.cos(axis), Math.sin(axis), length, width, crown);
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
    }
}
