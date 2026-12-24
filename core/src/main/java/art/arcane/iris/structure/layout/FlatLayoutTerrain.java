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

/** Level dry ground everywhere, to plan a sample of a layout on without a world. */
public record FlatLayoutTerrain(int y, int minY, int maxY) implements LayoutTerrain {
    /** Enough room above and below for any structure. */
    public static final FlatLayoutTerrain SAMPLE = new FlatLayoutTerrain(64, -2032, 2031);

    @Override
    public int ground(int x, int z) {
        return y;
    }

    @Override
    public int waterSurface(int x, int z) {
        return DRY;
    }
}
