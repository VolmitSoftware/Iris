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

package art.arcane.iris.structure.object;

import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.geometry.IrisBlockVector;

import java.util.AbstractList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.RandomAccess;

/**
 * What a baked object carries besides its blocks, all in the positions its blocks use.
 *
 * @param origin   where the recipe's origin is: the middle of the first layer above the ground; null for a saved object, which has none
 * @param fixtures what blocks hold
 * @param cleared  positions that have to end up empty, carving terrain when needed, each listed once
 * @param anchors  named spots hosts line up with
 * @param shaped   whether some of its blocks have a shape or a side, so it only turns by quarters
 */
public record ObjectDetails(IrisBlockVector origin, Map<IrisBlockVector, ObjectFixture> fixtures,
                            List<IrisBlockVector> cleared, List<ObjectAnchor> anchors, boolean shaped) {
    public ObjectDetails {
        fixtures = Map.copyOf(fixtures);
        if (!(cleared instanceof ClearedCells)) {
            cleared = List.copyOf(cleared);
        }
        anchors = List.copyOf(anchors);
    }

    /** Baked shapes own their cleared cells. Store their offsets together without keeping one vector per cell. */
    public static ObjectDetails baked(IrisBlockVector origin, Map<IrisBlockVector, ObjectFixture> fixtures,
                                      List<IrisBlockVector> cleared, List<ObjectAnchor> anchors, boolean shaped) {
        return new ObjectDetails(origin, fixtures, ClearedCells.pack(cleared), anchors, shaped);
    }

    long clearedBytes() {
        return cleared instanceof ClearedCells cells
                ? HeapBytes.object(HeapBytes.REFERENCE + Integer.BYTES) + HeapBytes.array(cells.xyz.length, Short.BYTES)
                : cleared.size() * 48L;
    }

    /** Readers can retain or transform individual vectors without changing the baked coordinates. */
    private static final class ClearedCells extends AbstractList<IrisBlockVector> implements RandomAccess {
        private final short[] xyz;

        private ClearedCells(short[] xyz) {
            this.xyz = xyz;
        }

        private static List<IrisBlockVector> pack(List<IrisBlockVector> cells) {
            if (cells instanceof ClearedCells || cells.size() < 2 || cells.size() > Integer.MAX_VALUE / 3) {
                return cells;
            }
            short[] xyz = new short[cells.size() * 3];
            int offset = 0;
            for (IrisBlockVector cell : cells) {
                double x = cell.getX(), y = cell.getY(), z = cell.getZ();
                if (Double.compare(x, (short) x) != 0 || Double.compare(y, (short) y) != 0 || Double.compare(z, (short) z) != 0) {
                    return cells;
                }
                xyz[offset++] = (short) x;
                xyz[offset++] = (short) y;
                xyz[offset++] = (short) z;
            }
            return new ClearedCells(xyz);
        }

        @Override
        public IrisBlockVector get(int index) {
            int offset = Objects.checkIndex(index, size()) * 3;
            return new IrisBlockVector(xyz[offset], xyz[offset + 1], xyz[offset + 2]);
        }

        @Override
        public int size() {
            return xyz.length / 3;
        }
    }

    public ObjectAnchor anchor(String name) {
        for (ObjectAnchor anchor : anchors) {
            if (anchor.name().equals(name)) {
                return anchor;
            }
        }
        return null;
    }

    /** These details for blocks that were all moved by {@code offset}. */
    ObjectDetails moved(IrisBlockVector offset) {
        Map<IrisBlockVector, ObjectFixture> held = new HashMap<>();
        fixtures.forEach((position, fixture) -> held.put(moved(position, offset), fixture));
        return baked(origin == null ? null : moved(origin, offset), held,
                cleared.stream().map(position -> moved(position, offset)).toList(),
                anchors.stream().map(anchor -> new ObjectAnchor(anchor.name(), moved(anchor.position(), offset), anchor.facing())).toList(), shaped);
    }

    private static IrisBlockVector moved(IrisBlockVector position, IrisBlockVector offset) {
        return new IrisBlockVector(position.getX() + offset.getX(), position.getY() + offset.getY(), position.getZ() + offset.getZ());
    }
}
