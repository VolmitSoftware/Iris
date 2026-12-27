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

/** Noise for solids, turned off the block grid so nothing lines up with it. */
final class FieldNoise {
    private static final int OCTAVES = 3;
    /** Finer detail than this comes out as stray blocks instead of form. */
    private static final double FINEST_FEATURE_BLOCKS = 3;

    /** How far out {@link #eroded} pushes a surface where it bulges most. */
    static final double FARTHEST_OUT = 0.4;

    private FieldNoise() {
    }

    /** Smooth noise from 0 to 1 with features {@code scale} blocks across. */
    static double smooth(double x, double y, double z, double scale, long seed) {
        double[] turned = turned(x, y, z);
        return PartNoise.patches(turned[0], turned[1], turned[2], scale, seed);
    }

    /** How far a surface has worn back, from about -0.4 where it bulges to 1 in a gully, detail over broad forms. */
    static double eroded(double x, double y, double z, double scale, long seed) {
        double sum = 0;
        double weight = 1;
        double total = 0;
        double size = scale * 1.6;
        double[] at = {x, y, z};
        for (int octave = 0; octave < OCTAVES; octave++) {
            at = turned(at[0], at[1], at[2]);
            double value = PartNoise.patches(at[0], at[1], at[2], size, seed + octave * 131L);
            sum += weight * value;
            total += weight;
            weight *= 0.5;
            size = Math.max(FINEST_FEATURE_BLOCKS, size * 0.5);
        }
        return sum / total * (1 + FARTHEST_OUT) - FARTHEST_OUT;
    }

    /** A fixed turn about a slanted axis. */
    private static double[] turned(double x, double y, double z) {
        return new double[]{
                0.36 * x + 0.48 * y - 0.8 * z,
                -0.8 * x + 0.6 * y,
                0.48 * x + 0.64 * y + 0.6 * z};
    }
}
