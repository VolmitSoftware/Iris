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

import art.arcane.volmlib.util.documentation.Description;

@Description("The floor plan of a room a dungeon builds itself.")
public enum DungeonRoomShape {
    @Description("Straight walls all around.")
    RECTANGLE,
    @Description("A round room.")
    ROUND,
    @Description("Two halls that cross in the middle.")
    CROSS,
    @Description("A long hall with a row of pillars down each side.")
    HALL,
    @Description("Eight sides: a room with its corners cut off.")
    OCTAGON,
    @Description("A hall whose far end is a half circle, with a row of pillars down each side. No corridor leads out of that end.")
    APSE,
    @Description("A round walk around a massive core. It takes at least 9 blocks each way; a smaller one is a plain round room.")
    RING,
    @Description("A grown cave: its outline, its ceiling and its ground are uneven, and the ground is level where people walk through.")
    CAVERN,
    @Description("A maze that fills the room, walls up to the ceiling: one way through and many dead ends. A large one has a clearing in its middle. The role maze gives its walls. Its far end is never raised.")
    LABYRINTH
}
