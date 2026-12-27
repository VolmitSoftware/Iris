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

import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongIterator;

/** The smallest box around every position it was given. */
final class ReachedBox {
    private int minX = Integer.MAX_VALUE;
    private int minY = Integer.MAX_VALUE;
    private int minZ = Integer.MAX_VALUE;
    private int maxX = Integer.MIN_VALUE;
    private int maxY = Integer.MIN_VALUE;
    private int maxZ = Integer.MIN_VALUE;

    static ReachedBox around(LongCollection keys) {
        ReachedBox box = new ReachedBox();
        box.add(keys);
        return box;
    }

    void add(LongCollection keys) {
        for (LongIterator positions = keys.iterator(); positions.hasNext(); ) {
            long key = positions.nextLong();
            int x = PartCanvas.x(key);
            int y = PartCanvas.y(key);
            int z = PartCanvas.z(key);
            add(x, y, z, x, y, z);
        }
    }

    void add(ReachedBox box) {
        add(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
    }

    /** Takes in a whole box; one that ends before it starts changes nothing. */
    void add(int fromX, int fromY, int fromZ, int toX, int toY, int toZ) {
        if (toX < fromX || toY < fromY || toZ < fromZ) {
            return;
        }
        minX = Math.min(minX, fromX);
        minY = Math.min(minY, fromY);
        minZ = Math.min(minZ, fromZ);
        maxX = Math.max(maxX, toX);
        maxY = Math.max(maxY, toY);
        maxZ = Math.max(maxZ, toZ);
    }

    /** The box with this much more room to each side, and above and below. */
    ReachedBox widened(int sideways, int upright) {
        ReachedBox wider = new ReachedBox();
        if (!isEmpty()) {
            wider.add(minX - sideways, minY - upright, minZ - sideways, maxX + sideways, maxY + upright, maxZ + sideways);
        }
        return wider;
    }

    /** What this box and {@code other} share of the layers from {@code low} to {@code high}. */
    ReachedBox cut(ReachedBox other, int low, int high) {
        ReachedBox shared = new ReachedBox();
        shared.add(Math.max(minX, other.minX), Math.max(Math.max(minY, other.minY), low), Math.max(minZ, other.minZ),
                Math.min(maxX, other.maxX), Math.min(Math.min(maxY, other.maxY), high), Math.min(maxZ, other.maxZ));
        return shared;
    }

    boolean isEmpty() {
        return maxX < minX;
    }

    int minX() {
        return minX;
    }

    int minY() {
        return minY;
    }

    int minZ() {
        return minZ;
    }

    int maxX() {
        return maxX;
    }

    int maxY() {
        return maxY;
    }

    int maxZ() {
        return maxZ;
    }

    int width() {
        return isEmpty() ? 0 : maxX - minX + 1;
    }

    int height() {
        return isEmpty() ? 0 : maxY - minY + 1;
    }

    int depth() {
        return isEmpty() ? 0 : maxZ - minZ + 1;
    }
}
