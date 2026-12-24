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
    LEVEL
}
