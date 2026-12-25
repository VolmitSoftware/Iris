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

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** The pieces of a site that stand already, found by the columns they take. */
final class StandingPieces {
    /** Cells of 16 by 16 columns. */
    private static final int CELL_BITS = 4;

    private final Long2ObjectOpenHashMap<List<FittedPiece>> cells = new Long2ObjectOpenHashMap<>();

    void add(FittedPiece piece) {
        LayoutBounds columns = piece.doorstep() == null ? piece.columns() : piece.columns().union(piece.doorstep().columns());
        for (int x = columns.minX() >> CELL_BITS; x <= columns.maxX() >> CELL_BITS; x++) {
            for (int z = columns.minZ() >> CELL_BITS; z <= columns.maxZ() >> CELL_BITS; z++) {
                cells.computeIfAbsent(GroundWorks.key(x, z), key -> new ArrayList<>(4)).add(piece);
            }
        }
    }

    /** Whether the test holds for a piece in or near the columns. It sees pieces a few blocks off too, and some of them twice. */
    boolean any(LayoutBounds columns, Predicate<FittedPiece> test) {
        for (int x = columns.minX() >> CELL_BITS; x <= columns.maxX() >> CELL_BITS; x++) {
            for (int z = columns.minZ() >> CELL_BITS; z <= columns.maxZ() >> CELL_BITS; z++) {
                List<FittedPiece> cell = cells.get(GroundWorks.key(x, z));
                for (int index = 0; cell != null && index < cell.size(); index++) {
                    if (test.test(cell.get(index))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Every piece in or near the columns, once. */
    Set<FittedPiece> near(LayoutBounds columns) {
        Set<FittedPiece> near = new LinkedHashSet<>();
        any(columns, piece -> {
            near.add(piece);
            return false;
        });
        return near;
    }
}
