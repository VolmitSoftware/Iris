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

@Description("The outline of a building seen from above. One that does not fit the size becomes a rectangle.")
public enum BuildingFootprint {
    @Description("One block of rooms.")
    RECTANGLE,
    @Description("A main wing at the back with one wing coming forward at a corner. Needs about 10 by 10 blocks.")
    L,
    @Description("A main wing with one wing out of its middle, to the front or the back. Needs about 13 blocks of width.")
    T,
    @Description("A main wing at the back with a wing coming forward at each side. Needs about 15 blocks of width.")
    U,
    @Description("Four wings around an open court. Needs about 15 by 15 blocks.")
    COURTYARD,
    @Description("An eight-sided tower.")
    OCTAGON,
    @Description("A round tower.")
    ROUND;

    /** Whether the building is one block that turrets and lean-tos can stand against, rather than several wings. */
    boolean onePiece() {
        return this == RECTANGLE || this == OCTAGON || this == ROUND;
    }

    /** Whether its upper floors can be wider without closing the yard between its wings. */
    boolean canSwell() {
        return this != U && this != COURTYARD;
    }

    PlanShape shape() {
        return this == ROUND ? PlanShape.ROUND : this == OCTAGON ? PlanShape.OCTAGON : PlanShape.SQUARE;
    }
}
