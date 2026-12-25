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
import art.arcane.iris.structure.layout.DungeonLink.Step;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;

/** Finds a way for a corridor through the rock between rooms, with as few turns as it takes. */
final class CorridorRouter {
    private static final int TURN_COST = 5;
    private static final int MAX_VISITS = 6_000;

    private final DungeonMap map;
    private final LayoutTerrain terrain;
    private final CorridorKind corridor;
    private final Spread spread;
    private final int cover;
    /** Which columns of one level a corridor may take, 1 for free and 2 for taken, as long as nothing new is dug. */
    private final Long2ByteOpenHashMap known = new Long2ByteOpenHashMap();
    private int knownFloor;
    private int knownRooms;
    private int knownLinks;

    CorridorRouter(DungeonMap map, LayoutTerrain terrain, CorridorKind corridor, int cover) {
        this.map = map;
        this.terrain = terrain;
        this.corridor = corridor;
        this.spread = corridor.spread();
        this.cover = cover;
    }

    /** The middle line from the wall of one room to that of another on the same level; null when none shorter than {@code longest} is left. */
    List<Step> route(DungeonRoom from, RoomDoor out, DungeonRoom to, RoomDoor in, int longest) {
        int floor = from.floor(out);
        BlockFace arrival = in.side().opposite();
        List<Step> start = line(from.doorX(out, spread), from.doorZ(out, spread), floor, out.side(), spread.stub());
        List<Step> finish = line(to.doorX(in, spread), to.doorZ(in, spread), floor, in.side(), spread.stub());
        if (!isFree(start, from) || !isFree(finish, to)) {
            return null;
        }
        List<Step> middle = search(start.getLast(), finish.getLast(), arrival, longest);
        if (middle == null) {
            return null;
        }
        List<Step> route = new ArrayList<>(start);
        route.addAll(middle);
        Collections.reverse(finish);
        for (Step step : finish.subList(1, finish.size())) {
            route.add(new Step(step.x(), step.z(), floor, arrival, false));
        }
        return route;
    }

    static List<Step> line(int x, int z, int floor, BlockFace ahead, int length) {
        List<Step> line = new ArrayList<>(length);
        for (int step = 0; step < length; step++) {
            line.add(new Step(x + step * ahead.stepX(), z + step * ahead.stepZ(), floor, ahead, false));
        }
        return line;
    }

    /** Whether a corridor that starts at a room keeps off everything else, with enough rock over it. */
    boolean isFree(List<Step> steps, DungeonRoom from) {
        return DungeonLink.boxes(steps, corridor, from != null, false).stream().allMatch(box -> map.isFree(box, 1, from)
                && !terrain.isNearCaveRoom(box)) && isCovered(steps);
    }

    boolean isCovered(List<Step> steps) {
        return steps.stream().allMatch(this::isCovered);
    }

    private boolean isCovered(Step step) {
        LayoutBounds around = spread.around(step.x(), step.z()).grown(spread.margin());
        int needed = step.floor() + corridor.height() + 1 + cover;
        return terrain.ground(around.minX(), around.minZ()) >= needed && terrain.ground(around.maxX(), around.minZ()) >= needed
                && terrain.ground(around.minX(), around.maxZ()) >= needed && terrain.ground(around.maxX(), around.maxZ()) >= needed;
    }

    /** The columns after {@code start} up to and with {@code goal}. A turn is followed by a straight stretch, so the line never touches itself. */
    private List<Step> search(Step start, Step goal, BlockFace arrival, int longest) {
        PriorityQueue<Visit> open = new PriorityQueue<>();
        LongOpenHashSet closed = new LongOpenHashSet();
        if (knownFloor != start.floor() || knownRooms != map.rooms().size() || knownLinks != map.links().size()) {
            known.clear();
            knownFloor = start.floor();
            knownRooms = map.rooms().size();
            knownLinks = map.links().size();
        }
        open.add(new Visit(start.x(), start.z(), start.ahead(), 0, distance(start.x(), start.z(), goal), 0, null));
        int visits = 0;
        while (!open.isEmpty() && visits++ < MAX_VISITS) {
            Visit visit = open.poll();
            if (visit.x == goal.x() && visit.z == goal.z() && visit.ahead != arrival.opposite()) {
                return visit.steps(start.floor());
            }
            if (!closed.add(GroundWorks.key(visit.x, visit.z) * 4 + side(visit.ahead))) {
                continue;
            }
            for (int turn = -1; turn <= 1; turn++) {
                BlockFace ahead = visit.ahead.turned(turn);
                Visit next = visit;
                for (int step = turn == 0 ? 1 : spread.stretch(); step > 0 && next != null; step--) {
                    int x = next.x + ahead.stepX();
                    int z = next.z + ahead.stepZ();
                    int length = next.length + 1;
                    next = length > longest || !isOpen(x, z, start) ? null
                            : new Visit(x, z, ahead, length + visit.turns(turn) * TURN_COST, distance(x, z, goal), visit.turns(turn), next);
                }
                if (next != null) {
                    open.add(next);
                }
            }
        }
        return null;
    }

    private boolean isOpen(int x, int z, Step start) {
        long key = GroundWorks.key(x, z);
        byte answer = known.get(key);
        if (answer == 0) {
            answer = (byte) (isFree(List.of(new Step(x, z, start.floor(), start.ahead(), false)), null) ? 1 : 2);
            known.put(key, answer);
        }
        return answer == 1;
    }

    private static int side(BlockFace face) {
        return switch (face) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
    }

    private static int distance(int x, int z, Step goal) {
        return Math.abs(goal.x() - x) + Math.abs(goal.z() - z);
    }

    private static final class Visit implements Comparable<Visit> {
        private final int x;
        private final int z;
        private final BlockFace ahead;
        private final int cost;
        private final int left;
        private final int turns;
        private final int length;
        private final Visit before;

        private Visit(int x, int z, BlockFace ahead, int cost, int left, int turns, Visit before) {
            this.x = x;
            this.z = z;
            this.ahead = ahead;
            this.cost = cost;
            this.left = left;
            this.turns = turns;
            this.length = before == null ? 0 : before.length + 1;
            this.before = before;
        }

        private int turns(int turn) {
            return turns + Math.abs(turn);
        }

        private List<Step> steps(int floor) {
            List<Step> steps = new ArrayList<>();
            for (Visit visit = this; visit.before != null; visit = visit.before) {
                steps.add(new Step(visit.x, visit.z, floor, visit.ahead, false));
            }
            Collections.reverse(steps);
            return steps;
        }

        /** Ties are broken by position, so the same map always gives the same way. */
        @Override
        public int compareTo(Visit other) {
            int compared = Integer.compare(cost + left, other.cost + other.left);
            compared = compared == 0 ? Integer.compare(left, other.left) : compared;
            compared = compared == 0 ? Integer.compare(x, other.x) : compared;
            compared = compared == 0 ? Integer.compare(z, other.z) : compared;
            return compared == 0 ? ahead.compareTo(other.ahead) : compared;
        }
    }
}
