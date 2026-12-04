/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.structure.placement;

import art.arcane.volmlib.util.math.RNG;

/** The yaw rotations, in degrees, a jigsaw piece may take. A piece that is not rotatable keeps zero. */
final class JigsawRotations {
    private static final int[] NONE = {0};
    private static final int[] QUARTER_TURNS = {0, 90, 180, 270};

    private JigsawRotations() {
    }

    static int random(boolean rotatable, RNG rng) {
        return rotatable ? QUARTER_TURNS[rng.i(QUARTER_TURNS.length)] : 0;
    }

    static int[] inOrder(boolean rotatable) {
        return rotatable ? QUARTER_TURNS.clone() : NONE.clone();
    }

    /** Every allowed rotation in a random order, by a Fisher-Yates shuffle. */
    static int[] shuffled(boolean rotatable, RNG rng) {
        if (!rotatable) {
            return NONE.clone();
        }
        int[] shuffled = QUARTER_TURNS.clone();
        for (int i = shuffled.length - 1; i > 0; i--) {
            int j = rng.i(i + 1);
            int swapped = shuffled[i];
            shuffled[i] = shuffled[j];
            shuffled[j] = swapped;
        }
        return shuffled;
    }
}
