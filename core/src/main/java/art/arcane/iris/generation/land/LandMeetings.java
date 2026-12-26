package art.arcane.iris.generation.land;

import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.world.history.GenerationBlend;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The height at which lands of different dimensions meet. Each place of a border has one height that every land there can
 * reach, so what water keeps one of them from doing is done by the other.
 */
final class LandMeetings implements AutoCloseable {
    private static final int TILE = LandRegions.TILE;
    private static final int CELL = LandRegions.CELL;
    private static final int CELLS = LandRegions.CELLS;
    /** Land with less room than this leaves more of the way to the other. */
    private static final double EASY = 40D;
    private static final double STIFF = 0.001D;
    private static final int PLACE_BYTES = 200;

    private final LandPlan plan;
    private final LandDistances distances;
    private final LandGrounds grounds;
    private final LandLimits limits;
    private final LandCache<List<Place>> places;
    private final LandCache<List<Place>> settled;
    private final LandCache<BorderPoints> points;

    LandMeetings(LandPlan plan, LandDistances distances, LandGrounds grounds, LandLimits limits, MemoryBudget budget) {
        this.plan = plan;
        this.distances = distances;
        this.grounds = grounds;
        this.limits = limits;
        places = new LandCache<>("Land meetings", budget, found -> PLACE_BYTES * found.size(), this::places);
        // Where three lands meet, a limit goes through two of them. So everything settles twice.
        settled = new LandCache<>("Land meeting heights", budget, found -> PLACE_BYTES * found.size(), (tileX, tileZ) -> settle(places, tileX, tileZ));
        points = new LandCache<>("Land meeting pulls", budget, BorderPoints::bytes, this::pulls);
    }

    /** All points between two corners. */
    BorderPoints between(int minX, int minZ, int maxX, int maxZ) {
        return LandDifferences.between(points, minX, minZ, maxX, maxZ);
    }

    private List<Place> places(int tileX, int tileZ) {
        if (grounds.lands().size() == 1 || distances.isAlone(tileX, tileZ)) {
            return List.of();
        }
        List<Place> found = new ArrayList<>();
        double furthest = 0D;
        for (int cell = 0; cell < CELLS * CELLS; cell++) {
            Place place = place(tileX * TILE + cell / CELLS * CELL + CELL / 2, tileZ * TILE + cell % CELLS * CELL + CELL / 2);
            if (place != null) {
                found.add(place);
                furthest = Math.max(furthest, Arrays.stream(place.grounds).max().orElseThrow() - Arrays.stream(place.grounds).min().orElseThrow());
            }
        }
        // What is further away than the longest way does not hold it back.
        int margin = Math.min((int) Math.ceil(furthest), plan.border()) + 1;
        LandLimits.Room[] rooms = new LandLimits.Room[grounds.lands().size()];
        return found.stream().map(place -> {
            for (int land : place.lands) {
                if (rooms[land] == null) {
                    rooms[land] = limits.room(land, tileX * TILE - margin, tileZ * TILE - margin, TILE + 2 * margin);
                }
            }
            return place.measure(rooms);
        }).toList();
    }

    /** A place where at least two lands with ground touch, or null. */
    private Place place(int blockX, int blockZ) {
        int owner = plan.owner(blockX, blockZ);
        if (owner == LandPlan.IRIS || Double.isNaN(ground(owner, blockX, blockZ))) {
            return null;
        }
        int[] lands = {owner};
        IrisRegionLand[] settings = {grounds.setting(blockX, blockZ)};
        for (int side = 0; side < LandDifferences.SIDES_X.length; side++) {
            int otherX = blockX + LandDifferences.SIDES_X[side];
            int otherZ = blockZ + LandDifferences.SIDES_Z[side];
            int other = plan.owner(otherX, otherZ);
            if (other != LandPlan.IRIS && Arrays.stream(lands).noneMatch(land -> land == other) && !Double.isNaN(ground(other, blockX, blockZ))) {
                lands = Arrays.copyOf(lands, lands.length + 1);
                lands[lands.length - 1] = other;
                settings = Arrays.copyOf(settings, lands.length);
                settings[lands.length - 1] = grounds.setting(otherX, otherZ);
            }
        }
        return lands.length == 1 ? null
                : new Place(blockX, blockZ, lands, settings, Arrays.stream(lands).mapToDouble(land -> ground(land, blockX, blockZ)).toArray(),
                0D, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
    }

    /** The highest block of the ground, or of the water on it. Not a number where a column has no ground. */
    private double ground(int land, int blockX, int blockZ) {
        LandHeights heights = grounds.heights(land, blockX, blockZ);
        return heights.floor(blockX, blockZ) == grounds.bottom(land) ? Double.NaN
                : Math.min(heights.surface(blockX, blockZ) - 1 + grounds.offset(land), grounds.top() - 1);
    }

    /** Lets the height change along the borders only as fast as the ground of the lands there can follow. */
    private List<Place> settle(LandCache<List<Place>> before, int tileX, int tileZ) {
        List<Place> own = before.get(tileX, tileZ);
        if (own.isEmpty()) {
            return own;
        }
        List<Place> around = new ArrayList<>();
        int reach = Math.ceilDiv(plan.border(), TILE);
        for (int otherX = tileX - reach; otherX <= tileX + reach; otherX++) {
            for (int otherZ = tileZ - reach; otherZ <= tileZ + reach; otherZ++) {
                around.addAll(before.get(otherX, otherZ));
            }
        }
        return own.stream().map(place -> place.settle(around, plan.border())).toList();
    }

    private BorderPoints pulls(int tileX, int tileZ) {
        List<Place> found = settle(settled, tileX, tileZ);
        if (found.isEmpty()) {
            return BorderPoints.NONE;
        }
        BorderPoints pulls = new BorderPoints();
        for (Place place : found) {
            pulls.add(place.blockX, place.blockZ, place.lands[0], place.settings[0].getBorder(), place.height - place.grounds[0]);
        }
        return pulls;
    }

    @Override
    public void close() {
        places.close();
        settled.close();
        points.close();
    }

    /**
     * A place where lands touch.
     *
     * @param lands   the one of the place itself comes first
     * @param grounds what each of them has here before it bends
     * @param height  where they would like to meet
     * @param lowest  the lowest height that all of them can reach
     * @param highest the highest one
     */
    private record Place(int blockX, int blockZ, int[] lands, IrisRegionLand[] settings, double[] grounds, double height, double lowest, double highest) {
        /** Finds the heights that the lands can reach, and the one that they would choose. */
        private Place measure(LandLimits.Room[] rooms) {
            double middle = Arrays.stream(grounds).average().orElseThrow();
            double sum = 0D;
            double all = 0D;
            double lowest = this.lowest;
            double highest = this.highest;
            for (int land = 0; land < lands.length; land++) {
                int furthest = settings[land].getBorder() - 1;
                int sink = Math.min(rooms[lands[land]].sink(blockX, blockZ), furthest);
                int rise = Math.min(rooms[lands[land]].rise(blockX, blockZ), furthest);
                double ease = GenerationBlend.smootherstep((grounds[land] < middle ? rise : sink) / EASY);
                double stiffness = 1D / Math.max(settings[land].getBend() * ease, STIFF);
                sum += stiffness * grounds[land];
                all += stiffness;
                lowest = Math.max(lowest, grounds[land] - sink);
                highest = Math.min(highest, grounds[land] + rise);
            }
            return at(sum / all, lowest, highest);
        }

        private Place settle(List<Place> around, int reach) {
            double under = height;
            double over = height;
            double lowest = this.lowest;
            double highest = this.highest;
            for (Place other : around) {
                int apart = Math.abs(other.blockX - blockX) + Math.abs(other.blockZ - blockZ);
                if (apart > reach) {
                    continue;
                }
                double up = Double.POSITIVE_INFINITY;
                double down = Double.POSITIVE_INFINITY;
                for (int land = 0; land < lands.length; land++) {
                    for (int same = 0; same < other.lands.length; same++) {
                        if (lands[land] == other.lands[same]) {
                            up = Math.min(up, Math.max(apart + grounds[land] - other.grounds[same], 0D));
                            down = Math.min(down, Math.max(apart + other.grounds[same] - grounds[land], 0D));
                        }
                    }
                }
                under = Math.min(under, other.height + up);
                over = Math.max(over, other.height - down);
                highest = Math.min(highest, other.highest + up);
                lowest = Math.max(lowest, other.lowest - down);
            }
            return at(lowest > highest ? (lowest + highest) / 2D : Math.clamp((under + over) / 2D, lowest, highest), lowest, highest);
        }

        private Place at(double height, double lowest, double highest) {
            return new Place(blockX, blockZ, lands, settings, grounds, height, lowest, highest);
        }
    }
}
