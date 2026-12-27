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

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;

/** A canvas that only notes how far the parts reach, so shapes may give it whole boxes instead of their blocks. */
final class MeasuringCanvas extends PartCanvas {
    private final ReachedLayers reached = new ReachedLayers();

    @Override
    boolean place(int x, int y, int z, PartMode mode, Cell cell) {
        if (mode != PartMode.CARVE) {
            reached.add(cell.role(), x, y, z, x, y, z);
        }
        return false;
    }

    @Override
    boolean measures() {
        return true;
    }

    @Override
    void reach(int role, int fromX, int fromY, int fromZ, int toX, int toY, int toZ) {
        reached.add(role, fromX, fromY, fromZ, toX, toY, toZ);
    }

    @Override
    ReachedLayers reached() {
        return reached;
    }

    @Override
    boolean has(int x, int y, int z) {
        throw blocksWanted();
    }

    @Override
    Long2ObjectMap<Cell> cells() {
        throw blocksWanted();
    }

    private static IllegalStateException blocksWanted() {
        return new IllegalStateException("Only reaches are known here");
    }
}
