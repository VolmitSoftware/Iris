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

@Description("Which way the fronts of a site's objects face, to the nearest quarter turn.")
public enum SiteFacing {
    @Description("To the middle of the site, or to the avenue of an AXIS site.")
    CENTER,

    @Description("Away from the middle of the site, or from the avenue of an AXIS site.")
    OUTWARD,

    @Description("All the same way, to the entrance.")
    AXIS,

    @Description("Each its own way.")
    RANDOM
}
