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

import java.util.Arrays;

/** The blocks a straight line goes through, so that each shares a side with the one before it. */
final class BlockLine {
    private BlockLine() {
    }

    interface Step {
        /** One block, {@code t} of the way along the line where it enters it. */
        void at(int x, int y, int z, double t);
    }

    static void walk(double[] from, double[] to, Step step) {
        int[] block = {round(from[0]), round(from[1]), round(from[2])};
        int[] last = {round(to[0]), round(to[1]), round(to[2])};
        step.at(block[0], block[1], block[2], 0);
        while (!Arrays.equals(block, last)) {
            int next = -1;
            double nearest = Double.MAX_VALUE;
            for (int side = 0; side < block.length; side++) {
                if (block[side] != last[side]) {
                    double crossing = (block[side] + 0.5 * Integer.signum(last[side] - block[side]) - from[side]) / (to[side] - from[side]);
                    if (crossing < nearest) {
                        nearest = crossing;
                        next = side;
                    }
                }
            }
            block[next] += Integer.signum(last[next] - block[next]);
            step.at(block[0], block[1], block[2], nearest);
        }
    }

    static int round(double value) {
        return (int) Math.round(value);
    }
}
