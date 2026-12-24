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

/** Where one layer of the walls stands seen from the ground: moved so many blocks east and south, and so many wider on every side. */
record LayerShift(int east, int south, int wider) {
    static final LayerShift NONE = new LayerShift(0, 0, 0);

    BuildingWing of(BuildingWing wing) {
        return this.equals(NONE) ? wing : wing.spread(wider).movedBy(east, south);
    }
}
