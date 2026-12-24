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

package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.volmlib.util.math.RNG;

import java.util.List;

/** Rolls the settings of built parts, held to their limits. A setting left out draws nothing. */
final class Rolled {
    private Rolled() {
    }

    static int blocks(ProceduralValue value, int unset, int min, int max, RNG rng) {
        return blocks(value, 0, unset, min, max, rng);
    }

    /** @param t where on its curve the value is read, from 0 to 1 */
    static int blocks(ProceduralValue value, double t, int unset, int min, int max, RNG rng) {
        return (int) Math.round(number(value, t, unset, min, max, rng));
    }

    static double number(ProceduralValue value, double unset, double min, double max, RNG rng) {
        return number(value, 0, unset, min, max, rng);
    }

    private static double number(ProceduralValue value, double t, double unset, double min, double max, RNG rng) {
        double rolled = value == null ? unset : value.sample(rng, t);
        return Math.min(max, Math.max(min, rolled));
    }

    /** One of the choices, or {@code unset} when there are none. A single choice draws nothing. */
    static <T> T pick(List<T> choices, T unset, RNG rng) {
        return choices == null || choices.isEmpty() ? unset : choices.size() == 1 ? choices.getFirst() : choices.get(rng.i(choices.size()));
    }

    /** Whether something with the chance happens. A chance of 0 or 1 draws nothing. */
    static boolean happens(double chance, RNG rng) {
        return chance >= 1 || chance > 0 && rng.nextDouble() < chance;
    }
}
