package art.arcane.iris.generation.hydrology.water;

import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.raster.NaturalHeights;
import art.arcane.iris.generation.hydrology.raster.WaterHeads;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Carries every river that ends in a lake, a pond or the sea on into its water. Rivers are routed over coarse cells, so one may end where
 * the ground still stands above that water, or in a corner cut off from it, and leave dry land between the two.
 */
public final class RiverEnds {
    /** Three cells of the grid lakes are planned on. On flat shores the water starts that far from its planned edge. */
    static final int SHORE_SEARCH = 48;
    static final float WIDENING_LENGTH = 24f;
    static final float WIDENING = 0.5f;
    private static final float POINT_SPACING = 2f;
    private static final float LEAST_INTO_WATER = 4f;
    private static final float MOST_INTO_WATER = 12f;
    /** Joined columns of water that count as the lake or sea itself, not as a puddle behind its shore. */
    private static final int OPEN_WATER = 160;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final List<Column> NEAREST_FIRST = nearestFirst();

    private final Pond lake;
    private final NaturalHeights natural;
    private final int seaLevel;

    private RiverEnds(Pond lake, NaturalHeights natural, int seaLevel) {
        this.lake = lake;
        this.natural = natural;
        this.seaLevel = seaLevel;
    }

    public static List<Reach> carryIntoWater(List<Reach> reaches, List<Pond> ponds, NaturalHeights natural, int seaLevel) {
        List<Reach> result = new ArrayList<>(reaches.size());
        for (Reach reach : reaches) {
            Pond lake = lakeAtEnd(reach, ponds);
            boolean reachesStandingWater = lake != null || endsAtSea(reach) || endsAtSeaLevel(reach, seaLevel);
            result.add(reachesStandingWater ? new RiverEnds(lake, natural, seaLevel).carried(reach) : reach);
        }
        return result;
    }

    static boolean endsAtSea(Reach reach) {
        return reach.downstreamId() == 0L && lastStyle(reach) == ReachStyle.MOUTH;
    }

    /** Ground below sea level holds sea water inland too, where a river has no coast to end at. */
    private static boolean endsAtSeaLevel(Reach reach, int seaLevel) {
        return reach.downstreamId() == 0L && reach.grade()[reach.grade().length - 1] <= seaLevel;
    }

    /** The lake or pond a river ends in, or null where it runs into another river or the sea. */
    static Pond lakeAtEnd(Reach reach, List<Pond> ponds) {
        if (reach.downstreamId() != 0L || lastStyle(reach) == ReachStyle.MOUTH || lastStyle(reach) == ReachStyle.TIDAL) {
            return null;
        }
        Column end = end(reach);
        Pond lowest = null;
        for (Pond pond : ponds) {
            if (covers(pond, end) && (lowest == null || pond.level() < lowest.level())) {
                lowest = pond;
            }
        }
        return lowest;
    }

    private static boolean covers(Pond pond, Column column) {
        return pond.kind() == PondKind.LAKE ? pond.mask().grownContains(column.x(), column.z()) : pond.mask().contains(column.x(), column.z());
    }

    /** The level at which a contoured river meets a lake. */
    static int surface(Pond lake, HydrologyTier tier, int seaLevel) {
        return Math.max(WaterHeads.standing(lake.level(), seaLevel), WaterHeads.lowestAboveSea(seaLevel, tier.stepHeight()));
    }

    private static ReachStyle lastStyle(Reach reach) {
        return reach.style()[reach.style().length - 1];
    }

    private static Column end(Reach reach) {
        int last = reach.xs().length - 1;
        return new Column(Math.round(reach.xs()[last]), Math.round(reach.zs()[last]));
    }

    private Reach carried(Reach reach) {
        Column end = end(reach);
        Column shore = nearestOpenWater(end);
        Reach entering = shore == null || shore.equals(end) ? reach : extended(reach, shore);
        if (lake == null || !reach.tier().form().contoured()) {
            return entering;
        }
        int entry = entry(entering);
        return widened(levelled(entering, entry), entry);
    }

    /** The point from which the river runs through the water it ends in. */
    private int entry(Reach reach) {
        int entry = reach.xs().length - 1;
        while (entry > 0 && holdsWater(new Column(Math.round(reach.xs()[entry - 1]), Math.round(reach.zs()[entry - 1])))) {
            entry--;
        }
        return entry;
    }

    /** The nearest column of the lake or sea, or of the widest water there is where only puddles lie in reach. */
    private Column nearestOpenWater(Column end) {
        Set<Column> known = new HashSet<>();
        Column widest = null;
        int most = 0;
        for (Column offset : NEAREST_FIRST) {
            Column column = new Column(end.x() + offset.x(), end.z() + offset.z());
            if (known.contains(column) || !holdsWater(column)) {
                continue;
            }
            int joined = joinedWater(column, known);
            if (joined > most) {
                most = joined;
                widest = column;
            }
            if (joined >= OPEN_WATER) {
                break;
            }
        }
        return widest;
    }

    /** Columns of water that touch this one side to side, counted up to {@link #OPEN_WATER}. */
    private int joinedWater(Column start, Set<Column> known) {
        ArrayDeque<Column> open = new ArrayDeque<>();
        open.add(start);
        known.add(start);
        int joined = 0;
        while (!open.isEmpty() && joined < OPEN_WATER) {
            Column column = open.poll();
            joined++;
            for (int[] side : SIDES) {
                Column beside = new Column(column.x() + side[0], column.z() + side[1]);
                if (!known.contains(beside) && holdsWater(beside)) {
                    known.add(beside);
                    open.add(beside);
                }
            }
        }
        return joined;
    }

    /** Lakes and the sea fill the ground below their level. A pond fills its planned shape. */
    private boolean holdsWater(Column column) {
        if (lake != null && !covers(lake, column)) {
            return false;
        }
        if (lake != null && lake.kind() != PondKind.LAKE) {
            return true;
        }
        return Math.round(natural.height(column.x(), column.z())) < (lake == null ? seaLevel : lake.level());
    }

    private Reach extended(Reach reach, Column shore) {
        int last = reach.xs().length - 1;
        float fromX = reach.xs()[last];
        float fromZ = reach.zs()[last];
        float toShore = Math.max(1e-3f, (float) Math.hypot(shore.x() - fromX, shore.z() - fromZ));
        float headingX = (shore.x() - fromX) / toShore;
        float headingZ = (shore.z() - fromZ) / toShore;
        float length = toShore + waterAhead(shore, headingX, headingZ, intoWater(reach));
        int added = Math.max(1, Math.round(length / POINT_SPACING));
        int count = last + 1 + added;
        float[] xs = Arrays.copyOf(reach.xs(), count);
        float[] zs = Arrays.copyOf(reach.zs(), count);
        int[] grade = Arrays.copyOf(reach.grade(), count);
        float[] halfWidth = Arrays.copyOf(reach.halfWidth(), count);
        float[] depth = Arrays.copyOf(reach.depth(), count);
        ReachStyle[] style = Arrays.copyOf(reach.style(), count);
        Arrays.fill(grade, last + 1, count, lake == null ? grade[last] : Math.min(grade[last], lake.level()));
        Arrays.fill(halfWidth, last + 1, count, halfWidth[last]);
        Arrays.fill(depth, last + 1, count, depth[last]);
        ReachStyle[] styled = ReachShaper.styles(grade, new boolean[count], new boolean[count], reach.tier().waterfallMinDrop(), seaLevel,
                reach.tier().stepHeight());
        for (int point = last + 1; point < count; point++) {
            float along = length * (point - last) / added;
            xs[point] = fromX + headingX * along;
            zs[point] = fromZ + headingZ * along;
            style[point] = endsAtSea(reach) ? ReachStyle.MOUTH : styled[point];
        }
        return new Reach(reach.id(), reach.tier(), reach.downstreamId(), xs, zs, grade, halfWidth, depth, style, reach.catchment(),
                reach.straightFalls(), reach.sourceCatchment());
    }

    /** A river stays at the edge of an inland hollow under the sea, whose ground may fall away steeply. */
    private float intoWater(Reach reach) {
        boolean inlandHollow = lake == null && !endsAtSea(reach);
        return inlandHollow ? LEAST_INTO_WATER : Math.clamp(reach.halfWidth()[reach.halfWidth().length - 1], LEAST_INTO_WATER, MOST_INTO_WATER);
    }

    /** Blocks of water beyond the shore on the way the river heads, up to the wanted number. */
    private float waterAhead(Column shore, float headingX, float headingZ, float wanted) {
        float along = 0f;
        while (along < wanted && holdsWater(new Column(Math.round(shore.x() + headingX * (along + 1f)), Math.round(shore.z() + headingZ * (along + 1f))))) {
            along++;
        }
        return along;
    }

    /** Brings the end of the river level with the lake from its entry on. */
    private Reach levelled(Reach reach, int entry) {
        int surface = surface(lake, reach.tier(), seaLevel);
        if (reach.grade()[entry] <= surface) {
            return reach;
        }
        int[] grade = reach.grade().clone();
        for (int point = entry; point < grade.length; point++) {
            grade[point] = Math.min(grade[point], surface);
        }
        return SeaApproach.regraded(reach, grade, seaLevel);
    }

    /** Lets the river open up toward its entry, where it has its full extra width. */
    private static Reach widened(Reach reach, int entry) {
        float[] halfWidth = reach.halfWidth().clone();
        float left = 0f;
        for (int point = halfWidth.length - 1; point >= 0 && left < WIDENING_LENGTH; point--) {
            float near = 1f - left / WIDENING_LENGTH;
            halfWidth[point] = Math.min(HydrologySettings.MAX_HALF_WIDTH, halfWidth[point] * (1f + WIDENING * near * near * (3f - 2f * near)));
            if (point > 0 && point <= entry) {
                left += (float) Math.hypot(reach.xs()[point] - reach.xs()[point - 1], reach.zs()[point] - reach.zs()[point - 1]);
            }
        }
        return new Reach(reach.id(), reach.tier(), reach.downstreamId(), reach.xs(), reach.zs(), reach.grade(), halfWidth, reach.depth(), reach.style(),
                reach.catchment(), reach.straightFalls(), reach.sourceCatchment());
    }

    private static List<Column> nearestFirst() {
        List<Column> offsets = new ArrayList<>();
        for (int z = -SHORE_SEARCH; z <= SHORE_SEARCH; z++) {
            for (int x = -SHORE_SEARCH; x <= SHORE_SEARCH; x++) {
                if (x * x + z * z <= SHORE_SEARCH * SHORE_SEARCH) {
                    offsets.add(new Column(x, z));
                }
            }
        }
        offsets.sort(Comparator.comparingInt((Column offset) -> offset.x() * offset.x() + offset.z() * offset.z())
                .thenComparingInt(Column::z).thenComparingInt(Column::x));
        return List.copyOf(offsets);
    }

    private record Column(int x, int z) {
    }
}
