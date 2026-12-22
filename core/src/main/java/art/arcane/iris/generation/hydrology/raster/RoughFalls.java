package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Waterfalls broken over rock. The ground around a fall is split into irregular slabs, each with one height: the water stands one block
 * deep on the wet ones and drops from slab to slab, the dry ones split it. The same slabs carry on past the shore as broken rock.
 * A slab depends on its place, its reach and the seed only, so neighbouring chunks agree on it.
 */
final class RoughFalls {
    static final double NONE = RiverRocks.NONE;
    /** Farthest a slab's middle lies from a column on it. */
    static final int SLAB_REACH = 12;

    /** Levels of touching slabs differ by at least this, or falling water would turn into new sources at their inner corners. */
    private static final int LEVEL_STEP = 2;
    private static final double LEAD = 3D;
    private static final double ROOM_ABOVE = 0.3D;
    private static final double ROOM_BELOW = 0.7D;
    private static final double RUN_SHARE_OF_ROOM = 0.7D;
    private static final double FOOT = 2D;
    private static final double FOOT_PER_DROP = 0.4D;
    private static final double LONGEST_FOOT = 8D;

    private static final double JITTER = 0.7D;
    private static final double UNEVEN_LEDGES = 0.25D;
    private static final double CLEFT_SHARE = 0.2D;
    private static final double OPEN_WATER = 0.35D;
    private static final double ROCKS_FROM = 0.2D;
    private static final double ROCKS_FULL = 0.8D;
    private static final double MOST_ROCKS = 2D;
    private static final double BOULDERS_AT_FOOT = 0.6D;
    private static final double LIFT_PER_SIZE = 0.6D;
    private static final int HIGHEST_LIFT = 2;

    private static final double FRAME_CROWN = 0.6D;
    private static final double FRAME_SHOULDER = 1.5D;
    private static final double FRAME_FALL = 0.35D;
    private static final double FRAME_FALL_VARIETY = 0.45D;
    private static final double FRAME_UNEVEN = 2D;
    private static final double LEAD_FALL = 0.8D;

    private static final long SALT_X = 0x46414c4c58L;
    private static final long SALT_Z = 0x46414c4c5aL;
    private static final long SALT_LEVEL = 0x46414c4c4cL;
    private static final long SALT_DRY = 0x46414c4c44L;
    private static final long SALT_LIFT = 0x46414c4c49L;
    private static final long SALT_CLEFT = 0x46414c4c43L;

    private final long seed;
    private final int seaLevel;
    private final ContourBanks banks;
    private final Map<Reach, List<Fall>> falls = new IdentityHashMap<>();
    private final Map<Place, Slab> slabs = new HashMap<>();

    RoughFalls(long seed, int seaLevel, ContourBanks banks) {
        this.seed = seed;
        this.seaLevel = seaLevel;
        this.banks = banks;
    }

    /** One drop of a reach. Lengths run along the channel from its lip, {@code middle} blocks from the start of the reach. */
    private record Fall(double[] along, double middle, int upper, int lower, double lead, double run, double foot) {
        int drop() {
            return upper - lower;
        }

        boolean covers(double at, double margin) {
            return at >= middle - lead - margin && at <= middle + run + foot + margin;
        }
    }

    private record Place(Fall fall, int x, int z) {
    }

    /** {@code past} counts blocks downstream of the lip, {@code across} runs from 0 in the middle of the water to 1 at its edge. */
    private record Slab(Fall fall, int x, int z, double past, double across) {
        boolean ledge() {
            return past < fall.run();
        }
    }

    /** What a column inside the channel becomes: a dry rock, water on a ledge, or the pool below the fall. */
    record Spot(Kind kind, int head, int ground) {
        enum Kind {
            ROCK,
            LEDGE,
            POOL
        }
    }

    /** The part of a fall this water column belongs to, or null away from falls. */
    Spot inWater(ReachCursor.Choice water) {
        Slab slab = slab(water);
        if (slab == null) {
            return null;
        }
        HydrologyTier.Falls form = water.reach.tier().form().falls();
        int level = level(slab);
        if (standsDry(slab, form.rocks()) && banks.across(water) >= OPEN_WATER && !banks.midstream(water)) {
            return new Spot(Spot.Kind.ROCK, level, level + lift(slab, form.size()));
        }
        return level > slab.fall().lower() ? new Spot(Spot.Kind.LEDGE, level, level - 1) : new Spot(Spot.Kind.POOL, level, level);
    }

    /** The surface of the broken rock beside a fall at a dry column, or {@link #NONE}. */
    double beside(ReachCursor.Choice bank, double gap) {
        Slab slab = slab(bank);
        if (slab == null) {
            return NONE;
        }
        Fall fall = slab.fall();
        double past = at(fall.along(), bank) - fall.middle();
        double crown = FRAME_CROWN * bank.reach.tier().form().falls().size() * roll(SALT_LIFT, slab);
        double outward = (FRAME_FALL + FRAME_FALL_VARIETY * roll(SALT_DRY, slab)) * Math.max(0D, gap - FRAME_SHOULDER);
        double upstream = LEAD_FALL * Math.max(0D, -past);
        double downstream = fall.drop() * Math.clamp(past / (fall.run() + fall.foot()), 0D, 1D);
        double uneven = Math.min(FRAME_UNEVEN, UNEVEN_LEDGES * fall.drop()) * (roll(SALT_LEVEL, slab) - 1D);
        return fall.upper() + crown + uneven - outward - upstream - downstream;
    }

    private static double at(double[] along, ReachCursor.Choice choice) {
        return along[choice.segment] + choice.t * (along[choice.segment + 1] - along[choice.segment]);
    }

    private Slab slab(ReachCursor.Choice choice) {
        HydrologyTier tier = choice.reach.tier();
        if (!tier.form().hasRoughFalls()) {
            return null;
        }
        List<Fall> known = falls.computeIfAbsent(choice.reach, this::fallsOf);
        if (known.isEmpty()) {
            return null;
        }
        double size = tier.form().falls().size();
        Fall fall = nearest(known, choice, size);
        if (fall == null) {
            return null;
        }
        Slab slab = slabAt(fall, choice, size);
        return fall.covers(fall.middle() + slab.past(), 0D) ? slab : null;
    }

    private static Fall nearest(List<Fall> falls, ReachCursor.Choice choice, double margin) {
        double[] along = falls.getFirst().along();
        double at = at(along, choice);
        Fall nearest = null;
        for (Fall fall : falls) {
            if (fall.covers(at, margin) && (nearest == null || Math.abs(at - fall.middle()) < Math.abs(at - nearest.middle()))) {
                nearest = fall;
            }
        }
        return nearest;
    }

    private Slab slabAt(Fall fall, ReachCursor.Choice choice, double size) {
        int cellX = (int) Math.floor(choice.x / size);
        int cellZ = (int) Math.floor(choice.z / size);
        int foundX = cellX;
        int foundZ = cellZ;
        double least = Double.POSITIVE_INFINITY;
        for (int z = cellZ - 1; z <= cellZ + 1; z++) {
            for (int x = cellX - 1; x <= cellX + 1; x++) {
                double away = Math.hypot(choice.x - middle(SALT_X, x, z, x, size), choice.z - middle(SALT_Z, x, z, z, size));
                if (away < least) {
                    least = away;
                    foundX = x;
                    foundZ = z;
                }
            }
        }
        return slabs.computeIfAbsent(new Place(fall, foundX, foundZ), place -> build(place, choice.reach, size));
    }

    private double middle(long salt, int x, int z, int cell, double size) {
        return (cell + 0.5D + JITTER * (CellHash.unit(CellHash.mix(seed, salt, x, z)) - 0.5D)) * size;
    }

    private Slab build(Place place, Reach reach, double size) {
        Fall fall = place.fall();
        double[] along = fall.along();
        double x = Math.rint(middle(SALT_X, place.x(), place.z(), place.x(), size));
        double z = Math.rint(middle(SALT_Z, place.x(), place.z(), place.z(), size));
        ReachCursor.Choice nearest = new ReachCursor.Choice();
        for (int segment = 0; segment + 1 < along.length; segment++) {
            if (!fall.covers(along[segment], SLAB_REACH) && !fall.covers(along[segment + 1], SLAB_REACH)) {
                continue;
            }
            double startX = reach.xs()[segment];
            double startZ = reach.zs()[segment];
            double towardX = reach.xs()[segment + 1] - startX;
            double towardZ = reach.zs()[segment + 1] - startZ;
            double squared = towardX * towardX + towardZ * towardZ;
            double t = squared == 0D ? 0D : Math.clamp(((x - startX) * towardX + (z - startZ) * towardZ) / squared, 0D, 1D);
            nearest.offer(reach, segment, segment, t, Math.hypot(x - startX - t * towardX, z - startZ - t * towardZ), x, z);
        }
        return new Slab(fall, place.x(), place.z(), at(along, nearest) - fall.middle(), banks.across(nearest));
    }

    /** The water level of a wet slab. A cleft lets the water fall past the ledges around it. */
    private int level(Slab slab) {
        Fall fall = slab.fall();
        if (slab.past() <= 0D) {
            return fall.upper();
        }
        if (!slab.ledge() || roll(SALT_CLEFT, slab) < CLEFT_SHARE) {
            return fall.lower();
        }
        int highest = (fall.drop() - LEVEL_STEP) / LEVEL_STEP;
        long steps = Math.round((slope(slab) + unevenness(slab) - fall.lower()) / LEVEL_STEP);
        return fall.lower() + LEVEL_STEP * (int) Math.clamp(steps, 0L, highest);
    }

    private static double slope(Slab slab) {
        Fall fall = slab.fall();
        if (slab.past() <= 0D) {
            return fall.upper();
        }
        return slab.ledge() ? fall.upper() - fall.drop() * slab.past() / fall.run() : fall.lower();
    }

    private double unevenness(Slab slab) {
        return UNEVEN_LEDGES * slab.fall().drop() * (2D * roll(SALT_LEVEL, slab) - 1D);
    }

    private boolean standsDry(Slab slab, float rocks) {
        double share = MOST_ROCKS * rocks * Math.clamp((slab.across() - ROCKS_FROM) / (ROCKS_FULL - ROCKS_FROM), 0D, 1D);
        return roll(SALT_DRY, slab) < (slab.ledge() ? share : BOULDERS_AT_FOOT * share);
    }

    private int lift(Slab slab, float size) {
        return (int) Math.min(HIGHEST_LIFT, LIFT_PER_SIZE * size * roll(SALT_LIFT, slab));
    }

    private double roll(long salt, Slab slab) {
        return CellHash.unit(CellHash.mix(seed, salt, slab.x(), slab.z()));
    }

    private List<Fall> fallsOf(Reach reach) {
        int[] heads = heads(reach);
        double[] along = ReachTrend.along(reach);
        List<Fall> found = new ArrayList<>();
        double previous = Double.NaN;
        for (int segment = 0; segment + 1 < heads.length; segment++) {
            if (heads[segment] == heads[segment + 1]) {
                continue;
            }
            double middle = middle(along, segment);
            if (heads[segment] - heads[segment + 1] >= reach.tier().waterfallMinDrop() && open(reach.style()[segment]) && open(reach.style()[segment + 1])) {
                double above = Double.isNaN(previous) ? middle : ROOM_ABOVE * (middle - previous);
                int next = nextStep(heads, segment + 1);
                double below = next < 0 ? along[along.length - 1] - middle : ROOM_BELOW * (middle(along, next) - middle);
                found.add(fall(reach.tier(), along, middle, heads[segment], heads[segment + 1], above, below));
            }
            previous = middle;
        }
        return List.copyOf(found);
    }

    private static Fall fall(HydrologyTier tier, double[] along, double middle, int upper, int lower, double above, double below) {
        double run = Math.min(tier.form().falls().run() * (upper - lower), RUN_SHARE_OF_ROOM * below);
        double foot = Math.min(below - run, Math.min(LONGEST_FOOT, FOOT + FOOT_PER_DROP * (upper - lower)));
        return new Fall(along, middle, upper, lower, Math.min(LEAD, above), run, foot);
    }

    private int[] heads(Reach reach) {
        int[] heads = new int[reach.grade().length];
        for (int point = 0; point < heads.length; point++) {
            heads[point] = WaterHeads.snap(reach.grade()[point], seaLevel, reach.tier().stepHeight());
        }
        return heads;
    }

    private static int nextStep(int[] heads, int from) {
        for (int segment = from; segment + 1 < heads.length; segment++) {
            if (heads[segment] != heads[segment + 1]) {
                return segment;
            }
        }
        return -1;
    }

    private static double middle(double[] along, int segment) {
        return (along[segment] + along[segment + 1]) / 2D;
    }

    private static boolean open(ReachStyle style) {
        return switch (style) {
            case RUN, RIFFLE, CASCADE, WATERFALL -> true;
            case POND_OUTLET, MOUTH, TIDAL -> false;
        };
    }
}
