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

package art.arcane.iris.structure.layout;

/**
 * Where a decayed site loses its paving, fences and plants first: in patches, and the same ones for the same seed.
 *
 * @param decay how decayed the site is, from 0 to 1
 */
record GroundWear(LayoutNoise noise, double decay) {
    private static final long SALT = 401L;
    private static final int PATCH = 5;

    static GroundWear of(LayoutContext context) {
        return new GroundWear(new LayoutNoise(context.seed() + SALT), context.style().decay().orElse(0));
    }

    /** Whether the column is lost, where a site that is fully decayed loses {@code share} of them. */
    boolean takes(int x, int z, double share) {
        return at(x, z) < decay * share;
    }

    /** Patchy noise from 0 to 1; the lowest spots go first. */
    double at(int x, int z) {
        return noise.patch(x, z, PATCH);
    }
}
