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

import java.util.List;

/** The floor of one room: its blocks as x and z pairs, and what it is used for once that is decided. */
final class RoomPlan {
    private final List<int[]> floor;
    private final boolean hall;
    private boolean entrance;
    private BuildingRoom kind;

    RoomPlan(List<int[]> floor, boolean hall) {
        this.floor = floor;
        this.hall = hall;
    }

    List<int[]> floor() {
        return floor;
    }

    int size() {
        return floor.size();
    }

    boolean hall() {
        return hall;
    }

    boolean entrance() {
        return entrance;
    }

    void enter() {
        entrance = true;
    }

    BuildingRoom kind() {
        return kind;
    }

    void use(BuildingRoom room) {
        kind = room;
    }
}
