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

import art.arcane.iris.generation.procedural.built.BuildBlock;

/** The rock a site is dug into and what is built in there, in world positions. */
interface Diggings {
    /** @param walled whether the space gets walls of its own, instead of the rock around it */
    void open(int x, int y, int z, boolean walled);

    boolean isOpen(int x, int y, int z);

    /** Leaves a block alone that an object put there. */
    void keep(int x, int y, int z);

    boolean isKept(int x, int y, int z);

    void put(int x, int y, int z, BuildBlock block);
}
