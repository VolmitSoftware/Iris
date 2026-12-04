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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.volmlib.util.math.RNG;

/** The rolls that decide whether a placer runs in a chunk. Each draws from the chunk's stream in a fixed order. */
final class ObjectPlacementChance {
    private static final double SURFACE_CHANCE_JITTER = 0.005;

    private ObjectPlacementChance() {
    }

    /** Surface placers jitter their chance slightly, drawing the jitter before the roll. */
    static boolean rollsSurface(RNG rng, IrisObjectPlacement placement) {
        return rng.chance(placement.getChance() + rng.d(-SURFACE_CHANCE_JITTER, SURFACE_CHANCE_JITTER));
    }

    static boolean rollsCarving(RNG rng, IrisObjectPlacement placement) {
        return rng.chance(placement.getChance());
    }

    /** Certain and impossible chances draw nothing; anything between is jittered and clamped to [0, 1]. */
    static boolean passesProceduralChance(RNG rng, double chance) {
        if (chance <= 0.0) {
            return false;
        }
        if (chance >= 1.0) {
            return true;
        }
        return rng.chance(Math.max(0.0, Math.min(1.0, chance + rng.d(-SURFACE_CHANCE_JITTER, SURFACE_CHANCE_JITTER))));
    }
}
