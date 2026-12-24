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

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;

/** Finds the caves that open in the land around a site, so that nobody falls into one beside a road. */
final class CaveMouths {
    /** How far from shaped ground a mouth is closed, in blocks. */
    private static final int BESIDE = 12;
    /** How much further one that reaches in from there is followed. */
    private static final int WIDEST = 32;

    private final GroundWorks ground;
    private final LayoutTerrain terrain;
    private final LayoutBounds reach;
    private final LongLinkedOpenHashSet seen = new LongLinkedOpenHashSet();
    private final LongArrayList open = new LongArrayList();

    CaveMouths(GroundWorks ground, LayoutTerrain terrain, LayoutBounds reach) {
        this.ground = ground;
        this.terrain = terrain;
        this.reach = reach;
    }

    /** The open columns that are not shaped yet. */
    LongArrayList columns() {
        LongArrayList front = new LongArrayList();
        ground.forEach((key, column) -> {
            seen.add(key.longValue());
            front.add(key.longValue());
        });
        LongArrayList beside = new LongArrayList();
        LongArrayList ring = front;
        for (int distance = 0; distance < BESIDE; distance++) {
            ring = around(ring);
            beside.addAll(ring);
        }
        ring = mouths(beside);
        for (int distance = 0; distance < WIDEST && !ring.isEmpty(); distance++) {
            ring = mouths(around(ring));
        }
        return open;
    }

    private LongArrayList around(LongArrayList front) {
        LongArrayList next = new LongArrayList();
        for (int index = 0; index < front.size(); index++) {
            for (int[] side : LayoutDraft.BESIDE) {
                int x = GroundWorks.x(front.getLong(index)) + side[0];
                int z = GroundWorks.z(front.getLong(index)) + side[1];
                if (reach.contains(x, z) && seen.add(GroundWorks.key(x, z))) {
                    next.add(GroundWorks.key(x, z));
                }
            }
        }
        return next;
    }

    /** Keeps the open ones of the columns and returns them. */
    private LongArrayList mouths(LongArrayList columns) {
        LongArrayList dry = where(columns, (x, z) -> !terrain.isWater(x, z));
        terrain.expectCaves(dry);
        LongArrayList mouths = where(dry, terrain::isMouth);
        open.addAll(mouths);
        return mouths;
    }

    private static LongArrayList where(LongArrayList columns, ColumnTest test) {
        LongArrayList found = new LongArrayList();
        for (int index = 0; index < columns.size(); index++) {
            if (test.passes(GroundWorks.x(columns.getLong(index)), GroundWorks.z(columns.getLong(index)))) {
                found.add(columns.getLong(index));
            }
        }
        return found;
    }

    @FunctionalInterface
    private interface ColumnTest {
        boolean passes(int x, int z);
    }
}
