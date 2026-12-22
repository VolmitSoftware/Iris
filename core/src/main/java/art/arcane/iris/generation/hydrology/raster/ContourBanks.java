package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;

/** The columns of one chunk beside contour channels: which hold water, and what the dry ground beside them becomes. */
final class ContourBanks {
    static final float LEVEE_WIDTH = 3f;
    private static final int WALL_DROP = 2;
    private static final double MOUTH_PER_WIDTH = 2D;
    private static final double JOIN_PER_WIDTH = 2D;
    private static final double JOIN_MAX = 10D;
    private static final double MAX_BAR_RISE = 2D;

    private final long seed;
    private final int maxFill;
    private final ReachGeometry.Lookup brinks;
    private final ContourProfile profile;
    private final SmoothGround smooth;

    ContourBanks(HydrologySettings settings, ReachGeometry.Lookup brinks, ContourProfile profile, SmoothGround smooth) {
        this.seed = settings.seed();
        this.maxFill = settings.deformation().maxFill();
        this.brinks = brinks;
        this.profile = profile;
        this.smooth = smooth;
    }

    enum Cover {
        BANK,
        BAR,
        SHORE
    }

    /** The shaped ground of a dry column, the reach whose water lies nearest and the blocks to that water. */
    record Shaped(double ground, ReachCursor.Choice nearest, double gap, Cover cover) {
    }

    /** Blocks from the column to the water's edge, below zero inside the water. */
    double gap(ReachCursor.Choice water) {
        ContourProfile.Site site = site(water);
        return water.distance - profile.edge(site, smooth.height(site.x(), site.z()));
    }

    /**
     * Whether a clearly lower channel runs so close that this water would stand as a wall beside it. The column then stays dry ground, except
     * where this channel ends and does fall into the lower one.
     */
    boolean walledOff(ReachCursor.Choice water, ReachCursor.Waters waters) {
        if (waters.size() < 2 || brinks.trend(water.reach).toEnd(water) <= MOUTH_PER_WIDTH * water.halfWidth() + LEVEE_WIDTH) {
            return false;
        }
        int head = brinks.head(water);
        for (int index = 0; index < waters.size(); index++) {
            ReachCursor.Choice other = waters.get(index);
            if (other != water && other.reach.tier().form().contoured() && head - brinks.head(other) >= WALL_DROP && gap(other) <= LEVEE_WIDTH) {
                return true;
            }
        }
        return false;
    }

    /** Position across the water: 0 on the channel line, 1 at the shoreline. */
    double across(ReachCursor.Choice water) {
        ContourProfile.Site site = site(water);
        double ratio = water.distance / profile.edge(site, smooth.height(site.x(), site.z()));
        float asymmetry = water.reach.tier().form().bendAsymmetry();
        return asymmetry == 0f ? ratio : Bends.thalwegRatio(ratio, site.inside(), asymmetry);
    }

    /** Blocks of water that fill the sharp corner where two channels of one level meet at an angle. */
    double join(ReachCursor.Waters waters) {
        double widest = 0D;
        for (int first = 0; first < waters.size(); first++) {
            for (int second = first + 1; second < waters.size(); second++) {
                widest = Math.max(widest, join(waters.get(first), waters.get(second)));
            }
        }
        return widest;
    }

    private double join(ReachCursor.Choice one, ReachCursor.Choice two) {
        if (!one.reach.tier().form().contoured() || !two.reach.tier().form().contoured() || brinks.head(one) != brinks.head(two)) {
            return 0D;
        }
        double blend = Math.min(JOIN_MAX, JOIN_PER_WIDTH * Math.min(one.halfWidth(), two.halfWidth())) * opposite(one, two);
        double near = gap(one);
        double far = gap(two);
        return Math.min(near, far) - ContourProfile.softMin(near, far, blend);
    }

    /** 0 where both channels lie the same way from the column, as one running into the next, up to 1 where the column lies between them. */
    private static double opposite(ReachCursor.Choice one, ReachCursor.Choice two) {
        double lengths = one.distance * two.distance;
        if (lengths <= 0D) {
            return 0D;
        }
        double dot = (one.lineX() - one.x) * (two.lineX() - two.x) + (one.lineZ() - one.z) * (two.lineZ() - two.z);
        return Math.clamp((1D - dot / lengths) / 2D, 0D, 1D);
    }

    Shaped shape(ReachCursor.Waters banks, double exact) {
        ReachCursor.Choice nearest = null;
        double nearestGap = Double.POSITIVE_INFINITY;
        double lowest = exact;
        double held = Double.NEGATIVE_INFINITY;
        ContourProfile.Land land = null;
        for (int index = 0; index < banks.size(); index++) {
            ReachCursor.Choice bank = banks.get(index);
            ContourProfile.Site site = site(bank);
            if (land == null) {
                land = new ContourProfile.Land(smooth.height(site.x(), site.z()), smooth.slope(site.x(), site.z()), exact);
            }
            HydrologyTier tier = bank.reach.tier();
            double edge = profile.edge(site, land.height());
            double gap = Math.max(0D, bank.distance - edge);
            double reach = tier.bankReach((float) site.halfWidth()) - (edge - site.halfWidth());
            double floodplain = Math.max(0D, Floodplain.width(seed, tier.form(), site.inside(), site.x(), site.z()));
            lowest = Math.min(lowest, profile.bank(site, gap, land, floodplain, reach));
            held = Math.max(held, ContourProfile.hold(site, gap, land, reach));
            if (gap < nearestGap) {
                nearestGap = gap;
                nearest = bank;
            }
        }
        double ground = Math.max(lowest, Math.min(held, exact + maxFill));
        return new Shaped(ground, nearest, nearestGap, cover(site(nearest), nearestGap, ground, land.slope()));
    }

    private Cover cover(ContourProfile.Site site, double gap, double ground, double slope) {
        double bar = profile.barWidth(site);
        if (bar > 0D && ground <= site.head() + MAX_BAR_RISE) {
            if (gap <= bar) {
                return Cover.BAR;
            }
            if (gap <= bar + profile.rimWidth(site)) {
                return Cover.SHORE;
            }
        }
        return gap <= profile.mudWidth(site, slope) ? Cover.SHORE : Cover.BANK;
    }

    private ContourProfile.Site site(ReachCursor.Choice water) {
        ReachTrend trend = brinks.trend(water.reach);
        return new ContourProfile.Site(water.reach.tier(), water.halfWidth(), water.distance, trend.inside(water), brinks.head(water), trend.level(water),
                (int) water.x, (int) water.z);
    }
}
