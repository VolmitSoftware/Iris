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

import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;

/** Which land a structure belongs on, looked up once for every few blocks. Not safe to share between threads. */
final class SuitedLand {
    private static final int CELL = LayoutTerrain.BIOME_STEP;

    private final ColumnTest test;
    private final ColumnTest past;
    private final Long2BooleanOpenHashMap known = new Long2BooleanOpenHashMap();

    /** @param past whether the structure may reach over a column that does not suit it */
    SuitedLand(ColumnTest test, ColumnTest past) {
        this.test = test;
        this.past = past;
    }

    boolean at(int x, int z) {
        int cellX = Math.floorDiv(x, CELL);
        int cellZ = Math.floorDiv(z, CELL);
        long key = GroundWorks.key(cellX, cellZ);
        if (known.containsKey(key)) {
            return known.get(key);
        }
        boolean suits = test.suits(cellX * CELL + CELL / 2, cellZ * CELL + CELL / 2);
        known.put(key, suits);
        return suits;
    }

    boolean atEdge(int x, int z) {
        return at(x, z) || past.suits(x, z);
    }

    @FunctionalInterface
    interface ColumnTest {
        boolean suits(int x, int z);
    }
}
