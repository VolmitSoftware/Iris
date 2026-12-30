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
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.structure.layout.DungeonLink.Kind;
import art.arcane.iris.structure.layout.DungeonLink.Step;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One attempt at digging a dungeon: the way in, the rooms from there to the end room, side branches, and corridors that
 * close loops. Every room is dug at the end of a corridor or stair from one that is already there, so all are connected.
 */
final class DungeonDig {
    private static final int ENTRANCE_TRIES = 48;
    private static final int ENTRANCE_STRAY = 12;
    private static final int MAX_RISE = 4;
    private static final int WATER_MARGIN = 2;
    private static final int ROOM_TRIES = 48;
    private static final int BRANCH_TRIES = 10;
    private static final int BRANCH_PARENTS = 8;
    private static final int LONGEST_FLIGHT = 9;
    private static final int LONGEST_FIRST_FLIGHT = 14;
    private static final int STAIR_HEADROOM = 5;
    private static final double BEND = 0.3D;
    private static final double SHIFT = 0.25D;
    private static final double LOOP_DETOUR = 1.8D;
    /** One try in this many has no cleft, for rooms with no space for one around them. */
    private static final int PLAIN_TRIES = 3;
    private static final int CHASM_RUNS = 8;

    private final DungeonSetting set;
    private final DungeonMap map;
    private final Map<CorridorKind, CorridorRouter> routers = new HashMap<>();
    private final RoomDraw draw;
    private final Passages passages;
    private final RNG rng;
    private final int attempt;
    private PieceDraw.Option top;
    private PieceDraw.Option endObject;
    private IrisDungeonRoom requiredRoom;
    private int surface;

    private DungeonDig(DungeonSetting set, int attempt, long seed) {
        this.set = set;
        this.attempt = attempt;
        this.rng = DungeonSetting.random(seed);
        this.map = new DungeonMap(set.context.reach());
        this.draw = new RoomDraw(set.chambers, new PieceDraw(set.layout.getRooms(), set.context.pieces()));
        this.passages = new Passages(this, set, map, rng);
    }

    /** Null when the way in or the end room found no place. */
    static DungeonDig dig(DungeonSetting set, int attempt, long seed) {
        DungeonDig dig = new DungeonDig(set, attempt, seed);
        return dig.dig() ? dig : null;
    }

    DungeonMap map() {
        return map;
    }

    /** What stands over the way in; null for nothing. */
    PieceDraw.Option top() {
        return top;
    }

    /** The ground at the way in. */
    int surface() {
        return surface;
    }

    private boolean dig() {
        List<IrisDungeonStage> route = set.layout.getRoute();
        if (route.isEmpty()) {
            endObject = new PieceDraw(set.layout.getEnd(), set.context.pieces()).draw(rng, PieceDraw.ANYWHERE);
        } else {
            if (!validRoute(route, set.levels)) return false;
            requiredRoom = route.getFirst().getChamber();
        }
        List<Integer> floors = set.layout.getEntrance().getWay() == DungeonWay.NONE ? sealedStart() : entrance();
        if (floors == null) {
            return false;
        }
        if (!route.isEmpty()) {
            if (!digRoute(route, floors)) return false;
            branch(set.count - route.size(), floors);
            loop((int) Math.round(Math.clamp(set.layout.getLoops(), 0, 1) * map.rooms().size()));
            return true;
        }
        int main = Math.max(Math.max(2, floors.size()), (int) Math.round(set.count * (1 - Math.clamp(set.layout.getBranches(), 0, 1))));
        List<DungeonRoom> path = new ArrayList<>(List.of(map.rooms().getFirst()));
        for (int index = 1; index < main; index++) {
            int floor = floors.get(index * floors.size() / main);
            double zone = index / (main - 1D);
            boolean end = index == main - 1;
            DungeonRoom next = null;
            for (int back = path.size() - 1; back >= 0 && next == null && (end || back == path.size() - 1); back--) {
                next = grow(path.get(back), floor, zone, end, false);
            }
            if (next == null && end) {
                return false;
            }
            if (next != null) {
                path.add(next);
            }
        }
        if (path.stream().mapToInt(DungeonRoom::floor).distinct().count() < floors.size()) {
            return false;
        }
        branch(Math.max(set.count, main) - map.rooms().size(), floors);
        loop((int) Math.round(Math.clamp(set.layout.getLoops(), 0, 1) * map.rooms().size()));
        return true;
    }

    static boolean validRoute(List<IrisDungeonStage> route, int levels) {
        if (route.size() < 2 || route.size() > art.arcane.iris.pack.PackLimits.MAX_DUNGEON_ROOMS) return false;
        var seen = new java.util.HashSet<String>();
        for (IrisDungeonStage stage : route) {
            if (stage == null || stage.getId() == null || stage.getId().isBlank() || stage.getChamber() == null ||
                    stage.getLevel() < 0 || stage.getLevel() >= levels || seen.isEmpty() && stage.getLevel() != 0 ||
                    stage.getFrom() == null || !stage.getFrom().isBlank() && !seen.contains(stage.getFrom()) || !seen.add(stage.getId())) return false;
        }
        return true;
    }

    /** Each required connection must fit. Failure discards the attempt, including all its earlier rooms. */
    private boolean digRoute(List<IrisDungeonStage> route, List<Integer> floors) {
        Map<String, DungeonRoom> built = new HashMap<>();
        DungeonRoom previous = map.rooms().getFirst();
        built.put(route.getFirst().getId(), previous);
        for (int i = 1; i < route.size(); i++) {
            IrisDungeonStage stage = route.get(i);
            if (stage.getLevel() >= floors.size()) return false;
            requiredRoom = stage.getChamber();
            DungeonRoom from = stage.getFrom().isBlank() ? previous : built.get(stage.getFrom());
            previous = grow(from, floors.get(stage.getLevel()), i / (route.size() - 1D), i == route.size() - 1, false);
            if (previous == null) return false;
            built.put(stage.getId(), previous);
        }
        requiredRoom = null;
        // A later stage can use any earlier room. Wait for the whole route before
        // closing side doors, and keep both endpoints and all through rooms open.
        for (int i = 1; i < route.size() - 1; i++) {
            DungeonRoom room = built.get(route.get(i).getId());
            if (room.doors().size() == 1) {
                hideBranch(room);
            }
        }
        return true;
    }

    private void hideBranch(DungeonRoom room) {
        double secret = room.isBuilt() ? room.design().getSecret() : 0;
        if (secret > 0 && rng.nextDouble() < secret) {
            room.hide();
        }
    }

    /** The first room alone, around the middle of the site. */
    private List<Integer> sealedStart() {
        surface = set.terrain.ground(set.context.x(), set.context.z());
        List<Integer> floors = set.floors(surface, deeper());
        for (int tries = 0; tries < ROOM_TRIES && !floors.isEmpty(); tries++) {
            RoomDraw.Choice choice = choice(0, false, false);
            if (choice == null) {
                return null;
            }
            BlockFace ahead = side();
            int back = (choice.object() == null ? (int) Math.round(choice.design().getLength().highest()) + 2 : choice.object().size().depth()) / 2;
            Step door = new Step(set.context.x() - ahead.stepX() * back, set.context.z() - ahead.stepZ() * back, floors.getFirst(), ahead, false);
            DungeonRoom room = room(choice, door, set.spread, false, 0);
            if (map.isFree(room.box(), 1, null) && isCovered(room.box())) {
                map.add(room);
                draw.place(choice);
                return floors;
            }
        }
        return null;
    }

    private List<Integer> entrance() {
        PieceDraw tops = new PieceDraw(set.layout.getEntrance().getTop(), set.context.pieces());
        for (int tries = 0; tries < ENTRANCE_TRIES; tries++) {
            int stray = Math.min(ENTRANCE_STRAY, tries / 4);
            int x = set.context.x() + rng.nextInt(2 * stray + 1) - stray;
            int z = set.context.z() + rng.nextInt(2 * stray + 1) - stray;
            top = tops.draw(rng, PieceDraw.ANYWHERE);
            BlockFace ahead = side();
            CorridorKind drawn = set.corridors.draw(rng, 0).plain();
            Spread spread = top == null ? drawn.spread() : narrowed(top.size(), drawn.spread());
            int height = Math.min(drawn.height(), STAIR_HEADROOM);
            LayoutBounds plot = mouth(x, z, ahead, spread, height);
            surface = standing(plot);
            if (surface == Integer.MIN_VALUE) {
                continue;
            }
            List<Integer> floors = set.floors(surface, deeper());
            if (floors.isEmpty()) {
                return null;
            }
            boolean shaft = set.layout.getEntrance().getWay() == DungeonWay.SHAFT;
            List<Step> steps = shaft ? new DungeonLine(x, z, floors.getFirst(), ahead, spread).forward(spread.high() + 1 + spacing()).steps()
                    : stairs(new DungeonLine(x, z, surface, ahead, spread), spread, surface - floors.getFirst(), true).steps();
            RoomDraw.Choice choice = choice(0, false, false);
            if (choice == null) {
                return null;
            }
            DungeonRoom room = room(choice, steps.getLast(), spread, false, 0);
            DungeonLink link = new DungeonLink(Kind.ENTRANCE, null, room, steps, drawn.with(spread, height), shaft ? surface : DungeonLink.NO_SHAFT, 0, null);
            if (isBuried(steps, spread, height, shaft) && fits(link, room, null)) {
                map.add(room);
                map.add(link, null, room.entry());
                draw.place(choice);
                return floors;
            }
        }
        return null;
    }

    /** Every other try after the first few goes deeper, for land that falls away from the way in. */
    private int deeper() {
        return Math.max(0, attempt - 3) * 2;
    }

    /** The columns at the surface that have to be level: the object over the way in, and the opening. */
    private LayoutBounds mouth(int x, int z, BlockFace ahead, Spread spread, int height) {
        LayoutBounds opening = opening(x, z, ahead, spread, height).grown(2);
        return top == null ? opening : opening.union(top.size().footprint(x, z, ahead.opposite()));
    }

    /** Where stairs or a shaft open the ground, starting at a column. */
    private LayoutBounds opening(int x, int z, BlockFace ahead, Spread spread, int height) {
        LayoutBounds first = spread.across(x, z, ahead);
        return set.layout.getEntrance().getWay() == DungeonWay.SHAFT ? spread.around(x, z)
                : first.union(spread.across(x + ahead.stepX() * height, z + ahead.stepZ() * height, ahead));
    }

    /** As wide as the corridors, or narrower to leave a border of floor in the object it starts in. */
    private static Spread narrowed(PieceSize size, Spread spread) {
        int width = spread.width();
        while (width > 2 && width > Math.min(size.width(), size.depth()) - 4) {
            width -= 2;
        }
        return new Spread((width - 1) / 2, width / 2, spread.margin());
    }

    /** The height the columns are levelled at; {@link Integer#MIN_VALUE} when they are wet, steep or out of reach. */
    private int standing(LayoutBounds plot) {
        LayoutDraft draft = new LayoutDraft(set.context);
        boolean inReach = set.context.reach().contains(plot.grown(WATER_MARGIN));
        boolean dry = draft.isDry(plot.grown(WATER_MARGIN));
        if (inReach && dry && draft.rise(plot) <= MAX_RISE + attempt / 2) {
            return draft.level(plot);
        }
        set.context.objections().add(!inReach ? LayoutRefusal.NO_ROOM : dry ? LayoutRefusal.TOO_STEEP : LayoutRefusal.WATER);
        return Integer.MIN_VALUE;
    }

    /** Whether the stairs stay under the ground once they are in it. */
    private boolean isBuried(List<Step> steps, Spread spread, int height, boolean shaft) {
        for (int index = shaft ? 0 : height + 2; index < steps.size(); index++) {
            Step step = steps.get(index);
            LayoutBounds around = spread.around(step.x(), step.z()).grown(spread.margin());
            if (!isCovered(around, step.floor() + height + 1, index < 2 * height ? 1 : 2)) {
                return false;
            }
        }
        return true;
    }

    private DungeonLine stairs(DungeonLine line, Spread spread, int drop, boolean entrance) {
        int turn = rng.nextInt(3) - 1;
        int left = drop;
        if (entrance) {
            int first = Math.min(left, drop <= LONGEST_FIRST_FLIGHT ? drop : LONGEST_FLIGHT + 1);
            line.down(first);
            left -= first;
        } else {
            line.forward(spread.stub());
        }
        int flights = Math.ceilDiv(left, LONGEST_FLIGHT);
        for (int flight = 0; flight < flights; flight++) {
            if (flight > 0 || entrance) {
                line.landing(turn);
            }
            int blocks = Math.ceilDiv(left, flights - flight);
            line.down(blocks);
            left -= blocks;
        }
        return line.forward(spread.stub());
    }

    /** Digs a room at the end of a new corridor or stair from {@code from}, hand-built ones first; null when none of the tries fits. */
    private DungeonRoom grow(DungeonRoom from, int floor, double zone, boolean end, boolean branch) {
        int tries = branch ? BRANCH_TRIES : ROOM_TRIES;
        for (int index = 0; index < tries && !passages.isEmpty(); index++) {
            RoomDoor side = freeSide(from);
            RoomDraw.Choice choice = choice(zone, end, branch);
            DungeonLink link = side == null || choice == null ? null : passages.lead(from, side, floor, choice, end, zone, spacing());
            if (link != null) {
                return add(link, side, choice);
            }
        }
        for (int index = 0; index < tries; index++) {
            RoomDoor side = freeSide(from);
            RoomDraw.Choice choice = choice(zone, end, branch);
            if (side == null || choice == null) {
                return null;
            }
            int start = from.floor(side);
            int arrival = Math.min(start, floor);
            boolean level = start == arrival;
            CorridorKind drawn = set.corridors.draw(rng, zone);
            CorridorKind corridor = !level || drawn.isChasm() && index % PLAIN_TRIES == PLAIN_TRIES - 1 ? drawn.plain() : drawn;
            Spread spread = corridor.spread();
            DungeonLine line = new DungeonLine(from.doorX(side, spread), from.doorZ(side, spread), start, side.side(), spread);
            List<Step> steps = (level ? corridor(line, corridor) : stairs(line, spread, start - arrival, false)).steps();
            if (corridor.wander() > 0) {
                steps = Wandering.of(steps, corridor.wander(), rng.nextLong());
            }
            Chasm chasm = corridor.isChasm() ? Chasm.under(steps, corridor, set.lowest(), rng) : null;
            DungeonRoom room = room(choice, steps.getLast(), spread, end, zone);
            DungeonLink link = new DungeonLink(Kind.WAY, from, room, steps, corridor, DungeonLink.NO_SHAFT, (from.zone() + zone) / 2, chasm);
            if (fits(link, room, from) && router(corridor).isCovered(steps)) {
                return add(link, side, choice);
            }
        }
        return null;
    }

    private RoomDraw.Choice choice(double zone, boolean end, boolean branch) {
        if (requiredRoom != null) return new RoomDraw.Choice(requiredRoom, null);
        return end ? new RoomDraw.Choice(endObject == null ? set.layout.getEndChamber() : null, endObject) : draw.draw(rng, zone, branch);
    }

    private DungeonRoom add(DungeonLink link, RoomDoor side, RoomDraw.Choice choice) {
        DungeonRoom room = link.to();
        map.add(room);
        map.add(link, side, room.entry());
        if (!room.isEnd()) {
            draw.place(choice);
        }
        return room;
    }

    /** A straight corridor, one that shifts to a side, or one round a corner. */
    private DungeonLine corridor(DungeonLine line, CorridorKind corridor) {
        int stub = corridor.spread().stub();
        int length = Math.max(spacing(), stub);
        if (corridor.isChasm()) {
            return line.forward(Math.max(length, Chasm.LEAST_RUN + rng.nextInt(CHASM_RUNS)));
        }
        double kind = rng.nextDouble();
        int turn = rng.nextBoolean() ? 1 : -1;
        if (kind < BEND) {
            return line.forward(Math.max(stub, length / 2)).turn(turn).forward(Math.max(stub, length - length / 2));
        }
        if (kind < BEND + SHIFT) {
            int aside = corridor.spread().stretch() + rng.nextInt(3);
            return line.forward(Math.max(stub, length / 2)).turn(turn).forward(aside).turn(-turn).forward(Math.max(stub, length - length / 2));
        }
        return line.forward(length);
    }

    private CorridorRouter router(CorridorKind corridor) {
        return routers.computeIfAbsent(corridor, kind -> new CorridorRouter(map, set.terrain, kind, set.cover));
    }

    private int spacing() {
        return DungeonSetting.roll(set.layout.getSpacing(), rng, 0, PackLimits.MIN_DUNGEON_SPACING, PackLimits.MAX_DUNGEON_SPACING);
    }

    DungeonRoom room(RoomDraw.Choice choice, Step door, Spread spread, boolean end, double zone) {
        if (choice.object() != null) {
            List<PieceDoor> doors = set.context.pieces().doors(choice.object().key());
            if (!doors.isEmpty()) {
                int entry = rng.nextInt(doors.size());
                return DungeonRoom.fitted(FittedPiece.entered(choice.object(), doors, entry, door.x(), door.z(), door.floor(), door.ahead(), spread), entry, door.floor(), door.ahead(), end, zone);
            }
            return DungeonRoom.object(choice.object(), door.x(), door.z(), door.floor(), door.ahead(), spread, end, zone);
        }
        IrisDungeonRoom design = choice.design();
        int[] size = {side(design.getWidth(), spread, zone), side(design.getLength(), spread, zone)};
        int height = Math.max(DungeonSetting.roll(design.getHeight(), rng, zone, PackLimits.MIN_DUNGEON_ROOM_HEIGHT, PackLimits.MAX_DUNGEON_ROOM_HEIGHT),
                Math.min(3, set.height));
        int depth = design.getBasin() == null ? 0 : Math.clamp(DungeonSetting.roll(design.getBasin().getDepth(), rng, zone, PackLimits.MIN_DUNGEON_BASIN_DEPTH, PackLimits.MAX_DUNGEON_BASIN_DEPTH),
                0, Math.max(0, door.floor() - set.lowest()));
        return DungeonRoom.built(design, size, height, depth, door.x(), door.z(), door.floor(), door.ahead(), spread, end, zone);
    }

    /** A side with its middle where a corridor of the width meets it, and room for that corridor. */
    private int side(ProceduralValue value, Spread spread, double zone) {
        int side = Math.max(DungeonSetting.roll(value, rng, zone, PackLimits.MIN_DUNGEON_ROOM_SIZE, PackLimits.MAX_DUNGEON_ROOM_SIZE), set.spread.width() + 2);
        return (side - spread.width()) % 2 == 0 ? side : side + 1;
    }

    /** Whether a room may be dug where nothing leads to yet. */
    boolean isFree(DungeonRoom room) {
        LayoutBox box = room.box();
        return map.isFree(box, 1, null) && isCovered(box) && (room.fitted() == null || box.minY() >= set.lowest());
    }

    /** Asks the land last, which takes far longer than a look at what is dug. */
    private boolean fits(DungeonLink link, DungeonRoom room, DungeonRoom from) {
        LayoutBox box = room.box();
        if (!map.isFree(box, 1, null)) {
            return false;
        }
        List<LayoutBox> boxes = link.boxes();
        int arrival = link.arrival();
        for (int index = 0; index < boxes.size(); index++) {
            if (index != arrival && boxes.get(index).intersects(box, 1) || !map.isFree(boxes.get(index), 1, from)) {
                return false;
            }
            if (index > 0 && from != null && boxes.get(index).intersects(from.box(), 0)) {
                return false;
            }
        }
        return !link.crossesItself() && isFree(room) && (link.chasm() == null || isCovered(link.chasm().box()))
                && boxes.stream().noneMatch(set.terrain::isNearCaveRoom);
    }

    boolean isCovered(LayoutBox box) {
        return isCovered(box.columns(), box.maxY(), set.cover) && !set.terrain.isNearCaveRoom(box);
    }

    private boolean isCovered(LayoutBounds columns, int ceiling, int cover) {
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                if (set.terrain.ground(x, z) < ceiling + cover) {
                    return false;
                }
            }
        }
        return true;
    }

    private BlockFace side() {
        return DungeonFloor.SIDES[rng.nextInt(DungeonFloor.SIDES.length)];
    }

    /** A place at the room no corridor starts at yet, more often one that leads on; null when all are taken. */
    private RoomDoor freeSide(DungeonRoom room) {
        List<RoomDoor> free = new ArrayList<>();
        for (RoomDoor exit : room.exits()) {
            if (!room.doors().containsKey(exit)) {
                free.add(exit);
                if (exit.side() == room.ahead()) {
                    free.add(exit);
                }
            }
        }
        return free.isEmpty() ? null : free.get(rng.nextInt(free.size()));
    }

    /** @param floors those of the levels, from the top down */
    private void branch(int rooms, List<Integer> floors) {
        double down = Math.clamp(set.layout.getBranchesDown(), 0, 1);
        for (int index = 0; index < rooms; index++) {
            for (int parents = 0; parents < BRANCH_PARENTS; parents++) {
                DungeonRoom from = map.rooms().get(rng.nextInt(map.rooms().size()));
                DungeonRoom room = from.isEnd() || from.isSecret() || from.isFull() ? null
                        : grow(from, down > 0 && rng.nextDouble() < down ? below(from.floor(), floors) : from.floor(), Math.min(1, from.zone() + 0.5D / set.count), false, true);
                if (room != null) {
                    hideBranch(room);
                    break;
                }
            }
        }
    }

    /** The next level under a floor; the floor itself when it lies on the lowest. */
    private static int below(int floor, List<Integer> floors) {
        return floors.stream().filter(level -> level < floor).findFirst().orElse(floor);
    }

    /** Joins rooms that lie close but are far apart on foot, the closest first. */
    private void loop(int wanted) {
        List<Shortcut> shortcuts = new ArrayList<>();
        List<DungeonRoom> rooms = map.rooms();
        for (int one = 0; one < rooms.size(); one++) {
            for (int other = one + 1; other < rooms.size(); other++) {
                DungeonRoom from = rooms.get(one);
                DungeonRoom to = rooms.get(other);
                if (wanted > 0 && shareLevel(from, to) && !from.isEnd() && !to.isEnd() && !from.isSecret() && !to.isSecret() && map.links().stream().noneMatch(link -> link.joins(from, to))) {
                    shortcuts.add(new Shortcut(from, to));
                }
            }
        }
        shortcuts.sort(Comparator.comparingInt(Shortcut::distance));
        int dug = 0;
        for (Shortcut shortcut : shortcuts) {
            if (dug == wanted) {
                return;
            }
            dug += shortcut(shortcut.from, shortcut.to) ? 1 : 0;
        }
    }

    /** Whether a corridor on one level could lead from one to the other. */
    private static boolean shareLevel(DungeonRoom one, DungeonRoom other) {
        return one.fitted() == null && other.fitted() == null ? one.floor() == other.floor()
                : one.exits().stream().anyMatch(out -> other.exits().stream().anyMatch(in -> one.floor(out) == other.floor(in)));
    }

    private boolean shortcut(DungeonRoom from, DungeonRoom to) {
        double zone = (from.zone() + to.zone()) / 2;
        CorridorKind corridor = set.corridors.draw(rng, zone);
        Spread spread = corridor.spread();
        int longest = 2 * PackLimits.MAX_DUNGEON_SPACING;
        CorridorRouter router = router(corridor);
        List<Stub> starts = stubs(router, from);
        List<Stub> ends = starts.isEmpty() ? List.of() : stubs(router, to);
        List<Step> best = null;
        RoomDoor out = null;
        RoomDoor in = null;
        for (Stub start : starts) {
            for (Stub end : ends) {
                Step one = start.steps.getFirst();
                Step other = end.steps.getFirst();
                if (one.floor() != other.floor()) {
                    continue;
                }
                int away = Math.abs(one.x() - other.x()) + Math.abs(one.z() - other.z());
                int limit = Math.min(longest, (int) (away * LOOP_DETOUR) + 2 * spread.stub());
                List<Step> route = router.route(start.steps, end.steps, best == null ? limit : Math.min(limit, best.size() - 1));
                if (route != null && (best == null || route.size() < best.size())) {
                    best = route;
                    out = start.door;
                    in = end.door;
                }
            }
        }
        if (best == null) {
            return false;
        }
        DungeonLink link = new DungeonLink(Kind.LOOP, from, to, best, corridor, DungeonLink.NO_SHAFT, zone, null);
        if (corridor.wander() > 0) {
            DungeonLink straying = new DungeonLink(Kind.LOOP, from, to, Wandering.of(best, corridor.wander(), rng.nextLong()), corridor, DungeonLink.NO_SHAFT, zone, null);
            link = joins(straying) ? straying : link;
        } else if (corridor.isChasm()) {
            DungeonLink bridged = new DungeonLink(Kind.LOOP, from, to, best, corridor, DungeonLink.NO_SHAFT, zone, Chasm.under(best, corridor, set.lowest(), rng));
            link = joins(bridged) ? bridged : link;
        }
        map.add(link, out, in);
        return true;
    }

    /** The places of a room where one more corridor may start. */
    private static List<Stub> stubs(CorridorRouter router, DungeonRoom room) {
        List<Stub> stubs = new ArrayList<>();
        for (RoomDoor door : room.exits()) {
            List<Step> steps = room.doors().containsKey(door) ? null : router.stub(room, door);
            if (steps != null) {
                stubs.add(new Stub(door, steps));
            }
        }
        return stubs;
    }

    /** Whether a corridor between two rooms that are there already keeps off everything else. */
    private boolean joins(DungeonLink link) {
        List<LayoutBox> boxes = link.boxes();
        int arrival = link.arrival();
        for (int index = 0; index < boxes.size(); index++) {
            LayoutBox box = boxes.get(index);
            if (!map.isFree(box, 1, link.from(), link.to()) || !isCovered(box) || index > 0 && box.intersects(link.from().box(), 1)
                    || index != arrival && box.intersects(link.to().box(), 1)) {
                return false;
            }
        }
        return !link.crossesItself();
    }

    /** Starts corridors that lead nowhere any more, for a dungeon that has partly fallen in. */
    void deadEnds(int wanted) {
        for (int index = 0; index < wanted * 3 && wanted > 0; index++) {
            DungeonRoom from = map.rooms().get(rng.nextInt(map.rooms().size()));
            RoomDoor side = freeSide(from);
            if (from.isEnd() || from.isSecret() || side == null) {
                continue;
            }
            CorridorKind corridor = set.corridors.draw(rng, from.zone()).plain();
            Spread spread = corridor.spread();
            List<Step> steps = CorridorRouter.line(from.doorX(side, spread), from.doorZ(side, spread), from.floor(side), side.side(), spread.stub() + 1 + rng.nextInt(5));
            if (router(corridor).isFree(steps, from)) {
                DungeonLink link = new DungeonLink(Kind.DEAD_END, from, null, steps, corridor, DungeonLink.NO_SHAFT, from.zone(), null);
                link.collapse();
                map.add(link, side, null);
                wanted--;
            }
        }
    }

    /** Puts a piece behind every door of an object that leads nowhere, as far as one fits. */
    void cap(long seed) {
        JoinDraw caps = new JoinDraw(set.layout.getCaps(), set.context.pieces());
        if (caps.isEmpty()) {
            return;
        }
        RNG random = DungeonSetting.random(seed);
        boolean opensToCaves = set.layout.getEntrance().getWay() == DungeonWay.NONE && set.layout.getEntrance().getCaveReach() > 0;
        for (DungeonRoom room : map.rooms()) {
            if (room.fitted() != null && !(opensToCaves && room == map.rooms().getFirst())) {
                cap(caps, random, room.zone(), room.fitted(), room.box());
            }
        }
        for (DungeonLink link : map.links()) {
            for (DungeonLink.Part part : link.parts()) {
                cap(caps, random, link.zone(), part.piece(), part.piece().box());
            }
        }
    }

    /** @param taken the space of the piece on the map */
    private void cap(JoinDraw caps, RNG random, double zone, FittedPiece piece, LayoutBox taken) {
        for (int door = 0; door < piece.doors().size(); door++) {
            JoinDraw.Joined cap = piece.isUsed(door) ? null
                    : caps.join(random, zone, false, new JoinDraw.Exit(piece.doors().get(door), piece.box(), piece.front(), null), (end, through) -> refuses(end, taken), JoinLog.NONE);
            if (cap != null) {
                cap.piece().use(cap.through());
                piece.use(door);
                map.cap(cap.piece());
            }
        }
    }

    /** @param before the space of the piece it would close */
    private JoinRefusal refuses(FittedPiece piece, LayoutBox before) {
        return !map.isFreeBeside(piece.box(), before) || piece.box().intersects(before, 0) ? JoinRefusal.OVERLAP
                : !isCovered(piece.box()) ? JoinRefusal.NO_COVER
                : piece.box().minY() < set.lowest() ? JoinRefusal.TOO_DEEP : null;
    }

    /** @param steps from the wall to where a corridor has cleared it */
    private record Stub(RoomDoor door, List<Step> steps) {
    }

    private record Shortcut(DungeonRoom from, DungeonRoom to) {
        private int distance() {
            return Math.abs(from.walls().minX() + from.walls().maxX() - to.walls().minX() - to.walls().maxX())
                    + Math.abs(from.walls().minZ() + from.walls().maxZ() - to.walls().minZ() - to.walls().maxZ());
        }
    }
}
