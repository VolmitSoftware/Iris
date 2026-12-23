package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisBedShape;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;

import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;

final class RasterComposer {
    private static final int CHUNK = 16;
    private static final int GRID = CHUNK + 2;
    private static final int CELLS = GRID * GRID;
    private static final int[] SIDES = {1, -1, GRID, -GRID};
    private static final int SAMPLED_HALO = RiffleProfile.RADIUS + 1 + RoughFalls.SLAB_REACH;
    private static final int SHORE_WIDTH = 2;
    /** A lifted corner can make the column after it a corner too, but no further than the middle of a channel is wide. */
    private static final int LIFT_ROUNDS = 4;
    private static final double MAX_CONE_SLOPE = 2D;
    private static final double CONE_EXPONENT = 0.8D;
    private static final double ROUNDING = 1e-6D;
    private static final int SLOPE_REACH = 2;
    private static final int RAY_STEP = 4;
    private static final int FLOODPLAIN_RISE = 1;
    private static final double PLAIN_RISE_BLOCKS = 2D;
    private static final int VALLEY_CAVE_ROOF_BLOCKS = 3;

    private final HydrologySettings settings;
    private final ChunkFeatures features;
    private final ChannelFluids channelFluids;
    private final int originX;
    private final int originZ;
    private final double[] exact = new double[CELLS];
    private final int[] natural = new int[CELLS];
    private final int[] terrain = new int[CELLS];
    private double[] shaped;
    /** Blocks past the edge of a flat valley floor, zero or less on one. */
    private final double[] pastValleyFloor = new double[CELLS];
    private final boolean[] rock = new boolean[CELLS];
    /** Columns of a rough fall. Their heights fit together, so later passes leave them alone. */
    private final boolean[] keptShape = new boolean[CELLS];
    /** Columns in the middle of a channel. Drying one of them would break the channel off. */
    private final boolean[] midstream = new boolean[CELLS];
    private final int[] head = new int[CELLS];
    private final WaterRole[] role = new WaterRole[CELLS];
    private final long[] feature = new long[CELLS];
    private final HydrologyTier[] tier = new HydrologyTier[CELLS];
    private final String[] fluid = new String[CELLS];
    private final int[] pond = new int[CELLS];
    private final double[] distance = new double[CELLS];
    private final long[] nearFeature = new long[CELLS];
    private final HydrologyTier[] nearTier = new HydrologyTier[CELLS];
    private final ReachGeometry.Lookup brinks;
    private final ReachCursor cursor;
    private final ReachCursor.Choice other = new ReachCursor.Choice();
    private final ContourProfile contour;
    private final boolean cleanShores;
    private final Map<Long, String> reachFluids = new HashMap<>();
    private NaturalHeights naturalHeight;
    private ContourBanks contourBanks;

    RasterComposer(HydrologySettings settings, ChunkFeatures features, ChannelFluids channelFluids, int chunkX, int chunkZ) {
        this.settings = settings;
        this.features = features;
        this.channelFluids = channelFluids;
        this.brinks = features.brinks();
        this.cursor = new ReachCursor(brinks);
        this.contour = new ContourProfile(settings.seed());
        this.cleanShores = settings.tiers().stream().anyMatch(tier -> tier.form().cleanShores());
        this.originX = chunkX * CHUNK - 1;
        this.originZ = chunkZ * CHUNK - 1;
        Arrays.fill(head, Integer.MIN_VALUE);
        Arrays.fill(role, WaterRole.NONE);
        Arrays.fill(pond, -1);
        Arrays.fill(distance, Double.POSITIVE_INFINITY);
        Arrays.fill(pastValleyFloor, Double.POSITIVE_INFINITY);
    }

    ChunkWaterRaster compose(NaturalHeights naturalHeight) {
        this.naturalHeight = naturalHeight;
        this.contourBanks = new ContourBanks(settings, brinks, contour, new SmoothGround(naturalHeight, originX - SAMPLED_HALO, originZ - SAMPLED_HALO,
                GRID + 2 * SAMPLED_HALO));
        for (int cell = 0; cell < CELLS; cell++) {
            if (!corner(cell)) {
                exact[cell] = naturalHeight.height(originX + cell % GRID, originZ + cell / GRID);
                natural[cell] = (int) Math.round(exact[cell]);
                terrain[cell] = natural[cell];
            }
        }
        for (int cell = 0; cell < CELLS; cell++) {
            if (!corner(cell)) {
                column(cell);
            }
        }
        floodSlivers();
        styleSeams();
        gradeRiffles();
        raiseDams();
        liftMidstreamCorners();
        bermEdges();
        sillInnerCorners();
        dryLoneColumns();
        measureLakeShores();
        nameShores();
        return pack();
    }

    private void column(int cell) {
        int x = originX + cell % GRID;
        int z = originZ + cell / GRID;
        int ground = natural[cell];
        int lake = features.lakeAt(x, z, ground);
        int pondIndex = lake >= 0 ? -1 : features.pondAt(x, z);
        boolean shore = interior(cell) && lake < 0 && pondIndex < 0;
        features.segments().nearest(x, z, shore ? ReachSegments.Scope.SHORE : ReachSegments.Scope.CHANNEL, cursor);
        keepWetWaters();
        midstream[cell] = contourBanks.anyMidstream(cursor.waters);
        double variation = BedProfile.variation(settings.seed(), x, z);
        if (lake >= 0) {
            Pond water = features.lake(lake);
            standing(cell, water, trench(x, z, ground, WaterHeads.standing(water.level(), settings.seaLevel()), ground, variation, BedProfile.detail(settings.seed(), x, z)));
            return;
        }
        if (pondIndex >= 0) {
            Pond water = features.pond(pondIndex);
            pond[cell] = pondIndex;
            double detail = BedProfile.detail(settings.seed(), x, z);
            int floor = interior(cell) ? pondFloor(pondIndex, WaterHeads.standing(water.level(), settings.seaLevel()), x, z, ground, variation, detail) : ground;
            standing(cell, water, trench(x, z, floor, WaterHeads.standing(water.level(), settings.seaLevel()), ground, variation, detail));
            return;
        }
        if (cursor.channel.reach != null) {
            channel(cell, x, z, ground, variation);
        } else if (interior(cell)) {
            dry(cell, x, z, ground, variation);
        }
    }

    private void standing(int cell, Pond water, int floor) {
        head[cell] = WaterHeads.standing(water.level(), settings.seaLevel());
        terrain[cell] = Math.min(floor, head[cell] - 1);
        role[cell] = WaterRole.POND;
        feature[cell] = water.id();
        fluid[cell] = water.fluid();
    }

    private int trench(int x, int z, int floor, int level, int ground, double variation, double detail) {
        ReachCursor.Choice hit = cursor.channel;
        if (hit.reach == null) {
            return floor;
        }
        int ownerHead = brinks.head(hit);
        return Math.min(floor, deepestBed(x, z, ownerHead, Math.min(level, ownerHead), ground, variation, detail));
    }

    private void channel(int cell, int x, int z, int ground, double variation) {
        ReachCursor.Choice hit = cursor.channel;
        Reach reach = hit.reach;
        int point = brinks.point(hit);
        head[cell] = brinks.head(hit);
        terrain[cell] = deepestBed(x, z, head[cell], head[cell], ground, variation, BedProfile.detail(settings.seed(), x, z));
        role[cell] = role(reach.style()[point]);
        feature[cell] = reach.id();
        tier[cell] = reach.tier();
        fluid[cell] = role[cell] == WaterRole.MOUTH || role[cell] == WaterRole.INLET ? HydrologyCaveCell.SEA_FLUID : reachFluid(reach);
        RoughFalls.Spot fall = contourBanks.fall(hit, cursor.waters);
        if (fall != null) {
            fall(cell, fall);
        } else if (role[cell] == WaterRole.CHANNEL) {
            rockInChannel(cell, hit);
        }
    }

    private void fall(int cell, RoughFalls.Spot spot) {
        head[cell] = spot.head();
        switch (spot.kind()) {
            case ROCK -> {
                rock[cell] = true;
                keptShape[cell] = true;
                terrain[cell] = spot.ground();
                dryRock(cell);
            }
            case LEDGE -> {
                rock[cell] = true;
                keptShape[cell] = true;
                terrain[cell] = spot.ground();
                role[cell] = WaterRole.WATERFALL;
            }
            case POOL -> {
                terrain[cell] = Math.min(terrain[cell], spot.ground() - 1);
                role[cell] = WaterRole.CHANNEL;
            }
        }
    }

    private void dryRock(int cell) {
        head[cell] = Integer.MIN_VALUE;
        fluid[cell] = null;
        distance[cell] = 1D;
        mark(cell, WaterRole.SILL, feature[cell], tier[cell]);
    }

    private void rockInChannel(int cell, ReachCursor.Choice water) {
        double top = rockTop(water);
        if (top <= terrain[cell]) {
            return;
        }
        rock[cell] = true;
        terrain[cell] = (int) Math.round(top);
        if (terrain[cell] >= head[cell]) {
            dryRock(cell);
        }
    }

    private double rockTop(ReachCursor.Choice water) {
        return water.reach.tier().form().hasRocks() ? contourBanks.rockInWater(water, cursor.waters) : RiverRocks.NONE;
    }

    private void keepWetWaters() {
        if (!ContourBanks.anyContoured(cursor.waters)) {
            return;
        }
        double join = cursor.waters.size() > 1 ? contourBanks.join(cursor.waters) : 0D;
        cursor.keepWet(water -> !water.reach.tier().form().contoured()
                || contourBanks.midstream(water)
                || contourBanks.gap(water) <= join && !contourBanks.walledOff(water, cursor.waters));
    }

    private String reachFluid(Reach reach) {
        return reachFluids.computeIfAbsent(reach.id(), id -> channelFluids.reachFluid(reach));
    }

    private int deepestBed(int x, int z, int ownerHead, int surface, int ground, double variation, double detail) {
        ReachCursor.Waters waters = cursor.waters;
        int deepest = Integer.MAX_VALUE;
        for (int entry = 0; entry < waters.size(); entry++) {
            ReachCursor.Choice water = waters.get(entry);
            if (brinks.head(water) == ownerHead) {
                deepest = Math.min(deepest, bed(water, x, z, surface, ground, variation, detail, ratio(water, x, z)));
            }
        }
        return deepest;
    }

    private double ratio(ReachCursor.Choice hit, int x, int z) {
        if (hit.reach.tier().form().contoured()) {
            return contourBanks.across(hit);
        }
        double width = hit.halfWidth();
        double ratio = width > 0D ? hit.distance / width : 0D;
        float asymmetry = hit.reach.tier().form().bendAsymmetry();
        if (asymmetry == 0f) {
            return ratio;
        }
        return Bends.thalwegRatio(ratio, Bends.inside(hit, x, z), asymmetry);
    }

    private int bed(ReachCursor.Choice hit, int x, int z, int surface, int ground, double variation, double detail, double ratio) {
        HydrologyTier hitTier = hit.reach.tier();
        long cut = hitTier.form().contoured() || hitTier.form().bed().shape() == IrisBedShape.SHALLOW
                ? contour.bedCut(hitTier, contourBanks.depth(hit), ratio, x, z)
                : contour.roughen(hitTier, BedProfile.channelDepth(hit.depth(), ratio, variation, detail), x, z);
        return (int) Math.min(ground, surface - cut);
    }

    private void dry(int cell, int x, int z, int ground, double variation) {
        int nearPond = -1;
        double pondEdge = Double.POSITIVE_INFINITY;
        for (int index = 0; index < features.ponds(); index++) {
            double edge = features.pondShoreDistance(index, x, z);
            if (edge < pondEdge || edge == pondEdge && nearPond >= 0 && features.pond(index).id() < features.pond(nearPond).id()) {
                pondEdge = edge;
                nearPond = index;
            }
        }
        int cut = ground;
        double exactCut = Double.NaN;
        int raise = Integer.MIN_VALUE;
        double bankEdge = Double.POSITIVE_INFINITY;
        boolean tidal = cursor.bank.reach != null && cursor.bank.reach.style()[0] == ReachStyle.TIDAL;
        ContourBanks.Shaped contourGround = tidal || cursor.contourBanks.isEmpty() ? null : contourBanks.shape(cursor.contourBanks, cursor.valleyStretches, exact[cell]);
        ReachCursor.Choice bank = contourGround == null ? cursor.bank : contourGround.nearest();
        if (contourGround != null) {
            pastValleyFloor[cell] = contourGround.pastValleyFloor();
            bankEdge = contourGround.gap();
            rock[cell] = contourGround.cover() == ContourBanks.Cover.ROCK || contourGround.cover() == ContourBanks.Cover.OVERGROWN_ROCK;
            int shapedGround = (int) Math.round(contourGround.ground());
            if (shapedGround > ground) {
                raise = shapedGround;
            } else {
                cut = shapedGround;
                exactCut = contourGround.ground();
            }
        } else if (bank.reach != null) {
            bankEdge = bank.distance - bank.halfWidth();
            if (tidal) {
                cut = tidalBank(bank, x, z, ground, variation, bankEdge, pondEdge);
            } else {
                HydrologyTier bankTier = bank.reach.tier();
                int surface = brinks.head(bank);
                if (ground >= surface) {
                    BankCut valley = valleyBank(bank, bankTier, x, z, surface, ground, exact[cell], variation, bankEdge);
                    cut = valley.cut();
                    exactCut = valley.exact();
                } else if (ground >= settings.seaLevel()) {
                    double u = bankPosition(bankTier, bankEdge / bankTier.bankBand(), variation);
                    raise = BankProfile.levee(bankTier.bankStyle(), surface, ground, u, noise(x, z), settings.deformation().maxFill());
                }
            }
        }
        int bankCut = cut;
        int taper = settings.ponds().shore().taper();
        boolean tapered = nearPond >= 0 && pondEdge <= taper;
        if (tapered && ground > WaterHeads.standing(features.pond(nearPond).level(), settings.seaLevel())) {
            cut = Math.min(cut, taperCut(WaterHeads.standing(features.pond(nearPond).level(), settings.seaLevel()), ground, BedProfile.position(pondEdge / taper, -variation)));
        }
        terrain[cell] = raise == Integer.MIN_VALUE ? cut : Math.max(cut, raise);
        if (terrain[cell] == bankCut && Double.isFinite(exactCut)) {
            if (shaped == null) {
                shaped = new double[CELLS];
                Arrays.fill(shaped, Double.NaN);
            }
            shaped[cell] = exactCut;
        }
        if (bank.reach != null && (!tapered || bankEdge <= pondEdge)) {
            mark(cell, contourGround == null ? WaterRole.BANK : role(contourGround.cover()), bank.reach.id(), bank.reach.tier());
        } else if (tapered) {
            mark(cell, WaterRole.BANK, features.pond(nearPond).id(), null);
        }
        nearestWater(cell, nearPond, pondEdge);
        if (contourGround != null && cursor.edge.reach.tier().form().contoured()) {
            distance[cell] = Math.min(contourGround.gap(), pondEdge);
        }
    }

    private static WaterRole role(ContourBanks.Cover cover) {
        return switch (cover) {
            case BANK, OVERGROWN_ROCK -> WaterRole.BANK;
            case BAR, ROCK -> WaterRole.SILL;
            case SHORE -> WaterRole.SHORE;
        };
    }

    private BankCut valleyBank(ReachCursor.Choice bank, HydrologyTier bankTier, int x, int z, int surface, int ground, double exactGround,
                               double variation, double bankEdge) {
        HydrologyTier.Form form = bankTier.form();
        double inside = form.bendAsymmetry() == 0f ? 0D : Bends.inside(bank, x, z);
        double floodplain = Floodplain.width(settings.seed(), form, inside, x, z);
        double band = Math.max(1D, bankTier.bankBand() * (1D + HydrologyTier.BEND_BAND_SWING * form.bendAsymmetry() * inside));
        if (floodplain <= 0D) {
            return wall(bank, bankTier, x, z, surface, ground, exactGround, variation, bankEdge, bankEdge, band);
        }
        int plainFloor = surface + FLOODPLAIN_RISE;
        if (ground <= plainFloor) {
            return BankCut.untouched(ground);
        }
        if (bankEdge < floodplain) {
            double plain = plainFloor + PLAIN_RISE_BLOCKS * bankEdge / floodplain + noise(x, z);
            return BankCut.untouched((int) Math.clamp((long) Math.floor(plain), plainFloor, ground));
        }
        int wallFoot = plainFloor + (int) PLAIN_RISE_BLOCKS;
        if (ground <= wallFoot) {
            return BankCut.untouched(ground);
        }
        return wall(bank, bankTier, x, z, wallFoot, ground, exactGround, variation, bankEdge, bankEdge - floodplain, band);
    }

    private BankCut wall(ReachCursor.Choice bank, HydrologyTier bankTier, int x, int z, int foot, int ground, double exactGround, double variation,
                         double bankEdge, double fromFoot, double band) {
        double u = bankPosition(bankTier, fromFoot / band, variation);
        double cone = coneSlope(steepestToWater(x, z, bank, bankEdge)) * u * band;
        double roughness = noise(x, z);
        return new BankCut(BankProfile.cut(bankTier.bankStyle(), foot, ground, u, cone, roughness),
                BankProfile.exactCut(bankTier.bankStyle(), foot, exactGround, u, cone, roughness));
    }

    private record BankCut(int cut, double exact) {
        static BankCut untouched(int cut) {
            return new BankCut(cut, Double.NaN);
        }
    }

    private static double bankPosition(HydrologyTier bankTier, double u, double variation) {
        if (bankTier.bankStyle() == IrisBankStyle.CLIFF || bankTier.bankStyle() == IrisBankStyle.TERRACED) {
            return u;
        }
        return BedProfile.position(u, -variation);
    }

    private int tidalBank(ReachCursor.Choice bank, int x, int z, int ground, double variation, double bankEdge, double pondEdge) {
        HydrologyTier tidal = bank.reach.tier();
        int surface = brinks.head(bank);
        if (ground < surface) {
            return ground;
        }
        double band = tidal.bankBand();
        features.segments().nearestOther(x, z, bank.reach.id(), band, other);
        double otherEdge = other.reach == null ? Double.POSITIVE_INFINITY : other.distance - other.halfWidth();
        int meet = ground;
        if (other.reach != null && otherEdge <= other.reach.tier().bankBand()) {
            meet = Math.min(meet, otherBank(x, z, ground, variation, otherEdge));
        }
        double nearest = Math.min(otherEdge, pondEdge);
        double reach = nearest == Double.POSITIVE_INFINITY ? band : Math.min(band, 0.5D * (bankEdge + nearest));
        if (bankEdge >= reach) {
            return Math.max(surface, meet);
        }
        double u = bankEdge / reach;
        if (tidal.bankStyle() != IrisBankStyle.CLIFF && tidal.bankStyle() != IrisBankStyle.TERRACED) {
            u = BedProfile.position(u, -variation);
        }
        double cone = settings.deformation().bankSlope() * u * reach;
        return Math.min(ground, BankProfile.cut(tidal.bankStyle(), surface, Math.max(surface, meet), u, cone, noise(x, z)));
    }

    private int otherBank(int x, int z, int ground, double variation, double otherEdge) {
        HydrologyTier otherTier = other.reach.tier();
        int surface = brinks.head(other);
        double u = otherEdge / otherTier.bankBand();
        if (otherTier.bankStyle() != IrisBankStyle.CLIFF && otherTier.bankStyle() != IrisBankStyle.TERRACED) {
            u = BedProfile.position(u, -variation);
        }
        if (ground < surface) {
            return ground;
        }
        boolean tidal = other.reach.style()[0] == ReachStyle.TIDAL;
        double slope = tidal ? settings.deformation().bankSlope() : coneSlope(steepestToWater(x, z, other, otherEdge));
        return BankProfile.cut(otherTier.bankStyle(), surface, ground, u, slope * u * otherTier.bankBand(), noise(x, z));
    }

    private void nearestWater(int cell, int nearPond, double pondEdge) {
        double best = Double.POSITIVE_INFINITY;
        if (cursor.edge.reach != null) {
            best = cursor.edge.distance;
            nearFeature[cell] = cursor.edge.reach.id();
            nearTier[cell] = cursor.edge.reach.tier();
        }
        if (nearPond >= 0 && pondEdge < best) {
            best = pondEdge;
            nearFeature[cell] = features.pond(nearPond).id();
            nearTier[cell] = null;
        }
        distance[cell] = best;
    }

    private double coneSlope(double slope) {
        HydrologySettings.Deformation deformation = settings.deformation();
        return Math.min(MAX_CONE_SLOPE, deformation.bankSlope() + deformation.bankSteepFactor() * Math.pow(slope, CONE_EXPONENT));
    }

    private double steepestToWater(int x, int z, ReachCursor.Choice bank, double bankEdge) {
        Reach reach = bank.reach;
        int next = Math.min(bank.segment + 1, reach.xs().length - 1);
        double centreX = reach.xs()[bank.segment] + (reach.xs()[next] - reach.xs()[bank.segment]) * bank.t;
        double centreZ = reach.zs()[bank.segment] + (reach.zs()[next] - reach.zs()[bank.segment]) * bank.t;
        double steepest = slopeAt(x, z);
        double length = Math.hypot(centreX - x, centreZ - z);
        if (length <= 0D) {
            return steepest;
        }
        double towardX = (centreX - x) / length;
        double towardZ = (centreZ - z) / length;
        for (double edge = 0D; edge < bankEdge; edge += RAY_STEP) {
            double back = bankEdge - edge;
            steepest = Math.max(steepest, slopeAt((int) Math.floor(x + towardX * back + 0.5D), (int) Math.floor(z + towardZ * back + 0.5D)));
        }
        return steepest;
    }

    private double slopeAt(int x, int z) {
        return Math.max(Math.abs(exactAt(x + SLOPE_REACH, z) - exactAt(x - SLOPE_REACH, z)),
                Math.abs(exactAt(x, z + SLOPE_REACH) - exactAt(x, z - SLOPE_REACH))) / (2D * SLOPE_REACH);
    }

    private double exactAt(int x, int z) {
        int gx = x - originX;
        int gz = z - originZ;
        if (gx >= 0 && gz >= 0 && gx < GRID && gz < GRID && !corner(gz * GRID + gx)) {
            return exact[gz * GRID + gx];
        }
        return naturalHeight.height(x, z);
    }

    private double noise(int x, int z) {
        float strength = settings.deformation().bankNoise();
        return strength == 0f ? 0D : BedProfile.roughness(settings.seed(), x, z) * strength;
    }

    private static int taperCut(int level, int ground, double u) {
        double rise = (ground - level) * BankProfile.shape(IrisBankStyle.SMOOTH, u);
        return (int) Math.clamp((long) Math.floor(level + rise), level, ground);
    }

    /** Floods strips one block wide between two sides of the same water. Columns of the halo are flooded as their own chunk does. */
    private void floodSlivers() {
        if (!cleanShores) {
            return;
        }
        int[] water = new int[CELLS];
        for (int cell = 0; cell < CELLS; cell++) {
            if (!corner(cell) && head[cell] == Integer.MIN_VALUE && !keptShape[cell]) {
                water[cell] = interior(cell) ? sameWaterBothSides(cell) : sameWaterAlongEdge(cell);
            }
        }
        for (int cell = 0; cell < CELLS; cell++) {
            if (water[cell] != 0) {
                flood(cell, cell + water[cell]);
            }
        }
    }

    private int sameWaterBothSides(int cell) {
        for (int side : SIDES) {
            if (cleanWater(cell + side) && head[cell + side] == head[cell - side]) {
                return side;
            }
        }
        return 0;
    }

    /** As above for a column of the halo. Beside a corner, whose water is unknown, one side is enough. */
    private int sameWaterAlongEdge(int cell) {
        int gx = cell % GRID;
        int along = gx == 0 || gx == GRID - 1 ? GRID : 1;
        if (corner(cell - along)) {
            return cleanWater(cell + along) ? along : 0;
        }
        if (corner(cell + along)) {
            return cleanWater(cell - along) ? -along : 0;
        }
        return cleanWater(cell + along) && head[cell + along] == head[cell - along] ? along : 0;
    }

    private boolean cleanWater(int cell) {
        return head[cell] != Integer.MIN_VALUE && tier[cell] != null && tier[cell].form().cleanShores();
    }

    private void flood(int cell, int from) {
        head[cell] = head[from];
        terrain[cell] = Math.min(terrain[cell], head[from] - 1);
        fluid[cell] = fluid[from];
        pond[cell] = pond[from];
        rock[cell] = false;
        keptShape[cell] = keptShape[from];
        distance[cell] = distance[from];
        mark(cell, role[from], feature[from], tier[from]);
        if (shaped != null) {
            shaped[cell] = Double.NaN;
        }
    }

    private void styleSeams() {
        for (int cell = 0; cell < CELLS; cell++) {
            if (!interior(cell) || role[cell] != WaterRole.CHANNEL) {
                continue;
            }
            int drop = 0;
            int waterfallMinDrop = Integer.MAX_VALUE;
            for (int side : SIDES) {
                int upper = cell + side;
                if (!role[upper].flowing() || feature[upper] == feature[cell]) {
                    continue;
                }
                int step = head[upper] - head[cell];
                if (step >= 2 && step > drop) {
                    drop = step;
                    waterfallMinDrop = tier[upper].waterfallMinDrop();
                }
            }
            if (drop > 0) {
                role[cell] = drop >= waterfallMinDrop ? WaterRole.WATERFALL : WaterRole.CASCADE;
            }
        }
    }

    /**
     * Moves the inner corners of a step to its upper level where a sill would break the channel off. Columns of the halo move as in
     * their own chunk, so the banks on this side fit them.
     */
    private void liftMidstreamCorners() {
        BitSet corners = midstreamCorners();
        for (int round = 0; round < LIFT_ROUNDS && !corners.isEmpty(); round++) {
            corners.stream().forEach(cell -> head[cell]++);
            corners = midstreamCorners();
        }
    }

    private BitSet midstreamCorners() {
        BitSet corners = new BitSet(CELLS);
        for (int cell = 0; cell < CELLS; cell++) {
            if (midstream[cell] && head[cell] != Integer.MIN_VALUE && StepSills.innerCorner(head[cell], headsBeside(cell))) {
                corners.set(cell);
            }
        }
        return corners;
    }

    private int[] headsBeside(int cell) {
        int x = originX + cell % GRID;
        int z = originZ + cell / GRID;
        return new int[]{headAt(x + 1, z), headAt(x - 1, z), headAt(x, z + 1), headAt(x, z - 1)};
    }

    private int headAt(int x, int z) {
        RiffleProfile.Sample water = new RiffleProfile.Sample();
        water.set(Integer.MIN_VALUE, 0L, WaterRole.NONE);
        sample(x, z, water);
        return water.head();
    }

    /** Fills single columns of water that touch no other water, left where a ragged shoreline, fall rocks or sills cut them from their river. */
    private void dryLoneColumns() {
        for (int cell = 0; cell < CELLS; cell++) {
            if (interior(cell) && !midstream[cell] && inContouredRiver(cell) && standsAlone(cell)) {
                terrain[cell] = head[cell];
                dryRock(cell);
            }
        }
    }

    private boolean inContouredRiver(int cell) {
        return head[cell] != Integer.MIN_VALUE && tier[cell] != null && tier[cell].form().contoured();
    }

    private boolean standsAlone(int cell) {
        for (int side : SIDES) {
            if (head[cell + side] != Integer.MIN_VALUE) {
                return false;
            }
        }
        return true;
    }

    private void sillInnerCorners() {
        boolean[] sill = new boolean[CELLS];
        for (int cell = 0; cell < CELLS; cell++) {
            sill[cell] = interior(cell) && !midstream[cell] && StepSills.innerCorner(head, SIDES, cell);
        }
        for (int cell = 0; cell < CELLS; cell++) {
            if (sill[cell]) {
                terrain[cell] = sillHeight(cell);
                head[cell] = Integer.MIN_VALUE;
                distance[cell] = 1D;
                mark(cell, WaterRole.SILL, feature[cell], tier[cell]);
            }
        }
    }

    private int sillHeight(int cell) {
        int height = head[cell] + 1;
        if (tier[cell] == null || !tier[cell].form().contoured()) {
            return height;
        }
        for (int side : SIDES) {
            height = Math.max(height, head[cell + side]);
        }
        return height;
    }

    private void gradeRiffles() {
        int surface = Integer.MIN_VALUE;
        for (int cell = 0; cell < CELLS && surface == Integer.MIN_VALUE; cell++) {
            if (interior(cell)) {
                surface = head[cell];
            }
        }
        if (surface == Integer.MIN_VALUE || features.hasOnlyLevel(surface, settings.seaLevel())) {
            return;
        }
        RiffleProfile riffles = new RiffleProfile((originX + 1) >> 4, (originZ + 1) >> 4, this::sample);
        for (int cell = 0; cell < CELLS; cell++) {
            if (interior(cell) && head[cell] != Integer.MIN_VALUE && !keptShape[cell]) {
                int x = originX + cell % GRID;
                int z = originZ + cell / GRID;
                terrain[cell] = riffles.bed(cell % GRID - 1, cell / GRID - 1, terrain[cell], head[cell],
                        BedProfile.variation(settings.seed(), x, z));
            }
        }
    }

    private void sample(int x, int z, RiffleProfile.Sample sample) {
        int gx = x - originX;
        int gz = z - originZ;
        if (gx >= 0 && gx < GRID && gz >= 0 && gz < GRID && !corner(gz * GRID + gx)) {
            int cell = gz * GRID + gx;
            sample.set(head[cell], feature[cell], role[cell]);
            return;
        }
        int lake = features.lakeCovers(x, z) ? features.lakeAt(x, z, naturalAt(x, z)) : -1;
        if (lake >= 0) {
            sample.set(WaterHeads.standing(features.lake(lake).level(), settings.seaLevel()), features.lake(lake).id(), WaterRole.POND);
            return;
        }
        int pond = features.pondAt(x, z);
        if (pond >= 0) {
            sample.set(WaterHeads.standing(features.pond(pond).level(), settings.seaLevel()), features.pond(pond).id(), WaterRole.POND);
            return;
        }
        features.segments().nearest(x, z, ReachSegments.Scope.CHANNEL, cursor);
        keepWetWaters();
        ReachCursor.Choice hit = cursor.channel;
        if (hit.reach == null) {
            return;
        }
        RoughFalls.Spot fall = contourBanks.fall(hit, cursor.waters);
        if (fall != null) {
            sampleFall(hit.reach, fall, sample);
            return;
        }
        WaterRole style = role(hit.reach.style()[brinks.point(hit)]);
        if (style != WaterRole.CHANNEL || Math.round(rockTop(hit)) < brinks.head(hit)) {
            sample.set(brinks.head(hit), hit.reach.id(), style);
        }
    }

    private static void sampleFall(Reach reach, RoughFalls.Spot fall, RiffleProfile.Sample sample) {
        switch (fall.kind()) {
            case ROCK -> {
            }
            case LEDGE -> sample.set(fall.head(), reach.id(), WaterRole.WATERFALL);
            case POOL -> sample.set(fall.head(), reach.id(), WaterRole.CHANNEL);
        }
    }

    private int pondFloor(int index, int level, int x, int z, int ground, double variation, double detail) {
        HydrologySettings.PondShore shore = settings.ponds().shore();
        double bankDistance = features.pondBankDistance(index, x, z);
        double u = shore.shelf() <= 0 ? 1D : Math.clamp((bankDistance - 1D) / shore.shelf(), 0D, 1D);
        long bowl = BedProfile.pondDepth(shore.maxDepth(), u, variation, detail);
        return (int) Math.min(ground, level - bowl);
    }

    private void raiseDams() {
        for (int cell = 0; cell < CELLS; cell++) {
            if (!interior(cell) || head[cell] != Integer.MIN_VALUE) {
                continue;
            }
            int crest = Integer.MIN_VALUE;
            long dam = 0L;
            for (int side : SIDES) {
                int index = pond[cell + side];
                if (index < 0) {
                    continue;
                }
                Pond held = features.pond(index);
                int level = WaterHeads.standing(held.level(), settings.seaLevel());
                if (held.damRaise() > 0 && terrain[cell] < level && level + 1 > crest) {
                    crest = level + 1;
                    dam = held.id();
                }
            }
            if (crest != Integer.MIN_VALUE) {
                terrain[cell] = Math.max(terrain[cell], crest);
                mark(cell, WaterRole.DAM, dam, null);
            }
        }
    }

    private void bermEdges() {
        int sea = settings.seaLevel();
        for (int cell = 0; cell < CELLS; cell++) {
            if (!interior(cell) || head[cell] != Integer.MIN_VALUE) {
                continue;
            }
            int surface = Integer.MIN_VALUE;
            for (int side : SIDES) {
                surface = Math.max(surface, head[cell + side]);
            }
            if (terrain[cell] >= surface || surface <= sea && terrain[cell] < sea) {
                continue;
            }
            // A solid block alongside the top source already contains it.
            terrain[cell] = surface;
        }
    }

    private void measureLakeShores() {
        if (features.lakes() == 0) {
            return;
        }
        LakeShores shores = new LakeShores(features, this::naturalAt, originX + 1, originZ + 1);
        for (int cell = 0; cell < CELLS; cell++) {
            if (!interior(cell) || head[cell] != Integer.MIN_VALUE) {
                continue;
            }
            int x = originX + cell % GRID;
            int z = originZ + cell / GRID;
            long lower = features.lakeCovers(x, z) ? 0L : Long.MAX_VALUE;
            for (int lake = 0; lake < features.lakes() && lower > 0L; lake++) {
                lower = Math.min(lower, features.lakeReachSquared(lake, x, z));
            }
            if (lower != Long.MAX_VALUE && shores.find(x, z, lower, distance[cell])) {
                distance[cell] = shores.foundDistance();
                nearFeature[cell] = features.lake(shores.foundLake()).id();
                nearTier[cell] = null;
            }
        }
    }

    private int naturalAt(int x, int z) {
        int gx = x - originX;
        int gz = z - originZ;
        if (gx >= 0 && gz >= 0 && gx < GRID && gz < GRID && !corner(gz * GRID + gx)) {
            return natural[gz * GRID + gx];
        }
        return (int) Math.round(naturalHeight.height(x, z));
    }

    private void nameShores() {
        for (int cell = 0; cell < CELLS; cell++) {
            if (!interior(cell) || head[cell] != Integer.MIN_VALUE || role[cell] == WaterRole.DAM || role[cell] == WaterRole.SILL
                    || shore(cell) > SHORE_WIDTH) {
                continue;
            }
            int wet = wettestNear(cell);
            long id = wet >= 0 ? feature[wet] : nearFeature[cell];
            HydrologyTier family = wet >= 0 ? tier[wet] : nearTier[cell];
            if (family != null && family.form().contoured()) {
                continue;
            }
            mark(cell, family != null ? WaterRole.SHORE : WaterRole.POND_SHORE, id, family);
        }
    }

    private int wettestNear(int cell) {
        int gx = cell % GRID;
        int gz = cell / GRID;
        int found = -1;
        int best = Integer.MAX_VALUE;
        for (int dz = -SHORE_WIDTH; dz <= SHORE_WIDTH; dz++) {
            for (int dx = -SHORE_WIDTH; dx <= SHORE_WIDTH; dx++) {
                int nx = gx + dx;
                int nz = gz + dz;
                int squared = dx * dx + dz * dz;
                if (nx >= 0 && nz >= 0 && nx < GRID && nz < GRID && squared < best && head[nz * GRID + nx] != Integer.MIN_VALUE) {
                    best = squared;
                    found = nz * GRID + nx;
                }
            }
        }
        return found;
    }

    private ChunkWaterRaster pack() {
        int columns = ChunkWaterRaster.COLUMNS;
        boolean affected = false;
        for (int lz = 0; lz < CHUNK && !affected; lz++) {
            for (int lx = 0; lx < CHUNK && !affected; lx++) {
                int cell = (lz + 1) * GRID + lx + 1;
                affected = role[cell] != WaterRole.NONE || terrain[cell] != natural[cell] || shore(cell) < ChunkWaterRaster.MAX_SHORE_DISTANCE;
            }
        }
        if (!affected) {
            return ChunkWaterRaster.EMPTY;
        }
        int[] terrainOut = new int[columns];
        int[] headOut = new int[columns];
        byte[] roleOut = new byte[columns];
        ChunkWaterRaster.Palette<HydrologyTier> tierOut = new ChunkWaterRaster.Palette<>(new HydrologyTier[columns]);
        ChunkWaterRaster.LongPalette featureOut = new ChunkWaterRaster.LongPalette();
        ChunkWaterRaster.Palette<String> fluidOut = new ChunkWaterRaster.Palette<>(new String[columns]);
        byte[] shoreOut = new byte[columns];
        byte[] shapedOut = shaped == null ? null : new byte[columns];
        for (int lz = 0; lz < CHUNK; lz++) {
            for (int lx = 0; lx < CHUNK; lx++) {
                int cell = (lz + 1) * GRID + lx + 1;
                int index = lz << 4 | lx;
                terrainOut[index] = terrain[cell];
                headOut[index] = head[cell];
                roleOut[index] = (byte) role[cell].ordinal();
                tierOut.set(index, tier[cell]);
                featureOut.set(index, feature[cell]);
                fluidOut.set(index, fluid[cell]);
                shoreOut[index] = (byte) shore(cell);
                if (shapedOut != null) {
                    shapedOut[index] = shapedOffset(cell);
                }
            }
        }
        return new ChunkWaterRaster(terrainOut, headOut, roleOut, tierOut, featureOut, fluidOut, settings.deformation().caveMask(), shoreOut,
                shapedOut, rockColumns(), valleyRoofs());
    }

    private byte[] valleyRoofs() {
        byte[] roofs = null;
        for (int cell = 0; cell < CELLS; cell++) {
            int blocks = interior(cell) ? valleyRoof(cell) : 0;
            if (blocks > 0) {
                roofs = roofs == null ? new byte[ChunkWaterRaster.COLUMNS] : roofs;
                roofs[(cell / GRID - 1) << 4 | (cell % GRID - 1)] = (byte) blocks;
            }
        }
        return roofs;
    }

    /** Full on a valley floor, fading out past its edge, and elsewhere in a valley growing with the depth cut away. */
    private int valleyRoof(int cell) {
        if (head[cell] != Integer.MIN_VALUE) {
            return 0;
        }
        int floor = (int) Math.clamp(VALLEY_CAVE_ROOF_BLOCKS - Math.ceil(pastValleyFloor[cell]), 0D, VALLEY_CAVE_ROOF_BLOCKS);
        int cut = natural[cell] - terrain[cell];
        if (cut <= 0 || tier[cell] == null || !tier[cell].form().hasValley()) {
            return floor;
        }
        return Math.max(floor, Math.min(cut + 1, VALLEY_CAVE_ROOF_BLOCKS));
    }

    private boolean[] rockColumns() {
        boolean[] columns = null;
        for (int cell = 0; cell < CELLS; cell++) {
            if (rock[cell] && interior(cell)) {
                columns = columns == null ? new boolean[ChunkWaterRaster.COLUMNS] : columns;
                columns[(cell / GRID - 1) << 4 | cell % GRID - 1] = true;
            }
        }
        return columns;
    }

    private byte shapedOffset(int cell) {
        // The height stream already supplies the fractional natural height on uncut columns.
        if (!Double.isFinite(shaped[cell]) || Math.abs(shaped[cell] - terrain[cell]) >= 1D) {
            return 0;
        }
        double base = terrain[cell] == natural[cell] ? exact[cell] : terrain[cell];
        double difference = Math.clamp(shaped[cell] - base, -1D, 1D);
        return (byte) Math.round(difference * ChunkWaterRaster.SHAPED_OFFSET_SCALE);
    }

    private int shore(int cell) {
        if (head[cell] != Integer.MIN_VALUE) {
            return 0;
        }
        return (int) Math.clamp((long) Math.ceil(distance[cell] - ROUNDING), 1, ChunkWaterRaster.MAX_SHORE_DISTANCE);
    }

    private void mark(int cell, WaterRole marked, long id, HydrologyTier family) {
        role[cell] = marked;
        feature[cell] = id;
        tier[cell] = family;
    }

    private static WaterRole role(ReachStyle style) {
        return switch (style) {
            case CASCADE -> WaterRole.CASCADE;
            case WATERFALL -> WaterRole.WATERFALL;
            case MOUTH -> WaterRole.MOUTH;
            case TIDAL -> WaterRole.INLET;
            case RUN, RIFFLE, POND_OUTLET -> WaterRole.CHANNEL;
        };
    }

    private static boolean interior(int cell) {
        int gx = cell % GRID;
        int gz = cell / GRID;
        return gx >= 1 && gx <= CHUNK && gz >= 1 && gz <= CHUNK;
    }

    private static boolean corner(int cell) {
        int gx = cell % GRID;
        int gz = cell / GRID;
        return (gx == 0 || gx == GRID - 1) && (gz == 0 || gz == GRID - 1);
    }
}
