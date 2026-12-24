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

package art.arcane.iris.probe;

import art.arcane.iris.generation.geometry.IrisBlockVector;

import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Counts the shapes among a recipe's variants. Only the places blocks take matter, so a turned or recoloured copy is a repeat. */
final class VariantShapes {
    private static final int QUARTERS = 4;
    private static final int COORDINATE_BITS = 21;

    private final Map<LongBuffer, Integer> firstOfShape = new HashMap<>();
    private final List<String> repeats = new ArrayList<>();
    private final List<String> empty = new ArrayList<>();
    private int variants;

    /** @param taken where the variant has blocks; empty when it baked none */
    void add(int index, Optional<? extends Collection<IrisBlockVector>> taken) {
        variants++;
        if (taken.isEmpty()) {
            empty.add("#" + index + " has no blocks");
            return;
        }
        Integer first = firstOfShape.putIfAbsent(of(taken.get()), index);
        if (first != null) {
            repeats.add("#" + index + " repeats #" + first);
        }
    }

    int different() {
        return firstOfShape.size();
    }

    String line(String key) {
        List<String> notes = new ArrayList<>(repeats);
        notes.addAll(empty);
        return key + ": " + different() + " different shapes in " + variants + " variants" + (notes.isEmpty() ? "" : " (" + String.join(", ", notes) + ")");
    }

    /** The places moved to the origin, in whichever quarter turn sorts first. */
    static LongBuffer of(Collection<IrisBlockVector> taken) {
        LongBuffer least = turned(taken, 0);
        for (int quarter = 1; quarter < QUARTERS; quarter++) {
            LongBuffer turned = turned(taken, quarter);
            least = turned.compareTo(least) < 0 ? turned : least;
        }
        return least;
    }

    private static LongBuffer turned(Collection<IrisBlockVector> taken, int quarter) {
        int[] xs = new int[taken.size()];
        int[] ys = new int[taken.size()];
        int[] zs = new int[taken.size()];
        int count = 0;
        for (IrisBlockVector spot : taken) {
            int x = spot.getBlockX();
            int z = spot.getBlockZ();
            xs[count] = quarter == 0 ? x : quarter == 1 ? -z : quarter == 2 ? -x : z;
            zs[count] = quarter == 0 ? z : quarter == 1 ? x : quarter == 2 ? -z : -x;
            ys[count++] = spot.getBlockY();
        }
        int lowX = Arrays.stream(xs).min().orElse(0);
        int lowY = Arrays.stream(ys).min().orElse(0);
        int lowZ = Arrays.stream(zs).min().orElse(0);
        long[] keys = new long[count];
        for (int block = 0; block < count; block++) {
            keys[block] = (long) (xs[block] - lowX) << 2 * COORDINATE_BITS | (long) (ys[block] - lowY) << COORDINATE_BITS | zs[block] - lowZ;
        }
        Arrays.sort(keys);
        return LongBuffer.wrap(keys);
    }
}
