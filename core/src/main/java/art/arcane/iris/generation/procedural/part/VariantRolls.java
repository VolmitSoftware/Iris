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

import art.arcane.volmlib.util.math.RNG;

/**
 * The rolls a variant makes once: its params, its theme and its choices. The variants of a pool spread each roll evenly
 * between them, so even a small pool shows small and large ones and every theme.
 *
 * @param index which variant of the pool this is
 * @param count how many variants share the rolls; 1 for an object baked for a single spot
 */
record VariantRolls(long seed, int index, int count) {
    static VariantRolls ofSpot(long spotSeed) {
        return new VariantRolls(spotSeed, 0, 1);
    }

    /** A number from 0 to 1 for one thing to roll; {@code slot} keeps different things apart. */
    double roll(long slot) {
        return spread(slot, index);
    }

    /**
     * Like {@link #roll}, with the variants the same distance apart: an option that weighs enough for one variant of the
     * pool always gets one, where loose rolls could fall on both sides of it.
     */
    double pick(long slot) {
        return spread(slot, 0);
    }

    /** @param jitter which variant's jitter to take within the share */
    private double spread(long slot, int jitter) {
        RNG rng = new RNG(PartNoise.mix(seed ^ PartNoise.mix(slot)));
        int share = 0;
        for (int variant = 0; variant < count; variant++) {
            // Inside-out shuffle: after the loop, share is where the shuffled order put this variant.
            int swap = rng.i(variant + 1);
            if (variant == index) {
                share = swap;
            } else if (variant > index && swap == share) {
                share = variant;
            }
        }
        return (share + PartNoise.hash(jitter, 0, 0, PartNoise.mix(slot) + seed)) / count;
    }
}
