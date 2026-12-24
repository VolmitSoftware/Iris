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

package art.arcane.iris.generation.procedural;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.structure.object.IrisObject;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** A baked object as {@code "x,y,z"} to block key, measured from the recipe's origin. */
final class BakedBlocks {
    private BakedBlocks() {
    }

    static Map<String, String> of(IrisObject object) {
        IrisBlockVector origin = object.getDetails().origin();
        Map<String, String> blocks = new TreeMap<>();
        object.getBlocks().forEach((position, state) -> blocks.put(at(position.getBlockX() - origin.getBlockX(),
                position.getBlockY() - origin.getBlockY(), position.getBlockZ() - origin.getBlockZ()), state.key()));
        return blocks;
    }

    static String at(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    static int[] position(String at) {
        String[] parts = at.split(",");
        return new int[]{Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2])};
    }

    /** How many separate masses the blocks form when blocks touch within {@code reach}: 1 for faces, 3 for corners too. */
    static int masses(Collection<String> blocks, int reach) {
        Set<String> left = new HashSet<>(blocks);
        int masses = 0;
        while (!left.isEmpty()) {
            masses++;
            Deque<String> open = new ArrayDeque<>();
            String first = left.iterator().next();
            left.remove(first);
            open.add(first);
            while (!open.isEmpty()) {
                int[] from = position(open.poll());
                for (int x = -1; x <= 1; x++) {
                    for (int y = -1; y <= 1; y++) {
                        for (int z = -1; z <= 1; z++) {
                            String next = at(from[0] + x, from[1] + y, from[2] + z);
                            if (Math.abs(x) + Math.abs(y) + Math.abs(z) <= reach && left.remove(next)) {
                                open.add(next);
                            }
                        }
                    }
                }
            }
        }
        return masses;
    }
}
