/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.generation.decoration;

import art.arcane.volmlib.util.documentation.Description;

@Description("Represents a location where decorations should go")
public enum IrisDecorationPart {
    @Description("The default, decorate anywhere")
    NONE,

    @Description("Targets shore lines (typically for sugar cane)")
    SHORE_LINE,

    @Description("Target sea surfaces (typically for lilypads)")
    SEA_SURFACE,

    @Description("Targets the sea floor (entire placement must be bellow sea level)")
    SEA_FLOOR,

    @Description("Decorates on cave & carving ceilings or underside of overhangs")
    CEILING,

    @Description("Decorates the side faces of caves, pillars and gallery walls included. Every open block beside a solid wall is one spot, and the chance counts per spot. Blocks with a direction face away from the wall, vines and lichens cling to it, chains point out of it, and full blocks go in as written. A stack runs down along the wall and ends with its topPalette. forceBlock and slopeCondition do nothing here.")
    WALL,
}
