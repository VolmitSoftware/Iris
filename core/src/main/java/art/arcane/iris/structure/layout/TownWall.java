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

import art.arcane.iris.generation.procedural.BlockFace;

import java.util.ArrayList;
import java.util.List;

/** The wall around a town. Every main road is led through a gate near where it would cross the wall. */
final class TownWall {
    private static final BlockFace[] WAYS = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    /** How wide the lane between the houses and the foot of the wall is. */
    private static final int LANE = 3;
    /** Free blocks between a house and a tower, at least. */
    private static final int ALLEY = 2;
    /** Free land kept between the wall and the fields. */
    private static final int GLACIS = 2;
    private static final int GATE_SEARCH = 28;
    /** The same when no road finds a place for its gate within that. */
    private static final int FARTHEST_GATE = 4 * GATE_SEARCH;
    private static final int GATES_APART = 12;
    /** How many places for gates are given up because the wall beside them gets too tall, before the town is. */
    private static final int MOST_AVOIDED = 6;
    /** What bends, slopes and corners at a gate cost, in blocks of detour. */
    private static final double ASLANT = 10D;
    private static final double TURN = 14D;
    private static final double UNEVEN = 2D;
    private static final double BLOCKED = 1_000D;
    private static final double WET = 6D;
    /** How far a road runs straight before and behind its gate. */
    private static final int STRAIGHT = 5;
    private static final int LEAD_IN = 36;
    private static final int LEAD_OUT = 48;
    /** The same for a road with houses at its other end, which has to be back on its way soon. */
    private static final int SHORT_LEAD = 12;
    private static final int POINTS_APART = 6;
    /** How far a road has to be able to go straight on from its gate to do so, instead of back to where it went before, and how much the land may rise per block there. */
    private static final int LEAST_STRAIGHT = 30;
    private static final double GENTLE = 0.5D;

    private final WallPlanner wall;

    private TownWall(WallPlanner wall) {
        this.wall = wall;
    }

    /** How many blocks lie between what a town holds and the middle of its wall. */
    static int margin(IrisLayoutWall settings, PieceCatalog pieces) {
        return WallPlanner.reachInside(settings, pieces) + LANE;
    }

    /** How much the land may fall within the reach of the wall for it to be no taller than it should. */
    static int drop(IrisLayoutWall settings) {
        return WallPlanner.limit(settings) - settings.getHeight();
    }

    /**
     * A way for a road from one of its samples on, or its end there when it has no points.
     *
     * @param level the stretch through its gate and over the moat
     */
    private record Way(TownRoad road, int sample, List<double[]> points, TownRoads.Level level) {
    }

    /**
     * Plans the wall along an outline, leads the main roads through its gates and ends those that no gate has room for.
     * Houses may be left without a road by that.
     *
     * @return null when there is no room for any gate, or when the land is too steep for a wall
     */
    static TownWall around(TownOutline outline, IrisLayoutWall settings, LayoutContext context, LayoutDraft draft, TownRoads roads, TownMap map) {
        GateSearch search = new GateSearch(outline, settings, context, map);
        List<Passage> passages;
        WallPlanner wall;
        boolean stands;
        do {
            passages = search.passages();
            wall = new WallPlanner(context, draft, settings, outline.corners(), passages.stream().map(Passage::gate).toList(), (x, z) -> isNearBuilt(map, x, z));
            if (passages.isEmpty() || wall.gates().size() < passages.size()) {
                return context.refuse(LayoutRefusal.NO_ROOM);
            }
            stands = wall.endAtCliffs();
        } while (!stands && search.avoid(wall.steepGates()));
        if (!stands) {
            return context.refuse(LayoutRefusal.TOO_STEEP);
        }
        List<TownOutline.Crossing> closed = new ArrayList<>(outline.crossings());
        closed.removeAll(passages.stream().map(Passage::crossing).toList());
        Leading leading = new Leading(wall, context.terrain(), map);
        List<Way> ways = new ArrayList<>();
        passages.forEach(passage -> ways.add(leading.through(passage)));
        closed.forEach(crossing -> ways.add(leading.end(crossing)));
        TownWall enclosed = new TownWall(wall);
        enclosed.lead(ways, roads);
        for (int index = 0; index < map.size(); index++) {
            int x = map.x(index);
            int z = map.z(index);
            if (map.at(x, z) == TownUse.FREE && (wall.isThrough(x, z) || wall.takes(new LayoutBounds(x, z, x, z).grown(GLACIS)))) {
                map.use(x, z, TownUse.WALL);
            }
        }
        return enclosed;
    }

    private void lead(List<Way> ways, TownRoads roads) {
        for (Way way : ways) {
            if (way.points().isEmpty()) {
                way.road().stop(way.sample());
            } else {
                roads.turnOff(way.road(), way.sample(), way.points(), way.level());
                int sample = way.road().length() - 1;
                while (sample > way.sample() && !holds(way.road().x(sample - 1), way.road().z(sample - 1))) {
                    sample--;
                }
                way.road().lead(sample);
            }
        }
        roads.cover();
    }

    private static boolean isBuilt(TownUse use) {
        return use == TownUse.BUILDING || use == TownUse.GARDEN || use == TownUse.PATH || use == TownUse.SQUARE || use == TownUse.FURNITURE;
    }

    private static boolean isNearBuilt(TownMap map, int x, int z) {
        for (int besideX = x - ALLEY; besideX <= x + ALLEY; besideX++) {
            for (int besideZ = z - ALLEY; besideZ <= z + ALLEY; besideZ++) {
                if (isBuilt(map.at(besideX, besideZ))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether the position is behind the wall or taken by it. */
    boolean holds(double x, double z) {
        int columnX = (int) Math.round(x);
        int columnZ = (int) Math.round(z);
        return wall.isBehind(columnX, columnZ) || wall.takes(columnX, columnZ);
    }

    /** Leaves out the towers that the ground as it is planned now is too steep for; false when it is too steep without them as well. */
    boolean leaveOutTowers() {
        return wall.leaveOutTowers();
    }

    void raise() {
        wall.raise();
    }

    /** Closes the ways around its ends; false when one can not be closed. */
    boolean closeEnds(TownRoads roads) {
        return wall.closeEnds(roads::isWay);
    }

    /** Keeps trees and other objects of the land off the wall, the moat and the roads outside, once all ground is shaped. */
    void clearObjects() {
        wall.clearObjects();
    }

    /** Where a road leaves through a gate, and the sample it turns off to it at. */
    private record Passage(TownOutline.Crossing crossing, WallGate gate, int from) {
    }

    /** What a straight stretch of road costs: its length, and more for every column of it that lies in water or is blocked. */
    private static double leg(double[] from, double[] to, int width, LayoutTerrain terrain, WallPlanner.Held blocked) {
        double length = Math.hypot(to[0] - from[0], to[1] - from[1]);
        double cost = length;
        for (int along = 0; along <= length; along++) {
            for (int side = -1; side <= 1; side++) {
                double aside = side * (width / 2D + 1) / Math.max(1, length);
                int x = (int) Math.round(from[0] + (to[0] - from[0]) * along / Math.max(1, length) - (to[1] - from[1]) * aside);
                int z = (int) Math.round(from[1] + (to[1] - from[1]) * along / Math.max(1, length) + (to[0] - from[0]) * aside);
                cost += blocked.isHeld(x, z) ? BLOCKED : terrain.isWater(x, z) || !terrain.suits(x, z) ? WET / 3 : 0;
            }
        }
        return cost;
    }

    private static double turn(double[] heading, double[] from, double[] to) {
        double length = Math.max(1, Math.hypot(to[0] - from[0], to[1] - from[1]));
        return TURN * (1 - (heading[0] * (to[0] - from[0]) + heading[1] * (to[1] - from[1])) / length);
    }

    /** Looks for the place on the wall that suits a road best. */
    private static final class GateSearch {
        private final TownOutline outline;
        private final WallLine line;
        private final LayoutContext context;
        private final TownMap map;
        private final WallPlanner.GateRoom room;
        /** How much further the wall reaches that turns right beside a gate. */
        private final int corner;
        /** How much the land under a gate and the ends of the wall beside it may differ. */
        private final int drop;
        private final List<WallGate> avoided = new ArrayList<>();

        private GateSearch(TownOutline outline, IrisLayoutWall settings, LayoutContext context, TownMap map) {
            this.outline = outline;
            this.line = new WallLine(outline.corners());
            this.context = context;
            this.map = map;
            this.room = WallPlanner.gateRoom(settings, context.pieces());
            this.corner = settings.getThickness() / 2 + 1;
            this.drop = WallPlanner.limit(settings) - GateDrawing.opening(settings) - 2;
        }

        /** Keeps the next search away from gates that turned out to stand badly; false when there are none or it has tried enough. */
        private boolean avoid(List<WallGate> gates) {
            avoided.addAll(gates);
            return !gates.isEmpty() && avoided.size() <= MOST_AVOIDED;
        }

        /** The gates of all roads that need one or lead out of the town and find a place for it. */
        private List<Passage> passages() {
            List<Passage> passages = new ArrayList<>();
            for (int reach = GATE_SEARCH; passages.isEmpty() && reach <= FARTHEST_GATE; reach *= 2) {
                for (TownOutline.Crossing crossing : outline.crossings()) {
                    Passage passage = crossing.road().leaves() || crossing.road().needed() >= crossing.first() ? best(crossing, passages, reach) : null;
                    if (passage != null) {
                        passages.add(passage);
                    }
                }
            }
            return passages;
        }

        private Passage best(TownOutline.Crossing crossing, List<Passage> others, int reach) {
            double crossingX = crossing.road().x(crossing.first());
            double crossingZ = crossing.road().z(crossing.first());
            Passage best = null;
            double least = BLOCKED;
            for (int step = 0; step < line.length(); step++) {
                int x = line.x(step);
                int z = line.z(step);
                double away = Math.hypot(x - crossingX, z - crossingZ);
                if (away > reach || avoided.stream().anyMatch(gate -> Math.hypot(gate.x() - x, gate.z() - z) < room.reach())
                        || others.stream().anyMatch(other -> Math.hypot(other.gate().x() - x, other.gate().z() - z) < 2 * room.reach() + GATES_APART)) {
                    continue;
                }
                int side = line.side(step);
                for (BlockFace out : WAYS) {
                    double square = out.stepX() * line.outX(side) + out.stepZ() * line.outZ(side);
                    WallGate gate = new WallGate(x, z, out);
                    double fixed = away + (square < 0.95D || isNearCorner(step, side) ? ASLANT : 0) + UNEVEN * unevenness(gate) + waterAhead(gate);
                    if (square < 0.5D || fixed >= least || !WallPlaces.runsOn(line, side, gate, room.reach()) || !hasRoom(gate, ALLEY) || drop(gate) > drop) {
                        continue;
                    }
                    fixed += hasRoom(gate, ALLEY + corner) ? 0 : ASLANT;
                    for (int sample = leastTurn(crossing); sample < crossing.first(); sample++) {
                        double cost = fixed + approach(crossing, sample, gate);
                        if (cost < least) {
                            best = new Passage(crossing, gate, sample);
                            least = cost;
                        }
                    }
                }
            }
            return best;
        }

        /** The first sample a road may turn off at: not before the last thing beside it, unless that lies outside. */
        private static int leastTurn(TownOutline.Crossing crossing) {
            int used = crossing.road().used();
            return Math.max(0, used >= crossing.first() ? crossing.first() - SHORT_LEAD : Math.min(crossing.first() - 1, Math.max(used, crossing.first() - LEAD_IN)));
        }

        private double approach(TownOutline.Crossing crossing, int sample, WallGate gate) {
            TownRoad road = crossing.road();
            double[] at = {road.x(sample), road.z(sample)};
            double[] before = {gate.columnX(-room.back() - STRAIGHT, 0), gate.columnZ(-room.back() - STRAIGHT, 0)};
            double turns = turn(road.heading(sample), at, before) + turn(new double[]{gate.out().stepX(), gate.out().stepZ()}, at, before);
            return turns + sample - crossing.first() + LEAD_IN
                    + leg(at, before, road.width(), context.terrain(), (x, z) -> isBuilt(map.at(x, z)) || !outline.contains(x, z));
        }

        private boolean isNearCorner(int step, int side) {
            int next = side + 1 < line.corners().size() ? line.firstStep(side + 1) : line.length();
            return step - line.firstStep(side) <= room.reach() || next - step <= room.reach();
        }

        private int unevenness(WallGate gate) {
            int here = context.terrain().ground(gate.x(), gate.z());
            int ahead = room.front() + STRAIGHT;
            int behind = -room.back() - STRAIGHT;
            return Math.abs(context.terrain().ground(gate.columnX(ahead, 0), gate.columnZ(ahead, 0)) - here)
                    + Math.abs(context.terrain().ground(gate.columnX(behind, 0), gate.columnZ(behind, 0)) - here);
        }

        /** How far the land around a gate lies below its road or below the yard beside it. */
        private int drop(WallGate gate) {
            int highest = context.terrain().ground(gate.x(), gate.z());
            int lowest = highest;
            for (int ahead = -room.back() - ALLEY; ahead <= room.front() + 1; ahead++) {
                for (int sideways = -room.reach() - corner; sideways <= room.reach() + corner; sideways++) {
                    int ground = context.terrain().ground(gate.columnX(ahead, sideways), gate.columnZ(ahead, sideways));
                    lowest = Math.min(lowest, ground);
                    highest = Math.max(highest, ground);
                }
            }
            return highest - lowest;
        }

        /** What it costs that a road has to turn or bridge right outside, or leads on where the town does not belong. */
        private double waterAhead(WallGate gate) {
            double cost = 0;
            for (int ahead = room.front() + 1; ahead <= room.front() + SHORT_LEAD; ahead++) {
                int x = gate.columnX(ahead, 0);
                int z = gate.columnZ(ahead, 0);
                cost += context.terrain().isWater(x, z) || !context.terrain().suits(x, z) ? WET : 0;
            }
            return cost;
        }

        /** @param aside how many free blocks it needs to either side */
        private boolean hasRoom(WallGate gate, int aside) {
            for (int ahead = -room.back() - ALLEY; ahead <= room.front() + ALLEY; ahead++) {
                for (int sideways = -room.reach() - aside; sideways <= room.reach() + aside; sideways++) {
                    int x = gate.columnX(ahead, sideways);
                    int z = gate.columnZ(ahead, sideways);
                    if (isBuilt(map.at(x, z)) || !context.reach().contains(x, z) || context.terrain().isWater(x, z)) {
                        return false;
                    }
                }
            }
            return true;
        }
    }

    /** Finds the way of a road to its gate, and from there back to where it went before. */
    private record Leading(WallPlanner wall, LayoutTerrain terrain, TownMap map) {
        private Way end(TownOutline.Crossing crossing) {
            TownRoad road = crossing.road();
            int sample = crossing.first();
            int beside = road.width() / 2 + 1;
            while (sample > 0) {
                int x = (int) Math.round(road.x(sample));
                int z = (int) Math.round(road.z(sample));
                if (wall.isBehind(x, z) && !wall.takes(new LayoutBounds(x - beside, z - beside, x + beside, z + beside))) {
                    break;
                }
                sample--;
            }
            return new Way(road, sample, List.of(), null);
        }

        private Way through(Passage passage) {
            TownOutline.Crossing crossing = passage.crossing();
            TownRoad road = crossing.road();
            WallGate gate = passage.gate();
            int back = -gate.ahead(wall.inside(gate).x(), wall.inside(gate).z());
            int front = gate.ahead(wall.outside(gate).x(), wall.outside(gate).z());
            double[] out = {gate.out().stepX(), gate.out().stepZ()};
            TownRoads.Level level = new TownRoads.Level(new double[]{gate.columnX(-back, 0), gate.columnZ(-back, 0)},
                    new double[]{gate.columnX(front, 0), gate.columnZ(front, 0)});
            double[] outside = {gate.columnX(front + STRAIGHT, 0), gate.columnZ(front + STRAIGHT, 0)};
            boolean served = road.used() >= crossing.first();
            int furthest = Math.min(road.length() - 1, crossing.last() + (served ? SHORT_LEAD : LEAD_OUT));
            int to = -1;
            double least = BLOCKED;
            for (int sample = crossing.last(); sample <= furthest; sample++) {
                double[] at = {road.x(sample), road.z(sample)};
                double[] corner = corner(outside, out, at);
                double cost = crossing.last() - sample + turn(out, outside, corner) + turn(out, corner, at) + turn(road.heading(sample), corner, at)
                        + leg(outside, corner, road.width(), terrain, this::isBlocked) + leg(corner, at, road.width(), terrain, this::isBlocked);
                if (cost < least) {
                    least = cost;
                    to = sample;
                }
            }
            List<double[]> points = new ArrayList<>();
            points.add(new double[]{road.x(passage.from()), road.z(passage.from())});
            points.add(new double[]{gate.columnX(-back - STRAIGHT, 0), gate.columnZ(-back - STRAIGHT, 0)});
            points.add(level.from());
            points.add(level.to());
            points.add(outside);
            int straight = served ? 0 : straightOn(outside, out);
            if (to < 0 || straight >= LEAST_STRAIGHT) {
                int length = straight >= LEAST_STRAIGHT ? straight : LEAD_OUT;
                lead(points, new double[]{outside[0] + out[0] * length, outside[1] + out[1] * length});
                return new Way(road, passage.from(), points, level);
            }
            double[] at = {road.x(to), road.z(to)};
            lead(points, corner(outside, out, at));
            lead(points, at);
            int end = to;
            while (end < road.length() - 1 && isOutside(road, end + 1)) {
                end++;
            }
            for (int sample = to; sample < end; sample += POINTS_APART) {
                points.add(new double[]{road.x(sample), road.z(sample)});
            }
            points.add(new double[]{road.x(end), road.z(end)});
            return new Way(road, passage.from(), points, level);
        }

        /** How far a road can go straight on from a position over gentle, dry land. */
        private int straightOn(double[] from, double[] heading) {
            int before = terrain.ground((int) Math.round(from[0]), (int) Math.round(from[1]));
            for (int ahead = POINTS_APART; ahead <= LEAD_OUT; ahead += POINTS_APART) {
                int x = (int) Math.round(from[0] + heading[0] * ahead);
                int z = (int) Math.round(from[1] + heading[1] * ahead);
                int ground = terrain.ground(x, z);
                if (!map.reach().contains(new LayoutBounds(x, z, x, z).grown(POINTS_APART)) || isBlocked(x, z) || terrain.isWater(x, z) || !terrain.suits(x, z)
                        || Math.abs(ground - before) > GENTLE * POINTS_APART) {
                    return ahead - POINTS_APART;
                }
                before = ground;
            }
            return LEAD_OUT;
        }

        /** Where a road that goes straight on from a position turns to get to another one along the blocks; right there when that lies behind it. */
        private static double[] corner(double[] from, double[] heading, double[] to) {
            double ahead = Math.max(0, (to[0] - from[0]) * heading[0] + (to[1] - from[1]) * heading[1]);
            return new double[]{from[0] + heading[0] * ahead, from[1] + heading[1] * ahead};
        }

        /** Adds a straight stretch in short pieces, so that only its ends are rounded off. */
        private static void lead(List<double[]> points, double[] to) {
            double[] from = points.getLast();
            int pieces = (int) Math.round(Math.hypot(to[0] - from[0], to[1] - from[1]) / POINTS_APART);
            for (int piece = 1; piece <= pieces; piece++) {
                points.add(new double[]{from[0] + (to[0] - from[0]) * piece / pieces, from[1] + (to[1] - from[1]) * piece / pieces});
            }
        }

        private boolean isBlocked(int x, int z) {
            return wall.takes(x, z) || wall.isBehind(x, z) || isBuilt(map.at(x, z));
        }

        private boolean isOutside(TownRoad road, int sample) {
            int x = (int) Math.round(road.x(sample));
            int z = (int) Math.round(road.z(sample));
            return !wall.isBehind(x, z) && !wall.takes(x, z);
        }
    }
}
