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

@Description("What stands out of the walls of a building.")
public enum BuildingFrame {
    @Description("Plain walls.")
    NONE,
    @Description("Posts of the frame role at the corners, with a band around every floor.")
    CORNERS,
    @Description("Ledges of the trim role around every second floor, with a flat band around the others. Suits tall towers of any outline.")
    COURSES,
    @Description("Posts between every bay, beams around every floor and braces: half-timbering.")
    TIMBER,
    @Description("Long and short corner stones of the trim role in turn, with a ledge around every floor and under the eaves.")
    QUOINS,
    @Description("Shallow columns in front of the wall between every bay.")
    PILASTERS,
    @Description("Sloped supports against the wall between every bay, like a church.")
    BUTTRESSES
}
