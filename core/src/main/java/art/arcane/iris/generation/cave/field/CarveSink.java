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

package art.arcane.iris.generation.cave.field;

/** Takes the blocks a cave shape decides in a chunk, by their place in the chunk and their height above the dimension's bottom. */
@FunctionalInterface
public interface CarveSink {
    void carve(int localX, int y, int localZ);

    /** A carved block beside a pillar that has a cave biome of its own. */
    default void carveByPillar(int localX, int y, int localZ) {
        carve(localX, y, localZ);
    }

    /**
     * Rock the shape keeps standing inside one of its rooms.
     *
     * @param bears whether the pillar carries on where another cave opened the rock above or under this room; its thin
     *              foot does not
     */
    default void stand(int localX, int y, int localZ, boolean bears) {
    }
}
