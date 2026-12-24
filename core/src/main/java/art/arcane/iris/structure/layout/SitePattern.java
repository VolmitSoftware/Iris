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

@Description("How the objects of a site are arranged.")
public enum SitePattern {
    @Description("In a circle, or several circles inside each other.")
    RING,

    @Description("In rows and columns, on both sides of a path that runs from the entrance to the center object.")
    GRID,

    @Description("In two rows along an avenue that runs from the entrance to the center object.")
    AXIS,

    @Description("Loosely around the middle.")
    SCATTER
}
