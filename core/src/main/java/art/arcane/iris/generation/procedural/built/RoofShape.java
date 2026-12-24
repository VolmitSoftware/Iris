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

@Description("The shape of a roof.")
public enum RoofShape {
    @Description("Two slopes that meet in a ridge, with a wall under each end.")
    GABLE,
    @Description("A slope on every side.")
    HIP,
    @Description("Two slopes that start steep and flatten toward the ridge, like a barn.")
    GAMBREL,
    @Description("Steep sides that sweep out at the eaves, around a flat top.")
    MANSARD,
    @Description("One slope, from low at the front to high at the back.")
    SHED,
    @Description("A flat deck behind a parapet.")
    FLAT,
    @Description("A pointed roof over a round tower. Over square walls it is a pyramid.")
    CONE,
    @Description("A dome.")
    DOME,
    @Description("A broad brim around a steep cone that curves inward to a long tip.")
    WITCH_HAT,
    @Description("A dome that swells past the walls and draws in to a needle.")
    ONION,
    @Description("The cap of a toadstool, with its rim curled down and gills under it.")
    MUSHROOM;

    /** Whether it is drawn as outlines on top of each other, over a floor of any plan. */
    boolean isRounded() {
        return this == WITCH_HAT || this == ONION || this == MUSHROOM;
    }
}
