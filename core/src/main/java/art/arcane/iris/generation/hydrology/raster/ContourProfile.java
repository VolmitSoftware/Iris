package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.config.IrisBedShape;
import art.arcane.iris.generation.hydrology.grid.ValueNoise;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;

/**
 * The shoreline, bed and banks of a channel whose tier has edge CONTOUR. The shoreline is one smooth curve per bank: wider over low
 * ground, pulled in where a bar grows on the inside of a bend and pushed out on the outside. Every shape varies over many blocks and
 * never per block, so a bank reads as one drawn line.
 */
final class ContourProfile {
    private static final double MIN_EDGE = HydrologyTier.Contour.MIN_EDGE;
    private static final double HIGH_GROUND = 6D;
    private static final double PERCH_START = 0.5D;
    private static final double PERCH_SPAN = 2D;
    private static final double OUTER_SCOUR = HydrologyTier.Contour.OUTER_SCOUR;
    private static final double BAR_MIN_INSIDE = 0.2D;
    private static final double BAR_EDGE_SWING = 1D;
    private static final double BAR_MIN_WIDTH = 1D;
    private static final double BAR_INLAND = 1.4D;

    private static final double FOOT = 0.75D;
    private static final double FOOT_LOST_INSIDE = 0.85D;
    private static final double FOOT_GAINED_OUTSIDE = 0.9D;
    private static final double FOOT_VARIETY = 0.35D;
    private static final double RISE_PER_SLOPE = 0.9D;
    private static final double MIN_RISE = 0.16D;
    private static final double MAX_RISE = 2.2D;
    private static final double RISE_LOST_INSIDE = 0.45D;
    private static final double RISE_GAINED_OUTSIDE = 0.9D;
    private static final double RISE_VARIETY = 0.3D;
    private static final double PLAIN_RISE = 0.05D;
    private static final double TOE = 1.5D;
    private static final double TOE_PER_WIDTH = 0.5D;
    private static final double LEVEL_BLEND = 8D;
    private static final double FULL_CUT_SHARE = 0.4D;
    private static final double SHOULDER = 2.5D;
    private static final double SHOULDER_BLEND = 4D;
    private static final double HOLD_REACH = 2D;
    private static final double HOLD_FALL = 0.5D;
    private static final double MEADOW_RISE = 0.6D;
    private static final double FILLED_DROP = 2D;
    private static final double FILLED_DROP_FADE = 3D;
    private static final double FILLED_MAX_SLOPE = 0.35D;

    private static final double RIM_WIDTH = 2D;
    private static final double RIM_SWING = 1.2D;
    private static final double MUD_WIDTH = 4D;
    private static final double MUD_MAX_SLOPE = 0.15D;
    private static final double MUD_MIN_NOISE = 0.15D;
    private static final int MUD_SCALE = 24;
    private static final long SALT_MUD = 0x434f4e4d5544L;

    private static final double GENTLE = 0.55D;
    private static final double GENTLE_SWING = 1.3D;
    private static final double FULLY_CUT_OUTSIDE = 0.35D;
    private static final int GENTLE_SCALE = 40;
    private static final double GENTLE_BLOCKS = 4D;
    private static final double BEACH_WIDTH = 5D;
    private static final int BEACH_SCALE = 14;
    private static final double BAR_CREST = 1.5D;
    private static final double BAR_CREST_PER_BLOCK = 0.3D;
    private static final double BAR_CREST_SWING = 0.4D;
    private static final double BAR_OVERGROWN = 0.7D;
    private static final long SALT_GENTLE = 0x434f4e47454eL;
    private static final long SALT_BEACH = 0x434f4e424541L;
    private static final long SALT_BAR_PATCHES = 0x434f4e424152L;

    private static final int BITE_SCALE = 5;
    private static final double MAX_BITE_PER_WIDTH = 0.35D;
    private static final double BARE_WIDTH = 0.6D;
    private static final double BARE_SWING = 2.4D;
    private static final double BUMP_SHARE = 0.4D;
    private static final double BUMP_REACH = 7D;
    private static final long SALT_BITES = 0x434f4e42495445L;
    private static final long SALT_BARE = 0x434f4e42415245L;
    private static final long SALT_BUMPS = 0x434f4e42554d50L;

    private static final int MIN_SWING_SCALE = 12;
    private static final int MAX_SWING_SCALE = 48;
    private static final double SWING_SCALE_PER_WIDTH = 4D;
    private static final int BED_SCALE = 9;
    private static final int RIM_SCALE = 7;
    private static final long SALT_WOBBLE = 0x434f4e574f42L;
    private static final long SALT_VARIETY = 0x434f4e564152L;
    private static final long SALT_RIM = 0x434f4e52494dL;
    private static final long SALT_BED = 0x434f4e424544L;

    private final long seed;

    ContourProfile(long seed) {
        this.seed = seed;
    }

    /**
     * @param inside how sharply the channel bends toward this column: 1 inside a sharp bend, -1 outside it, 0 along a straight
     * @param side   which bank the column is on, 1 or -1
     * @param head   the water level the column's nearest stretch has
     * @param level  that water level with its steps smoothed out along the channel
     */
    record Site(HydrologyTier tier, double halfWidth, double distance, double inside, double side, int head, double level, int x, int z) {
    }

    /** The land around a column: smoothed height and slope, and the exact natural height. */
    record Land(double height, double slope, double exact) {
    }

    /** Distance from the channel line to the water's edge on this column's side. */
    double edge(Site site, double smoothGround) {
        HydrologyTier.Contour contour = site.tier().form().contour();
        double above = smoothGround - site.head();
        double low = 1D - smoothStep(above / HIGH_GROUND);
        double perched = smoothStep((-above - PERCH_START) / PERCH_SPAN);
        double spread = 1D + (contour.spread() - 1D) * low * (1D - perched);
        double swing = 1D + contour.wobble() * ValueNoise.at(seed, SALT_WOBBLE, site.x(), site.z(), swingScale(site.tier()));
        double bend = 1D - barShare(site) + OUTER_SCOUR * Math.max(0D, -site.inside());
        double bites = brokenness(site) * (1D - barShare(site)) * ValueNoise.at(seed, SALT_BITES, site.x(), site.z(), BITE_SCALE);
        return Math.max(MIN_EDGE, site.halfWidth() * spread * swing * bend + bites);
    }

    /** Blocks the shoreline may jump here: the tier's roughness along rough stretches, 0 along calm ones, less where the channel is narrow. */
    private double brokenness(Site site) {
        double roughness = Math.min(site.tier().form().contour().roughness(), MAX_BITE_PER_WIDTH * site.halfWidth());
        return roughness == 0D ? 0D : roughness * RoughStretches.at(seed, site.x(), site.z());
    }

    /** Blocks of bare ground behind a broken shoreline, in patches. */
    double bareWidth(Site site) {
        double brokenness = brokenness(site);
        return brokenness == 0D ? 0D : brokenness * (BARE_WIDTH + BARE_SWING * ValueNoise.at(seed, SALT_BARE, site.x(), site.z(), BITE_SCALE));
    }

    /** Blocks of dry bar between the water and the bank behind it, 0 where this tier or bend has none. */
    double barWidth(Site site) {
        double width = BAR_INLAND * site.halfWidth() * barShare(site);
        return width < BAR_MIN_WIDTH ? 0D : width + BAR_EDGE_SWING * ValueNoise.at(seed, SALT_RIM, site.x(), site.z(), RIM_SCALE);
    }

    /** Whether a bar shows bare gravel this share of its width from the water; its landward half breaks up into the bank behind it. */
    boolean bareBar(Site site, double share) {
        double patch = (1D + ValueNoise.at(seed, SALT_BAR_PATCHES, site.x(), site.z(), BITE_SCALE)) / 2D;
        return share <= 1D - BAR_OVERGROWN * patch;
    }

    /** Height a bar gains toward its middle, so it is a low back of gravel with a dip behind it. */
    private double barCrest(Site site, double gap) {
        double width = barWidth(site);
        if (gap >= width) {
            return 0D;
        }
        double height = Math.min(BAR_CREST, BAR_CREST_PER_BLOCK * width) * (1D + BAR_CREST_SWING * ValueNoise.at(seed, SALT_BAR_PATCHES, site.z(), site.x(), RIM_SCALE));
        return height * Math.sin(Math.PI * gap / width);
    }

    /** 1 where the bank slides into the water, 0 where it ends in a step. Outer banks are cut steep, straights alternate. */
    private double gentleness(Site site) {
        double drawn = GENTLE + GENTLE_SWING * ValueNoise.at(seed, SALT_GENTLE, site.x(), site.z(), GENTLE_SCALE);
        return Math.clamp(drawn + Math.max(0D, site.inside()), 0D, 1D) * (1D - smoothStep(-site.inside() / FULLY_CUT_OUTSIDE));
    }

    /** Blocks of gravel along a gentle shore, in patches. */
    double beachWidth(Site site) {
        return BEACH_WIDTH * gentleness(site) * ValueNoise.at(seed, SALT_BEACH, site.x(), site.z(), BEACH_SCALE);
    }

    double rimWidth(Site site) {
        return RIM_WIDTH + RIM_SWING * ValueNoise.at(seed, SALT_RIM, site.z(), site.x(), RIM_SCALE);
    }

    /** Blocks of muddy shore, in patches where slow water lies in flat land. */
    double mudWidth(Site site, double slope) {
        double flat = 1D - smoothStep(slope / MUD_MAX_SLOPE);
        return MUD_WIDTH * flat * (ValueNoise.at(seed, SALT_MUD, site.x(), site.z(), MUD_SCALE) - MUD_MIN_NOISE);
    }

    /** The ground this channel wants {@code gap} blocks outside its water, never above the natural ground. */
    double bank(Site site, double gap, Land land, double floodplain, double reach) {
        double inner = Math.max(0D, site.inside());
        double outer = Math.max(0D, -site.inside());
        double variety = ValueNoise.at(seed, SALT_VARIETY, site.x(), site.z(), swingScale(site.tier()));
        double foot = Math.max(0D, FOOT - FOOT_LOST_INSIDE * inner + FOOT_GAINED_OUTSIDE * outer + FOOT_VARIETY * variety) * (1D - gentleness(site))
                + barCrest(site, gap);
        double rise = Math.clamp(RISE_PER_SLOPE * land.slope(), MIN_RISE, MAX_RISE) * (1D - RISE_LOST_INSIDE * inner + RISE_GAINED_OUTSIDE * outer)
                * (1D + RISE_VARIETY * variety);
        double toe = (TOE + TOE_PER_WIDTH * site.halfWidth()) * (1D + inner) / (1D + outer);
        double pastPlain = Math.max(0D, gap - floodplain);
        double level = site.head() + (site.level() - site.head()) * smoothStep(gap / LEVEL_BLEND);
        double valley = level + foot + PLAIN_RISE * Math.min(gap, floodplain) + rise * pastPlain * pastPlain / (pastPlain + toe) + bumps(site, gap);
        double shoulder = SHOULDER * smoothStep(gap / SHOULDER_BLEND);
        double shaped = Math.max(softMin(valley, land.exact(), shoulder), Math.min(land.exact(), site.head()));
        double kept = 1D - smoothStep((gap / Math.max(1D, reach) - FULL_CUT_SHARE) / (1D - FULL_CUT_SHARE));
        return land.exact() + kept * (shaped - land.exact());
    }

    /** Uneven ground right behind a broken shoreline, gone {@link #BUMP_REACH} blocks from the water. */
    private double bumps(Site site, double gap) {
        double brokenness = gap >= BUMP_REACH ? 0D : brokenness(site);
        return brokenness == 0D ? 0D : BUMP_SHARE * brokenness * (1D - smoothStep(gap / BUMP_REACH))
                * ValueNoise.at(seed, SALT_BUMPS, site.x(), site.z(), BITE_SCALE);
    }

    /**
     * The lowest ground this channel accepts {@code gap} blocks outside its water. Beside the water it holds the water back, and ground
     * a little below the water is filled up to it across the whole bank, so low land beside a river is a meadow and not a dry trench.
     */
    double hold(Site site, double gap, Land land, double reach) {
        double levee = site.head() - HOLD_FALL * Math.max(0D, gap - HOLD_REACH);
        double rise = MEADOW_RISE * (1D - gentleness(site) * (1D - smoothStep(gap / GENTLE_BLOCKS)));
        double drop = site.level() + rise - land.exact();
        if (drop <= 0D) {
            return levee;
        }
        double filled = (1D - smoothStep((drop - FILLED_DROP) / FILLED_DROP_FADE)) * (1D - smoothStep(gap / Math.max(1D, reach) * 2D - 1D))
                * (1D - smoothStep(land.slope() / FILLED_MAX_SLOPE));
        return Math.max(levee, land.exact() + filled * drop);
    }

    /** Blocks of bed under the water, for tiers with a contour edge or a shallow bed. */
    int bedCut(HydrologyTier tier, double depth, double across, int x, int z) {
        HydrologyTier.Bed bed = tier.form().bed();
        double u = Math.clamp(across, 0D, 1D);
        double shape = bed.shape() == IrisBedShape.SHALLOW ? 1D - smoothStep(u) : 1D - u * u;
        double cut = depth * shape + bed.noise() * ValueNoise.at(seed, SALT_BED, x, z, BED_SCALE);
        return (int) Math.max(1L, Math.round(cut));
    }

    /** The bowl cut of a LINE tier with the tier's extra bed noise on top. */
    int roughen(HydrologyTier tier, int cut, int x, int z) {
        float strength = tier.form().bed().noise();
        if (strength == 0f) {
            return cut;
        }
        return (int) Math.max(1L, Math.round(cut + strength * ValueNoise.at(seed, SALT_BED, x, z, BED_SCALE)));
    }

    /** The smaller of two values with the corner between them rounded over {@code blend}. */
    static double softMin(double a, double b, double blend) {
        double closeness = blend <= 0D ? 0D : Math.max(0D, blend - Math.abs(a - b)) / blend;
        return Math.min(a, b) - closeness * closeness * blend / 4D;
    }

    private static double barShare(Site site) {
        HydrologyTier.Bars bars = site.tier().form().bars();
        if (!bars.enabled() || site.halfWidth() < bars.minHalfWidth()) {
            return 0D;
        }
        return bars.reach() * smoothStep((site.inside() - BAR_MIN_INSIDE) / (1D - BAR_MIN_INSIDE));
    }

    private static int swingScale(HydrologyTier tier) {
        return (int) Math.clamp(Math.round(SWING_SCALE_PER_WIDTH * tier.maxHalfWidth()), MIN_SWING_SCALE, MAX_SWING_SCALE);
    }

    private static double smoothStep(double u) {
        double x = Math.clamp(u, 0D, 1D);
        return x * x * (3D - 2D * x);
    }
}
