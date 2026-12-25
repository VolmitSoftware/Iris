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

/**
 * A place where a corridor may meet a room: anywhere along a side, or at a door listed for the object the room is.
 *
 * @param index  which of the listed doors; 0 for a side
 * @param listed the door in world positions; null for a side
 */
record RoomDoor(BlockFace side, int index, PieceDoor listed) implements Comparable<RoomDoor> {
    static RoomDoor of(BlockFace side) {
        return new RoomDoor(side, 0, null);
    }

    @Override
    public int compareTo(RoomDoor other) {
        int compared = side.compareTo(other.side);
        return compared == 0 ? Integer.compare(index, other.index) : compared;
    }
}
