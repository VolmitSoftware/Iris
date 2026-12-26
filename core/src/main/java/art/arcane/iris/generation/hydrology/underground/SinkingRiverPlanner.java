package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import art.arcane.iris.generation.hydrology.grid.HeightLattice;
import art.arcane.iris.generation.hydrology.grid.HydrologySampleBuffer;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.plan.WindowKey;
import art.arcane.iris.generation.hydrology.water.Pond;
import art.arcane.iris.generation.hydrology.water.Reach;
import art.arcane.iris.generation.hydrology.water.ReachStyle;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Sends side rivers underground shortly before they join a larger one. The river keeps its course up to the cave mouth and ends there;
 * the larger river still gets the water of its other feeders.
 */
final class SinkingRiverPlanner {
    private static final float STEP = PassageWalker.STEP;
    private static final int RAYS = 8;
    private static final int COURSES = 6;
    private static final int CUTS = 8;
    private static final int MIN_RIVER = 28;
    private static final int MIN_BEFORE_JOIN = 16;
    private static final int LEVEL_RUN = 10;
    private static final int CUT_SPACING = 6;
    private static final int SEARCH_AROUND = 56;
    private static final float MOUTHS_APART = 176f;
    private static final float EDGE = 28f;
    private static final float EDGE_PUSH = 96f;
    private static final float ROOF_KEEP = 5f;
    private static final float ROOF_REACH = 1.25f;
    private static final float MIN_ROOF = 3.5f;
    private static final float OPEN_REACH = 9f;
    private static final float WALL_REACH = 1.45f;
    private static final float ROCK_BETWEEN = 7f;
    private static final float LIP = 0.75f;
    /** Blocks between the round end of the river and the first step. */
    private static final float PAST_RIVER = 4f;
    /** Blocks from the start by which the passage is as wide as it wants to be. */
    private static final float MOUTH_WIDENS = 22f;
    private static final float ROOF_FALL = 1.1f;
    private static final float LANDING = 13f;
    private static final float PROFILE_WAVE = 30f;
    private static final int ABOVE_BEDROCK = 12;
    /** Blocks kept free for the bed of the lowest water. */
    private static final int LOWEST_BED = 16;
    private static final int SMOOTH_PASSES = 2;
    private static final double BEND = Math.toRadians(52D);
    private static final double SECOND_BEND = Math.toRadians(16D);
    private static final double DRIFT = Math.toRadians(9D);
    private static final long SALT_CHANCE = 0x53494e4b4348L;
    private static final long SALT_ID = 0x53494e4b4944L;
    private static final long SALT_BENDS = 0x53494e4b4245L;
    private static final long SALT_PROFILE = 0x53494e4b5052L;

    private final HydrologySettings settings;
    private final HydrologySettings.SinkingRivers config;
    private final HeightLattice fine;
    private final int bottom;

    SinkingRiverPlanner(HydrologySettings settings, HeightLattice fine) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.config = settings.underground().sinkingRivers();
        this.fine = Objects.requireNonNull(fine, "fine");
        this.bottom = Math.max(config.lowestY() - fine.source().worldBottom(), ABOVE_BEDROCK);
    }

    /** The lowest block a sinking river may open. */
    int bottom() {
        return bottom;
    }

    /** A cave and the river that now ends in it. */
    record Sunk(Reach river, WaterCave cave) {
    }

    /** Everything a cave has to stay clear of in one window. */
    record Rock(WindowKey window, DemGrid ground, List<Reach> network, List<Pond> ponds) {
    }

    List<Sunk> plan(Rock rock, List<Reach> owned, List<WaterCave> others) {
        if (!config.enabled() || settings.density() <= 0f) {
            return List.of();
        }
        Map<Long, Float> largest = new HashMap<>();
        for (Reach reach : rock.network()) {
            if (reach.downstreamId() != 0L) {
                largest.merge(reach.downstreamId(), reach.catchment(), Math::max);
            }
        }
        List<Reach> candidates = new ArrayList<>();
        for (Reach reach : owned) {
            if (reach.downstreamId() != 0L && reach.xs().length > MIN_RIVER + MIN_BEFORE_JOIN
                    && reach.catchment() < largest.getOrDefault(reach.downstreamId(), 0f)
                    && CellHash.unit(CellHash.mix(settings.seed(), SALT_CHANCE, end(reach.xs()), end(reach.zs()))) < config.chance()) {
                candidates.add(reach);
            }
        }
        candidates.sort(Comparator.comparingLong(reach -> CellHash.mix(settings.seed(), SALT_ID, end(reach.xs()), end(reach.zs()))));
        List<Sunk> sunk = new ArrayList<>();
        List<WaterCave> taken = new ArrayList<>(others);
        for (Reach river : candidates) {
            Sunk found = sink(rock, river, taken);
            if (found != null) {
                sunk.add(found);
                taken.add(found.cave());
            }
        }
        return sunk;
    }

    private static int end(float[] values) {
        return (int) Math.floor(values[values.length - 1]);
    }

    private Sunk sink(Rock rock, Reach river, List<WaterCave> taken) {
        RockCover cover = new RockCover(rock.ground(), rock.network(), rock.ponds(), river.id());
        for (int cut : cuts(rock, cover, river, taken)) {
            for (int course = 0; course < COURSES; course++) {
                long id = CellHash.mix(CellHash.mix(settings.seed(), SALT_ID, (int) Math.floor(river.xs()[cut]), (int) Math.floor(river.zs()[cut])), SALT_ID, cut, course);
                WaterCave cave = course(rock.window(), cover, river, cut, id, taken);
                if (cave != null) {
                    return new Sunk(endingAt(river, cut), cave);
                }
            }
        }
        return null;
    }

    /** Points clear of other water where the river may turn off, the ones under the highest ground first. */
    private List<Integer> cuts(Rock rock, RockCover cover, Reach river, List<WaterCave> taken) {
        List<Integer> cuts = new ArrayList<>();
        for (int cut = river.xs().length - 1 - MIN_BEFORE_JOIN; cut >= MIN_RIVER; cut -= CUT_SPACING) {
            float x = river.xs()[cut];
            float z = river.zs()[cut];
            if (level(river, cut) && inside(rock.window(), x, z, EDGE) && !besideMouth(taken, x, z)
                    && cover.bed(x, z, WALL_REACH * mouthHalf(river, cut)) >= coveredAt(river.grade()[cut])) {
                cuts.add(cut);
            }
        }
        cuts.sort(Comparator.comparingDouble((Integer cut) -> -Math.floor(rise(rock.ground(), river, cut) / 8D)).thenComparingInt(cut -> -cut));
        return cuts.size() > CUTS ? cuts.subList(0, CUTS) : cuts;
    }

    private static boolean level(Reach river, int cut) {
        for (int point = cut - LEVEL_RUN; point <= cut; point++) {
            ReachStyle style = river.style()[point];
            if (river.grade()[point] != river.grade()[cut] || style != ReachStyle.RUN && style != ReachStyle.RIFFLE) {
                return false;
            }
        }
        return true;
    }

    /** Half-width of the cave where the river enters it. */
    private static float mouthHalf(Reach river, int cut) {
        return river.halfWidth()[cut] + 0.5f;
    }

    /** Height that rock has to reach over water at this level. */
    private float coveredAt(int level) {
        return level + config.headroom().min() * ROOF_REACH + ROOF_KEEP;
    }

    private static double rise(DemGrid ground, Reach river, int cut) {
        int reach = SEARCH_AROUND / ground.cell();
        int i = Math.floorDiv((int) Math.floor(river.xs()[cut]) - ground.originX(), ground.cell());
        int j = Math.floorDiv((int) Math.floor(river.zs()[cut]) - ground.originZ(), ground.cell());
        double highest = Double.NEGATIVE_INFINITY;
        for (int dj = -reach; dj <= reach; dj++) {
            for (int di = -reach; di <= reach; di++) {
                if (i + di >= 0 && j + dj >= 0 && i + di < ground.width() && j + dj < ground.depth()) {
                    highest = Math.max(highest, ground.get(i + di, j + dj));
                }
            }
        }
        return highest - river.grade()[cut];
    }

    private static boolean inside(WindowKey window, float x, float z, float margin) {
        return x >= window.wx() * WindowKey.SIZE + margin && x <= (window.wx() + 1) * WindowKey.SIZE - margin
                && z >= window.wz() * WindowKey.SIZE + margin && z <= (window.wz() + 1) * WindowKey.SIZE - margin;
    }

    private static boolean besideMouth(List<WaterCave> taken, float x, float z) {
        for (WaterCave cave : taken) {
            if (Math.hypot(cave.mouthX() - x, cave.mouthZ() - z) < MOUTHS_APART) {
                return true;
            }
        }
        return false;
    }

    private static Reach endingAt(Reach river, int cut) {
        int points = cut + 1;
        int[] falls = Arrays.stream(river.straightFalls()).filter(fall -> fall + 1 < points).toArray();
        return new Reach(river.id(), river.tier(), 0L, Arrays.copyOf(river.xs(), points), Arrays.copyOf(river.zs(), points),
                Arrays.copyOf(river.grade(), points), Arrays.copyOf(river.halfWidth(), points), Arrays.copyOf(river.depth(), points),
                Arrays.copyOf(river.style(), points), river.catchment(), falls, river.sourceCatchment());
    }

    private WaterCave course(WindowKey window, RockCover cover, Reach river, int cut, long id, List<WaterCave> taken) {
        Descent descent = Descent.of(id, config, river.grade()[cut], bottom + LOWEST_BED, 2f * STEP + mouthHalf(river, cut) + PAST_RIVER);
        if (descent == null) {
            return null;
        }
        int first = pointBefore(river, cut, 2f * STEP);
        int second = pointBefore(river, cut, STEP);
        float[] startXs = {river.xs()[first], river.xs()[second]};
        float[] startZs = {river.zs()[first], river.zs()[second]};
        double heading = Math.atan2(river.zs()[cut] - river.zs()[first], river.xs()[cut] - river.xs()[first]);
        double wave = 90D + 60D * unit(id, SALT_BENDS, 0);
        PassageWalker.Bends bends = new PassageWalker.Bends(BEND, wave, 2D * Math.PI * unit(id, SALT_BENDS, 1), SECOND_BEND, 0.41D * wave,
                2D * Math.PI * unit(id, SALT_BENDS, 2), 26D);
        Way way = new Way(window, cover, river, cut, descent, id, taken, heading, 2f * STEP);
        List<float[]> walked = PassageWalker.walk(river.xs()[cut], river.zs()[cut], heading, descent.length() - 2f * STEP, bends, way);
        float length = 2f * STEP + (walked.size() - 1) * STEP;
        if (length < Math.min(config.length().min(), descent.length() - STEP)) {
            return null;
        }
        Descent fitted = descent.within(length);
        if (fitted.drop() < config.drop().min()) {
            return null;
        }
        walked.addFirst(new float[]{startXs[1], startZs[1]});
        walked.addFirst(new float[]{startXs[0], startZs[0]});
        float[] xs = PassageWalker.smoothed(PassageWalker.axis(walked, 0), SMOOTH_PASSES);
        float[] zs = PassageWalker.smoothed(PassageWalker.axis(walked, 1), SMOOTH_PASSES);
        WaterCave.Arm arm = passage(cover, river, cut, fitted, id, xs, zs);
        if (arm == null || !keepsTo(window, arm) || !apart(arm) || !clearOfOthers(arm, taken)) {
            return null;
        }
        WaterCave cave = new WaterCave(id, WaterCave.Kind.SINKING_RIVER, river.id(), fluid(river), config.biome(), config.roughness(), List.of(arm),
                List.of(), null, new long[0]);
        return cave.enters(fine.source().closed()) ? null : cave;
    }

    private static int pointBefore(Reach river, int cut, float distance) {
        int point = cut;
        while (point > 0 && Math.hypot(river.xs()[point] - river.xs()[cut], river.zs()[point] - river.zs()[cut]) < distance) {
            point--;
        }
        return point;
    }

    /** The fluid the river itself is drawn with. */
    private String fluid(Reach river) {
        HydrologySampleBuffer sample = new HydrologySampleBuffer(1);
        fine.sampleColumns(new int[]{(int) Math.floor(river.xs()[0])}, new int[]{(int) Math.floor(river.zs()[0])}, sample);
        String area = sample.fluidProfile()[0];
        return area == null ? river.tier().fluid() : area;
    }

    private static float unit(long id, long salt, int index) {
        return (float) CellHash.unit(CellHash.mix(id, salt, index, 0));
    }

    /** Leads the passage under the highest rock at first, then wherever there is room inside the window. */
    private final class Way implements PassageWalker.Guide {
        private final WindowKey window;
        private final RockCover cover;
        private final Reach river;
        private final int cut;
        private final Descent descent;
        private final List<WaterCave> taken;
        private final float before;
        private final float[] halfWidths;
        private final float[] upstream;
        private double base;

        private Way(WindowKey window, RockCover cover, Reach river, int cut, Descent descent, long id, List<WaterCave> taken, double base, float before) {
            this.window = window;
            this.cover = cover;
            this.river = river;
            this.cut = cut;
            this.descent = descent;
            this.taken = taken;
            this.base = base;
            this.before = before;
            this.halfWidths = halfWidths(river, cut, descent, id, before);
            this.upstream = new float[cut + 1];
            for (int point = cut - 1; point >= 0; point--) {
                upstream[point] = upstream[point + 1] + (float) Math.hypot(river.xs()[point + 1] - river.xs()[point], river.zs()[point + 1] - river.zs()[point]);
            }
        }

        @Override
        public double lead(float x, float z, double heading) {
            double leadX = Math.cos(base);
            double leadZ = Math.sin(base);
            float reach = 24f;
            float riseX = cover.ground(x + reach, z, 8f) - cover.ground(x - reach, z, 8f);
            float riseZ = cover.ground(x, z + reach, 8f) - cover.ground(x, z - reach, 8f);
            float rise = (float) Math.hypot(riseX, riseZ);
            if (Float.isFinite(rise) && rise > 1f) {
                double weight = 0.5D * Math.min(1D, rise / 16D);
                leadX += weight * riseX / rise;
                leadZ += weight * riseZ / rise;
            }
            leadX += push(x - window.wx() * WindowKey.SIZE) - push((window.wx() + 1) * WindowKey.SIZE - x);
            leadZ += push(z - window.wz() * WindowKey.SIZE) - push((window.wz() + 1) * WindowKey.SIZE - z);
            double turn = Math.atan2(leadZ, leadX) - base;
            base += Math.clamp(Math.atan2(Math.sin(turn), Math.cos(turn)), -DRIFT, DRIFT);
            return base;
        }

        private static double push(float distance) {
            return distance >= EDGE_PUSH ? 0D : 1.4D * (1D - Math.max(0f, distance) / EDGE_PUSH);
        }

        @Override
        public boolean enter(List<float[]> stations, float x, float z, float walked) {
            float along = before + walked;
            int level = descent.levelAt(along);
            float half = halfWidths[Math.min(stations.size(), halfWidths.length - 1)];
            if (!inside(window, x, z, WaterCaveShape.horizontalReach(half, config.roughness()) + 1f)) {
                return false;
            }
            for (int station = 0; station < stations.size(); station++) {
                float apart = WALL_REACH * (half + halfWidths[station]) + ROCK_BETWEEN;
                if ((stations.size() - station) * STEP > 1.4f * apart + STEP
                        && Math.hypot(stations.get(station)[0] - x, stations.get(station)[1] - z) < apart) {
                    return false;
                }
            }
            float top = coveredAt(level);
            if (cover.bed(x, z, WALL_REACH * half) < top || nearOwnRiver(x, z, along, top, half)) {
                return false;
            }
            for (WaterCave cave : taken) {
                if (blocks(cave, x, z, half, level - 8f, top)) {
                    return false;
                }
            }
            if (cover.ground(x, z, WALL_REACH * half) >= top) {
                return true;
            }
            return along < Descent.COVERED && walled(x, z, level);
        }

        private boolean nearOwnRiver(float x, float z, float along, float top, float half) {
            for (int point = 0; point <= cut; point++) {
                if (upstream[point] + along < 40f || river.grade()[point] - river.depth()[point] >= top) {
                    continue;
                }
                if (Math.hypot(river.xs()[point] - x, river.zs()[point] - z) < river.halfWidth()[point] + WALL_REACH * half + ROCK_BETWEEN) {
                    return true;
                }
            }
            return false;
        }
    }

    /** The room every station of the walk needs, which is a little more than the passage takes there. */
    private float[] halfWidths(Reach river, int cut, Descent descent, long id, float before) {
        float[] halfWidths = new float[(int) Math.ceil((descent.length() - before) / STEP) + 2];
        for (int station = 0; station < halfWidths.length; station++) {
            float along = before + station * STEP;
            float width = Math.max(halfWidth(descent, id, along), Math.max(halfWidth(descent, id, along - STEP), halfWidth(descent, id, along + STEP)));
            float mouth = mouthHalf(river, cut);
            halfWidths[station] = along >= descent.hall() ? Math.max(width, descent.hallHalfWidth()) : mouth + Math.min(1f, along / MOUTH_WIDENS) * (width - mouth);
        }
        return halfWidths;
    }

    /** Half-width of the passage and of the pools below its falls, without its mouth and hall. */
    private float halfWidth(Descent descent, long id, float along) {
        float width = between(config.radius(), CaveNoise.along(id, SALT_PROFILE, along, PROFILE_WAVE));
        for (Descent.Step step : descent.steps()) {
            width += 3f * pool(step, along);
        }
        return width;
    }

    /** From 0 to 1, how much of the pool below a fall is there. */
    private static float pool(Descent.Step step, float along) {
        float past = (along - step.at() - 5f) / 5f;
        return Math.abs(past) < 3f ? (float) StrictMath.exp(-past * past) * Math.min(1f, step.height() / 7f) : 0f;
    }

    /** Whether the ground around an open stretch reaches up to its water. */
    private boolean walled(float x, float z, int level) {
        int[] columnX = new int[RAYS + 1];
        int[] columnZ = new int[RAYS + 1];
        for (int ray = 0; ray < RAYS; ray++) {
            double angle = 2D * Math.PI * ray / RAYS;
            columnX[ray] = (int) Math.floor(x + OPEN_REACH * Math.cos(angle));
            columnZ[ray] = (int) Math.floor(z + OPEN_REACH * Math.sin(angle));
        }
        columnX[RAYS] = (int) Math.floor(x);
        columnZ[RAYS] = (int) Math.floor(z);
        HydrologySampleBuffer samples = new HydrologySampleBuffer(RAYS + 1);
        fine.sampleColumns(columnX, columnZ, samples);
        for (int column = 0; column <= RAYS; column++) {
            if (samples.ocean()[column] || samples.height()[column] < level) {
                return false;
            }
        }
        return true;
    }

    private static boolean blocks(WaterCave cave, float x, float z, float half, float bottom, float top) {
        for (WaterCave.Arm arm : cave.arms()) {
            for (int point = 0; point < arm.xs().length; point++) {
                if (arm.centre()[point] + arm.roof()[point] * ROOF_REACH + ROCK_BETWEEN >= bottom
                        && arm.centre()[point] - arm.floor()[point] * ROOF_REACH - ROCK_BETWEEN <= top
                        && Math.hypot(arm.xs()[point] - x, arm.zs()[point] - z) < WALL_REACH * (half + arm.halfWidth()[point]) + ROCK_BETWEEN) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Draws the walls, roof and floor around the walked line, or null where the rock over it is too thin. */
    private WaterCave.Arm passage(RockCover cover, Reach river, int cut, Descent descent, long id, float[] walkedXs, float[] walkedZs) {
        Line line = Line.of(walkedXs, walkedZs, descent);
        int points = line.xs().length;
        int[] level = new int[points];
        float[] centre = new float[points];
        float[] halfWidth = new float[points];
        float[] roof = new float[points];
        float[] floor = new float[points];
        float end = line.along()[points - 1];
        float hallHalf = descent.hallHalfWidth();
        float hallMiddle = descent.hall() + 0.45f * (end - descent.hall());
        float top = Float.NEGATIVE_INFINITY;
        int[] above = WaterCaveShape.waterAbove(line.level(), WaterCaveShape.distances(line.xs(), line.zs()));
        for (int point = 0; point < points; point++) {
            float s = line.along()[point];
            level[point] = line.level()[point];
            float width = halfWidth(descent, id, s);
            float high = config.headroom().min() + (config.headroom().max() - config.headroom().min()) * CaveNoise.along(id, SALT_PROFILE + 1L, s, PROFILE_WAVE);
            float deep = 2.2f + 1.8f * CaveNoise.along(id, SALT_PROFILE + 2L, s, PROFILE_WAVE);
            for (Descent.Step step : descent.steps()) {
                deep += (1f + 0.3f * step.height()) * pool(step, s);
            }
            float left = Math.clamp((s - 2f * STEP) / (MOUTH_WIDENS - 2f * STEP), 0f, 1f);
            width = mouthHalf(river, cut) + left * (width - mouthHalf(river, cut));
            deep = Math.max(1.5f, river.depth()[cut]) * (1f - left) + deep * left;
            high += 3f * (1f - left);
            float bump = (s - hallMiddle) / (0.38f * (end - descent.hall()));
            float hall = (float) StrictMath.exp(-bump * bump * bump * bump);
            width += hall * Math.max(0f, hallHalf - width);
            high += hall * Math.max(0f, 5f + 0.75f * hallHalf - high);
            deep += hall * Math.max(0f, 5.5f - deep);
            deep = Math.min(deep, WaterCaveShape.floorWithin(level[point] - bottom, config.roughness()));
            float landing = Math.clamp(1f - (end - s) / LANDING, 0f, 1f);
            float lift = landing * landing * (3f - 2f * landing) * (deep + 1.6f);
            width += landing * (0.45f * hallHalf + 1f - width) * 0.8f;
            centre[point] = level[point] + lift;
            // The roof follows a fall down slowly, so the water drops into a tall chamber.
            float sunk = point == 0 ? Float.NEGATIVE_INFINITY : top - ROOF_FALL * (s - line.along()[point - 1]);
            top = Math.max(level[point] + high, sunk);
            if (s >= Descent.COVERED || cover.ground(line.xs()[point], line.zs()[point], WALL_REACH * width) >= level[point] + MIN_ROOF * ROOF_REACH + ROOF_KEEP) {
                float under = Math.min(cover.ground(line.xs()[point], line.zs()[point], WALL_REACH * width),
                        cover.bed(line.xs()[point], line.zs()[point], WALL_REACH * width)) - ROOF_KEEP;
                float most = level[point] + (under - level[point]) / ROOF_REACH;
                if (most < level[point] + MIN_ROOF || under < above[point] + WaterCaveShape.OVER_LIP) {
                    return null;
                }
                top = Math.min(top, most);
            }
            halfWidth[point] = Math.max(2f, width);
            roof[point] = Math.max(MIN_ROOF, top - centre[point]);
            floor[point] = deep;
        }
        return new WaterCave.Arm(line.mouth(), line.xs(), line.zs(), level, centre, halfWidth, roof, floor);
    }

    private static float between(HydrologySettings.FloatRange range, float share) {
        return range.min() + (range.max() - range.min()) * share;
    }

    /** Whether the walls stay inside the window. A hall that was drawn in is wider than the way was walked. */
    private boolean keepsTo(WindowKey window, WaterCave.Arm arm) {
        for (int point = 0; point < arm.xs().length; point++) {
            if (!inside(window, arm.xs()[point], arm.zs()[point], WaterCaveShape.horizontalReach(arm.halfWidth()[point], config.roughness()) + 1f)) {
                return false;
            }
        }
        return true;
    }

    /** Whether rock is left between the passage and its own later bends. */
    private boolean apart(WaterCave.Arm arm) {
        float[] along = WaterCaveShape.distances(arm.xs(), arm.zs());
        for (int point = 0; point < along.length; point++) {
            for (int later = point + 1; later < along.length; later++) {
                float walls = WALL_REACH * (arm.halfWidth()[point] + arm.halfWidth()[later]);
                if (arm.level()[point] != arm.level()[later] && along[later] - along[point] > 1.5f * walls + 6f
                        && Math.hypot(arm.xs()[point] - arm.xs()[later], arm.zs()[point] - arm.zs()[later]) < walls + 2f) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean clearOfOthers(WaterCave.Arm arm, List<WaterCave> taken) {
        for (WaterCave cave : taken) {
            for (int point = 0; point < arm.xs().length; point++) {
                if (blocks(cave, arm.xs()[point], arm.zs()[point], arm.halfWidth()[point], arm.centre()[point] - arm.floor()[point],
                        arm.centre()[point] + arm.roof()[point])) {
                    return false;
                }
            }
        }
        return true;
    }

    /** The walked line with a station on either side of every fall. */
    private record Line(float[] xs, float[] zs, float[] along, int[] level, int mouth) {
        static Line of(float[] walkedXs, float[] walkedZs, Descent descent) {
            float[] walked = WaterCaveShape.distances(walkedXs, walkedZs);
            float scale = walked[walked.length - 1] / descent.length();
            List<float[]> stations = new ArrayList<>();
            List<Integer> heads = new ArrayList<>();
            int next = 0;
            List<Descent.Step> steps = descent.steps();
            int level = descent.top();
            for (int point = 0; point < walked.length; point++) {
                float s = walked[point] / scale;
                while (next < steps.size() && steps.get(next).at() <= s + 2f) {
                    Descent.Step step = steps.get(next++);
                    add(stations, heads, walkedXs, walkedZs, walked, (step.at() - LIP) * scale, level);
                    level -= step.height();
                    add(stations, heads, walkedXs, walkedZs, walked, (step.at() + LIP) * scale, level);
                }
                float passed = stations.isEmpty() ? Float.NEGATIVE_INFINITY : stations.getLast()[2];
                if (walked[point] - passed >= 1.5f) {
                    add(stations, heads, walkedXs, walkedZs, walked, walked[point], level);
                }
            }
            int points = stations.size();
            float[] xs = new float[points];
            float[] zs = new float[points];
            float[] along = new float[points];
            int[] levels = new int[points];
            int mouth = 0;
            for (int point = 0; point < points; point++) {
                xs[point] = stations.get(point)[0];
                zs[point] = stations.get(point)[1];
                along[point] = stations.get(point)[2] / scale;
                levels[point] = heads.get(point);
                if (along[point] <= 2f * STEP + 0.5f) {
                    mouth = point;
                }
            }
            return new Line(xs, zs, along, levels, mouth);
        }

        private static void add(List<float[]> stations, List<Integer> heads, float[] xs, float[] zs, float[] walked, float at, int level) {
            int segment = 0;
            while (segment < walked.length - 2 && walked[segment + 1] < at) {
                segment++;
            }
            float share = Math.clamp((at - walked[segment]) / (walked[segment + 1] - walked[segment]), 0f, 1f);
            stations.add(new float[]{xs[segment] + share * (xs[segment + 1] - xs[segment]), zs[segment] + share * (zs[segment + 1] - zs[segment]), at});
            heads.add(level);
        }
    }
}
