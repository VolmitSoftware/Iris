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
import java.util.List;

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

    private final DungeonSetting set;
    private final DungeonMap map;
    private final CorridorRouter router;
    private final RoomDraw draw;
    private final RNG rng;
    private final int attempt;
    private PieceDraw.Option top;
    private PieceDraw.Option endObject;
    private int surface;

    private DungeonDig(DungeonSetting set, int attempt, long seed) {
        this.set = set;
        this.attempt = attempt;
        this.rng = DungeonSetting.random(seed);
        this.map = new DungeonMap(set.context.reach());
        this.router = new CorridorRouter(map, set.terrain, set.spread, set.height, set.cover);
        this.draw = new RoomDraw(set.chambers, new PieceDraw(set.layout.getRooms(), set.context.pieces()));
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
        endObject = new PieceDraw(set.layout.getEnd(), set.context.pieces()).draw(rng, PieceDraw.ANYWHERE);
        List<Integer> floors = set.layout.getEntrance().getWay() == DungeonWay.NONE ? sealedStart() : entrance();
        if (floors == null) {
            return false;
        }
        int main = Math.max(Math.max(2, floors.size()), (int) Math.round(set.count * (1 - Math.clamp(set.layout.getBranches(), 0, 1))));
        List<DungeonRoom> path = new ArrayList<>(List.of(map.rooms().getFirst()));
        for (int index = 1; index < main; index++) {
            int floor = floors.get(index * floors.size() / main);
            double zone = index / (main - 1D);
            boolean end = index == main - 1;
            DungeonRoom next = null;
            for (int back = path.size() - 1; back >= 0 && next == null && (end || back == path.size() - 1); back--) {
                next = grow(path.get(back), floor, zone, end, ROOM_TRIES);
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
        branch(Math.max(set.count, main) - map.rooms().size());
        loop((int) Math.round(Math.clamp(set.layout.getLoops(), 0, 1) * map.rooms().size()));
        return true;
    }

    /** The first room alone, around the middle of the site. */
    private List<Integer> sealedStart() {
        surface = set.terrain.ground(set.context.x(), set.context.z());
        List<Integer> floors = set.floors(surface, deeper());
        for (int tries = 0; tries < ROOM_TRIES && !floors.isEmpty(); tries++) {
            RoomDraw.Choice choice = draw.draw(rng, 0);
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
            Spread spread = top == null ? set.spread : narrowed(top.size());
            int height = Math.min(set.height, STAIR_HEADROOM);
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
            RoomDraw.Choice choice = draw.draw(rng, 0);
            if (choice == null) {
                return null;
            }
            DungeonRoom room = room(choice, steps.getLast(), spread, false, 0);
            DungeonLink link = new DungeonLink(Kind.ENTRANCE, null, room, steps, spread, height, shaft ? surface : DungeonLink.NO_SHAFT, 0);
            if (isBuried(steps, spread, height, shaft) && fits(link, room, null)) {
                map.add(room);
                map.add(link, null, link.steps().getLast().ahead().opposite());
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
    private Spread narrowed(PieceSize size) {
        int width = set.spread.width();
        while (width > 2 && width > Math.min(size.width(), size.depth()) - 4) {
            width -= 2;
        }
        return Spread.of(width, set.isTunnel());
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

    /** Digs a room at the end of a new corridor or stair from {@code from}; null when none of the tries fits. */
    private DungeonRoom grow(DungeonRoom from, int floor, double zone, boolean end, int tries) {
        for (int index = 0; index < tries; index++) {
            BlockFace side = freeSide(from);
            RoomDraw.Choice choice = end ? new RoomDraw.Choice(endObject == null ? set.layout.getEndChamber() : null, endObject) : draw.draw(rng, zone);
            if (side == null || choice == null) {
                return null;
            }
            DungeonLine line = new DungeonLine(from.doorX(side, set.spread), from.doorZ(side, set.spread), from.floor(), side, set.spread);
            List<Step> steps = (from.floor() == floor ? corridor(line) : stairs(line, set.spread, from.floor() - floor, false)).steps();
            DungeonRoom room = room(choice, steps.getLast(), set.spread, end, zone);
            DungeonLink link = new DungeonLink(Kind.WAY, from, room, steps, set.spread, set.height, DungeonLink.NO_SHAFT, (from.zone() + zone) / 2);
            if (router.isCovered(steps) && fits(link, room, from)) {
                map.add(room);
                map.add(link, side, steps.getLast().ahead().opposite());
                if (!end) {
                    draw.place(choice);
                }
                return room;
            }
        }
        return null;
    }

    /** A straight corridor, one that shifts to a side, or one round a corner. */
    private DungeonLine corridor(DungeonLine line) {
        int stub = set.spread.stub();
        int length = Math.max(spacing(), stub);
        double kind = rng.nextDouble();
        int turn = rng.nextBoolean() ? 1 : -1;
        if (kind < BEND) {
            return line.forward(Math.max(stub, length / 2)).turn(turn).forward(Math.max(stub, length - length / 2));
        }
        if (kind < BEND + SHIFT) {
            int aside = set.spread.stretch() + rng.nextInt(3);
            return line.forward(Math.max(stub, length / 2)).turn(turn).forward(aside).turn(-turn).forward(Math.max(stub, length - length / 2));
        }
        return line.forward(length);
    }

    private int spacing() {
        return DungeonSetting.roll(set.layout.getSpacing(), rng, 0, PackLimits.MIN_DUNGEON_SPACING, PackLimits.MAX_DUNGEON_SPACING);
    }

    private DungeonRoom room(RoomDraw.Choice choice, Step door, Spread spread, boolean end, double zone) {
        if (choice.object() != null) {
            return DungeonRoom.object(choice.object(), door.x(), door.z(), door.floor(), door.ahead(), spread, end, zone);
        }
        IrisDungeonRoom design = choice.design();
        int[] size = {side(design.getWidth(), spread, zone), side(design.getLength(), spread, zone)};
        int height = Math.max(DungeonSetting.roll(design.getHeight(), rng, zone, PackLimits.MIN_DUNGEON_ROOM_HEIGHT, PackLimits.MAX_DUNGEON_ROOM_HEIGHT),
                Math.min(3, set.height));
        return DungeonRoom.built(design, size, height, door.x(), door.z(), door.floor(), door.ahead(), spread, end, zone);
    }

    /** A side with its middle where a corridor of the width meets it, and room for that corridor. */
    private int side(ProceduralValue value, Spread spread, double zone) {
        int side = Math.max(DungeonSetting.roll(value, rng, zone, PackLimits.MIN_DUNGEON_ROOM_SIZE, PackLimits.MAX_DUNGEON_ROOM_SIZE), set.spread.width() + 2);
        return (side - spread.width()) % 2 == 0 ? side : side + 1;
    }

    private boolean fits(DungeonLink link, DungeonRoom room, DungeonRoom from) {
        LayoutBox box = room.box();
        if (!map.isFree(box, 1, null) || !isCovered(box)) {
            return false;
        }
        List<LayoutBox> boxes = link.boxes();
        int arrival = boxes.size() - (link.isShaft() ? 2 : 1);
        for (int index = 0; index < boxes.size(); index++) {
            if (index != arrival && boxes.get(index).intersects(box, 1) || !map.isFree(boxes.get(index), 1, from) || set.terrain.isNearCaveRoom(boxes.get(index))) {
                return false;
            }
            if (index > 0 && from != null && boxes.get(index).intersects(from.box(), 0)) {
                return false;
            }
        }
        return !link.crossesItself();
    }

    private boolean isCovered(LayoutBox box) {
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

    /** A side of the room no corridor starts at yet, more often one that leads on; null when all are taken. */
    private BlockFace freeSide(DungeonRoom room) {
        List<BlockFace> free = new ArrayList<>();
        for (BlockFace side : DungeonFloor.SIDES) {
            if (!room.doors().containsKey(side)) {
                free.add(side);
                if (side == room.ahead()) {
                    free.add(side);
                }
            }
        }
        return free.isEmpty() ? null : free.get(rng.nextInt(free.size()));
    }

    private void branch(int rooms) {
        for (int index = 0; index < rooms; index++) {
            for (int parents = 0; parents < BRANCH_PARENTS; parents++) {
                DungeonRoom from = map.rooms().get(rng.nextInt(map.rooms().size()));
                if (!from.isEnd() && from.doors().size() < DungeonFloor.SIDES.length
                        && grow(from, from.floor(), Math.min(1, from.zone() + 0.5D / set.count), false, BRANCH_TRIES) != null) {
                    break;
                }
            }
        }
    }

    /** Joins rooms that lie close but are far apart on foot, the closest first. */
    private void loop(int wanted) {
        List<Shortcut> shortcuts = new ArrayList<>();
        List<DungeonRoom> rooms = map.rooms();
        for (int one = 0; one < rooms.size(); one++) {
            for (int other = one + 1; other < rooms.size(); other++) {
                DungeonRoom from = rooms.get(one);
                DungeonRoom to = rooms.get(other);
                if (wanted > 0 && from.floor() == to.floor() && !from.isEnd() && !to.isEnd() && map.links().stream().noneMatch(link -> link.joins(from, to))) {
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

    private boolean shortcut(DungeonRoom from, DungeonRoom to) {
        int longest = 2 * PackLimits.MAX_DUNGEON_SPACING;
        List<Step> best = null;
        BlockFace out = null;
        BlockFace in = null;
        for (BlockFace fromSide : DungeonFloor.SIDES) {
            for (BlockFace toSide : DungeonFloor.SIDES) {
                if (from.doors().containsKey(fromSide) || to.doors().containsKey(toSide)) {
                    continue;
                }
                int away = Math.abs(from.doorX(fromSide, set.spread) - to.doorX(toSide, set.spread)) + Math.abs(from.doorZ(fromSide, set.spread) - to.doorZ(toSide, set.spread));
                int limit = Math.min(longest, (int) (away * LOOP_DETOUR) + 2 * set.spread.stub());
                List<Step> route = router.route(from, fromSide, to, toSide, best == null ? limit : Math.min(limit, best.size() - 1));
                if (route != null && (best == null || route.size() < best.size())) {
                    best = route;
                    out = fromSide;
                    in = toSide;
                }
            }
        }
        if (best == null) {
            return false;
        }
        map.add(new DungeonLink(Kind.LOOP, from, to, best, set.spread, set.height, DungeonLink.NO_SHAFT, (from.zone() + to.zone()) / 2), out, in);
        return true;
    }

    /** Starts corridors that lead nowhere any more, for a dungeon that has partly fallen in. */
    void deadEnds(int wanted) {
        for (int index = 0; index < wanted * 3 && wanted > 0; index++) {
            DungeonRoom from = map.rooms().get(rng.nextInt(map.rooms().size()));
            BlockFace side = freeSide(from);
            if (from.isEnd() || side == null) {
                continue;
            }
            List<Step> steps = CorridorRouter.line(from.doorX(side, set.spread), from.doorZ(side, set.spread), from.floor(), side, set.spread.stub() + 1 + rng.nextInt(5));
            if (router.isFree(steps, from)) {
                DungeonLink link = new DungeonLink(Kind.DEAD_END, from, null, steps, set.spread, set.height, DungeonLink.NO_SHAFT, from.zone());
                link.collapse();
                map.add(link, side, null);
                wanted--;
            }
        }
    }

    private record Shortcut(DungeonRoom from, DungeonRoom to) {
        private int distance() {
            return Math.abs(from.walls().minX() + from.walls().maxX() - to.walls().minX() - to.walls().maxX())
                    + Math.abs(from.walls().minZ() + from.walls().maxZ() - to.walls().minZ() - to.walls().maxZ());
        }
    }
}
