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

import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Lays round spots over the skin of a toadstool's cap, a block or more apart. */
final class CapSpots {
    /** Two and three blocks across; the last one is for large caps only. */
    private static final double[] RADII = {1.1, 1.5, 2.1};
    private static final double LARGE_CAP = 9;
    private static final double APART = 1.2;

    private record Spot(double x, double y, double z, double radius) {
        private double distance(double toX, double toY, double toZ) {
            return Math.sqrt((toX - x) * (toX - x) + (toY - y) * (toY - y) + (toZ - z) * (toZ - z));
        }
    }

    private CapSpots() {
    }

    /**
     * The blocks of the skin that are part of a spot.
     *
     * @param skin  the blocks to choose from, each as x, y and z
     * @param share how much of the skin spots should cover
     * @param edge  half the width of the cap
     */
    static Set<List<Integer>> on(List<int[]> skin, double share, double edge, long seed) {
        Set<List<Integer>> spotted = new HashSet<>();
        if (share >= 1) {
            skin.forEach(block -> spotted.add(List.of(block[0], block[1], block[2])));
            return spotted;
        }
        RNG rng = new RNG(seed);
        List<int[]> tries = new ArrayList<>(skin);
        Collections.shuffle(tries, new Random(rng.nextLong()));
        List<Spot> spots = new ArrayList<>();
        for (int[] at : tries) {
            if (spotted.size() >= share * skin.size()) {
                break;
            }
            double radius = RADII[rng.i(edge < LARGE_CAP ? 2 : 3)];
            // One two blocks across has its middle between blocks.
            double aside = radius == RADII[0] ? 0.5 : 0;
            Spot spot = new Spot(at[0] + aside, at[1], at[2] + aside, radius);
            if (spots.stream().anyMatch(other -> other.distance(spot.x(), spot.y(), spot.z()) < other.radius() + radius + APART)) {
                continue;
            }
            spots.add(spot);
            skin.stream().filter(block -> spot.distance(block[0], block[1], block[2]) <= radius).forEach(block -> spotted.add(List.of(block[0], block[1], block[2])));
        }
        return spotted;
    }
}
