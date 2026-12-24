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
import art.arcane.iris.structure.layout.WallSteps.Stop;
import art.arcane.iris.structure.layout.WallTrace.GateSpot;
import art.arcane.iris.structure.layout.WallTrace.TowerSpot;
import art.arcane.volmlib.util.math.RNG;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;

/** Where on its loop a wall has gates and towers and where it is left open, which is settled before it is led from one to the next. */
final class WallPlaces {
    private static final long OBJECT_SALT = 521L;
    private static final long SIZE_SALT = 523L;
    /** The widest water a wall crosses on an arch, in steps. */
    static final int MAX_ARCH = 7;
    private static final int END_TRIES = 10;
    /** How far from the water a wall ends that has no room for a tower there. */
    private static final int BARE_END = 2;
    /** Free blocks between a gate and the next tower, or the two would run together. */
    private static final int GATE_ROOM = 6;
    /** The same for a tower on a corner, which looks bare without one. */
    private static final int CORNER_ROOM = 2;
    /** How deep the steps of an aslant stretch are without towers. With some they are less deep than a tower is wide, so none looks bare without one. */
    private static final int BARE_STEP = 6;
    /** How far the wall leaves its loop at most to turn one square corner instead of several. */
    private static final int CORNER = 20;
    /** The part of its share of a run that a tower may stand away from the middle of it. */
    private static final int ASTRAY = 3;
    /** How far a wall runs straight on before its next step from the edge of a gate, and from that of a tower where it can. */
    private static final int BEYOND_GATE = 1;
    private static final int BEYOND_TOWER = 2;
    /** A step no deeper than this disappears inside a tower. */
    private static final int HIDDEN = 2;

    private final LayoutContext context;
    private final LayoutTerrain terrain;
    private final IrisLayoutWall settings;
    private final WallPlanner.Held held;
    private final WallLine line;
    private final WallLine.Nearest nearest;
    private final LayoutBounds area;
    private final List<GateSpot> gates = new ArrayList<>();
    private final List<TowerSpot> towers = new ArrayList<>();
    private final boolean[] wet;
    private final boolean[] open;
    /** How far the towers at the ends of the wall reach. */
    private final Int2IntOpenHashMap radii = new Int2IntOpenHashMap();

    /**
     * How a wall is led along its loop.
     *
     * @param close how close it keeps to a loop that runs aslant: 0 turns on square corners over short stretches, 1 takes steps, {@link #CLOSEST} small ones
     * @param off   the columns it had better keep off
     */
    record Lead(int close, LongOpenHashSet off) {
        static final Lead SQUARE = new Lead(0, new LongOpenHashSet());
        static final int CLOSEST = 2;
    }

    /**
     * What a tower needs around it.
     *
     * @param apart  how far its middle is from that of the next one at least
     * @param toGate free blocks between it and a gate
     * @param beside free blocks around it
     */
    private record Room(int radius, int apart, int toGate, int beside) {
    }

    /** @param cliffs columns the wall ends beside, because it can not stand there */
    WallPlaces(LayoutContext context, IrisLayoutWall settings, List<WallCorner> corners, List<WallGate> roads, WallPlanner.Held held, LongOpenHashSet cliffs, Lead lead) {
        this.context = context;
        this.terrain = context.terrain();
        this.settings = settings;
        this.held = held;
        RNG rng = new RNG(context.seed() + OBJECT_SALT);
        PieceDraw gateObjects = new PieceDraw(settings.getGates().getObjects(), context.pieces());
        List<WallCorner> loop = corners;
        List<GateSpot> planned = new ArrayList<>();
        for (WallGate gate : roads) {
            PieceDraw.Option object = gateObjects.draw(rng, PieceDraw.ANYWHERE);
            if (object != null) {
                gateObjects.place(object);
            }
            GateSpot spot = object == null ? new GateSpot(gate, 0, GateDrawing.reach(settings), GateDrawing.back(settings), GateDrawing.front(settings), null)
                    : new GateSpot(gate, 0, object.size().width() / 2, object.size().depth() / 2, object.size().depth() / 2, object);
            loop = ledThrough(loop, gate, spot.reach());
            planned.add(spot);
        }
        PieceDraw objects = new PieceDraw(settings.getTowers().getObjects(), context.pieces());
        int radius = WallTrace.towerRadius(settings, objects);
        line = new WallLine(WallSteps.through(stops(new WallLine(loop), planned), settings.getThickness() / 2 + 1, (radius == 0 ? BARE_STEP : 2 * radius) / Math.max(1, lead.close()), lead.close() == 0 ? CORNER : 0, (x, z) -> isBarred(x, z) || lead.off().contains(GroundWorks.key(x, z))));
        int outside = WallTrace.outside(settings, context.pieces()) + 2;
        area = overlap(bounds(line.corners()).grown(outside), context.reach());
        nearest = line.nearest(area, outside);
        wet = wetSteps();
        open = new boolean[line.length()];
        for (GateSpot spot : planned) {
            int step = nearestStep(spot.gate());
            if (!wet[step] && context.reach().contains(spot.gate().x(), spot.gate().z())) {
                gates.add(new GateSpot(spot.gate(), step, spot.reach(), spot.back(), spot.front(), spot.object()));
            }
        }
        openAtCliffs(cliffs);
        placeTowers(objects, radius, rng);
    }

    List<GateSpot> gates() {
        return gates;
    }

    List<TowerSpot> towers() {
        return towers;
    }

    /** Every column the wall may take. */
    LayoutBounds area() {
        return area;
    }

    /** Whether the wall is left out near a column of the line. */
    boolean isOpen(int x, int z) {
        return area.contains(x, z) && nearest.out(x, z) != WallLine.Nearest.FAR && open[nearest.step(x, z)];
    }

    /** The line of the wall in runs along an axis, through its gates and towers. */
    WallLine line() {
        return line;
    }

    /** Whether the wall had better keep off a column. */
    private boolean isBarred(int x, int z) {
        return !context.reach().contains(x, z) || terrain.isWater(x, z) || !terrain.suits(x, z) || held.isHeld(x, z);
    }

    /** What the wall leads through, in order: its gates and its corners. */
    private static List<Stop> stops(WallLine line, List<GateSpot> gates) {
        List<Integer> steps = new ArrayList<>();
        List<Stop> stops = new ArrayList<>();
        for (GateSpot spot : gates) {
            steps.add(nearestStep(line, spot.gate().x(), spot.gate().z()));
            stops.add(new Stop(spot.gate().x(), spot.gate().z(), spot.reach() + BEYOND_GATE, spot.gate().out().turned(1)));
        }
        for (int side = 0; side < line.corners().size(); side++) {
            int step = line.firstStep(side);
            if (IntStream.range(0, gates.size()).noneMatch(index -> between(line, steps.get(index), step) <= stops.get(index).room())) {
                steps.add(step);
                stops.add(new Stop(line.corners().get(side).x(), line.corners().get(side).z(), 0, null));
            }
        }
        return IntStream.range(0, stops.size()).boxed().sorted(Comparator.comparingInt(steps::get)).map(stops::get).toList();
    }

    /** How many steps lie between two of them, the short way around. */
    private static int between(WallLine line, int step, int other) {
        int away = Math.floorMod(step - other, line.length());
        return Math.min(away, line.length() - away);
    }

    private static LayoutBounds bounds(List<WallCorner> corners) {
        LayoutBounds bounds = null;
        for (WallCorner corner : corners) {
            LayoutBounds here = new LayoutBounds(corner.x(), corner.z(), corner.x(), corner.z());
            bounds = bounds == null ? here : bounds.union(here);
        }
        return bounds;
    }

    private static LayoutBounds overlap(LayoutBounds one, LayoutBounds other) {
        int minX = Math.max(one.minX(), other.minX());
        int minZ = Math.max(one.minZ(), other.minZ());
        return new LayoutBounds(minX, minZ, Math.max(minX, Math.min(one.maxX(), other.maxX())), Math.max(minZ, Math.min(one.maxZ(), other.maxZ())));
    }

    /** The loop bent so it runs straight across the road at a gate. */
    private static List<WallCorner> ledThrough(List<WallCorner> loop, WallGate gate, int reach) {
        WallLine line = new WallLine(loop);
        int side = line.side(nearestStep(line, gate.x(), gate.z()));
        List<WallCorner> led = new ArrayList<>();
        for (int index = 0; index < line.corners().size(); index++) {
            WallCorner corner = line.corners().get(index);
            if (!isReplaced(corner, gate, reach)) {
                led.add(corner);
            }
            if (index == side) {
                led.add(new WallCorner(gate.columnX(0, -reach), gate.columnZ(0, -reach)));
                led.add(new WallCorner(gate.columnX(0, reach), gate.columnZ(0, reach)));
            }
        }
        return led;
    }

    private static int nearestStep(WallLine line, int x, int z) {
        int nearest = 0;
        double least = Double.MAX_VALUE;
        for (int step = 0; step < line.length(); step++) {
            double away = Math.hypot(line.x(step) - x, line.z(step) - z);
            if (away < least) {
                least = away;
                nearest = step;
            }
        }
        return nearest;
    }

    /** Whether the loop leaves out a corner because of a gate that reaches as far to either side. */
    private static boolean isReplaced(WallCorner corner, WallGate gate, int reach) {
        return Math.abs(gate.sideways(corner.x(), corner.z())) <= reach && Math.hypot(corner.x() - gate.x(), corner.z() - gate.z()) <= 2 * reach;
    }

    /** Whether a loop led through a gate on one of its sides runs on from both of its ends, rather than back along it. */
    static boolean runsOn(WallLine line, int side, WallGate gate, int reach) {
        List<WallCorner> corners = line.corners();
        int before = side;
        int after = side + 1;
        while (before > side - corners.size() && isReplaced(corners.get(Math.floorMod(before, corners.size())), gate, reach)) {
            before--;
        }
        while (after < side + corners.size() && isReplaced(corners.get(after % corners.size()), gate, reach)) {
            after++;
        }
        WallCorner from = corners.get(Math.floorMod(before, corners.size()));
        WallCorner to = corners.get(after % corners.size());
        return gate.sideways(from.x(), from.z()) <= -reach && gate.sideways(to.x(), to.z()) >= reach;
    }

    private int nearestStep(WallGate gate) {
        return area.contains(gate.x(), gate.z()) ? nearest.step(gate.x(), gate.z()) : 0;
    }

    private boolean[] wetSteps() {
        boolean[] steps = new boolean[line.length()];
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                if (Math.abs(nearest.out(x, z)) <= settings.getThickness() / 2D && terrain.isWater(x, z)) {
                    steps[nearest.step(x, z)] = true;
                }
            }
        }
        return steps;
    }

    private void placeTowers(PieceDraw objects, int radius, RNG rng) {
        openOverWater(radius);
        if (radius == 0) {
            return;
        }
        Room room = new Room(radius, 2 * (radius + settings.getTowers().eaves()) + 1, GATE_ROOM, 1);
        List<Integer> stops = new ArrayList<>();
        boolean[] gaps = open.clone();
        for (int step = 0; step < line.length(); step++) {
            if (gaps[step] && !gaps[wrapped(step + 1)]) {
                endAt(step, 1, room, stops);
            } else if (!gaps[step] && gaps[wrapped(step + 1)]) {
                endAt(step + 1, -1, room, stops);
            }
        }
        Room corner = new Room(radius, room.apart(), CORNER_ROOM, 1);
        Room bend = new Room(radius, Math.max(room.apart(), settings.getTowers().getSpacing() / 2), CORNER_ROOM, 1);
        List<Integer> outward = IntStream.range(0, line.corners().size()).filter(line::sticksOut).boxed().sorted(Comparator.comparingInt(side -> -line.longer(side))).toList();
        for (boolean isDeep : new boolean[]{true, false}) {
            for (int side : outward) {
                int at = line.firstStep(side);
                if (line.shorter(side) > 2 * radius + 1 == isDeep && (isDeep || !isCramped(at, radius)) && isClear(at, isDeep ? corner : bend, stops)) {
                    stops.add(at);
                }
            }
        }
        addAlongRuns(room, stops);
        openScraps(run -> true, stops);
        stops.sort(Comparator.naturalOrder());
        for (int step : stops) {
            PieceDraw.Option object = objects.draw(rng, PieceDraw.ANYWHERE);
            if (object != null) {
                objects.place(object);
            } else if (settings.getTowers().getShape() == WallTowerShape.NONE) {
                continue;
            }
            towers.add(new TowerSpot(tower(step, radii.getOrDefault(step, radius), object != null), step, object));
        }
    }

    private void openAtCliffs(LongOpenHashSet cliffs) {
        for (int x = area.minX(); x <= area.maxX() && !cliffs.isEmpty(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                if (cliffs.contains(GroundWorks.key(x, z)) && nearest.out(x, z) != WallLine.Nearest.FAR && !isGate(nearest.step(x, z))) {
                    open[nearest.step(x, z)] = true;
                }
            }
        }
    }

    /** Leaves the wall out where it would have to wade, and where only a scrap of it would stand between two such places. */
    private void openOverWater(int radius) {
        int length = line.length();
        for (int step = 0; step < length; step++) {
            if (wet[step] && !wet[wrapped(step - 1)]) {
                int end = step;
                while (wet[wrapped(end + 1)] && end - step < length) {
                    end++;
                }
                if (end - step + 1 > MAX_ARCH) {
                    openAll(step, end);
                }
            }
        }
        if (allOf(wet)) {
            Arrays.fill(open, true);
        }
        openScraps(run -> run < shortest(settings, radius), List.of());
    }

    /** How many steps of wall are worth building between two gaps. */
    static int shortest(IrisLayoutWall settings, int radius) {
        return Math.max(4 * radius + 6, settings.getTowers().getSpacing());
    }

    /** Leaves out every run between two gaps that is short enough and has neither a gate nor a tower. */
    private void openScraps(IntPredicate isShort, List<Integer> stops) {
        int length = line.length();
        for (int step = 0; step < length; step++) {
            if (open[step] || !open[wrapped(step - 1)]) {
                continue;
            }
            int from = step;
            int end = step;
            while (!open[wrapped(end + 1)]) {
                end++;
            }
            int last = end - from;
            if (isShort.test(last + 1) && gates.stream().noneMatch(gate -> Math.floorMod(gate.step() - from, length) <= last)
                    && stops.stream().noneMatch(stop -> Math.floorMod(stop - from, length) <= last)) {
                openAll(from, end);
            }
        }
    }

    private static boolean allOf(boolean[] steps) {
        for (boolean step : steps) {
            if (!step) {
                return false;
            }
        }
        return true;
    }

    private void openAll(int from, int to) {
        for (int step = from; step <= to; step++) {
            open[wrapped(step)] = true;
        }
    }

    /** Ends the wall beside a gap with a tower on dry ground, a slim one where there is no room for another, and opens the wall between the two. */
    private void endAt(int gap, int way, Room room, List<Integer> stops) {
        int slim = Math.min(room.radius(), settings.getThickness() / 2 + 1);
        if (hasEnd(gap, way, room, stops) || settings.getTowers().getObjects().isEmpty() && hasEnd(gap, way, new Room(slim, room.radius() + slim + 3, CORNER_ROOM, 0), stops)) {
            return;
        }
        for (int away = 1; away <= BARE_END && !isGate(wrapped(gap + way * away)); away++) {
            open[wrapped(gap + way * away)] = true;
        }
    }

    /** Whether the wall ends well there: at a tower that stands or finds room, or not at all. */
    private boolean hasEnd(int gap, int way, Room room, List<Integer> stops) {
        for (int away = 1; away <= room.radius() + END_TRIES; away++) {
            int step = wrapped(gap + way * away);
            if (open[step]) {
                return true;
            }
            if (isGate(step)) {
                return false;
            }
            boolean stands = stops.contains(step);
            if (stands || away > room.radius() && isClear(step, room, stops)) {
                for (int between = 1; between < away; between++) {
                    open[wrapped(gap + way * between)] = true;
                }
                if (!stands) {
                    stops.add(step);
                    radii.put(step, room.radius());
                }
                return true;
            }
        }
        return false;
    }

    private boolean isGate(int step) {
        for (GateSpot gate : gates) {
            if (between(line, step, gate.step()) <= gate.reach()) {
                return true;
            }
        }
        return false;
    }

    private void addAlongRuns(Room room, List<Integer> stops) {
        List<int[]> taken = new ArrayList<>();
        for (int stop : stops) {
            taken.add(new int[]{stop - room.radius(), stop + room.radius()});
        }
        for (GateSpot gate : gates) {
            taken.add(new int[]{gate.step() - gate.reach(), gate.step() + gate.reach()});
        }
        int length = line.length();
        int spacing = Math.max(room.apart() + 2, settings.getTowers().getSpacing());
        taken.sort(Comparator.comparingInt(span -> span[0]));
        if (taken.isEmpty()) {
            int count = Math.max(3, Math.round((float) length / spacing));
            for (int index = 0; index < count; index++) {
                addNear(index * length / count, length / count / ASTRAY, room, stops);
            }
            return;
        }
        for (int index = 0; index < taken.size(); index++) {
            int from = taken.get(index)[1];
            int to = index + 1 < taken.size() ? taken.get(index + 1)[0] : taken.getFirst()[0] + length;
            int count = Math.round((float) (to - from) / spacing) - 1;
            for (int along = 1; along <= count; along++) {
                addNear(from + (to - from) * along / (count + 1), (to - from) / (count + 1) / ASTRAY, room, stops);
            }
        }
    }

    /** Puts a tower where it stands best near a step: rather on a corner that sticks out, and in no notch. */
    private void addNear(int wanted, int reach, Room room, List<Integer> stops) {
        int best = -1;
        int least = Integer.MAX_VALUE;
        for (int step = wanted - reach; step <= wanted + reach; step++) {
            int cost = Math.abs(step - wanted) + (isCorner(step) ? 0 : reach) + (isCramped(step, room.radius()) ? 2 * reach : 0);
            if (cost < least && !isNotched(step, room.radius()) && isClear(wrapped(step), room, stops)) {
                best = wrapped(step);
                least = cost;
            }
        }
        if (best >= 0) {
            stops.add(best);
        }
    }

    /** What a corner is looked for by: its side and how many steps away it is. */
    private interface CornerMatch {
        boolean test(int side, int away);
    }

    /** Whether the wall sticks out at a step. */
    private boolean isCorner(int step) {
        return anyCorner(step, (side, away) -> away == 0 && line.sticksOut(side));
    }

    /** Whether a tower at the step would stand in a notch of the wall. */
    private boolean isNotched(int step, int radius) {
        return anyCorner(step, (side, away) -> away <= radius && !line.sticksOut(side));
    }

    /** Whether the wall takes its next step right beside a tower at the step. */
    private boolean isCramped(int step, int radius) {
        return anyCorner(step, (side, away) -> away > HIDDEN && away < radius + BEYOND_TOWER);
    }

    private boolean anyCorner(int step, CornerMatch match) {
        return IntStream.range(0, line.corners().size()).anyMatch(side -> match.test(side, between(line, wrapped(step), line.firstStep(side))));
    }

    /** Whether a tower at the step stands dry, in reach and away from the gates and other towers. */
    private boolean isClear(int step, Room room, List<Integer> stops) {
        int radius = room.radius();
        int x = line.x(step);
        int z = line.z(step);
        if (open[wrapped(step)] || !context.reach().contains(new LayoutBounds(x, z, x, z).grown(radius + 1 + settings.getTowers().eaves()))) {
            return false;
        }
        for (int stop : stops) {
            if (Math.max(Math.abs(line.x(stop) - x), Math.abs(line.z(stop) - z)) < room.apart()) {
                return false;
            }
        }
        for (GateSpot gate : gates) {
            int sideways = Math.abs(gate.gate().sideways(x, z));
            int ahead = gate.gate().ahead(x, z);
            if (sideways < gate.reach() + radius + room.toGate() && ahead > -gate.back() - radius - 3 && ahead < gate.front() + radius + 3) {
                return false;
            }
        }
        int reach = radius + room.beside();
        for (int besideX = x - reach; besideX <= x + reach; besideX++) {
            for (int besideZ = z - reach; besideZ <= z + reach; besideZ++) {
                if (terrain.isWater(besideX, besideZ) || held.isHeld(besideX, besideZ)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** The tower on a step, of a size of its own unless the entry's object or a tight spot sets how far it may reach. */
    private WallTower tower(int step, int room, boolean isObject) {
        int side = line.side(step);
        int before = line.firstStep(side) == step ? Math.floorMod(side - 1, line.corners().size()) : side;
        BlockFace inward = WallDrawing.face(-line.outX(side) - line.outX(before) * 0.9D, -line.outZ(side) - line.outZ(before) * 0.9D);
        boolean round = settings.getTowers().getShape() == WallTowerShape.ROUND && settings.getKind() == WallKind.STONE;
        RNG rng = new RNG((long) (new LayoutNoise(context.seed() + SIZE_SALT).grain(line.x(step), line.z(step)) * Long.MAX_VALUE));
        int drawn = settings.getTowers().drawRadius(rng);
        return new WallTower(line.x(step), line.z(step), isObject ? room : Math.min(room, drawn), settings.getTowers().drawRise(rng), round, inward);
    }

    private int wrapped(int step) {
        return Math.floorMod(step, line.length());
    }
}
