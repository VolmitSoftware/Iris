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

package art.arcane.iris.generation.procedural.part;

/** The roles of the regions of a hand, as the canvas numbers them. */
record HandRoles(int own, int arm, int palm, int finger, int joint, int sinew, int nail) {
    static HandRoles of(PartHand hand, PartFill fill) {
        return new HandRoles(fill.role(), role(hand.armRole(), fill), role(hand.palmRole(), fill), role(hand.fingerRole(), fill), role(hand.jointRole(), fill),
                role(hand.sinewRole(), fill), role(hand.nailRole(), fill));
    }

    private static int role(String name, PartFill fill) {
        return name == null || name.isBlank() ? fill.role() : fill.canvas().role(name);
    }
}
