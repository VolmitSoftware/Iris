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

/** Marks the columns in and around a structure, so surface decorators know where the ground is and what may grow on it. */
public enum GroundFinish {
    /** Nothing grows here. */
    BARE,
    /** The biome's plants grow at this height instead of the natural one, without those that hurt. */
    PLANTED,
    /** The land beside it, left as it is. The biome's plants grow here, without those that hurt. */
    KEPT
}
