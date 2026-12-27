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
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.structure.layout.GroundColumn.Kind;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Plans a defensive wall around a town or a compound. Create it as soon as the loop and the roads through it are known, keep
 * buildings off the columns it {@link #takes}, and {@link #raise} it once the ground is shaped and the roads are laid.
 */
public final class WallPlanner {
    /** The recipe param that tells an object in a wall how high the walk is above its ground. */
    public static final String RAMPART = "rampart";
    private static final long WEAR_SALT = 563L;
    private static final long STAKE_SALT = 569L;
    private static final long OBJECT_SALT = 571L;
    /** How far the ground under a tower has to stand over the land beside it to show stone, and how wide its rim is, in blocks. */
    private static final int PLINTH = 2;
    private static final int LEAST_HEIGHT = 3;
    /** How far behind the wall the yard is kept from rising over it, the land in front of it too where that is possible, and how much higher the walk is at least. */
    private static final int YARD = 4;
    private static final int OVER_YARD = 2;
    /** Trees are cleared this far above the battlements. */
    private static final int CLEARANCE = 3;
    /** How far over the walk no crown may hang. */
    private static final int CROWNS = 16;
    /** How far before and behind a gate the ground is level with its road. */
    private static final int LEVEL = 3;
    /** How far beside a gate and the roads outside nothing of the land stands, and how high over those roads nothing hangs. */
    private static final int STRIP = 3;
    private static final int OVER_ROAD = 6;
    private static final int MAX_GRADE = 12;
    /** How much taller than twice its height a wall may stand down to the ground at its foot, which is about as deep as the wall itself is high with its battlements. */
    private static final int TALLER = 3;
    private static final int CLIFF_PASSES = 12;
    /** How many steps to either side of an edge its fall is measured over. */
    private static final int EDGE = 2;
    /** How high the masonry stands that closes the way around the ends of a wall, and how far out of the wall that way is looked for. */
    private static final int END_HEIGHT = 4;
    private static final int AROUND = 12;
    /** What a column of it costs on the line of the wall, one more for each block beside that, and how many times as much in another biome. */
    private static final int AWAY = 8;
    private static final int STRANGE = 4;
    /** How much of a wall may be left out at cliffs before there is none to speak of. */
    private static final double MOST_OPEN = 0.15D;

    private final LayoutContext context;
    private final LayoutDraft draft;
    private final LayoutTerrain terrain;
    private final IrisLayoutWall settings;
    private final List<WallCorner> corners;
    private final List<WallGate> roads;
    private final Held held;
    /** The columns it raised any masonry on. */
    private final LongOpenHashSet walled = new LongOpenHashSet();
    private WallTrace trace;
    /** The walk it was raised with. */
    private WallLevels raised;

    /**
     * @param corners the loop the middle of the wall follows, at least three corners in either direction
     * @param roads   where roads pass through it, on the loop or near it
     * @param held    columns something else has; towers and stairs keep off them
     */
    public WallPlanner(LayoutContext context, LayoutDraft draft, IrisLayoutWall settings, List<WallCorner> corners, List<WallGate> roads, Held held) {
        this.context = context;
        this.draft = draft;
        this.terrain = context.terrain();
        this.settings = settings;
        this.corners = corners;
        this.roads = roads;
        this.held = held;
        this.trace = trace(new LongOpenHashSet(), WallPlaces.Lead.SQUARE);
    }

    /** Which columns a wall has to leave to something else. */
    public interface Held {
        boolean isHeld(int x, int z);
    }

    /** How many blocks beyond its corners a wall with these settings may reach. */
    public static int reachOutside(IrisLayoutWall settings, PieceCatalog pieces) {
        return WallTrace.outside(settings, pieces);
    }

    /** How many blocks inside its corners a wall with these settings may reach. */
    public static int reachInside(IrisLayoutWall settings, PieceCatalog pieces) {
        return WallTrace.widest(settings, pieces) + settings.getTowers().eaves();
    }

    /** The room the widest gate with these settings needs. */
    public static GateRoom gateRoom(IrisLayoutWall settings, PieceCatalog pieces) {
        PieceDraw objects = new PieceDraw(settings.getGates().getObjects(), pieces);
        GateRoom drawn = new GateRoom(GateDrawing.reach(settings), GateDrawing.back(settings), GateDrawing.front(settings));
        if (objects.isEmpty()) {
            return drawn;
        }
        GateRoom object = new GateRoom(objects.width() / 2, objects.depth() / 2, objects.depth() / 2);
        return !objects.runsOut() ? object
                : new GateRoom(Math.max(drawn.reach, object.reach), Math.max(drawn.back, object.back), Math.max(drawn.front, object.front));
    }

    /** How far a gate reaches from its middle to either side, back into the site and out of it. */
    public record GateRoom(int reach, int back, int front) {
    }

    /** The gates that stand; a road that meets the wall in water gets none. */
    public List<WallGate> gates() {
        return trace.gates().stream().map(WallTrace.GateSpot::gate).toList();
    }

    /** Whether the wall, a tower, a gate or the moat needs one of the columns. */
    public boolean takes(LayoutBounds plot) {
        for (int x = plot.minX(); x <= plot.maxX(); x++) {
            for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                if (takes(x, z)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether the column lies behind the wall and is free of it. */
    public boolean isInside(int x, int z) {
        return !takes(x, z) && isBehind(x, z);
    }

    /** Whether the wall, a tower, a gate or the moat needs the column. */
    boolean takes(int x, int z) {
        return trace.takes(x, z) || trace.isUnderEaves(x, z);
    }

    /** Whether the column lies within the loop, also where the wall stands. */
    boolean isBehind(int x, int z) {
        return trace.line().contains(x, z);
    }

    /** Whether the column lies behind the wall and nothing of it stands there; buildings may touch the wall. */
    boolean leavesOpen(int x, int z) {
        return trace.isFree(x, z) && !trace.isUnderEaves(x, z) && isBehind(x, z);
    }

    /** The column on the road through a gate where the level ground behind it ends. */
    public WallCorner inside(WallGate gate) {
        int back = spot(gate).back() + LEVEL;
        return new WallCorner(gate.columnX(-back, 0), gate.columnZ(-back, 0));
    }

    /** The column on the road through a gate just outside of everything that belongs to it, also of the bridge over the moat. */
    public WallCorner outside(WallGate gate) {
        int ahead = trace.beyond(spot(gate));
        return new WallCorner(gate.columnX(ahead, 0), gate.columnZ(ahead, 0));
    }

    private WallTrace.GateSpot spot(WallGate gate) {
        for (WallTrace.GateSpot spot : trace.gates()) {
            if (spot.gate().equals(gate)) {
                return spot;
            }
        }
        throw new IllegalArgumentException("The wall has no gate " + gate);
    }

    /**
     * Fits the wall to steep land before anything is laid out around it: with fewer towers, and when that is not enough, close to
     * its loop instead of on square corners and off the columns it stands too tall on.
     *
     * @return false when some of it would stand much taller than it should all the same
     */
    boolean settle() {
        return settle(new LongOpenHashSet());
    }

    private boolean settle(LongOpenHashSet cliffs) {
        LongOpenHashSet tall = new LongOpenHashSet();
        for (int close = 1; close <= WallPlaces.Lead.CLOSEST; close++) {
            if (leaveOutTowers()) {
                return true;
            }
            tall.addAll(tooTall(plain(heights())));
            trace = trace(cliffs, new WallPlaces.Lead(close, tall));
        }
        return leaveOutTowers();
    }

    private WallTrace trace(LongOpenHashSet cliffs, WallPlaces.Lead lead) {
        return new WallTrace(context, settings, corners, roads, held, cliffs, lead);
    }

    /**
     * Leaves out the towers the land is too steep for: the walk runs level through each and has to come down between them.
     *
     * @return false when some of the wall would stand much taller than it should without them as well
     */
    boolean leaveOutTowers() {
        if (!isTooTall()) {
            return true;
        }
        List<WallTrace.TowerSpot> others = new ArrayList<>(trace.towers());
        List<WallTrace.TowerSpot> kept = new ArrayList<>(others.stream().filter(trace::isEnd).toList());
        others.removeAll(kept);
        others.sort(Comparator.comparingInt(spot -> -trace.sticksOut(spot)));
        trace.keep(kept);
        if (isTooTall()) {
            return false;
        }
        add(others, kept);
        trace.keep(kept);
        return true;
    }

    /** Puts back as many of the towers as the wall can stand with, the first ones first. */
    private void add(List<WallTrace.TowerSpot> towers, List<WallTrace.TowerSpot> kept) {
        kept.addAll(towers);
        trace.keep(kept);
        if (towers.isEmpty() || !isTooTall()) {
            return;
        }
        kept.subList(kept.size() - towers.size(), kept.size()).clear();
        if (towers.size() > 1) {
            int half = (towers.size() + 1) / 2;
            add(towers.subList(0, half), kept);
            add(towers.subList(half, towers.size()), kept);
        }
    }

    /** Whether the land is so steep that some of the wall or of its towers would stand much taller than it should to get down to the ground. */
    boolean isTooTall() {
        Heights heights = heights();
        return !tooSteep(heights).isEmpty() || !tooTall(plain(heights)).isEmpty();
    }

    /**
     * Ends the wall at towers beside every cliff it would stand too tall on, as it does beside water.
     *
     * @return false when it is still too tall somewhere, or when too little of it is left
     */
    boolean endAtCliffs() {
        LongOpenHashSet cliffs = new LongOpenHashSet();
        for (int pass = 0; pass < CLIFF_PASSES; pass++) {
            Heights heights = heights();
            List<WallLevels.Stretch> steep = tooSteep(heights);
            LongOpenHashSet edges = edges(steep.isEmpty() ? tall(heights) : steep);
            if (edges.isEmpty() || settle(cliffs)) {
                return cliffs.isEmpty() || openShare() <= MOST_OPEN;
            }
            cliffs.addAll(edges);
            trace = trace(cliffs, WallPlaces.Lead.SQUARE);
        }
        return false;
    }

    /** The gates that stand too tall, which the wall can not end beside as it does at other cliffs. */
    List<WallGate> steepGates() {
        Heights heights = heights();
        LongOpenHashSet tall = tooTall(plain(heights));
        List<WallLevels.Stretch> steep = tooSteep(heights);
        return trace.gates().stream().filter(spot -> {
            int span = trace.span(spot.step());
            return steep.stream().anyMatch(stretch -> stretch.contains(spot.step(), trace.line().length()))
                    || tall.longStream().anyMatch(column -> trace.span(trace.step(GroundWorks.x(column), GroundWorks.z(column))) == span);
        }).map(WallTrace.GateSpot::gate).toList();
    }

    /** How much of its line the wall leaves open where there is no water. */
    private double openShare() {
        int open = 0;
        for (int step = 0; step < trace.line().length(); step++) {
            open += trace.isOpen(step) && !terrain.isWater(trace.line().x(step), trace.line().z(step)) ? 1 : 0;
        }
        return (double) open / trace.line().length();
    }

    /** How high the walk may be over the lowest ground beside it. */
    static int limit(IrisLayoutWall settings) {
        return 2 * settings.getHeight() + TALLER;
    }

    /** The stretches where no walk is both high enough over the yard and low enough over the foot. */
    private List<WallLevels.Stretch> tooSteep(Heights heights) {
        return WallLevels.tooSteep(heights.lowest(), heights.highest(), trace.spans(), trace.open());
    }

    /** The stretches where the wall stands too tall. */
    private List<WallLevels.Stretch> tall(Heights heights) {
        int length = trace.line().length();
        boolean[] steps = new boolean[length];
        for (long column : tooTall(plain(heights))) {
            steps[trace.step(GroundWorks.x(column), GroundWorks.z(column))] = true;
        }
        List<WallLevels.Stretch> stretches = new ArrayList<>();
        int level = 0;
        while (level < length && steps[level]) {
            level++;
        }
        if (level == length) {
            return List.of(new WallLevels.Stretch(0, length - 1));
        }
        int run = 0;
        for (int walked = 1; walked <= length; walked++) {
            if (steps[(level + walked) % length]) {
                run++;
            } else if (run > 0) {
                stretches.add(new WallLevels.Stretch((level + walked - run) % length, run - 1));
                run = 0;
            }
        }
        return stretches;
    }

    /** As few columns of the line as break all of the stretches, each where the ground falls the most. */
    private LongOpenHashSet edges(List<WallLevels.Stretch> stretches) {
        int length = trace.line().length();
        LongOpenHashSet edges = new LongOpenHashSet();
        List<WallLevels.Stretch> steep = new ArrayList<>(stretches);
        while (!steep.isEmpty()) {
            WallLevels.Stretch shortest = steep.stream().min(Comparator.comparingInt(WallLevels.Stretch::length)).orElseThrow();
            int best = shortest.first();
            int most = -1;
            for (int step = shortest.first(); step <= shortest.first() + shortest.length(); step++) {
                int at = step % length;
                int fall = Math.abs(ground(at + EDGE) - ground(at - EDGE));
                if (fall > most && !trace.isGate(at)) {
                    best = at;
                    most = fall;
                }
            }
            int broken = best;
            steep.removeIf(stretch -> stretch.equals(shortest) || stretch.contains(broken, length));
            edges.add(GroundWorks.key(trace.line().x(best), trace.line().z(best)));
        }
        return edges;
    }

    private int ground(int step) {
        return draft.ground(trace.line().x(step), trace.line().z(step));
    }

    /** The columns with more masonry to be seen below the walk of the wall or of a tower than there should be: down to the ground beside it, or to a lower stretch of the walk. */
    private LongOpenHashSet tooTall(WallLevels levels) {
        LayoutBounds area = trace.area();
        LongOpenHashSet tall = new LongOpenHashSet();
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                if (!stands(x, z) || terrain.isWater(x, z)) {
                    continue;
                }
                int lowest = leveled(x, z);
                for (int[] side : WallDrawing.SIDES) {
                    int besideX = x + side[0];
                    int besideZ = z + side[1];
                    lowest = Math.min(lowest, stands(besideX, besideZ) ? level(besideX, besideZ, levels)
                            : terrain.isWater(besideX, besideZ) ? terrain.waterSurface(besideX, besideZ) : leveled(besideX, besideZ));
                }
                if (level(x, z, levels) - lowest > limit(settings)) {
                    tall.add(GroundWorks.key(x, z));
                }
            }
        }
        return tall;
    }

    /** Whether the wall or a tower stands on the column, those beside the gates too. */
    private boolean stands(int x, int z) {
        return trace.isWall(x, z) || tower(x, z) != null;
    }

    /** The tower drawn on a column; null when there is none. */
    private WallTower tower(int x, int z) {
        WallTower tower = trace.tower(x, z);
        for (WallTrace.GateSpot spot : trace.gates()) {
            boolean isNear = tower == null && spot.object() == null && Math.abs(spot.gate().sideways(x, z)) <= spot.reach() && Math.abs(spot.gate().ahead(x, z)) <= spot.front();
            for (WallTower flank : isNear ? GateDrawing.flanks(settings, spot.gate()) : new WallTower[0]) {
                tower = flank.contains(x, z) ? flank : tower;
            }
        }
        return tower;
    }

    /** The height of the walk on a column of the wall or of a tower. */
    private int level(int x, int z, WallLevels levels) {
        WallTower tower = tower(x, z);
        return tower == null ? levels.walk(trace.step(x, z)) : levels.level(trace.step(tower.x(), tower.z()));
    }

    /** Builds the wall on the ground as it is planned now. Columns that objects cover or paths run over are left to them. */
    public void raise() {
        levelGates();
        WallDrawing wall = new WallDrawing(context, draft, settings);
        MoatRing moat = settings.getMoat() == null ? null : new MoatRing(draft, terrain, trace);
        if (moat != null) {
            moat.raiseBerm(GroundSurface.BARE.withFill(wall.materials.main().blocks()));
        }
        WallLevels levels = overlooking();
        raised = levels;
        CurtainDrawing curtain = new CurtainDrawing(wall, trace, levels, context.seed() + STAKE_SALT);
        TowerDrawing towers = new TowerDrawing(wall, trace, context);
        placeObjects(levels);
        curtain.draw();
        for (WallTrace.TowerSpot spot : trace.towers()) {
            if (spot.object() == null) {
                towers.draw(spot.tower(), levels.level(spot.step()), towers.look(spot.tower().x(), spot.tower().z()));
            }
        }
        GateDrawing gates = new GateDrawing(wall);
        List<Integer> ends = new ArrayList<>();
        for (WallTrace.GateSpot spot : trace.gates()) {
            if (spot.object() == null) {
                gates.draw(spot.gate(), draft.ground(spot.gate().x(), spot.gate().z()), levels.level(spot.step()), towers);
            }
            ends.add(spot.step() - spot.reach());
            ends.add(spot.step() + spot.reach());
        }
        curtain.drawRungs();
        curtain.drawStairs(ends, towers);
        wall.pointBattlements();
        double decay = context.style().decay().orElse(0);
        if (decay > 0) {
            LayoutNoise wear = new LayoutNoise(context.seed() + WEAR_SALT);
            new WallRuin(wall, wear, decay, new WallBreaks(wall, trace, levels, wear, decay))
                    .wear((x, z) -> draft.isWay(x, z) || moat != null && moat.isDug(x, z) || isThrough(x, z));
        }
        layGround(wall);
        wall.masonry.raise(draft, decay);
        if (moat != null) {
            new MoatDigging(wall, trace, moat).dig();
        }
    }

    /**
     * Leads low masonry from the ends of the wall to the water or the drop they stand near, where one could walk around them
     * otherwise. Ruins keep their gaps. Call it once all ground is shaped.
     *
     * @param ways the roads and paths, which stay open and lead everywhere inside
     * @return false when a way out leads over something that can not be built on
     */
    boolean closeEnds(Held ways) {
        if (context.style().decay().orElse(0) > 0) {
            return true;
        }
        Around around = new Around(ways);
        WallGaps gaps = new WallGaps(around, trace.area().grown(AROUND));
        IntArrayList cut = gaps.cut();
        if (cut == null) {
            return false;
        }
        LongOpenHashSet columns = new LongOpenHashSet();
        for (int index : cut) {
            columns.add(GroundWorks.key(gaps.columnX(index), gaps.columnZ(index)));
        }
        WallDrawing wall = new WallDrawing(context, draft, settings);
        for (long key : columns.toLongArray()) {
            for (int side = 0; side < 4 && settings.getKind() == WallKind.STONE; side++) {
                int x = GroundWorks.x(key) + LayoutDraft.BESIDE[side][0];
                int z = GroundWorks.z(key) + LayoutDraft.BESIDE[side][1];
                if (around.height(x, z) != LayoutTerrain.DRY && around.cost(x, z) != WallGaps.NEVER) {
                    columns.add(GroundWorks.key(x, z));
                }
            }
        }
        for (long key : columns) {
            raiseEnd(GroundWorks.x(key), GroundWorks.z(key), wall);
        }
        wall.masonry.forEachRun((x, z, from, to) -> {
            walled.add(GroundWorks.key(x, z));
            clear(x, z, to + CLEARANCE);
        });
        wall.masonry.raise(draft, 0);
        return true;
    }

    private void raiseEnd(int x, int z, WallDrawing wall) {
        int top = highest(new LayoutBounds(x, z, x, z).grown(1)) + END_HEIGHT;
        if (settings.getKind() == WallKind.PALISADE) {
            wall.post(x, z, top, wall.base(x, z), top);
            return;
        }
        wall.masonry.fill(x, z, wall.base(x, z), top - 1, wall.materials.main());
        wall.masonry.put(x, top, z, wall.materials.trim());
    }

    /** The land on both sides of the wall as it is planned now, for somebody who walks out without passing a gate. */
    private final class Around implements WallGaps.Land {
        private final Held ways;

        private Around(Held ways) {
            this.ways = ways;
        }

        @Override
        public int height(int x, int z) {
            GroundColumn column = draft.column(x, z);
            boolean isWater = terrain.isWater(x, z) && (column == null || column.kind() != Kind.DECK && column.y() < terrain.waterSurface(x, z));
            return isWater || draft.isBarred(x, z) || trace.isWall(x, z) && trace.isGate(trace.step(x, z)) ? LayoutTerrain.DRY : draft.ground(x, z);
        }

        @Override
        public int cost(int x, int z) {
            double out = trace.out(x, z);
            GroundColumn column = draft.column(x, z);
            boolean isTaken = draft.isOccupied(x, z) || ways.isHeld(x, z) || held.isHeld(x, z)
                    || column != null && (column.kind() == Kind.DECK || column.surface().top() != null || column.fence() != null);
            return isTaken || out == WallLine.Nearest.FAR ? WallGaps.NEVER : (terrain.suits(x, z) ? 1 : STRANGE) * (AWAY + (int) Math.abs(out));
        }

        @Override
        public boolean isStart(int x, int z) {
            return ways.isHeld(x, z) && isBehind(x, z);
        }
    }

    /**
     * Asks for the wall, its walk, its towers and the moat to be free of trees, rocks and other objects of the land up to well
     * over the walk, and for a strip beside its gates and the paths outside to be free of them too. Call it last: the ground
     * there is left as it is from here on.
     */
    public void clearObjects() {
        LayoutBounds area = trace.area();
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                if (isBesideAnything(x, z)) {
                    draft.clear(x, z, level(x, z, raised) + CROWNS);
                }
            }
        }
        for (WallTrace.GateSpot spot : trace.gates()) {
            int highest = raised.level(spot.step()) + CROWNS;
            for (int ahead = -spot.back() - LEVEL; ahead <= trace.beyond(spot) + STRIP; ahead++) {
                for (int sideways = -spot.reach() - STRIP; sideways <= spot.reach() + STRIP; sideways++) {
                    draft.clear(spot.gate().columnX(ahead, sideways), spot.gate().columnZ(ahead, sideways), highest);
                }
            }
        }
        draft.clearWays((x, z) -> !isBehind(x, z), STRIP, OVER_ROAD);
    }

    /** Whether the wall needs the column or one next to it, or has built there. */
    private boolean isBesideAnything(int x, int z) {
        for (int besideX = x - 1; besideX <= x + 1; besideX++) {
            for (int besideZ = z - 1; besideZ <= z + 1; besideZ++) {
                if (takes(besideX, besideZ) || walled.contains(GroundWorks.key(besideX, besideZ))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether the column is part of the way through a gate and over the moat, or of the few steps before and behind it. */
    boolean isThrough(int x, int z) {
        for (WallTrace.GateSpot spot : trace.gates()) {
            int sideways = spot.gate().sideways(x, z);
            int ahead = spot.gate().ahead(x, z);
            if (sideways >= GateDrawing.first(settings) && sideways <= GateDrawing.last(settings) && ahead >= -spot.back() - LEVEL
                    && ahead <= trace.beyond(spot) + 1) {
                return true;
            }
        }
        return false;
    }

    /** The highest ground under the wall at every step, the lowest and the highest its walk may be there, and the lowest it should be over the land outside. */
    private record Heights(int[] ground, int[] lowest, int[] highest, int[] outside) {
    }

    /** The walk as if no land outside rose over it. Where the wall stands and ends is judged by this one, so a bank outside never costs a site its wall. */
    private WallLevels plain(Heights heights) {
        return levels(heights, heights.lowest());
    }

    /** The walk raised over the land outside, except around the places where the wall would get too tall by it. */
    private WallLevels overlooking() {
        Heights heights = heights();
        WallLevels plain = plain(heights);
        LongOpenHashSet tallAnyway = tooTall(plain);
        int[] outside = heights.outside().clone();
        for (int reach = YARD; reach < 2 * outside.length; reach *= 2) {
            WallLevels levels = levels(heights, outside);
            LongOpenHashSet tall = tooTall(levels);
            tall.removeAll(tallAnyway);
            if (tall.isEmpty()) {
                return levels;
            }
            for (long column : tall) {
                int step = trace.step(GroundWorks.x(column), GroundWorks.z(column));
                for (int beside = step - reach; beside <= step + reach; beside++) {
                    int along = Math.floorMod(beside, outside.length);
                    outside[along] = Math.min(outside[along], Math.max(heights.lowest()[along], plain.level(along)));
                }
            }
        }
        return plain;
    }

    private WallLevels levels(Heights heights, int[] outside) {
        return new WallLevels(heights.ground(), heights.lowest(), heights.highest(), outside, trace.spans(), trace.open(), settings.getHeight());
    }

    private Heights heights() {
        int length = trace.line().length();
        int[] ground = new int[length];
        int[] lowest = new int[length];
        int[] highest = new int[length];
        int[] outside = new int[length];
        Arrays.fill(outside, Integer.MIN_VALUE);
        Arrays.fill(highest, Integer.MAX_VALUE);
        Arrays.fill(ground, Integer.MIN_VALUE);
        Arrays.fill(lowest, Integer.MIN_VALUE);
        LayoutBounds area = trace.area();
        for (int x = area.minX(); x <= area.maxX(); x++) {
            for (int z = area.minZ(); z <= area.maxZ(); z++) {
                if (trace.isWall(x, z)) {
                    int step = trace.step(x, z);
                    ground[step] = Math.max(ground[step], terrain.isWater(x, z) ? terrain.waterSurface(x, z) : leveled(x, z));
                } else if (trace.out(x, z) < 0 && trace.out(x, z) > -settings.getThickness() / 2D - YARD && !terrain.isWater(x, z)) {
                    lowest[trace.step(x, z)] = Math.max(lowest[trace.step(x, z)], leveled(x, z) + OVER_YARD);
                } else if (trace.out(x, z) > 0 && trace.out(x, z) < settings.getThickness() / 2D + YARD && !terrain.isWater(x, z)) {
                    int over = trace.out(x, z) < settings.getThickness() / 2D + 1 ? LEAST_HEIGHT : OVER_YARD;
                    outside[trace.step(x, z)] = Math.max(outside[trace.step(x, z)], leveled(x, z) + over);
                }
                if (Math.abs(trace.out(x, z)) < settings.getThickness() / 2D + 1 && !terrain.isWater(x, z)) {
                    highest[trace.step(x, z)] = Math.min(highest[trace.step(x, z)], leveled(x, z) + limit(settings));
                }
            }
        }
        for (int walked = 0; walked < 2 * length; walked++) {
            if (ground[walked % length] == Integer.MIN_VALUE) {
                ground[walked % length] = ground[Math.floorMod(walked - 1, length)];
            }
        }
        for (int step = 0; step < length; step++) {
            ground[step] = ground[step] == Integer.MIN_VALUE ? draft.ground(trace.line().x(step), trace.line().z(step)) : ground[step];
            lowest[step] = Math.max(lowest[step], ground[step] + LEAST_HEIGHT);
        }
        for (WallTrace.TowerSpot spot : trace.towers()) {
            bound(lowest, highest, spot.tower(), trace.span(spot.step()));
        }
        for (WallTrace.GateSpot spot : trace.gates()) {
            for (WallTower flank : spot.object() == null ? GateDrawing.flanks(settings, spot.gate()) : new WallTower[0]) {
                bound(lowest, highest, flank, trace.span(spot.step()));
            }
            raiseSpan(lowest, trace.span(spot.step()), draft.ground(spot.gate().x(), spot.gate().z()) + GateDrawing.opening(settings) + 2);
        }
        for (int step = 0; step < length; step++) {
            outside[step] = Math.max(lowest[step], Math.min(outside[step], highest[step]));
        }
        return new Heights(ground, lowest, highest, outside);
    }

    /** Keeps the walk of a span above the ground in a tower of it, and not too high over the ground around that. */
    private void bound(int[] lowest, int[] highest, WallTower tower, int span) {
        raiseSpan(lowest, span, highest(tower.plot()) + 1);
        int most = lowest(tower.plot().grown(1)) + limit(settings);
        for (int step = 0; step < highest.length; step++) {
            highest[step] = trace.span(step) == span ? Math.min(highest[step], most) : highest[step];
        }
    }

    private void raiseSpan(int[] lowest, int span, int level) {
        for (int step = 0; step < lowest.length; step++) {
            if (trace.span(step) == span) {
                lowest[step] = Math.max(lowest[step], level);
            }
        }
    }

    private int lowest(LayoutBounds plot) {
        int lowest = Integer.MAX_VALUE;
        for (int x = plot.minX(); x <= plot.maxX(); x++) {
            for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                lowest = Math.min(lowest, terrain.isWater(x, z) ? terrain.waterSurface(x, z) : leveled(x, z));
            }
        }
        return lowest;
    }

    private int highest(LayoutBounds plot) {
        int highest = Integer.MIN_VALUE;
        for (int x = plot.minX(); x <= plot.maxX(); x++) {
            for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                highest = Math.max(highest, leveled(x, z));
            }
        }
        return highest;
    }

    private void placeObjects(WallLevels levels) {
        LayoutNoise seeds = new LayoutNoise(context.seed() + OBJECT_SALT);
        for (WallTrace.TowerSpot spot : trace.towers()) {
            if (spot.object() != null) {
                WallTower tower = spot.tower();
                LayoutBounds plot = spot.object().size().footprint(tower.x(), tower.z(), tower.inward());
                place(spot.object(), tower.x(), tower.z(), tower.inward(), draft.level(plot), levels.level(spot.step()), seeds);
            }
        }
        for (WallTrace.GateSpot spot : trace.gates()) {
            if (spot.object() != null) {
                WallGate gate = spot.gate();
                place(spot.object(), gate.x(), gate.z(), gate.out(), draft.ground(gate.x(), gate.z()), levels.level(spot.step()), seeds);
            }
        }
    }

    private void place(PieceDraw.Option object, int x, int z, BlockFace front, int ground, int walk, LayoutNoise seeds) {
        PieceSize size = object.size();
        LayoutBounds plot = size.footprint(x, z, front);
        if (!draft.isFree(plot, 0)) {
            return;
        }
        IrisMaterialPalette stone = WallMaterials.of(settings, context.style().theme()).main().blocks();
        draft.pad(plot, ground, GroundSurface.BARE.withFill(stone), size.height() + CLEARANCE);
        capPlinth(plot, ground, stone);
        draft.place(object.key(), size, x, ground + 1 - object.entry().getSink(), z, front, context.style().with(RAMPART, walk - ground),
                (long) (seeds.grain(x, z) * Long.MAX_VALUE));
    }

    /** Puts stone instead of grass on the rim of a tower's plot where that stands over the land beside it. */
    private void capPlinth(LayoutBounds plot, int ground, IrisMaterialPalette stone) {
        for (int x = plot.minX(); x <= plot.maxX(); x++) {
            for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                for (int side = 0; side < 4; side++) {
                    if (ground - draft.ground(x + LayoutDraft.BESIDE[side][0], z + LayoutDraft.BESIDE[side][1]) >= PLINTH) {
                        capped(x, z, plot, stone);
                        break;
                    }
                }
            }
        }
    }

    private void capped(int rimX, int rimZ, LayoutBounds plot, IrisMaterialPalette stone) {
        for (int x = Math.max(plot.minX(), rimX - PLINTH); x <= Math.min(plot.maxX(), rimX + PLINTH); x++) {
            for (int z = Math.max(plot.minZ(), rimZ - PLINTH); z <= Math.min(plot.maxZ(), rimZ + PLINTH); z++) {
                draft.shape(x, z, draft.column(x, z).withSurface(new GroundSurface(stone, stone, false)));
            }
        }
    }

    /** Levels the ground in the gates and beside their posts at the height of the road, and a few steps before and behind them too, where only a street may lead up or down. */
    private void levelGates() {
        LongOpenHashSet level = new LongOpenHashSet();
        for (WallTrace.GateSpot spot : trace.gates()) {
            int ground = draft.ground(spot.gate().x(), spot.gate().z());
            for (int ahead = -spot.back(); ahead <= trace.beyond(spot); ahead++) {
                int beside = ahead <= spot.front() + LEVEL ? GateDrawing.JAMB : 0;
                for (int sideways = GateDrawing.first(settings) - beside; sideways <= GateDrawing.last(settings) + beside; sideways++) {
                    int x = spot.gate().columnX(ahead, sideways);
                    int z = spot.gate().columnZ(ahead, sideways);
                    if (isLeveled(x, z)) {
                        level(x, z, ground);
                        level.add(GroundWorks.key(x, z));
                    }
                }
            }
        }
        easeStreets(level);
        for (WallTrace.GateSpot spot : trace.gates()) {
            int ground = draft.ground(spot.gate().x(), spot.gate().z());
            for (int ahead = -spot.back() - LEVEL; ahead <= spot.front() + LEVEL; ahead++) {
                if (ahead < -spot.back() || ahead > trace.beyond(spot)) {
                    levelRow(spot.gate(), ahead, ground);
                }
            }
        }
    }

    private void level(int x, int z, int y) {
        GroundColumn planned = draft.column(x, z);
        draft.shape(x, z, planned == null ? new GroundColumn(y, Kind.GROUND, GroundSurface.NATURAL, 0)
                : new GroundColumn(y, Kind.GROUND, planned.surface(), planned.headroom(), planned.fence()));
    }

    /** Leads the streets that come to these level columns up or down to them a block at a time, over their whole width. */
    private void easeStreets(LongOpenHashSet level) {
        LongArrayFIFOQueue open = new LongArrayFIFOQueue();
        level.forEach(open::enqueue);
        while (!open.isEmpty()) {
            long key = open.dequeueLong();
            int y = draft.ground(GroundWorks.x(key), GroundWorks.z(key));
            for (int side = 0; side < 4; side++) {
                int x = GroundWorks.x(key) + LayoutDraft.BESIDE[side][0];
                int z = GroundWorks.z(key) + LayoutDraft.BESIDE[side][1];
                if (Math.abs(draft.ground(x, z) - y) > 1 && isStreet(x, z) && level.add(GroundWorks.key(x, z))) {
                    level(x, z, y + Integer.signum(draft.ground(x, z) - y));
                    open.enqueue(GroundWorks.key(x, z));
                }
            }
        }
    }

    /** Levels the ground beside the street in one row before or behind a gate with it, or all of the row with the gate when no street runs there. */
    private void levelRow(WallGate gate, int ahead, int ground) {
        int first = GateDrawing.first(settings) - GateDrawing.JAMB;
        int last = GateDrawing.last(settings) + GateDrawing.JAMB;
        for (int sideways = first; sideways <= last; sideways++) {
            int x = gate.columnX(ahead, sideways);
            int z = gate.columnZ(ahead, sideways);
            if (!isLeveled(x, z) || isStreet(x, z)) {
                continue;
            }
            int y = ground;
            for (int street = first, nearest = Integer.MAX_VALUE; street <= last; street++) {
                if (Math.abs(street - sideways) < nearest && isStreet(gate.columnX(ahead, street), gate.columnZ(ahead, street))) {
                    nearest = Math.abs(street - sideways);
                    y = draft.ground(gate.columnX(ahead, street), gate.columnZ(ahead, street));
                }
            }
            level(x, z, y);
        }
    }

    private boolean isStreet(int x, int z) {
        GroundColumn planned = draft.column(x, z);
        return planned != null && planned.surface().top() != null && planned.fence() == null && isLeveled(x, z);
    }

    /** Whether a street runs through the row before or behind a gate, as wide as the gate is. */
    private boolean isStreet(WallGate gate, int ahead) {
        for (int sideways = GateDrawing.first(settings); sideways <= GateDrawing.last(settings); sideways++) {
            if (isStreet(gate.columnX(ahead, sideways), gate.columnZ(ahead, sideways))) {
                return true;
            }
        }
        return false;
    }

    /** Whether the column may be cut or filled to the height of a gate it lies at. */
    private boolean isLeveled(int x, int z) {
        GroundColumn planned = draft.column(x, z);
        return !draft.isOccupied(x, z) && !terrain.isWater(x, z) && !trace.isMoat(x, z) && (planned == null || planned.kind() == Kind.GROUND);
    }

    /** The height of a column once the ground in the gates is level. */
    private int leveled(int x, int z) {
        for (WallTrace.GateSpot spot : trace.gates()) {
            WallGate gate = spot.gate();
            int sideways = gate.sideways(x, z);
            int ahead = gate.ahead(x, z);
            if (sideways >= GateDrawing.first(settings) - GateDrawing.JAMB && sideways <= GateDrawing.last(settings) + GateDrawing.JAMB
                    && ahead >= -spot.back() - LEVEL && ahead <= spot.front() + LEVEL && isLeveled(x, z)
                    && (ahead >= -spot.back() && ahead <= trace.beyond(spot) || !isStreet(x, z))) {
                return draft.ground(gate.x(), gate.z());
            }
        }
        return draft.ground(x, z);
    }

    /** Bares the ground under the wall, clears the trees over it and beside it, and levels the ways through its gates. */
    private void layGround(WallDrawing wall) {
        wall.masonry.forEachRun((x, z, from, to) -> {
            walled.add(GroundWorks.key(x, z));
            if (!draft.isOccupied(x, z) && !terrain.isWater(x, z)) {
                clear(x, z, to + CLEARANCE);
            }
        });
        for (WallTrace.GateSpot spot : trace.gates()) {
            int ground = draft.ground(spot.gate().x(), spot.gate().z());
            int beyond = trace.beyond(spot);
            for (int ahead = -spot.back() - LEVEL; ahead <= beyond; ahead++) {
                if (ahead >= -spot.back() || !isStreet(spot.gate(), ahead)) {
                    pave(spot.gate(), ahead, ground, wall.materials);
                }
            }
            grade(spot.gate(), -spot.back() - LEVEL - 1, -1, ground, wall.materials);
            grade(spot.gate(), beyond + 1, 1, ground, wall.materials);
        }
    }

    /** Leads the way through a gate on to the height of the land a block at a time, until there is a street. */
    private void grade(WallGate gate, int from, int way, int ground, WallMaterials materials) {
        int y = ground;
        for (int away = 0; away < MAX_GRADE; away++) {
            int ahead = from + way * away;
            int planned = draft.ground(gate.columnX(ahead, 0), gate.columnZ(ahead, 0));
            if (Math.abs(planned - y) <= 1 || isStreet(gate, ahead)) {
                return;
            }
            y += Integer.signum(planned - y);
            pave(gate, ahead, y, materials);
        }
    }

    /** Levels one row of the road through a gate, and keeps the paving it has. */
    private void pave(WallGate gate, int ahead, int y, WallMaterials materials) {
        for (int sideways = GateDrawing.first(settings); sideways <= GateDrawing.last(settings); sideways++) {
            int x = gate.columnX(ahead, sideways);
            int z = gate.columnZ(ahead, sideways);
            GroundColumn planned = draft.column(x, z);
            boolean paved = planned != null && planned.kind() == Kind.GROUND && planned.surface().top() != null;
            if (!draft.isOccupied(x, z) && !terrain.isWater(x, z)) {
                draft.shape(x, z, new GroundColumn(y, Kind.GROUND, paved ? planned.surface() : GroundSurface.paved(materials.floor().blocks()),
                        planned == null ? GateDrawing.opening(settings) : planned.headroom()));
            }
        }
    }

    private void clear(int x, int z, int highest) {
        GroundColumn planned = draft.column(x, z);
        int ground = draft.ground(x, z);
        GroundSurface surface = planned != null && !planned.surface().planted() ? planned.surface() : GroundSurface.BARE;
        int headroom = Math.max(highest - ground, planned == null ? 0 : planned.headroom());
        draft.shape(x, z, new GroundColumn(ground, planned == null ? Kind.GROUND : planned.kind(), surface, headroom, planned == null ? null : planned.fence()));
    }
}
