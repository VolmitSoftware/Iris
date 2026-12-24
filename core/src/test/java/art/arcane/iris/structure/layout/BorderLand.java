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

/** Land that has a biome fit for the site only west of a border. */
record BorderLand(SampleLand land, int border) implements LayoutTerrain {
    @Override
    public int ground(int x, int z) {
        return land.ground(x, z);
    }

    @Override
    public int waterSurface(int x, int z) {
        return land.waterSurface(x, z);
    }

    @Override
    public int minY() {
        return land.minY();
    }

    @Override
    public int maxY() {
        return land.maxY();
    }

    @Override
    public boolean suits(int x, int z) {
        return x < border;
    }
}
