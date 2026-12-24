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

import art.arcane.volmlib.util.documentation.Description;

@Description("Where in a room a piece of furniture goes.")
public enum FurnitureSpot {
    @Description("With its back to a wall.")
    WALL,
    @Description("In a corner, with its back to a wall.")
    CORNER,
    @Description("With its back to the wall opposite the door, in the middle of it first, such as an altar or a throne.")
    FAR_WALL,
    @Description("Away from the walls.")
    MIDDLE,
    @Description("In rows across the room that face away from the door, with a way through the middle, such as pews. Its count is the number of rows.")
    ROWS,
    @Description("Hanging from the ceiling, over the middle first.")
    CEILING,
    @Description("On the wall at head height, where nobody bumps into it.")
    HIGH_ON_WALL,
    @Description("Flat on the floor, such as a rug people walk over.")
    FLOOR
}
