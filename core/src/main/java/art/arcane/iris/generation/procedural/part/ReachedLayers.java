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

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;

/** The boxes the blocks of every role stay in, one for each layer. */
final class ReachedLayers {
    private final Int2ObjectOpenHashMap<Int2ObjectOpenHashMap<ReachedBox>> byRole = new Int2ObjectOpenHashMap<>();

    static ReachedLayers of(Long2ObjectMap<PartCanvas.Cell> cells) {
        ReachedLayers layers = new ReachedLayers();
        for (Long2ObjectMap.Entry<PartCanvas.Cell> cell : cells.long2ObjectEntrySet()) {
            long key = cell.getLongKey();
            int x = PartCanvas.x(key);
            int y = PartCanvas.y(key);
            int z = PartCanvas.z(key);
            layers.add(cell.getValue().role(), x, y, z, x, y, z);
        }
        return layers;
    }

    void add(int role, int fromX, int fromY, int fromZ, int toX, int toY, int toZ) {
        if (toX < fromX || toZ < fromZ) {
            return;
        }
        Int2ObjectOpenHashMap<ReachedBox> layers = byRole.computeIfAbsent(role, ignored -> new Int2ObjectOpenHashMap<>());
        for (int y = fromY; y <= toY; y++) {
            layers.computeIfAbsent(y, ignored -> new ReachedBox()).add(fromX, y, fromZ, toX, y, toZ);
        }
    }

    /** The box around the layers from {@code low} to {@code high} of these roles; no roles means all of them. */
    ReachedBox between(IntSet roles, int low, int high) {
        ReachedBox box = new ReachedBox();
        for (Int2ObjectMap.Entry<Int2ObjectOpenHashMap<ReachedBox>> role : byRole.int2ObjectEntrySet()) {
            if (!roles.isEmpty() && !roles.contains(role.getIntKey())) {
                continue;
            }
            for (Int2ObjectMap.Entry<ReachedBox> layer : role.getValue().int2ObjectEntrySet()) {
                if (layer.getIntKey() >= low && layer.getIntKey() <= high) {
                    box.add(layer.getValue());
                }
            }
        }
        return box;
    }
}
