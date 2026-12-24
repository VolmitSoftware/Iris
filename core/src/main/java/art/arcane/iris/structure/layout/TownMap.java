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

/** What every column in reach of a town is used for. */
final class TownMap {
    private static final TownUse[] USES = TownUse.values();

    private final LayoutBounds reach;
    private final byte[] uses;

    TownMap(LayoutBounds reach) {
        this.reach = reach;
        this.uses = new byte[reach.width() * reach.depth()];
    }

    LayoutBounds reach() {
        return reach;
    }

    int size() {
        return uses.length;
    }

    /** The column's number, for tables beside this one; it has to be in reach. */
    int index(int x, int z) {
        return (x - reach.minX()) * reach.depth() + z - reach.minZ();
    }

    int x(int index) {
        return reach.minX() + index / reach.depth();
    }

    int z(int index) {
        return reach.minZ() + index % reach.depth();
    }

    TownUse at(int x, int z) {
        return reach.contains(x, z) ? USES[uses[index(x, z)]] : TownUse.FREE;
    }

    void use(int x, int z, TownUse use) {
        if (reach.contains(x, z)) {
            uses[index(x, z)] = (byte) use.ordinal();
        }
    }

    void use(LayoutBounds columns, TownUse use) {
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                use(x, z, use);
            }
        }
    }

    /** Whether the columns are in reach and nothing uses them. */
    boolean isFree(LayoutBounds columns) {
        if (!reach.contains(columns)) {
            return false;
        }
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                if (uses[index(x, z)] != 0) {
                    return false;
                }
            }
        }
        return true;
    }
}
