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
    private static final double OPEN_WATER = 0.5D;
    private static final int OPEN_WATER_DEPTH = 2;
    /** Columns this close to a line touch side to side all along it, whichever way it runs. */
    private static final double UNBROKEN = 0.75D;
    /** Soil thinner than this has washed off the rock beside a fall. */
    private static final double BARE_ABOVE_ROCK = 1.2D;

    private final long seed;
    private final int maxFill;
    private final int seaLevel;
    private final ReachGeometry.Lookup brinks;
    private final ContourProfile profile;
    private final SmoothGround smooth;
    private final RiverRocks rocks;
    private final RoughFalls falls;

    ContourBanks(HydrologySettings settings, ReachGeometry.Lookup brinks, ContourProfile profile, SmoothGround smooth) {
        this.seed = settings.seed();
        this.rocks = new RiverRocks(seed);
        this.falls = new RoughFalls(seed, settings.seaLevel(), this);
        this.maxFill = settings.deformation().maxFill();
        this.seaLevel = settings.seaLevel();
        this.brinks = brinks;
        this.profile = profile;
        this.smooth = smooth;
    }

    enum Cover {
        BANK,
        BAR,
        SHORE,
        ROCK,
        OVERGROWN_ROCK
    }

    /** The surface of a rock standing in this water, or {@link RiverRocks#NONE}. In the middle of any channel rocks stay under water. */
    double rockInWater(ReachCursor.Choice water, ReachCursor.Waters waters) {
        double top = rocks.top(site(water), gap(water));
        if (top == RiverRocks.NONE) {
            return top;
        }
        for (int index = 0; index < waters.size(); index++) {
            ReachCursor.Choice crossed = waters.get(index);
            if (crossed.reach.tier().form().contoured() && (across(crossed) < OPEN_WATER || midstream(crossed))) {
                top = Math.min(top, brinks.head(crossed) - OPEN_WATER_DEPTH);
            }
        }
        return top;
    }

    /** Whether the column lies in the middle of the channel or of a side arm. It is always water, whatever stands or runs beside it, so no channel breaks off. */
    boolean midstream(ReachCursor.Choice water) {
        return (braided(water) ? spot(water).midstream() : water.distance) <= UNBROKEN;
    }

    private BraidedWater.Spot spot(ReachCursor.Choice water) {
        if (water.spot == null) {
            water.spot = brinks.braids(water.reach).spot(water);
        }
        return water.spot;
    }

    private static boolean anyContoured(ReachCursor.Waters waters) {
        for (int index = 0; index < waters.size(); index++) {
            if (waters.get(index).reach.tier().form().contoured()) {
                return true;
            }
        }
        return false;
    }

    /** Leaves the cursor only the channels whose water covers its column. */
    void keepWet(ReachCursor cursor) {
        if (!anyContoured(cursor.waters)) {
            return;
        }
        double join = cursor.waters.size() > 1 ? join(cursor.waters) : 0D;
        cursor.keepWet(water -> !water.reach.tier().form().contoured() || midstream(water)
                || gap(water) <= join && !walledOff(water, cursor.waters));
    }

    boolean anyMidstream(ReachCursor.Waters waters) {
        for (int index = 0; index < waters.size(); index++) {
            if (waters.get(index).reach.tier().form().contoured() && midstream(waters.get(index))) {
                return true;
            }
        }
        return false;
    }

    /** The part of a rough fall at this water column, or null. Where two channels meet, falls keep their plain shape. */
    RoughFalls.Spot fall(ReachCursor.Choice water, ReachCursor.Waters waters) {
        return waters.size() > 1 ? null : falls.inWater(water);
    }

    private Shaped besideFall(Shaped shaped) {
        double rock = falls.beside(shaped.nearest(), shaped.gap());
        if (rock <= shaped.ground() - BARE_ABOVE_ROCK) {
            return shaped;
        }
        ContourProfile.Site site = site(shaped.nearest());
        return new Shaped(Math.max(rock, shaped.ground()), shaped.nearest(), shaped.gap(),
                rocks.overgrown(site, shaped.gap()) ? Cover.OVERGROWN_ROCK : Cover.ROCK, shaped.pastValleyFloor());
    }

    /**
     * The shaped ground of a dry column, the reach whose water lies nearest, the blocks to that water and the blocks past the edge
     * of the closest flat valley floor: zero or less on a floor, infinite with no valley near.
     */
    record Shaped(double ground, ReachCursor.Choice nearest, double gap, Cover cover, double pastValleyFloor) {
    }

    /** Blocks from the column to the water's edge, below zero inside the water. */
    double gap(ReachCursor.Choice water) {
        return braided(water) ? spot(water).waterGap() : water.distance - edge(water);
    }

    /** Blocks from the channel line to the shoreline of a channel without a bed of its own. */
    private double edge(ReachCursor.Choice water) {
        if (Double.isNaN(water.edge)) {
            ContourProfile.Site site = site(water);
            water.edge = profile.edge(site, smooth.height(site.x(), site.z()));
        }
        return water.edge;
    }

    /** Blocks from the column to the channel's own ground: its dry bed where it has one, else its water. */
    private double channelGap(ReachCursor.Choice water) {
        return braided(water) ? spot(water).bedGap() : gap(water);
    }

    private static boolean braided(ReachCursor.Choice water) {
        return water.reach.tier().form().hasRiverbed();
    }

    /** Depth of the water at its middle. In a wide bed it follows the width of the water, not of the bed. */
    double depth(ReachCursor.Choice water) {
        if (!braided(water)) {
            return water.depth();
        }
        BraidedWater.Spot spot = spot(water);
        return water.reach.tier().depth((float) (spot.halfWidth() * spot.deep()));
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
        if (braided(water)) {
            return spot(water).across();
        }
        double ratio = water.distance / edge(water);
        float asymmetry = water.reach.tier().form().bendAsymmetry();
        return asymmetry == 0f ? ratio : Bends.thalwegRatio(ratio, site(water).inside(), asymmetry);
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

    Shaped shape(ReachCursor.Waters banks, ReachCursor.Waters valleyStretches, double exact) {
        ReachCursor.Choice bed = lowestBed(banks);
        return openToSea(besideFall(bed == null ? bank(banks, valleyStretches, exact) : dryBed(bed, banks, exact)), exact);
    }

    /** Land under the sea stays there beside a channel at sea level, or its bank would close the channel off from the sea it runs into. */
    private Shaped openToSea(Shaped shaped, double exact) {
        boolean buriesSea = Math.round(exact) < seaLevel && shaped.ground() > exact && brinks.head(shaped.nearest()) <= seaLevel;
        return buriesSea ? new Shaped(exact, shaped.nearest(), shaped.gap(), shaped.cover(), shaped.pastValleyFloor()) : shaped;
    }

    /** The lowest channel whose dry bed covers the column, or null outside every bed. */
    private ReachCursor.Choice lowestBed(ReachCursor.Waters banks) {
        ReachCursor.Choice lowest = null;
        for (int index = 0; index < banks.size(); index++) {
            ReachCursor.Choice channel = banks.get(index);
            if (braided(channel) && channelGap(channel) <= 0D && (lowest == null || brinks.head(channel) < brinks.head(lowest))) {
                lowest = channel;
            }
        }
        return lowest;
    }

    private Shaped dryBed(ReachCursor.Choice bed, ReachCursor.Waters banks, double exact) {
        BraidedWater water = brinks.braids(bed.reach);
        double gap = Math.max(0D, water.spot(bed).waterGap());
        double ground = brinks.head(bed) + water.barHeight(bed);
        for (int index = 0; index < banks.size(); index++) {
            ReachCursor.Choice other = banks.get(index);
            if (other != bed && gap(other) <= ContourProfile.HOLD_REACH) {
                ground = Math.max(ground, brinks.head(other));
                gap = Math.min(gap, Math.max(0D, gap(other)));
            }
        }
        ContourProfile.Site site = site(bed);
        double rock = rocks.top(site, gap);
        double pastValleyFloor = bed.reach.tier().form().hasValley() ? 0D : Double.POSITIVE_INFINITY;
        if (rock > ground) {
            return new Shaped(rock, bed, gap, rocks.overgrown(site, gap) ? Cover.OVERGROWN_ROCK : Cover.ROCK, pastValleyFloor);
        }
        return new Shaped(Math.min(ground, exact + maxFill), bed, gap, water.overgrown(bed) ? Cover.BANK : Cover.BAR, pastValleyFloor);
    }

    private Shaped bank(ReachCursor.Waters banks, ReachCursor.Waters valleyStretches, double exact) {
        ReachCursor.Choice nearest = null;
        double nearestGap = Double.POSITIVE_INFINITY;
        Heights heights = new Heights(exact);
        ContourProfile.Land land = land(banks.get(0), exact);
        for (int index = 0; index < banks.size(); index++) {
            ReachCursor.Choice bank = banks.get(index);
            Side side = side(bank, braided(bank) ? bank.distance - channelGap(bank) : edge(bank), land);
            heights.add(side, land);
            if (side.gap() < nearestGap) {
                nearestGap = side.gap();
                nearest = bank;
            }
        }
        for (int index = 0; index < valleyStretches.size(); index++) {
            ReachCursor.Choice stretch = valleyStretches.get(index);
            heights.add(side(stretch, stretchEdge(stretch), land), land);
        }
        double ground = heights.ground();
        ContourProfile.Site site = site(nearest);
        double rock = rocks.top(site, nearestGap);
        if (rock > ground) {
            return new Shaped(rock, nearest, nearestGap, rocks.overgrown(site, nearestGap) ? Cover.OVERGROWN_ROCK : Cover.ROCK,
                    heights.pastValleyFloor);
        }
        boolean scree = rock != RiverRocks.NONE && rocks.scree(site, ground - rock);
        return new Shaped(ground, nearest, nearestGap, scree ? Cover.BAR : cover(site, nearestGap, ground, land.slope()),
                heights.pastValleyFloor);
    }

    private ContourProfile.Land land(ReachCursor.Choice column, double exact) {
        int x = (int) column.x;
        int z = (int) column.z;
        return new ContourProfile.Land(smooth.height(x, z), smooth.slope(x, z), exact);
    }

    /** One channel as seen from a dry column: the blocks to its water, its flat floor and how far it shapes the land. */
    private record Side(ContourProfile.Site site, double gap, double floodplain, double reach) {
        boolean hasValley() {
            return site.tier().form().hasValley();
        }
    }

    /** A stretch is measured to its own part of the bed: the water nearest to the column may belong to another arm, at another level. */
    private double stretchEdge(ReachCursor.Choice stretch) {
        return braided(stretch) ? brinks.braids(stretch.reach).bedHalfWidth(stretch) : edge(stretch);
    }

    private Side side(ReachCursor.Choice bank, double edge, ContourProfile.Land land) {
        ContourProfile.Site site = site(bank);
        HydrologyTier tier = bank.reach.tier();
        double gap = Math.max(0D, bank.distance - edge);
        double width = tier.form().hasValley() ? brinks.trend(bank.reach).valleyWidth(bank) : site.halfWidth();
        double reach = tier.bankReach((float) width) - (edge - width);
        if (tier.form().hasValley()) {
            return new Side(site, gap, profile.valleyPlain(site, land, width), profile.valleyReach(site, land, reach));
        }
        return new Side(site, gap, Math.max(0D, Floodplain.width(seed, tier.form(), site.inside(), site.x(), site.z())), reach);
    }

    /** What the channels around a dry column want of its ground: the deepest cut any of them makes, and what holds their water. */
    private final class Heights {
        private final double exact;
        private double lowest;
        private double held = Double.NEGATIVE_INFINITY;
        private double raised = Double.NEGATIVE_INFINITY;
        private double lowestValley = Double.POSITIVE_INFINITY;
        private double pastValleyFloor = Double.POSITIVE_INFINITY;

        private Heights(double exact) {
            this.exact = exact;
            this.lowest = exact;
        }

        private void add(Side side, ContourProfile.Land land) {
            double sides = profile.valley(side.site(), side.gap(), land, side.floodplain());
            lowest = Math.min(lowest, profile.bank(side.site(), side.gap(), land, sides, side.reach()));
            if (!side.hasValley()) {
                held = Math.max(held, profile.hold(side.site(), side.gap(), land, side.reach()));
                return;
            }
            pastValleyFloor = Math.min(pastValleyFloor, side.gap() - side.floodplain());
            held = Math.max(held, profile.valleyLevee(side.site(), side.gap()));
            raised = Math.max(raised, profile.raisedBank(side.site(), side.gap(), land, side.floodplain(), side.reach()));
            lowestValley = Math.min(lowestValley, sides);
        }

        private double ground() {
            double water = Math.max(held, Math.min(raised, lowestValley));
            return Math.max(lowest, Math.min(water, exact + maxFill));
        }
    }

    private Cover cover(ContourProfile.Site site, double gap, double ground, double slope) {
        double bar = profile.barWidth(site);
        if (bar > 0D && ground <= site.head() + MAX_BAR_RISE) {
            if (profile.bareBar(site, gap / bar)) {
                return Cover.BAR;
            }
            if (gap > bar && gap <= bar + profile.rimWidth(site)) {
                return Cover.SHORE;
            }
        }
        if (gap <= profile.beachWidth(site)) {
            return Cover.BAR;
        }
        return gap <= Math.max(profile.mudWidth(site, slope), profile.bareWidth(site)) ? Cover.SHORE : Cover.BANK;
    }

    private ContourProfile.Site site(ReachCursor.Choice water) {
        if (water.site == null) {
            water.site = locate(water);
        }
        return water.site;
    }

    private ContourProfile.Site locate(ReachCursor.Choice water) {
        ReachTrend trend = brinks.trend(water.reach);
        return new ContourProfile.Site(water.reach.tier(), water.halfWidth(), water.distance, trend.inside(water), trend.side(water), brinks.head(water),
                trend.level(water), water.reach.tier().form().hasValley() ? trend.fall(water) : 0D, (int) water.x, (int) water.z);
    }
}
