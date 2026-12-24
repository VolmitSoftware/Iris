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

package art.arcane.iris.generation.procedural.built;

import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;

/**
 * A room something other than a building made, furnished the way the rooms of buildings are. Tell it the floor, the doors
 * and what already stands there; nothing it adds cuts a door off from the rest of the floor.
 */
public final class FurnishedRoom {
    private static final int ROOM = 0;

    private final FloorGrid shell;
    private final int floorY;
    private final int height;
    private final List<int[]> floor = new ArrayList<>();
    private StoreyPlan storey;
    private boolean entered;

    /**
     * @param floorY   the height of the floor's blocks
     * @param ceilingY the height of the ceiling's blocks
     */
    public FurnishedRoom(int minX, int minZ, int maxX, int maxZ, int floorY, int ceilingY) {
        this.shell = new FloorGrid(minX - 1, minZ - 1, maxX + 1, maxZ + 1, StoreyPlan.OPEN_AIR);
        this.floorY = floorY;
        this.height = ceilingY - floorY;
    }

    public void floor(int x, int z) {
        shell.set(x, z, StoreyPlan.INSIDE);
        floor.add(new int[]{x, z});
    }

    /** A wall furniture may stand against. */
    public void wall(int x, int z) {
        shell.set(x, z, StoreyPlan.WALL);
    }

    /** Ends the shape of the room. What is told after this is about its floor. */
    public void enclose() {
        storey = new StoreyPlan(0, floorY, height, shell, BayLines.none());
        storey.addRoom(new RoomPlan(floor, false));
    }

    /** A block inside a door. The first one is where people come in. */
    public void enterAt(int x, int z) {
        if (entered) {
            storey.keepClear(x, z);
        } else {
            storey.startAt(x, z);
            entered = true;
        }
    }

    /** Marks floor something stands on already. */
    public void take(int x, int z) {
        storey.take(x, z);
    }

    public boolean isTaken(int x, int z) {
        return !storey.isWalkable(x, z);
    }

    /** Marks floor as taken unless that would block a way; returns whether it is taken now. */
    public boolean claim(int x, int z) {
        if (!storey.isFree(x, z)) {
            return false;
        }
        storey.take(x, z);
        if (storey.isConnected()) {
            return true;
        }
        storey.giveBack(x, z);
        return false;
    }

    /**
     * @param site positions as told to this room
     * @param t    where the room is on the curves of the counts, from 0 to 1
     */
    public void furnish(BuildSite site, List<RoomFurniture> furniture, double t, RNG rng) {
        new FurniturePlacer(storey, new Mason(site), rng).furnish(ROOM, furniture, t);
    }
}
