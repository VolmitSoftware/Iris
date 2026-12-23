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

package art.arcane.iris.generation.mantle;

import java.util.BitSet;

/**
 * The pillars one cave keeps in one chunk. Caves only ever add air, so a pillar is gone wherever another cave opened
 * its place first. Once every cave of the chunk is carved, {@link #restore} puts the pillars back, and carries them on
 * through whatever the other caves opened above and under the room until they meet rock. An end that the cave itself
 * leaves open, such as the tip of a broken pillar, stays where it is.
 *
 * <p>Every column is worked out on its own, so chunks agree along their border.
 */
final class StandingPillars {
    private static final int COLUMNS = 256;

    private final int height;
    private final BitSet opened;
    private final BitSet standing;
    private final BitSet bearing;

    StandingPillars(int height) {
        this.height = height;
        this.opened = new BitSet(COLUMNS * height);
        this.standing = new BitSet(COLUMNS * height);
        this.bearing = new BitSet(COLUMNS * height);
    }

    /** The cave carves this block, so none of its pillars carries on into it. */
    void open(int localX, int y, int localZ) {
        opened.set(index(localX, y, localZ));
    }

    void stand(int localX, int y, int localZ, boolean bears) {
        int index = index(localX, y, localZ);
        standing.set(index);
        if (bears) {
            bearing.set(index);
        }
    }

    void restore(CaveCellSink cells) {
        for (int index = standing.nextSetBit(0); index >= 0; index = standing.nextSetBit(index + 1)) {
            fillIfOpen(cells, index);
        }
        for (int index = bearing.nextSetBit(0); index >= 0; index = bearing.nextSetBit(index + 1)) {
            carryOn(cells, index, -COLUMNS);
            carryOn(cells, index, COLUMNS);
        }
    }

    void forEach(Visitor visitor) {
        for (int index = standing.nextSetBit(0); index >= 0; index = standing.nextSetBit(index + 1)) {
            visitor.visit((index >> 4) & 15, index / COLUMNS, index & 15);
        }
    }

    /** Takes the rock a pillar keeps, by its place in the chunk and its height from the dimension's bottom. */
    @FunctionalInterface
    interface Visitor {
        void visit(int localX, int y, int localZ);
    }

    private void carryOn(CaveCellSink cells, int from, int step) {
        int next = from + step;
        if (isInside(next) && opened.get(next)) {
            return;
        }
        while (isInside(next) && fillIfOpen(cells, next)) {
            next += step;
        }
    }

    private boolean fillIfOpen(CaveCellSink cells, int index) {
        int localX = (index >> 4) & 15;
        int localZ = index & 15;
        int y = index / COLUMNS;
        if (!cells.isOpen(localX, y, localZ)) {
            return false;
        }
        cells.fill(localX, y, localZ);
        return true;
    }

    private boolean isInside(int index) {
        return index >= 0 && index < COLUMNS * height;
    }

    private static int index(int localX, int y, int localZ) {
        return (y * COLUMNS) | (localX << 4) | localZ;
    }
}
