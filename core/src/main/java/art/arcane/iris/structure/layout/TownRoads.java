/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.structure.layout.GroundColumn.Kind;
import art.arcane.volmlib.util.math.RNG;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** The roads of a town: main roads out of its square, and lanes off them wherever there is room for more buildings. */
final class TownRoads {
    /** How far a main road goes on past the last thing beside it, fading into the ground. */
    static final int TRACK = 16;
    /** How far it goes on before that. */
    static final int PLAIN = 5;
    private static final int LANE_TRACK = 4;
    /** Over how many blocks a road out of the town fades into the ground. */
    private static final int FADE = 10;
    /** How high a road is built up where only its side lies over water or a drop, in blocks. */
    private static final int MAX_BANK = 6;
    private static final int MAX_LANES = 48;
    private static final double SHARED_TOLL = 3D;
    private static final double EXIT_SLOPE = 0.8D;
    private static final double EXIT_TURN = 300D;
    /** Up to which average slope of the land roads spread out evenly, and from which on they leave wherever they climb least. */
    private static final double EVEN_EXITS = 0.45D;
    private static final double CHEAP_EXITS = 0.65D;
    private static final double MAX_EXIT_COST = 9D;
    private static final double LANE_SLOPE = 0.7D;
    private static final double MAX_LANE_COST = 4D;
    private static final double LINK_CHANCE = 0.6D;
    /** How far the end of a track to the fields lies from the road it leaves, and how many cells to each side of it the land is looked at. */
    private static final int SHORTEST_TRACK = 18;
    private static final int LONGEST_TRACK = 54;
    private static final int FIELD_REACH = 4;
    private static final double FIELD_SLOPE = 0.45D;
    /** What steep land costs, in blocks further away. */
    private static final double FIELD_SLOPE_COST = 150D;
    private static final int TRACK_TRIES = 6;
    private static final double CLOSED = 1e6D;
    private static final int SHORE = 5;
    private static final int LEVEL_REACH = 4;
    private static final double RAGGED = 0.7D;
    /** The room railings take to each side of a bridge. */
    private static final double RAILINGS = 1.2D;
    private static final double SURFACE_WEAR = 0.85D;
    /** More than two ways to work out a distance differ by. */
    private static final double ROUNDING = 1e-9D;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    /** More than any height; half of what fits, so that heights can still be added to it. */
    private static final int FAR = Integer.MAX_VALUE / 2;

    private final IrisTownLayout settings;
    private final LayoutTerrain terrain;
    private final TownLand land;
    private final TownMap map;
    private final TownSquare square;
    private final GroundWear wear;
    private final List<TownRoad> roads = new ArrayList<>();
    /** The roads one can walk to from the square, by the last {@link #cover()}. */
    private final Set<TownRoad> joined = Collections.newSetFromMap(new IdentityHashMap<>());
    /** For every column the road that covers it, the sample nearest to it and how far that is. */
    private final int[] owners;
    private final int[] samples;
    private final float[] distances;
    /** The height of every column of the roads. */
    private final int[] levels;
    /** For every cell of the land the nearest sample of a road. */
    private final double[] remote;
    private final int[] nearestRoad;
    private final int[] nearestSample;

    TownRoads(IrisTownLayout settings, LayoutContext context, TownLand land, TownMap map, TownSquare square) {
        this.settings = settings;
        this.terrain = context.terrain();
        this.land = land;
        this.map = map;
        this.square = square;
        this.wear = GroundWear.of(context);
        this.owners = new int[map.size()];
        this.samples = new int[map.size()];
        this.distances = new float[map.size()];
        this.levels = new int[map.size()];
        this.remote = new double[land.size()];
        this.nearestRoad = new int[land.size()];
        this.nearestSample = new int[land.size()];
        Arrays.fill(owners, -1);
        Arrays.fill(remote, Double.MAX_VALUE);
    }

    List<TownRoad> roads() {
        return roads;
    }

    /**
     * Lays main roads from the square in all directions, each the cheapest way out of the town on its side.
     *
     * @param outside how much further than usual they lead beyond the town
     */
    void leave(int count, double radius, int outside, RNG rng) {
        double[] toll = new double[land.size()];
        Arrays.fill(toll, 1);
        int start = land.cell(square.x(), square.z());
        double first = rng.nextDouble() * 2 * Math.PI;
        double turn = 2 * Math.PI / count;
        double held = EXIT_TURN * Math.clamp((CHEAP_EXITS - steepness(radius)) / (CHEAP_EXITS - EVEN_EXITS), 0, 1);
        for (int index = 0; index < count; index++) {
            double heading = first + turn * (index + (rng.nextDouble() - 0.5D) * 0.4D);
            TownLand.Ways ways = land.ways(start, toll);
            int exit = exit(ways, heading, turn * 0.45D, held, radius + TRACK + outside);
            if (exit < 0) {
                continue;
            }
            TownRoad road = TownRoad.along(settings.getRoad(), true, points(ways.to(exit), new double[]{square.x(), square.z()}));
            int level = 0;
            while (level < road.length() - 1 && square.distance(road.x(level), road.z(level)) < square.radius() + 2) {
                level++;
            }
            road.grade(grade(road, level, square.level(), 0, 0));
            add(road);
            for (int cell = 0; cell < toll.length; cell++) {
                if (remote[cell] < 5 * TownLand.CELL && square.distance(land.x(cell), land.z(cell)) > square.radius() + 6) {
                    toll[cell] = SHARED_TOLL;
                }
            }
        }
    }

    /** How steep the land around the square is on average, in blocks up per block along. */
    private double steepness(double radius) {
        double steep = 0;
        int count = 0;
        for (int cell = 0; cell < land.size(); cell++) {
            if (square.distance(land.x(cell), land.z(cell)) <= radius) {
                steep += land.slope(cell);
                count++;
            }
        }
        return steep / Math.max(1, count);
    }

    /**
     * Where the cheapest way out in about a direction ends: on dry, gentle ground.
     *
     * @param held what a way pays to end aside of the direction
     */
    private int exit(TownLand.Ways ways, double heading, double window, double held, double distance) {
        int best = -1;
        double bestCost = MAX_EXIT_COST * distance;
        for (int cell = 0; cell < land.size(); cell++) {
            double away = square.distance(land.x(cell), land.z(cell));
            if (Math.abs(away - distance) > TownLand.CELL || !ways.reaches(cell) || land.slope(cell) > EXIT_SLOPE || land.isShore(cell, SHORE)) {
                continue;
            }
            double aside = Math.abs(Math.IEEEremainder(Math.atan2(land.z(cell) - square.z(), land.x(cell) - square.x()) - heading, 2 * Math.PI));
            double cost = ways.cost(cell) + held * aside;
            if (aside <= window && cost < bestCost) {
                best = cell;
                bestCost = cost;
            }
        }
        return best;
    }

    /**
     * Lays lanes until there is room for the buildings, or no place left for a lane.
     *
     * @param frontage how many blocks of road, counted on both sides, the buildings need
     * @param room     how far apart roads lie so that buildings fit between them
     */
    void branch(double radius, double frontage, double room, RNG rng) {
        layLanes(radius, frontage, room, rng);
        even();
    }

    private void layLanes(double radius, double frontage, double room, RNG rng) {
        boolean[] tried = new boolean[land.size()];
        for (int lane = 0; lane < MAX_LANES && !roads.isEmpty() && frontage(radius) < frontage; lane++) {
            int end = remotest(radius, room, tried);
            if (end < 0) {
                return;
            }
            tried[end] = true;
            BitSet starts = starts(radius);
            int[] way = land.wayBack(end, starts::get, MAX_LANE_COST * remote[end] + room);
            if (way == null) {
                continue;
            }
            TownRoad joined = roads.get(nearestRoad[way[0]]);
            int joinedAt = nearestSample[way[0]];
            TownRoad road = TownRoad.along(settings.getLane(), false, points(way, new double[]{joined.x(joinedAt), joined.z(joinedAt)}));
            road.grade(grade(road, joined.width() / 2 + 2, joined.height(joinedAt), 0, 0));
            road.branch(joined, false);
            add(road);
            if (rng.nextDouble() < LINK_CHANCE) {
                link(road, joined, radius, room);
            }
        }
    }

    /** Carries a lane on to another road when one is near, so the town does not only have dead ends. */
    private void link(TownRoad lane, TownRoad joined, double radius, double room) {
        int last = lane.length() - 1;
        Int2ObjectOpenHashMap<Joint> joints = new Int2ObjectOpenHashMap<>();
        for (TownRoad road : roads) {
            for (int sample = 0; sample < road.length() && road != lane; sample += TownLand.CELL) {
                double away = square.distance(road.x(sample), road.z(sample));
                boolean near = Math.hypot(road.x(sample) - lane.x(0), road.z(sample) - lane.z(0)) < 1.5D * room && road == joined
                        || away < square.radius() + room / 2 || away > radius;
                if (!near) {
                    joints.putIfAbsent(land.cell(road.x(sample), road.z(sample)), new Joint(road, sample));
                }
            }
        }
        int[] way = land.wayBack(land.cell(lane.x(last), lane.z(last)), joints::containsKey, MAX_LANE_COST * room);
        if (way == null) {
            return;
        }
        TownRoad other = joints.get(way[0]).road();
        int otherAt = joints.get(way[0]).sample();
        if (Math.hypot(other.x(otherAt) - lane.x(last), other.z(otherAt) - lane.z(last)) < room / 2) {
            return;
        }
        List<double[]> points = points(way, new double[]{other.x(otherAt), other.z(otherAt)});
        points.set(points.size() - 1, new double[]{lane.x(last), lane.z(last)});
        TownRoad road = TownRoad.along(settings.getLane(), false, points.reversed());
        int held = other.width() / 2 + 2;
        if (road.length() <= 2 * held + Math.abs(other.height(otherAt) - lane.height(last))) {
            return;
        }
        road.grade(grade(road, 1, lane.height(last), held, other.height(otherAt)));
        road.branch(lane, true);
        add(road);
    }

    /**
     * Lays a track off a road, to the gentlest free land that is not far from it.
     *
     * @param taken where neither a track nor the road it leaves from may lie
     * @return null when there is no such land
     */
    TownRoad track(WallPlanner.Held taken) {
        Int2ObjectOpenHashMap<Joint> joints = new Int2ObjectOpenHashMap<>();
        for (TownRoad road : roads) {
            for (int sample = 0; sample < road.length(); sample += TownLand.CELL) {
                int cell = land.cell(road.x(sample), road.z(sample));
                if (!land.isWet(cell) && !taken.isHeld(land.x(cell), land.z(cell))) {
                    joints.putIfAbsent(cell, new Joint(road, sample));
                }
            }
        }
        double[] toll = new double[land.size()];
        List<Field> fields = new ArrayList<>();
        for (int cell = 0; cell < toll.length; cell++) {
            boolean closed = taken.isHeld(land.x(cell), land.z(cell));
            toll[cell] = closed ? CLOSED : 1;
            if (!closed && !land.isShore(cell, SHORE)) {
                double away = Double.MAX_VALUE;
                for (int joint : joints.keySet()) {
                    away = Math.min(away, Distance.of(land.x(joint) - land.x(cell), land.z(joint) - land.z(cell)));
                }
                double steep = away < SHORTEST_TRACK || away > LONGEST_TRACK ? 1 : land.rise(cell, FIELD_REACH);
                if (steep <= FIELD_SLOPE) {
                    fields.add(new Field(cell, away, FIELD_SLOPE_COST * steep + away));
                }
            }
        }
        fields.sort(Comparator.comparingDouble(Field::cost).thenComparingInt(Field::cell));
        for (int attempt = 0; attempt < TRACK_TRIES && !fields.isEmpty(); attempt++) {
            Field field = fields.getFirst();
            fields.removeIf(other -> Math.hypot(land.x(other.cell()) - land.x(field.cell()), land.z(other.cell()) - land.z(field.cell())) < SHORTEST_TRACK);
            int[] way = land.wayBack(field.cell(), toll, joints::containsKey, MAX_EXIT_COST * field.away());
            if (way == null) {
                continue;
            }
            Joint joint = joints.get(way[0]);
            TownRoad track = TownRoad.along(settings.getLane(), false, points(way, new double[]{joint.road().x(joint.sample()), joint.road().z(joint.sample())}));
            track.grade(grade(track, joint.road().width() / 2 + 2, joint.road().height(joint.sample()), 0, 0));
            track.branch(joint.road(), false);
            add(track);
            even();
            return track;
        }
        return null;
    }

    /** The cell that is far enough from every road to need one of its own, the ones nearer to the square first. */
    private int remotest(double radius, double room, boolean[] tried) {
        int best = -1;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int cell = 0; cell < land.size(); cell++) {
            double away = square.distance(land.x(cell), land.z(cell));
            if (tried[cell] || remote[cell] < room || remote[cell] > 2 * room || away > radius || land.slope(cell) > LANE_SLOPE || land.isShore(cell, SHORE)) {
                continue;
            }
            double score = -Math.abs(remote[cell] - 1.3D * room) - 0.4D * away + room * wear.noise().grain(land.x(cell), land.z(cell)) * 0.5D;
            if (score > bestScore) {
                best = cell;
                bestScore = score;
            }
        }
        return best;
    }

    /** The cells of every road a lane may branch off from. */
    private BitSet starts(double radius) {
        BitSet starts = new BitSet(land.size());
        for (TownRoad road : roads) {
            for (int sample = 0; sample < road.length(); sample += TownLand.CELL) {
                double away = square.distance(road.x(sample), road.z(sample));
                int cell = land.cell(road.x(sample), road.z(sample));
                if (away > square.radius() + settings.getRoad().getWidth() && away < radius && !land.isWet(cell)) {
                    starts.set(cell);
                }
            }
        }
        return starts;
    }

    private double frontage(double radius) {
        int blocks = 0;
        for (TownRoad road : roads) {
            for (int sample = 0; sample < road.length(); sample++) {
                double away = square.distance(road.x(sample), road.z(sample));
                blocks += away > square.radius() && away < radius && road.runsAlong(sample) && !terrain.isWater((int) Math.round(road.x(sample)), (int) Math.round(road.z(sample))) ? 2 : 0;
            }
        }
        return blocks;
    }

    private List<double[]> points(int[] way, double[] start) {
        List<double[]> points = new ArrayList<>();
        points.add(start);
        for (int index = 1; index < way.length; index++) {
            if (index % 2 == 0 || index == way.length - 1) {
                points.add(new double[]{land.x(way[index]), land.z(way[index])});
            }
        }
        if (points.size() == 1) {
            points.add(new double[]{land.x(way[0]), land.z(way[0])});
        }
        return points;
    }

    /**
     * Leads a road along other points from one of its samples on; the first point is where it is at that sample.
     *
     * @param level the stretch of it that is kept level
     */
    void turnOff(TownRoad road, int sample, List<double[]> points, Level level) {
        TownRoad way = TownRoad.along(road.settings(), road.leaves(), points);
        way.grade(grade(way, 1, road.height(sample), 0, 0, level));
        road.turnOff(sample, way);
    }

    /** Lays all roads anew after some were led another way; {@link #turnOff} leaves that to be done once. */
    void cover() {
        for (int index = 0; index < owners.length; index++) {
            if (owners[index] >= 0) {
                owners[index] = -1;
                map.use(map.x(index), map.z(index), TownUse.FREE);
            }
        }
        for (int number = 0; number < roads.size(); number++) {
            roads.get(number).unshare();
            cover(number);
        }
        joined.clear();
        for (TownRoad road : roads) {
            int x = (int) Math.round(road.x(0));
            int z = (int) Math.round(road.z(0));
            int older = map.reach().contains(x, z) ? owners[map.index(x, z)] : -1;
            if (map.at(x, z) == TownUse.SQUARE || older >= 0 && joined.contains(roads.get(older))) {
                joined.add(road);
            }
        }
        even();
    }

    /** Whether the column is on the square or on a road one can walk to from there. */
    boolean isJoined(int x, int z) {
        TownUse use = map.at(x, z);
        return use == TownUse.SQUARE || use == TownUse.ROAD && joined.contains(roads.get(owners[map.index(x, z)]));
    }

    /**
     * Gives every column of the roads its height: the road's own, except where two of them meet at different heights or one
     * turns sharply on a slope. There it is spread out over the columns around, so that nobody has to jump.
     */
    private void even() {
        int[] highest = new int[levels.length];
        int[] lowest = new int[levels.length];
        int[] fromSquare = new int[levels.length];
        for (int index = 0; index < levels.length; index++) {
            boolean road = owners[index] >= 0;
            boolean open = road || map.at(map.x(index), map.z(index)) == TownUse.SQUARE;
            levels[index] = road ? roads.get(owners[index]).height(samples[index]) : square.level();
            highest[index] = open ? levels[index] : FAR;
            lowest[index] = open ? -levels[index] : FAR;
            fromSquare[index] = open && !road ? 0 : FAR;
        }
        spread(highest);
        spread(lowest);
        spread(fromSquare);
        for (int index = 0; index < levels.length; index++) {
            if (owners[index] >= 0) {
                int away = fromSquare[index];
                levels[index] = Math.clamp(Math.floorDiv(highest[index] - lowest[index], 2), square.level() - away, square.level() + away);
            }
        }
    }

    /** Lowers every column of the roads and the square until none is more than one over the columns beside it. */
    private void spread(int[] values) {
        IntArrayFIFOQueue changed = new IntArrayFIFOQueue();
        for (int index = 0; index < values.length; index++) {
            if (values[index] != FAR) {
                changed.enqueue(index);
            }
        }
        while (!changed.isEmpty()) {
            int index = changed.dequeueInt();
            for (int[] side : SIDES) {
                int x = map.x(index) + side[0];
                int z = map.z(index) + side[1];
                if (isOpen(x, z) && values[map.index(x, z)] > values[index] + 1) {
                    values[map.index(x, z)] = values[index] + 1;
                    changed.enqueue(map.index(x, z));
                }
            }
        }
    }

    private boolean isOpen(int x, int z) {
        TownUse use = map.at(x, z);
        return use == TownUse.ROAD || use == TownUse.SQUARE;
    }

    private void add(TownRoad road) {
        int number = roads.size();
        roads.add(road);
        cover(number);
        for (int sample = 0; sample < road.length(); sample += TownLand.CELL) {
            for (int cell = 0; cell < remote.length; cell++) {
                double awayX = land.x(cell) - road.x(sample);
                double awayZ = land.z(cell) - road.z(sample);
                if (awayX * awayX + awayZ * awayZ > remote[cell] * remote[cell] * (1 + ROUNDING)) {
                    continue;
                }
                double away = Math.hypot(awayX, awayZ);
                if (away < remote[cell]) {
                    remote[cell] = away;
                    nearestRoad[cell] = number;
                    nearestSample[cell] = sample;
                }
            }
        }
    }

    /** Gives a road the columns under it that no older one has. */
    private void cover(int number) {
        TownRoad road = roads.get(number);
        double half = road.width() / 2D;
        double bridged = half + (road.settings().getRailing() == null ? 0 : RAILINGS);
        int window = (int) Math.ceil(half + RAILINGS);
        for (int sample = 0; sample < road.length(); sample++) {
            int middleX = (int) Math.round(road.x(sample));
            int middleZ = (int) Math.round(road.z(sample));
            for (int x = middleX - window; x <= middleX + window; x++) {
                for (int z = middleZ - window; z <= middleZ + window; z++) {
                    double away = Math.hypot(x - road.x(sample), z - road.z(sample));
                    if (!map.reach().contains(x, z) || map.at(x, z) != TownUse.FREE && map.at(x, z) != TownUse.ROAD || away >= (terrain.isWater(x, z) ? bridged : half + RAGGED * (wear.noise().grain(x, z) - 0.5D))) {
                        continue;
                    }
                    int index = map.index(x, z);
                    if (owners[index] < 0 || owners[index] == number && away < distances[index]) {
                        owners[index] = number;
                        samples[index] = sample;
                        distances[index] = (float) away;
                        map.use(x, z, TownUse.ROAD);
                    } else if (owners[index] != number) {
                        road.share(sample, roads.get(owners[index]), samples[index]);
                    }
                }
            }
        }
    }

    /**
     * The heights of a road: the land with its bumps evened out, never climbing more than one block per block, and straight
     * from bank to bank over water.
     *
     * @param first how many samples at the start keep {@code firstHeight}; {@code last} and {@code lastHeight} do the same at the end
     */
    private int[] grade(TownRoad road, int first, int firstHeight, int last, int lastHeight) {
        return grade(road, first, firstHeight, last, lastHeight, null);
    }

    /** @param held a stretch that is level all along; null for none */
    private int[] grade(TownRoad road, int first, int firstHeight, int last, int lastHeight, Level held) {
        int length = road.length();
        double[] level = new double[length];
        int[] lowest = new int[length];
        for (int sample = 0; sample < length; sample++) {
            int x = (int) Math.round(road.x(sample));
            int z = (int) Math.round(road.z(sample));
            boolean wet = terrain.isWater(x, z);
            level[sample] = wet ? Double.NaN : terrain.ground(x, z);
            lowest[sample] = wet ? terrain.waterSurface(x, z) + 1 : terrain.minY();
        }
        for (int from = 0; from < length; from++) {
            if (!Double.isNaN(level[from])) {
                continue;
            }
            int to = from;
            while (to < length - 1 && Double.isNaN(level[to + 1])) {
                to++;
            }
            int highest = Arrays.stream(lowest, from, to + 1).max().orElse(terrain.minY()) + (to - from > LEVEL_REACH ? 1 : 0);
            double near = from == 0 ? highest : level[from - 1];
            double far = to == length - 1 ? highest : level[to + 1];
            for (int sample = from; sample <= to; sample++) {
                level[sample] = Math.max(highest, near + (far - near) * (sample - from + 1) / (to - from + 2));
                lowest[sample] = highest;
            }
            from = to;
        }
        int[] even = new int[length];
        for (int sample = 0; sample < length; sample++) {
            double sum = 0;
            int count = 0;
            for (int near = Math.max(0, sample - LEVEL_REACH); near <= Math.min(length - 1, sample + LEVEL_REACH); near++) {
                sum += level[near];
                count++;
            }
            even[sample] = Math.max(lowest[sample], (int) Math.round(sum / count));
        }
        int levelFrom = held == null ? length : Math.max(1, road.nearest(held.from()) - 1);
        int levelTo = held == null ? length : Math.min(length - 1, road.nearest(held.to()) + 1);
        int levelHeight = held == null ? 0 : height(even, lowest, levelFrom, levelTo, firstHeight, Math.max(0, levelFrom - first));
        Arrays.fill(even, Math.min(length, levelFrom), Math.min(length, levelTo + 1), levelHeight);
        int[] heights = new int[length];
        for (int sample = 0; sample < length; sample++) {
            int above = Integer.MIN_VALUE;
            int below = Integer.MAX_VALUE;
            int dry = Integer.MIN_VALUE;
            for (int other = 0; other < length; other++) {
                int apart = Math.abs(sample - other);
                above = Math.max(above, even[other] - apart);
                below = Math.min(below, even[other] + apart);
                dry = Math.max(dry, lowest[other] - apart);
            }
            int height = Math.max(dry, Math.floorDiv(above + below, 2));
            int fromStart = Math.max(0, sample - first);
            height = Math.clamp(height, firstHeight - fromStart, firstHeight + fromStart);
            if (last > 0) {
                int fromEnd = Math.max(0, length - 1 - sample - last);
                height = Math.clamp(height, lastHeight - fromEnd, lastHeight + fromEnd);
            }
            if (held != null) {
                int away = Math.max(0, Math.max(levelFrom - sample, sample - levelTo));
                height = Math.clamp(height, levelHeight - away, levelHeight + away);
            }
            heights[sample] = height;
        }
        return heights;
    }

    /** The height that suits a level stretch best: over all water in it, and within {@code climb} of the height the road starts at. */
    private static int height(int[] even, int[] lowest, int from, int to, int start, int climb) {
        int mean = (int) Math.round(Arrays.stream(even, from, to + 1).average().orElse(start));
        int dry = Arrays.stream(lowest, from, to + 1).max().orElse(mean);
        return Math.clamp(Math.max(mean, dry), start - climb, start + climb);
    }

    /** Notes that the road at the end of a plot's path has to lead there. */
    void lead(TownPlot plot) {
        int index = map.index(plot.pathX(plot.steps()), plot.pathZ(plot.steps()));
        if (owners[index] >= 0) {
            roads.get(owners[index]).lead(samples[index]);
        }
    }

    /** Forgets everything the roads lead to. */
    void release() {
        roads.forEach(TownRoad::release);
    }

    /** Ends every road soon after the last thing it leads to, where it is level with the land, and drops the ones that lead nowhere. */
    void trim() {
        for (TownRoad road : roads.reversed()) {
            road.end((int) Math.ceil(square.radius()), road.leaves() ? PLAIN : LANE_TRACK, FADE,
                    sample -> Math.abs(road.height(sample) - terrain.ground((int) Math.round(road.x(sample)), (int) Math.round(road.z(sample)))));
        }
    }

    /** Whether a road is laid on the column. */
    boolean isLaid(int x, int z) {
        return map.reach().contains(x, z) && strength(map.index(x, z)) > 0;
    }

    /** The height of the road or square that covers the column. */
    int level(int x, int z) {
        int index = map.index(x, z);
        return owners[index] < 0 ? square.level() : levels[index];
    }

    private double strength(int index) {
        return owners[index] < 0 ? 0 : roads.get(owners[index]).strength(samples[index]);
    }

    void pave(LayoutDraft draft) {
        List<boolean[]> bridges = roads.stream().map(road -> bridges(draft, road)).toList();
        for (int index = 0; index < owners.length; index++) {
            double strength = strength(index);
            if (strength > 0) {
                pave(draft, index, strength, bridges.get(owners[index])[samples[index]]);
            }
        }
        for (int index = 0; index < owners.length; index++) {
            if (strength(index) >= 1 && bridges.get(owners[index])[samples[index]]) {
                rail(draft, index);
            }
        }
    }

    /** Puts steps on steep climbs, once every column has its height. */
    void step(LayoutDraft draft) {
        for (int index = 0; index < owners.length; index++) {
            if (strength(index) >= 1) {
                step(draft, index);
            }
        }
    }

    private void pave(LayoutDraft draft, int index, double strength, boolean bridge) {
        int x = map.x(index);
        int z = map.z(index);
        TownRoad road = roads.get(owners[index]);
        int y = levels[index];
        IrisTownRoad settings = road.settings();
        if (bridge) {
            draft.shape(x, z, new GroundColumn(y, draft.isGap(x, z, y) ? Kind.DECK : Kind.GROUND, GroundSurface.paved(settings.getBridge()), this.settings.getClearance()));
            return;
        }
        double aside = distances[index] / (road.width() / 2D);
        boolean worn = strength < 1 ? 0.6D * aside + 0.5D * wear.at(x, z) > strength : wear.takes(x, z, SURFACE_WEAR);
        draft.shape(x, z, new GroundColumn(y, Kind.GROUND, worn ? GroundSurface.NATURAL : GroundSurface.paved(settings.getSurface()), this.settings.getClearance()));
    }

    /**
     * The samples at which a road is a bridge, from one bank to the other and over its whole width. Where only a side of it lies
     * over water or a drop, the ground is built up instead.
     */
    private boolean[] bridges(LayoutDraft draft, TownRoad road) {
        boolean[] bridges = new boolean[road.length()];
        int from = -1;
        boolean crosses = false;
        for (int sample = 0; sample <= road.end() + 1; sample++) {
            int over = 0;
            int columns = 0;
            for (double aside = (1 - road.width()) / 2D; sample <= road.end() && aside < road.width() / 2D; aside++) {
                double[] heading = road.heading(sample);
                int x = (int) Math.round(road.x(sample) - heading[1] * aside);
                int z = (int) Math.round(road.z(sample) + heading[0] * aside);
                boolean gap = draft.isGap(x, z, road.height(sample));
                over += gap ? 1 : 0;
                columns++;
                crosses |= gap && road.height(sample) - terrain.ground(x, z) > MAX_BANK;
            }
            crosses |= over > 0 && over == columns;
            if (over > 0) {
                from = from < 0 ? sample : from;
                continue;
            }
            if (from >= 0 && crosses) {
                Arrays.fill(bridges, from, sample, true);
            }
            from = -1;
            crosses = false;
        }
        return bridges;
    }

    private void rail(LayoutDraft draft, int index) {
        IrisMaterialPalette railing = roads.get(owners[index]).settings().getRailing();
        if (railing != null && isRim(map.x(index), map.z(index))) {
            draft.fence(map.x(index), map.z(index), new GroundFence(railing, 1));
        }
    }

    private void step(LayoutDraft draft, int index) {
        int x = map.x(index);
        int z = map.z(index);
        TownRoad road = roads.get(owners[index]);
        GroundColumn column = draft.column(x, z);
        IrisMaterialPalette steps = road.settings().getSteps();
        boolean paved = steps != null && road.isSteep(samples[index]) && column != null && column.surface().top() == road.settings().getSurface();
        if (paved && (isBelow(draft, x + 1, z, column.y()) || isBelow(draft, x - 1, z, column.y()) || isBelow(draft, x, z + 1, column.y()) || isBelow(draft, x, z - 1, column.y()))) {
            draft.shape(x, z, new GroundColumn(column.y(), Kind.GROUND, GroundSurface.paved(steps), column.headroom()));
        }
    }

    /** Whether the road ends beside the column, corners counted so that railings connect. */
    private boolean isRim(int x, int z) {
        for (int besideX = x - 1; besideX <= x + 1; besideX++) {
            for (int besideZ = z - 1; besideZ <= z + 1; besideZ++) {
                if (!isWay(besideX, besideZ) && terrain.isWater(besideX, besideZ)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether a road or the square takes the column. */
    boolean isWay(int x, int z) {
        return isLaid(x, z) || map.at(x, z) == TownUse.SQUARE;
    }

    private boolean isBelow(LayoutDraft draft, int x, int z, int y) {
        return isWay(x, z) && draft.ground(x, z) == y - 1;
    }

    /** Land for fields, how far it is from the nearest road and what it costs to choose it. */
    private record Field(int cell, double away, double cost) {
    }

    /** A stretch of a road between the two places on it that are nearest to these positions. */
    record Level(double[] from, double[] to) {
    }

    /** A place on a road where another one may join it. */
    private record Joint(TownRoad road, int sample) {
    }
}
