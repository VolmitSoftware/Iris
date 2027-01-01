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

@Description("What a site does to the land it stands on.")
public enum SiteGround {
    @Description("Leaves the land as it is and gives every object its own small level patch.")
    FOLLOW,

    @Description("Evens out bumps and dips, and still follows the slope.")
    SMOOTH,

    @Description("Cuts and fills the whole site to one height.")
    LEVEL,

    @Description("Leaves the land and its plants as they are and sets the objects into it, into water too. What is empty in an object stays land; cave air in an object and what a procedural object clears dig the land out, so rooms and shafts stay open. Height, maxSlope, biome and caves are judged only where an object stands in the ground, so the rest of it may reach over cliffs, rivers and other biomes. Use it for single huge things, such as a colossus of rock, whose foot goes deep enough into the ground for the slope. It takes no path, floor, fence or doors, and only a site can have it.")
    KEEP
}
