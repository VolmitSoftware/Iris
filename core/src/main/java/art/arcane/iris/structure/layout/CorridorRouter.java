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
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;

/** Finds a way for a corridor through the rock between rooms, with as few turns as it takes. */
final class CorridorRouter {
    private final DungeonMap map;
    private final LayoutTerrain terrain;
    private final CorridorKind corridor;
    private final Spread spread;
    private final int cover;
    private final CorridorSearch search;
    /** By height of the floor. */
    private final Int2ObjectOpenHashMap<CorridorLevel> levels = new Int2ObjectOpenHashMap<>();

    CorridorRouter(DungeonMap map, LayoutTerrain terrain, CorridorKind corridor, int cover) {
        this.map = map;
        this.terrain = terrain;
        this.corridor = corridor;
        this.spread = corridor.spread();
        this.cover = cover;
        this.search = new CorridorSearch(spread.stretch());
    }

    /** The columns from a door to where a corridor has cleared the wall; null when something is in the way. */
    List<Step> stub(DungeonRoom room, RoomDoor door) {
        List<Step> stub = line(room.doorX(door, spread), room.doorZ(door, spread), room.floor(door), door.side(), spread.stub());
        return isFree(stub, room) ? stub : null;
    }

    /** The middle line between the stubs of two rooms on the same level; null when none shorter than {@code longest} is left. */
    List<Step> route(List<Step> start, List<Step> finish, int longest) {
        int floor = start.getFirst().floor();
        BlockFace arrival = finish.getFirst().ahead().opposite();
        CorridorLevel level = levels.computeIfAbsent(floor, this::level);
        level.update();
        List<Step> middle = search.find(level, start.getLast(), finish.getLast(), arrival, longest);
        if (middle == null) {
            return null;
        }
        List<Step> route = new ArrayList<>(start);
        route.addAll(middle);
        for (Step step : finish.subList(0, finish.size() - 1).reversed()) {
            route.add(new Step(step.x(), step.z(), floor, arrival, false));
        }
        return route;
    }

    private CorridorLevel level(int floor) {
        Step step = new Step(0, 0, floor, BlockFace.NORTH, false);
        return new CorridorLevel(this, map, DungeonLink.boxes(List.of(step), corridor, false, false).getFirst(), floor);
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
        List<LayoutBox> boxes = DungeonLink.boxes(steps, corridor, from != null, false);
        return boxes.stream().allMatch(box -> map.isFree(box, 1, from)) && boxes.stream().noneMatch(terrain::isNearCaveRoom) && isCovered(steps);
    }

    boolean isCovered(List<Step> steps) {
        return steps.stream().allMatch(step -> isCovered(spread.around(step.x(), step.z()).grown(spread.margin()), step.floor()));
    }

    private boolean isCovered(LayoutBounds around, int floor) {
        int needed = floor + corridor.height() + 1 + cover;
        return terrain.ground(around.minX(), around.minZ()) >= needed && terrain.ground(around.maxX(), around.minZ()) >= needed
                && terrain.ground(around.minX(), around.maxZ()) >= needed && terrain.ground(around.maxX(), around.maxZ()) >= needed;
    }

    /** Whether the land leaves room and rock for the space a corridor takes up around a column. */
    boolean isCovered(LayoutBox around, int x, int z, int floor) {
        LayoutBounds columns = around.columns();
        LayoutBounds moved = new LayoutBounds(columns.minX() + x, columns.minZ() + z, columns.maxX() + x, columns.maxZ() + z);
        return !terrain.isNearCaveRoom(new LayoutBox(moved, around.minY(), around.maxY())) && isCovered(moved, floor);
    }
}
