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

/** Flat land with nothing but a floor far below it east of a border, where the site may not stand. */
record LowLand(int border) implements LayoutTerrain {
    static final int HIGH = 70;
    static final int LOW = 3;

    @Override
    public int ground(int x, int z) {
        return x < border ? HIGH : LOW;
    }

    @Override
    public int waterSurface(int x, int z) {
        return DRY;
    }

    @Override
    public int minY() {
        return 0;
    }

    @Override
    public int maxY() {
        return 300;
    }

    @Override
    public boolean allows(int ground) {
        return ground > LOW;
    }
}
